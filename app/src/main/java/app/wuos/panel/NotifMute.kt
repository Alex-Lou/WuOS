package app.wuos.panel

import android.content.Context
import app.wuos.apps.Family
import app.wuos.bubble.BubbleService
import app.wuos.bubble.ClaudeBubble
import app.wuos.mail.MailWatch
import app.wuos.sms.SmsNotifications
import app.wuos.voice.RecordService

/**
 * Which of our apps may notify (Réglages → Applications → Notifications).
 * Switched off, an app's notifications are hidden everywhere: WuOS's panel
 * never shows them (no dot, the arrow stays still) and they are cleared
 * from Android as soon as they come; WuOS's own SMS and mails are not even
 * posted. Read and written in WuOS's main process only (the listener, the
 * SMS, the mail and the settings all run there).
 */
object NotifMute {
    /** One line of the list: [key] what is switched off, [icon] whose icon it shows ([app.wuos.ui.AppIcon]). */
    data class Source(val key: String, val name: String, val icon: String)

    // WuOS's own notifications, by their channel (its calls are never switched off).
    const val MESSAGES = "wuos:messages"
    const val MAIL = "wuos:mail"
    const val VOICE = "wuos:voice"
    const val BUBBLE = "wuos:bubble"

    val own = listOf(
        Source(MESSAGES, "Messages", Family.MESSAGES),
        Source(MAIL, "Mail", Family.MAIL),
        Source(VOICE, "Dictaphone", Family.VOICE),
        Source(BUBBLE, "Bulle Claude", ClaudeBubble.PKG),
    )

    /** What switches a notification off: one of WuOS's own by its channel, else its app; null: never off. */
    fun keyOf(pkg: String, channel: String, ownPkg: String): String? = if (pkg != ownPkg) pkg else when (channel) {
        SmsNotifications.CHANNEL, SmsNotifications.MMS -> MESSAGES
        MailWatch.CHANNEL -> MAIL
        RecordService.CHANNEL -> VOICE
        BubbleService.CHANNEL -> BUBBLE
        else -> null
    }

    @Volatile private var cache: Set<String>? = null

    private fun prefs(context: Context) = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)

    /** The keys switched off. */
    fun muted(context: Context): Set<String> =
        cache ?: (prefs(context).getStringSet(MUTED, null)?.toSet() ?: emptySet()).also { cache = it }

    fun isOff(context: Context, key: String?): Boolean = key != null && key in muted(context)

    fun isOff(context: Context, pkg: String, channel: String): Boolean = isOff(context, keyOf(pkg, channel, context.packageName))

    /** Switched on or off; the panel (and Android) follow at once. */
    fun set(context: Context, key: String, on: Boolean) {
        val now = if (on) muted(context) - key else muted(context) + key
        prefs(context).edit().putStringSet(MUTED, now).apply()
        cache = now
        NotificationStore.reread()
    }

    private const val MUTED = "muted"
}
