package app.wuos.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import android.provider.Telephony.Sms as T

/**
 * What WuOS does with SMS once it is the phone's SMS app (Réglages → Téléphone
 * et messages, Android asks): Android then hands the SMS to WuOS only, and WuOS
 * keeps them in the phone's messages itself (received and sent), as Android's
 * own app did. Nothing leaves the phone but the SMS sent.
 */
object Sms {
    fun isDefault(context: Context): Boolean = app.wuos.system.Device.defaultSms(context) == context.packageName

    /** A received SMS, kept in the inbox (unread); put aside if Android refuses it ([Waiting]). Its conversation id, or null. */
    fun keepReceived(context: Context, address: String, body: String, sentAt: Long, subId: Int): Long? {
        val one = Waiting.One(address, body, System.currentTimeMillis(), sentAt, subId)
        if (!insert(context, one)) {
            app.wuos.dash.Journal.warn(context, "SMS", "Android n'a pas gardé un SMS reçu : mis de côté, réessayé plus tard")
            runCatching { waiting(context).add(one) }
        }
        return runCatching { Telephony.Threads.getOrCreateThreadId(context, address) }.getOrNull()
    }

    private fun waiting(context: Context) = Waiting(java.io.File(context.filesDir, "sms-waiting.jsonl"))

    private fun insert(context: Context, one: Waiting.One): Boolean = runCatching {
        val values = ContentValues().apply {
            put(T.ADDRESS, one.address); put(T.BODY, one.body)
            put(T.DATE, one.at); put(T.DATE_SENT, one.sentAt)
            put(T.READ, 0); put(T.SEEN, 0); put(T.TYPE, T.MESSAGE_TYPE_INBOX)
            if (one.subId >= 0) put(T.SUBSCRIPTION_ID, one.subId)
        }
        context.contentResolver.insert(T.Inbox.CONTENT_URI, values) != null
    }.getOrDefault(false)

    /** The SMS put aside, tried again (another one received, Messages opened). Off the main thread. */
    fun keepWaiting(context: Context) {
        if (!isDefault(context)) return
        val n = runCatching { waiting(context).retry { insert(context, it) } }.getOrDefault(0)
        if (n > 0) app.wuos.dash.Journal.info(context, "SMS", "$n SMS mis de côté gardés")
    }

    /** One message erased (« s12 »: an SMS, « m12 »: an MMS): WuOS must be the SMS app. False if Android refused. */
    fun delete(context: Context, id: String): Boolean {
        val n = id.drop(1).toLongOrNull() ?: return false
        val uri = Uri.parse(if (id.startsWith("m")) "content://mms/$n" else "content://sms/$n")
        return runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
    }

    /** An SMS that did not even leave: « Non envoyé », not « Envoi… » for ever. */
    fun notSent(context: Context, message: Uri) {
        runCatching { context.contentResolver.update(message, ContentValues().apply { put(T.TYPE, T.MESSAGE_TYPE_FAILED) }, null, null) }
    }

    /** An SMS about to be sent, kept in the outbox; [sent] moves it to « sent » or « failed ». */
    fun keepSending(context: Context, address: String, body: String, subId: Int?): Uri? = runCatching {
        val values = ContentValues().apply {
            put(T.ADDRESS, address); put(T.BODY, body); put(T.DATE, System.currentTimeMillis())
            put(T.READ, 1); put(T.SEEN, 1); put(T.TYPE, T.MESSAGE_TYPE_OUTBOX)
            if (subId != null && subId >= 0) put(T.SUBSCRIPTION_ID, subId)
        }
        context.contentResolver.insert(T.Outbox.CONTENT_URI, values)
    }.getOrNull()

    /** Android's answer for [message] (sent or not), for its last part. */
    fun sentIntent(context: Context, message: Uri): PendingIntent =
        PendingIntent.getBroadcast(context, message.hashCode(), Intent(context, SmsSentReceiver::class.java).setData(message),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** The conversation read (when shown in WuOS). */
    fun markRead(context: Context, threadId: Long) {
        if (!isDefault(context)) return
        runCatching {
            val values = ContentValues().apply { put(T.READ, 1); put(T.SEEN, 1) }
            // The whole conversation, its MMS too.
            context.contentResolver.update(android.content.ContentUris.withAppendedId(Telephony.Threads.CONTENT_URI, threadId), values, "read = 0 OR seen = 0", null)
        }
        SmsNotifications.cancel(context, threadId)
    }
}

/**
 * Android's answer after sending, once for each part of a long SMS: from the outbox to « sent », or « failed » as soon
 * as one part did not leave (the others do not put it back to « sent »).
 */
class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val message = intent.data ?: return
        if (resultCode != Activity.RESULT_OK) {
            app.wuos.dash.Journal.warn(context, "SMS", "Envoi échoué (code $resultCode)")
            Sms.notSent(context, message)
            SmsNotifications.notSent(context, message)
            return
        }
        app.wuos.dash.Journal.info(context, "SMS", "Envoyé")
        runCatching {
            context.contentResolver.update(message, ContentValues().apply { put(T.TYPE, T.MESSAGE_TYPE_SENT) }, "${T.TYPE} != ${T.MESSAGE_TYPE_FAILED}", null)
        }
    }
}
