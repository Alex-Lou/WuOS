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
    fun isDefault(context: Context): Boolean =
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) == context.packageName }.getOrDefault(false)

    /** A received SMS, kept in the inbox (unread). Its conversation id, or null. */
    fun keepReceived(context: Context, address: String, body: String, sentAt: Long, subId: Int): Long? = runCatching {
        val values = ContentValues().apply {
            put(T.ADDRESS, address); put(T.BODY, body)
            put(T.DATE, System.currentTimeMillis()); put(T.DATE_SENT, sentAt)
            put(T.READ, 0); put(T.SEEN, 0); put(T.TYPE, T.MESSAGE_TYPE_INBOX)
            if (subId >= 0) put(T.SUBSCRIPTION_ID, subId)
        }
        context.contentResolver.insert(T.Inbox.CONTENT_URI, values)
        Telephony.Threads.getOrCreateThreadId(context, address)
    }.getOrNull()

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
            context.contentResolver.update(T.CONTENT_URI, values, "${T.THREAD_ID} = ? AND ${T.READ} = 0", arrayOf(threadId.toString()))
        }
        SmsNotifications.cancel(context, threadId)
    }
}

/** Android's answer after sending: the SMS moves from the outbox to « sent », or « failed ». */
class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val message = intent.data ?: return
        val type = if (resultCode == Activity.RESULT_OK) T.MESSAGE_TYPE_SENT else T.MESSAGE_TYPE_FAILED
        if (type == T.MESSAGE_TYPE_SENT) app.wuos.dash.Journal.info(context, "SMS", "Envoyé")
        else app.wuos.dash.Journal.warn(context, "SMS", "Envoi échoué (code $resultCode)")
        runCatching { context.contentResolver.update(message, ContentValues().apply { put(T.TYPE, type) }, null, null) }
    }
}
