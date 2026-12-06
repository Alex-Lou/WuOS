package app.wuos.dav

import android.accounts.Account
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts

/**
 * The cards of one account in the phone's contacts (Android's own list,
 * the one every app reads). The server's place and version of each card
 * are kept on it: SOURCE_ID = href, SYNC1 = etag, SYNC2 = the lines WuOS
 * does not show (photo, address…), SYNC3 = its UID.
 */
class LocalContacts(private val resolver: ContentResolver, private val account: Account?) {

    /** One raw contact as the sync sees it. */
    data class Row(val id: Long, val href: String?, val etag: String?, val dirty: Boolean, val deleted: Boolean, val version: Int, val card: Card)

    private fun syncUri(uri: Uri, adapter: Boolean = true): Uri = uri.buildUpon().apply {
        if (adapter) appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
        account?.let { appendQueryParameter(RawContacts.ACCOUNT_NAME, it.name).appendQueryParameter(RawContacts.ACCOUNT_TYPE, it.type) }
    }.build()

    /** Every raw contact of [account] (deleted ones too, still waiting to be deleted on the server). */
    fun rows(): List<Row> = rowsWhere("${RawContacts.ACCOUNT_TYPE} = ? AND ${RawContacts.ACCOUNT_NAME} = ?", arrayOf(account!!.type, account.name))

    /** Raw contacts of another account type (« com.google »), not deleted. */
    fun rowsOfType(type: String): List<Row> = rowsWhere("${RawContacts.ACCOUNT_TYPE} = ? AND ${RawContacts.DELETED} = 0", arrayOf(type))

