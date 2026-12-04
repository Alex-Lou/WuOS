package app.wuos.phone

import android.content.ContentProviderOperation
import android.content.Context
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts

/**
 * WuOS's own contact editor (no more Android's): first name, last name,
 * numbers and e-mails, favourite. A new contact is kept on the phone only
 * (no Google account). Editing changes the rows where they are, adds the new
 * ones to the phone's own copy of the contact (the Google one only if there is
 * no other), and never touches the messaging apps' copies (WhatsApp…).
 * [diff] is plain Kotlin, tested (ContactFormTest).
 */
object ContactForm {
    enum class Kind { PHONE, EMAIL }

    /** A number or an e-mail: [id] its row in Android (null: new), [type] Android's (mobile, home…). */
    data class Field(val id: Long?, val kind: Kind, val value: String, val type: Int)

    data class Form(
        val given: String = "",
        val family: String = "",
        val fields: List<Field> = emptyList(),
        val starred: Boolean = false,
    ) {
        val name get() = listOf(given, family).filter { it.isNotBlank() }.joinToString(" ") { it.trim() }
    }

    /** What changes between the rows read ([old]) and the form saved ([new]): blank ones are dropped. */
    data class Changes(val updates: List<Field>, val inserts: List<Field>, val deletes: List<Long>)

    fun diff(old: List<Field>, new: List<Field>): Changes {
        val kept = new.filter { it.value.isNotBlank() }.map { it.copy(value = it.value.trim()) }
        val byId = old.filter { it.id != null }.associateBy { it.id }
        val updates = kept.filter { f -> f.id != null && byId[f.id]?.let { it.value != f.value || it.type != f.type } == true }
        val inserts = kept.filter { it.id == null || it.id !in byId }.map { it.copy(id = null) }
        val keptIds = kept.mapNotNull { it.id }.toSet()
        val deletes = byId.keys.filterNotNull().filter { it !in keptIds }
        return Changes(updates, inserts, deletes)
    }

    /** The types offered, in plain words. */
    val PHONE_TYPES = listOf(Phone.TYPE_MOBILE to "Mobile", Phone.TYPE_HOME to "Domicile", Phone.TYPE_WORK to "Travail", Phone.TYPE_OTHER to "Autre")
    val EMAIL_TYPES = listOf(Email.TYPE_HOME to "Perso", Email.TYPE_WORK to "Travail", Email.TYPE_OTHER to "Autre")

    fun typeName(kind: Kind, type: Int): String =
        (if (kind == Kind.PHONE) PHONE_TYPES else EMAIL_TYPES).firstOrNull { it.first == type }?.second ?: "Autre"

