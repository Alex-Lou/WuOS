package app.wuos.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import android.provider.CallLog.Calls as C
import android.provider.ContactsContract.CommonDataKinds.Phone as P
import android.provider.Telephony.Mms as M
import android.provider.Telephony.Sms as S

/**
 * What WuOS reads of the phone for Téléphone and Messages: the contacts, the
 * call log, the SIM cards, the SMS and MMS. Read only (Android's own SMS app
 * stays the one that receives and stores messages); calls go through Android
 * (its call screen), SMS are sent through Android's SmsManager. Nothing leaves
 * the phone. Each function returns empty when its permission is missing.
 */
object PhoneData {
    val CALLS = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE)
    val MESSAGES = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS, Manifest.permission.READ_PHONE_STATE)
    val CONTACTS = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE)

    fun has(context: Context, permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun hasAll(context: Context, permissions: Array<String>) = permissions.all { has(context, it) }

    // ------------------------------------------------------------------ contacts

    fun people(context: Context): List<Person> {
        if (!has(context, Manifest.permission.READ_CONTACTS)) return emptyList()
        val byId = LinkedHashMap<Long, Person>()
        runCatching {
            context.contentResolver.query(
                P.CONTENT_URI,
                arrayOf(P.CONTACT_ID, P.DISPLAY_NAME_PRIMARY, P.NUMBER, P.TYPE, P.LABEL, P.PHOTO_THUMBNAIL_URI, P.STARRED),
                null, null, P.DISPLAY_NAME_PRIMARY + " COLLATE LOCALIZED ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val number = c.getString(2)?.trim().orEmpty()
                    if (number.isEmpty()) continue
                    val label = P.getTypeLabel(context.resources, c.getInt(3), c.getString(4)).toString()
                    val old = byId[id] ?: Person(id, c.getString(1)?.ifBlank { null } ?: number, photo = c.getString(5), starred = c.getInt(6) == 1)
                    if (old.numbers.none { PhoneText.sameNumber(it.number, number) }) byId[id] = old.copy(numbers = old.numbers + Number(number, label))
                    else byId[id] = old
                }
            }
        }
        return byId.values.sortedBy { PhoneText.fold(it.name) }
    }

    // ------------------------------------------------------------------ calls

    fun calls(context: Context, limit: Int = 300): List<Call> {
        if (!has(context, Manifest.permission.READ_CALL_LOG)) return emptyList()
        val uri = C.CONTENT_URI.buildUpon().appendQueryParameter(C.LIMIT_PARAM_KEY, limit.toString()).build()
        return runCatching {
            context.contentResolver.query(uri, arrayOf(C._ID, C.NUMBER, C.CACHED_NAME, C.TYPE, C.DATE, C.DURATION, C.PHONE_ACCOUNT_ID), null, null, C.DATE + " DESC")?.use { c ->
                buildList {
                    while (c.moveToNext()) add(Call(c.getLong(0), c.getString(1).orEmpty(), c.getString(2)?.ifBlank { null }, c.getInt(3), c.getLong(4), c.getLong(5), c.getString(6)))
                }
            }
        }.getOrNull().orEmpty()
    }

    /** The SIM cards in use: with two, WuOS asks which one for each call and each SMS. */
    @SuppressLint("MissingPermission")
    fun sims(context: Context): List<Sim> {
        if (!has(context, Manifest.permission.READ_PHONE_STATE)) return emptyList()
        val subs = runCatching { context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList }.getOrNull().orEmpty()
            .sortedBy { it.simSlotIndex }
        val telecom = context.getSystemService(TelecomManager::class.java)
        val accounts = runCatching { telecom?.callCapablePhoneAccounts }.getOrNull().orEmpty()
        return subs.mapIndexed { i, s ->
            // Android 11+ says which phone account is which SIM; before, the account's id is the SIM's id, or they come in the same order.
            val account = accounts.firstOrNull { h ->
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    runCatching { context.getSystemService(android.telephony.TelephonyManager::class.java)?.getSubscriptionId(h) }.getOrNull() == s.subscriptionId) ||
                    h.id == s.subscriptionId.toString()
            } ?: accounts.getOrNull(i)
            val name = s.displayName?.toString()?.ifBlank { null } ?: s.carrierName?.toString().orEmpty()
            val tm = context.getSystemService(android.telephony.TelephonyManager::class.java)
            val aliases = buildSet {
                add(s.subscriptionId.toString())
                account?.id?.let(::add)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) accounts.filter { h -> runCatching { tm?.getSubscriptionId(h) }.getOrNull() == s.subscriptionId }.forEach { add(it.id) }
                // The card's ICCID (some phones write it in the call log); hidden from apps on recent Android: then empty.
                @Suppress("DEPRECATION") runCatching { s.iccId }.getOrNull()?.takeIf { it.isNotBlank() }?.let(::add)
            }
            Sim("SIM ${s.simSlotIndex + 1}" + if (name.isNotBlank()) " · $name" else "", s.subscriptionId, account?.id, aliases)
        }
    }

    /** Calls through Android (its own call screen), on the SIM chosen if there are two. False if it could not. */
    @SuppressLint("MissingPermission")
    fun call(context: Context, number: String, sim: Sim?): Boolean {
        val uri = Uri.fromParts("tel", number, null)
        if (!has(context, Manifest.permission.CALL_PHONE)) return start(context, Intent(Intent.ACTION_DIAL, uri))
        val telecom = context.getSystemService(TelecomManager::class.java) ?: return start(context, Intent(Intent.ACTION_DIAL, uri))
        val extras = Bundle()
        val handle = sim?.accountId?.let { id -> runCatching { telecom.callCapablePhoneAccounts }.getOrNull()?.firstOrNull { it.id == id } }
        if (handle != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle as PhoneAccountHandle)
        return runCatching { telecom.placeCall(uri, extras); true }.getOrElse { start(context, Intent(Intent.ACTION_DIAL, uri)) }
    }

    // ------------------------------------------------------------------ messages

    fun conversations(context: Context, limit: Int = 200): List<Conversation> {
        if (!has(context, Manifest.permission.READ_SMS)) return emptyList()
        val addresses = canonical(context)
        return runCatching {
            context.contentResolver.query(
                Uri.parse("content://mms-sms/conversations?simple=true"),
                arrayOf("_id", "date", "recipient_ids", "snippet", "read"), null, null, "date DESC",
            )?.use { c ->
                buildList {
                    while (c.moveToNext() && size < limit) {
                        val ids = c.getString(2).orEmpty().split(' ').mapNotNull { it.toLongOrNull() }
                        val who = ids.mapNotNull { addresses[it] }
                        if (who.isEmpty()) continue
                        add(Conversation(c.getLong(0), who, c.getString(3).orEmpty(), c.getLong(1), c.getInt(4) == 0))
                    }
                }
            }
        }.getOrNull().orEmpty()
    }

    private fun canonical(context: Context): Map<Long, String> = runCatching {
        context.contentResolver.query(Uri.parse("content://mms-sms/canonical-addresses"), arrayOf("_id", "address"), null, null, null)?.use { c ->
            buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1).orEmpty()) }
        }
    }.getOrNull().orEmpty()

    /** The conversation with these numbers (created by Android if it does not exist yet), or null. */
    fun threadOf(context: Context, address: String): Long? =
        runCatching { Telephony.Threads.getOrCreateThreadId(context, address) }.getOrNull()

    /** The last messages of a conversation, oldest first: its SMS and its MMS (text and pictures). */
    fun messages(context: Context, threadId: Long, limit: Int = 300): List<Message> {
        if (!has(context, Manifest.permission.READ_SMS)) return emptyList()
        val sms = runCatching {
            context.contentResolver.query(S.CONTENT_URI, arrayOf(S._ID, S.DATE, S.TYPE, S.BODY, S.ADDRESS, S.SUBSCRIPTION_ID), "${S.THREAD_ID} = ?", arrayOf(threadId.toString()), "${S.DATE} DESC")?.use { c ->
                buildList {
                    while (c.moveToNext() && size < limit) {
                        val type = c.getInt(2)
                        add(Message("s" + c.getLong(0), c.getLong(1), mine = type != S.MESSAGE_TYPE_INBOX, text = c.getString(3).orEmpty(), address = c.getString(4),
                            failed = type == S.MESSAGE_TYPE_FAILED, pending = type == S.MESSAGE_TYPE_OUTBOX || type == S.MESSAGE_TYPE_QUEUED, subId = c.getInt(5).takeIf { it >= 0 }))
                    }
                }
            }
        }.getOrNull().orEmpty()
        val mms = runCatching {
            context.contentResolver.query(M.CONTENT_URI, arrayOf(M._ID, M.DATE, M.MESSAGE_BOX, M.SUBSCRIPTION_ID), "${M.THREAD_ID} = ?", arrayOf(threadId.toString()), "${M.DATE} DESC")?.use { c ->
                buildList {
                    while (c.moveToNext() && size < limit / 3) {
                        val id = c.getLong(0)
                        val box = c.getInt(2)
                        val (text, images) = mmsParts(context, id)
                        val mine = box != M.MESSAGE_BOX_INBOX
                        add(Message("m$id", c.getLong(1) * 1000, mine, text, if (mine) null else mmsFrom(context, id), images,
                            failed = box == M.MESSAGE_BOX_FAILED, pending = box == M.MESSAGE_BOX_OUTBOX, subId = c.getInt(3).takeIf { it >= 0 }))
                    }
                }
            }
        }.getOrNull().orEmpty()
        return (sms + mms).sortedBy { it.at }.takeLast(limit)
    }

    private fun mmsParts(context: Context, id: Long): Pair<String, List<String>> {
        val texts = mutableListOf<String>()
        val images = mutableListOf<String>()
        runCatching {
            context.contentResolver.query(Uri.parse("content://mms/part"), arrayOf("_id", "ct", "text"), "mid = ?", arrayOf(id.toString()), null)?.use { c ->
                while (c.moveToNext()) {
                    val type = c.getString(1).orEmpty()
                    when {
                        type == "text/plain" -> c.getString(2)?.let { texts += it }
                        type.startsWith("image/") -> images += "content://mms/part/" + c.getLong(0)
                    }
                }
            }
        }
        return texts.joinToString("\n") to images
    }

    /** Who sent an MMS (type 137: « from »). */
    private fun mmsFrom(context: Context, id: Long): String? = runCatching {
        context.contentResolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address"), "type = 137", null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    /**
     * Sends an SMS through Android (long ones in several parts), from the SIM
     * chosen. Android writes it into the phone's messages itself (WuOS is not
     * the SMS app). False if Android refused it at once.
     */
    @Suppress("DEPRECATION")
    fun send(context: Context, address: String, text: String, sim: Sim?): Boolean {
        if (!has(context, Manifest.permission.SEND_SMS)) return false
        var written: Uri? = null
        return runCatching {
            val manager = when {
                sim == null -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> context.getSystemService(SmsManager::class.java).createForSubscriptionId(sim.subId)
                else -> SmsManager.getSmsManagerForSubscriptionId(sim.subId)
            }
            val parts = manager.divideMessage(text)
            // WuOS is the SMS app: Android no longer keeps what is sent, WuOS does (outbox, then sent or failed).
            val kept = if (app.wuos.sms.Sms.isDefault(context)) app.wuos.sms.Sms.keepSending(context, address, text, sim?.subId) else null
            written = kept
            val sent = kept?.let { app.wuos.sms.Sms.sentIntent(context, it) }
            // Android's answer for every part: one that does not leave makes the whole « Non envoyé ».
            if (parts.size > 1) manager.sendMultipartTextMessage(address, null, parts, sent?.let { s -> ArrayList(parts.map { s }) }, null)
            else manager.sendTextMessage(address, null, text, sent, null)
            true
        }.getOrElse { written?.let { app.wuos.sms.Sms.notSent(context, it) }; false }
    }

    /** Hands over to Android's SMS app, in this conversation (to send a photo). */
    fun openInSmsApp(context: Context, addresses: List<String>) =
        start(context, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + addresses.joinToString(";"))))

    private fun start(context: Context, intent: Intent) = app.wuos.apps.Installed.start(context, intent)
}