    private fun rowsWhere(where: String, args: Array<String>): List<Row> {
        val base = mutableMapOf<Long, Row>()
        resolver.query(
            RawContacts.CONTENT_URI,
            arrayOf(RawContacts._ID, RawContacts.SOURCE_ID, RawContacts.SYNC1, RawContacts.SYNC2, RawContacts.SYNC3, RawContacts.DIRTY, RawContacts.DELETED, RawContacts.VERSION),
            where, args, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val extra = c.getString(3)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
                base[c.getLong(0)] = Row(c.getLong(0), c.getString(1), c.getString(2), c.getInt(5) != 0, c.getInt(6) != 0, c.getInt(7), Card(uid = c.getString(4) ?: "", name = "", extra = extra))
            }
        }
        if (base.isEmpty()) return emptyList()
        val cards = base.mapValues { it.value.card }.toMutableMap()
        base.keys.chunked(400).forEach { ids ->
            resolver.query(
                Data.CONTENT_URI,
                arrayOf(Data.RAW_CONTACT_ID, Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3, Data.DATA5),
                "${Data.RAW_CONTACT_ID} IN (${ids.joinToString(",")})", null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0); val card = cards[id] ?: continue
                    val d1 = c.getString(2).orEmpty()
                    cards[id] = when (c.getString(1)) {
                        StructuredName.CONTENT_ITEM_TYPE -> card.copy(name = d1, given = c.getString(3).orEmpty(), family = c.getString(4).orEmpty())
                        Phone.CONTENT_ITEM_TYPE -> if (d1.isBlank()) card else card.copy(phones = card.phones + Card.Typed(phoneType(c.getInt(3)), d1))
                        Email.CONTENT_ITEM_TYPE -> if (d1.isBlank()) card else card.copy(emails = card.emails + Card.Typed(emailType(c.getInt(3)), d1))
                        Organization.CONTENT_ITEM_TYPE -> card.copy(org = d1)
                        Note.CONTENT_ITEM_TYPE -> card.copy(note = d1)
                        Event.CONTENT_ITEM_TYPE -> if (c.getInt(3) == Event.TYPE_BIRTHDAY) card.copy(birthday = d1) else card
                        else -> card
                    }
                }
            }
        }
        return base.values.map { r ->
            val card = cards.getValue(r.id)
            val named = if (card.name.isNotBlank()) card else card.copy(name = card.phones.firstOrNull()?.value ?: card.emails.firstOrNull()?.value ?: card.org)
            r.copy(card = named)
        }
    }

    /** Adds [card] as the server has it (not « to send »). */
    fun insert(card: Card, href: String, etag: String) {
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(syncUri(RawContacts.CONTENT_URI))
                .withValue(RawContacts.ACCOUNT_NAME, account!!.name).withValue(RawContacts.ACCOUNT_TYPE, account.type)
                .withValue(RawContacts.SOURCE_ID, href).withValue(RawContacts.SYNC1, etag)
                .withValue(RawContacts.SYNC2, card.extra.joinToString("\n")).withValue(RawContacts.SYNC3, card.uid)
                .build(),
        )
        ops += dataOps(card, rawId = null, back = 0)
        resolver.applyBatch(ContactsContract.AUTHORITY, ops)
    }

    /** Adds [card], new on the phone: Android marks it « to send », the next sync puts it on the server. */
    fun insertNew(card: Card) {
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(syncUri(RawContacts.CONTENT_URI, adapter = false))
                .withValue(RawContacts.ACCOUNT_NAME, account!!.name).withValue(RawContacts.ACCOUNT_TYPE, account.type)
                .build(),
        )
        ops += dataOps(card, rawId = null, back = 0, adapter = false)
        resolver.applyBatch(ContactsContract.AUTHORITY, ops)
    }

    /** Replaces raw contact [id]'s fields with [card] (as the server has it). WuOS's other rows (a photo set here) stay. */
    fun replace(id: Long, card: Card, href: String, etag: String) {
        val ops = arrayListOf(
            ContentProviderOperation.newUpdate(syncUri(RawContacts.CONTENT_URI)).withSelection("${RawContacts._ID} = ?", arrayOf(id.toString()))
                .withValue(RawContacts.SOURCE_ID, href).withValue(RawContacts.SYNC1, etag)
                .withValue(RawContacts.SYNC2, card.extra.joinToString("\n")).withValue(RawContacts.SYNC3, card.uid)
                .withValue(RawContacts.DIRTY, 0).build(),
            ContentProviderOperation.newDelete(syncUri(Data.CONTENT_URI))
                .withSelection("${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} IN (${OURS.joinToString(",") { "?" }})", arrayOf(id.toString()) + OURS).build(),
            // The birthday only: other dates set on the phone stay.
            ContentProviderOperation.newDelete(syncUri(Data.CONTENT_URI))
                .withSelection("${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ? AND ${Event.TYPE} = ?", arrayOf(id.toString(), Event.CONTENT_ITEM_TYPE, Event.TYPE_BIRTHDAY.toString())).build(),
        )
        ops += dataOps(card, rawId = id, back = -1)
        resolver.applyBatch(ContactsContract.AUTHORITY, ops)
    }

    /** Raw contact [id] is on the server now, as [href] at [etag]: no longer « to send » (unless changed again meanwhile). */
    fun sent(id: Long, version: Int, href: String, etag: String?, uid: String) {
        val v = android.content.ContentValues().apply {
            put(RawContacts.SOURCE_ID, href); put(RawContacts.SYNC1, etag ?: ""); put(RawContacts.SYNC3, uid)
        }
        val clean = android.content.ContentValues(v).apply { put(RawContacts.DIRTY, 0) }
        // Unchanged since read: clean. Changed meanwhile: its place is kept, it stays « to send » for the next sync.
        val done = resolver.update(syncUri(RawContacts.CONTENT_URI), clean, "${RawContacts._ID} = ? AND ${RawContacts.VERSION} = ?", arrayOf(id.toString(), version.toString()))
        if (done == 0) resolver.update(syncUri(RawContacts.CONTENT_URI), v, "${RawContacts._ID} = ?", arrayOf(id.toString()))
    }

    /** Adds the phones and mails of [more] missing on raw contact [id] (a duplicate merged): marked « to send ». */
    fun addMissing(id: Long, have: Card, more: Card): Boolean {
        val phones = more.phones.filter { p -> have.phones.none { Match.digits(it.value) == Match.digits(p.value) } }
        val emails = more.emails.filter { e -> have.emails.none { it.value.equals(e.value, ignoreCase = true) } }
        if (phones.isEmpty() && emails.isEmpty()) return false
        val ops = ArrayList<ContentProviderOperation>()
        ops += dataOps(Card(uid = "", name = "", phones = phones, emails = emails), rawId = id, back = -1, adapter = false, withName = false)
        resolver.applyBatch(ContactsContract.AUTHORITY, ops)
        return true
    }

    /** Deletes raw contact [id] for good (gone from the server, or already deleted there). */
    fun purge(id: Long) {
        resolver.delete(syncUri(RawContacts.CONTENT_URI), "${RawContacts._ID} = ?", arrayOf(id.toString()))
    }

    /** Makes the account's contacts shown in every app (Android hides an account's contacts outside any group otherwise). */
    fun showAll() {
        val v = android.content.ContentValues().apply {
            put(ContactsContract.Settings.ACCOUNT_NAME, account!!.name); put(ContactsContract.Settings.ACCOUNT_TYPE, account.type)
            put(ContactsContract.Settings.UNGROUPED_VISIBLE, 1)
        }
        runCatching { resolver.insert(syncUri(ContactsContract.Settings.CONTENT_URI), v) }
    }

    private fun dataOps(card: Card, rawId: Long?, back: Int, adapter: Boolean = true, withName: Boolean = true): List<ContentProviderOperation> {
        val uri = syncUri(Data.CONTENT_URI, adapter)
        fun row(mime: String) = ContentProviderOperation.newInsert(uri).apply {
            if (rawId != null) withValue(Data.RAW_CONTACT_ID, rawId) else withValueBackReference(Data.RAW_CONTACT_ID, back)
        }.withValue(Data.MIMETYPE, mime)
        return buildList {
            if (withName) add(row(StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, card.name)
                .withValue(StructuredName.GIVEN_NAME, card.given.ifBlank { null }).withValue(StructuredName.FAMILY_NAME, card.family.ifBlank { null }).build())
            card.phones.forEach { add(row(Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, it.value).withValue(Phone.TYPE, phoneCode(it.type)).build()) }
            card.emails.forEach { add(row(Email.CONTENT_ITEM_TYPE).withValue(Email.ADDRESS, it.value).withValue(Email.TYPE, emailCode(it.type)).build()) }
            if (card.org.isNotBlank()) add(row(Organization.CONTENT_ITEM_TYPE).withValue(Organization.COMPANY, card.org).build())
            if (card.note.isNotBlank()) add(row(Note.CONTENT_ITEM_TYPE).withValue(Note.NOTE, card.note).build())
            if (card.birthday.isNotBlank()) add(row(Event.CONTENT_ITEM_TYPE).withValue(Event.START_DATE, Match.date(card.birthday)).withValue(Event.TYPE, Event.TYPE_BIRTHDAY).build())
        }
    }

    companion object {
        /** The kinds of rows WuOS writes (and so replaces); any other (a photo) is left alone. */
        private val OURS = arrayOf(
            StructuredName.CONTENT_ITEM_TYPE, Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE,
            Organization.CONTENT_ITEM_TYPE, Note.CONTENT_ITEM_TYPE,
        )

        private fun phoneType(code: Int) = when (code) { Phone.TYPE_MOBILE -> "cell"; Phone.TYPE_HOME -> "home"; Phone.TYPE_WORK, Phone.TYPE_WORK_MOBILE -> "work"; else -> "other" }
        private fun phoneCode(type: String) = when (type) { "cell" -> Phone.TYPE_MOBILE; "home" -> Phone.TYPE_HOME; "work" -> Phone.TYPE_WORK; else -> Phone.TYPE_OTHER }
        private fun emailType(code: Int) = when (code) { Email.TYPE_HOME -> "home"; Email.TYPE_WORK -> "work"; else -> "other" }
        private fun emailCode(type: String) = when (type) { "home" -> Email.TYPE_HOME; "work" -> Email.TYPE_WORK; else -> Email.TYPE_OTHER }
    }
}
