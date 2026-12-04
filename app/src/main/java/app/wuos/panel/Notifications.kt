package app.wuos.panel

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wuos.apps.Installed

/** One notification shown in the WuOS panel (only the plain text we can read). */
data class WuNotif(
    val key: String,
    val pkg: String,
    val app: String,
    val title: String,
    val text: String,
    val whenMs: Long,
    val clearable: Boolean,
)

/**
 * The live notifications, filled by [WuNotificationService] once Android grants
 * « accès aux notifications ». The service runs in the app's own process, so the
 * panel observes this directly. Everything stays on the phone.
 */
object NotificationStore {
    val items = mutableStateListOf<WuNotif>()
    /** True while the listener service is connected (access granted and running). */
    var connected by mutableStateOf(false); private set

    private var service: WuNotificationService? = null

    fun attach(s: WuNotificationService) {
        service = s
        connected = true
        refreshFrom(s)
    }

    fun detach() {
        service = null
        connected = false
        items.clear()
    }

    /** Re-read the active notifications (on connect, and on each post/removal). */
    fun refreshFrom(s: WuNotificationService) {
        val active = runCatching { s.activeNotifications?.toList() }.getOrNull() ?: return
        val mapped = active.mapNotNull { toWuNotif(s, it) }.sortedByDescending { it.whenMs }
        items.clear()
        items.addAll(mapped)
    }

    /** Swipe a single notification away (also tells Android to dismiss it). */
    fun dismiss(key: String) {
        runCatching { service?.cancelNotification(key) }
        items.removeAll { it.key == key }
    }

    /** « Tout effacer » : dismiss every clearable notification. */
    fun clearAll() {
        runCatching { service?.cancelAllNotifications() }
        items.removeAll { it.clearable }
    }

    private fun toWuNotif(context: Context, sbn: StatusBarNotification): WuNotif? {
        val extras = sbn.notification?.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return null // group summaries, media-only, etc.
        return WuNotif(
            key = sbn.key,
            pkg = sbn.packageName,
            app = appLabel(context, sbn.packageName),
            title = title,
            text = text,
            whenMs = sbn.notification.`when`.takeIf { it > 0 } ?: sbn.postTime,
            clearable = sbn.isClearable,
        )
    }

    private fun appLabel(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}

/** Reads the phone's notifications for the WuOS panel. Bound by Android only after « accès aux notifications ». */
class WuNotificationService : NotificationListenerService() {
    override fun onListenerConnected() = NotificationStore.attach(this)
    override fun onListenerDisconnected() = NotificationStore.detach()
    override fun onNotificationPosted(sbn: StatusBarNotification?) = NotificationStore.refreshFrom(this)
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = NotificationStore.refreshFrom(this)
}

/** Whether the user has granted WuOS « accès aux notifications » in Android's settings. */
fun notificationAccessGranted(context: Context): Boolean {
    val me = ComponentName(context, WuNotificationService::class.java)
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
    return flat.split(":").any { ComponentName.unflattenFromString(it) == me }
}

/** Opens Android's « accès aux notifications » page so the user can switch WuOS on. */
fun openNotificationAccess(context: Context) =
    Installed.start(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