    /** Messaging apps keep their own copy of a contact: never edited from WuOS. */
    private val messengers = setOf("com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "com.viber.voip", "org.thoughtcrime.securesms", "com.facebook.messenger")

    /** The contact's copies WuOS may edit, the phone's own first, the Google one last. */
    private fun raws(context: Context, id: Long): List<Long> =
        context.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE), "${RawContacts.CONTACT_ID} = ?", arrayOf(id.toString()), null)
            ?.use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }.orEmpty()
            .filter { it.second !in messengers }
            .sortedBy { if (it.second == "com.google") 1 else 0 }
            .map { it.first }

    /** The contact as the form shows it (off the main thread). Null if it is gone. */
    fun read(context: Context, id: Long): Form? = runCatching {
        val raws = raws(context, id)
        if (raws.isEmpty()) return null
        var given = ""
        var family = ""
        val fields = ArrayList<Field>()
        val inRaws = raws.joinToString(",")
        context.contentResolver.query(
            Data.CONTENT_URI, arrayOf(Data._ID, Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3),
            "${Data.RAW_CONTACT_ID} IN ($inRaws) AND ${Data.MIMETYPE} IN (?, ?, ?)",
            arrayOf(StructuredName.CONTENT_ITEM_TYPE, Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE), null,
        )?.use { c ->
            while (c.moveToNext()) when (c.getString(1)) {
                StructuredName.CONTENT_ITEM_TYPE -> if (given.isBlank() && family.isBlank()) {
                    // DATA2 given name, DATA3 family name.
                    given = c.getString(3).orEmpty()
                    family = c.getString(4).orEmpty()
                    if (given.isBlank() && family.isBlank()) given = c.getString(2).orEmpty()
                }
                Phone.CONTENT_ITEM_TYPE -> fields += Field(c.getLong(0), Kind.PHONE, c.getString(2).orEmpty(), c.getInt(3))
                Email.CONTENT_ITEM_TYPE -> fields += Field(c.getLong(0), Kind.EMAIL, c.getString(2).orEmpty(), c.getInt(3))
            }
        }
        val starred = context.contentResolver.query(
            android.content.ContentUris.withAppendedId(Contacts.CONTENT_URI, id), arrayOf(Contacts.STARRED), null, null, null,
        )?.use { c -> c.moveToFirst() && c.getInt(0) == 1 } ?: false
        // The same number in two copies (phone + Google): shown once.
        Form(given, family, fields.distinctBy { it.kind to it.value.filter { ch -> ch.isLetterOrDigit() || ch == '@' } }, starred)
    }.getOrNull()

    /** Saves a new contact on the phone (no account). Its id, or null if Android refused. */
    fun create(context: Context, form: Form): Long? = runCatching {
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_TYPE, null).withValue(RawContacts.ACCOUNT_NAME, null)
                .withValue(RawContacts.STARRED, if (form.starred) 1 else 0).build(),
            ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0)
                .withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                .withValue(StructuredName.GIVEN_NAME, form.given.trim()).withValue(StructuredName.FAMILY_NAME, form.family.trim()).build(),
        )
        diff(emptyList(), form.fields).inserts.forEach { ops += insert(it).withValueBackReference(Data.RAW_CONTACT_ID, 0).build() }
        val results = context.contentResolver.applyBatch(android.provider.ContactsContract.AUTHORITY, ops)
        val raw = results.firstOrNull()?.uri?.lastPathSegment?.toLongOrNull() ?: return null
        context.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.CONTACT_ID), "${RawContacts._ID} = ?", arrayOf(raw.toString()), null)
            ?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
    }.getOrNull()

    /** Saves the changes of contact [id], read as [before]. False if Android refused. */
    fun update(context: Context, id: Long, before: Form, form: Form): Boolean = runCatching {
        val raws = raws(context, id)
        val main = raws.firstOrNull() ?: return false
        val ops = ArrayList<ContentProviderOperation>()
        if (form.given.trim() != before.given.trim() || form.family.trim() != before.family.trim()) {
            // The name, in each copy WuOS may edit (else the old one would still show).
            raws.forEach { raw ->
                ops += ContentProviderOperation.newDelete(Data.CONTENT_URI)
                    .withSelection("${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?", arrayOf(raw.toString(), StructuredName.CONTENT_ITEM_TYPE)).build()
                ops += ContentProviderOperation.newInsert(Data.CONTENT_URI).withValue(Data.RAW_CONTACT_ID, raw)
                    .withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(StructuredName.GIVEN_NAME, form.given.trim()).withValue(StructuredName.FAMILY_NAME, form.family.trim()).build()
            }
        }
        val changes = diff(before.fields, form.fields)
        changes.updates.forEach { f ->
            ops += ContentProviderOperation.newUpdate(android.content.ContentUris.withAppendedId(Data.CONTENT_URI, f.id!!))
                .withValue(Data.DATA1, f.value).withValue(Data.DATA2, f.type).build()
        }
        changes.deletes.forEach { ops += ContentProviderOperation.newDelete(android.content.ContentUris.withAppendedId(Data.CONTENT_URI, it)).build() }
        changes.inserts.forEach { ops += insert(it).withValue(Data.RAW_CONTACT_ID, main).build() }
        if (form.starred != before.starred) {
            ops += ContentProviderOperation.newUpdate(android.content.ContentUris.withAppendedId(Contacts.CONTENT_URI, id))
                .withValue(Contacts.STARRED, if (form.starred) 1 else 0).build()
        }
        if (ops.isNotEmpty()) context.contentResolver.applyBatch(android.provider.ContactsContract.AUTHORITY, ops)
        true
    }.getOrDefault(false)

    private fun insert(f: Field) = ContentProviderOperation.newInsert(Data.CONTENT_URI)
        .withValue(Data.MIMETYPE, if (f.kind == Kind.PHONE) Phone.CONTENT_ITEM_TYPE else Email.CONTENT_ITEM_TYPE)
        .withValue(Data.DATA1, f.value.trim()).withValue(Data.DATA2, f.type)
}
