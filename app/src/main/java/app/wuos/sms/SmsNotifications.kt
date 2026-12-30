package app.wuos.sms

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import app.wuos.R
import app.wuos.call.CallerCache
import app.wuos.phone.PhoneData

/** The notification of a received SMS (WuOS is the SMS app): who, what, Répondre, Lu. */
object SmsNotifications {
    const val CHANNEL = "messages"
    const val MMS = "messages_mms"
    private const val KEY_REPLY = "reply"

    private fun allowed(context: Context) =
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun manager(context: Context): NotificationManager? = context.getSystemService(NotificationManager::class.java)?.also { m ->
        if (m.getNotificationChannel(CHANNEL) == null) {
            m.createNotificationChannel(NotificationChannel(CHANNEL, "Messages", NotificationManager.IMPORTANCE_HIGH))
            m.createNotificationChannel(NotificationChannel(MMS, "MMS non téléchargés", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    private fun id(threadId: Long?) = 5000 + ((threadId ?: 0L) % 100_000).toInt()

    fun show(context: Context, address: String, body: String, threadId: Long?) {
        if (!allowed(context) || app.wuos.panel.NotifMute.isOff(context, app.wuos.panel.NotifMute.MESSAGES)) return
        val m = manager(context) ?: return
        val who = CallerCache.lookup(context, address).name ?: address
        // Straight to WuOS's conversation (Android 12+ forbids passing through a receiver).
        val open = PendingIntent.getActivity(context, id(threadId), Intent(context, app.wuos.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(OpenThread.EXTRA, address), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val reply = PendingIntent.getBroadcast(context, id(threadId) + 1, Intent(context, SmsActionReceiver::class.java).setAction(REPLY)
            .putExtra(EXTRA_ADDRESS, address).putExtra(EXTRA_THREAD, threadId ?: -1L),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val read = PendingIntent.getBroadcast(context, id(threadId) + 2, Intent(context, SmsActionReceiver::class.java).setAction(READ)
            .putExtra(EXTRA_THREAD, threadId ?: -1L), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(who)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Répondre", reply).addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel("Message").build()).build())
            .addAction(Notification.Action.Builder(null, "Lu", read).build())
            .build()
        runCatching { m.notify(id(threadId), n) }
    }

    fun cancel(context: Context, threadId: Long) {
        context.getSystemService(NotificationManager::class.java)?.cancel(id(threadId))
    }

    /** An MMS that could not be downloaded (no mobile data?): « Réessayer » asks again. */
    fun mmsFailed(context: Context, notice: Pdu.Notice, subId: Int) {
        if (!allowed(context) || app.wuos.panel.NotifMute.isOff(context, app.wuos.panel.NotifMute.MESSAGES)) return
        val m = manager(context) ?: return
        val retry = PendingIntent.getBroadcast(context, 4999, Mms.retryIntent(context, notice, subId), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(context, MMS)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Un MMS n'a pas pu être téléchargé")
            .setContentText("Il faut les données mobiles (même en Wi-Fi). Touche pour réessayer.")
            .setStyle(Notification.BigTextStyle().bigText("Un MMS (photo ou groupe) attend chez l'opérateur. Il se télécharge par les données mobiles, même en Wi-Fi : active-les, puis touche ici pour réessayer."))
            .setAutoCancel(true)
            .setContentIntent(retry)
            .addAction(Notification.Action.Builder(null, "Réessayer", retry).build())
            .build()
        runCatching { m.notify(4999, n) }
    }

    /** An SMS that did not leave, even when Messages is closed: a touch opens its conversation (« Renvoyer » is there). */
    fun notSent(context: Context, message: android.net.Uri) {
        if (!allowed(context)) return
        val m = manager(context) ?: return
        val address = runCatching {
            context.contentResolver.query(message, arrayOf("address"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: return
        val id = 6000 + (message.hashCode() and 0xFFFF)
        val open = PendingIntent.getActivity(context, id, Intent(context, app.wuos.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(OpenThread.EXTRA, address), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("SMS non envoyé")
            .setContentText("À ${CallerCache.lookup(context, address).name ?: address}. Touche pour le renvoyer.")
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { m.notify(id, n) }
    }

    fun cancelMmsFailed(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(4999)
    }

    const val REPLY = "app.wuos.sms.REPLY"
    const val READ = "app.wuos.sms.READ"
    const val EXTRA_ADDRESS = "address"
    const val EXTRA_THREAD = "thread"

    internal fun replyText(intent: Intent): String? = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString()
}

/** Ouvrir / Répondre / Lu from an SMS notification. */
class SmsActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val thread = intent.getLongExtra(SmsNotifications.EXTRA_THREAD, -1L)
        when (intent.action) {
            SmsNotifications.REPLY -> {
                val address = intent.getStringExtra(SmsNotifications.EXTRA_ADDRESS) ?: return
                val text = SmsNotifications.replyText(intent)?.trim().orEmpty()
                if (text.isEmpty()) return
                val pending = goAsync()
                Thread {
                    try {
                        PhoneData.send(context, address, text, null)
                        if (thread >= 0) Sms.markRead(context, thread)
                    } finally { pending.finish() }
                }.start()
            }
            SmsNotifications.READ -> if (thread >= 0) Thread { Sms.markRead(context, thread) }.start()
        }
    }
}
