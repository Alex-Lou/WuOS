package app.wuos.call

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telecom.Call
import app.wuos.R

/**
 * The call's notification: ringing (opens the call screen over everything, with
 * Répondre / Refuser), then while it lasts (back to the call, Raccrocher).
 * Silent: Android itself rings.
 */
object CallNotifications {
    private const val ID = 4207
    private const val RINGING = "calls_ringing"
    private const val ONGOING = "calls_ongoing"
    private var context: Context? = null

    fun update(from: Context? = null) {
        if (from != null) context = from.applicationContext
        val c = context ?: return
        val manager = c.getSystemService(NotificationManager::class.java) ?: return
        val call = Calls.main
        if (call == null) { manager.cancel(ID); return }
        if (c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33) return
        channels(manager)
        val ringing = Calls.stateOf(call) == Call.STATE_RINGING
        val screen = PendingIntent.getActivity(c, 0, Intent(c, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val number = Calls.number(call)
        val known = CallerCache.name(number)
        val who = known ?: app.wuos.phone.Numbers.format(number).ifEmpty { "Numéro masqué" }
        // An unknown number: what it says by itself (country, line), « Démarchage probable » for those ranges.
        val info = app.wuos.phone.Numbers.read(number)
        val about = if (known != null) null else when {
            info.telemarketing -> "Démarchage probable"
            info.country != null -> info.country.flag + " " + info.country.name + (info.kind?.let { " · $it" } ?: "")
            else -> null
        }
        val b = Notification.Builder(c, if (ringing) RINGING else ONGOING)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(who)
            .setContentText(listOfNotNull(CallText.state(Calls.stateOf(call)), about).joinToString(" · "))
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setContentIntent(screen)
        if (ringing) {
            b.setFullScreenIntent(screen, true)
            b.addAction(Notification.Action.Builder(null, "Refuser", action(c, ACTION_DECLINE)).build())
            // Répondre opens the call screen too: straight to it (no receiver in between, Android 12+).
            val answer = PendingIntent.getActivity(c, 1, Intent(c, CallActivity::class.java).setAction(ACTION_ANSWER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
            b.addAction(Notification.Action.Builder(null, "Répondre", answer).build())
        } else {
            b.setUsesChronometer(call.details.connectTimeMillis > 0).setWhen(call.details.connectTimeMillis)
            b.addAction(Notification.Action.Builder(null, "Raccrocher", action(c, ACTION_HANG_UP)).build())
        }
        runCatching { manager.notify(ID, b.build()) }
    }

    private fun channels(manager: NotificationManager) {
        if (manager.getNotificationChannel(RINGING) != null) return
        manager.createNotificationChannel(NotificationChannel(RINGING, "Appels entrants", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false) })
        manager.createNotificationChannel(NotificationChannel(ONGOING, "Appel en cours", NotificationManager.IMPORTANCE_LOW))
    }

    private fun action(c: Context, what: String) =
        PendingIntent.getBroadcast(c, what.hashCode(), Intent(c, CallActionReceiver::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE)

    const val ACTION_ANSWER = "app.wuos.call.ANSWER"
    const val ACTION_DECLINE = "app.wuos.call.DECLINE"
    const val ACTION_HANG_UP = "app.wuos.call.HANG_UP"
}

/** Répondre / Refuser / Raccrocher from the notification. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val call = Calls.main ?: return
        when (intent.action) {
            CallNotifications.ACTION_DECLINE -> Calls.decline(call)
            CallNotifications.ACTION_HANG_UP -> Calls.hangUp(call)
        }
    }
}
