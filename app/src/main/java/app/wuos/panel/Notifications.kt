package app.wuos.panel

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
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
    /** Its channel in its app (WuOS's own: « mail » for a new mail). */
    val channel: String = "",
    val app: String,
    val title: String,
    val text: String,
    val whenMs: Long,
    val clearable: Boolean,
    /** What the app opens when its notification is touched (null: we open the app itself). */
    val intent: PendingIntent? = null,
    /** A conversation's last messages (who, what), oldest first; empty for other notifications. */
    val messages: List<Pair<String, String>> = emptyList(),
    /** Its buttons (« Marquer comme lu »…), not the answer. */
    val actions: List<Notification.Action> = emptyList(),
    /** The button that answers with a text (« Répondre »), if it has one. */
    val reply: Notification.Action? = null,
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

    /**
     * Permanent notifications (a player, a transfer) swiped away: Android won't
     * clear them, so they are only hidden here, until the app removes them
     * (a new one, even with the same look, shows again).
     */
    private val hidden = mutableSetOf<String>()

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
        hidden.retainAll(active.map { it.key }.toSet())
        val shown = active.filter { it.key !in hidden && !muted(s, it) }
        val mapped = shown.mapNotNull { toWuNotif(s, it) }.sortedByDescending { it.whenMs }
        items.clear()
        items.addAll(mapped)
    }

    /** One notification posted or changed: only it is read again (media and downloads change many times a second). */
    fun posted(s: WuNotificationService, sbn: StatusBarNotification) {
        if (sbn.key in hidden) return
        if (muted(s, sbn)) { items.removeAll { it.key == sbn.key }; return }
        val n = runCatching { toWuNotif(s, sbn) }.getOrNull()
        val at = items.indexOfFirst { it.key == sbn.key }
        when {
            n == null -> if (at >= 0) items.removeAt(at)
            at >= 0 && items[at].whenMs == n.whenMs -> items[at] = n // same place: changed in place
            else -> {
                if (at >= 0) items.removeAt(at)
                val to = items.indexOfFirst { it.whenMs < n.whenMs }.let { if (it < 0) items.size else it }
                items.add(to, n)
            }
        }
    }

    /**
     * Switched off in Réglages ([NotifMute]): hidden here, and cleared from
     * Android too when Android allows it (not a permanent one).
     */
    private fun muted(s: WuNotificationService, sbn: StatusBarNotification): Boolean {
        val off = runCatching { NotifMute.isOff(s, sbn.packageName, sbn.notification?.channelId.orEmpty()) }.getOrDefault(false)
        if (off && sbn.isClearable) runCatching { s.cancelNotification(sbn.key) }
        return off
    }

    /** What is switched off changed: everything read again. */
    fun reread() { service?.let(::refreshFrom) }

    /** One notification gone. */
    fun removed(key: String) {
        hidden -= key
        items.removeAll { it.key == key }
    }

    /** Swipe a single notification away: cleared in Android too, or, if it is permanent, hidden in WuOS only. */
    fun dismiss(key: String) {
        val n = items.firstOrNull { it.key == key }
        if (n != null && !n.clearable) hidden += key else runCatching { service?.cancelNotification(key) }
        items.removeAll { it.key == key }
    }

    /**
     * Touched: what the app asked for (its content intent), else the app itself.
     * WuOS is in front, so it lends its right to start an activity (Android 14+).
     */
    fun open(context: Context, n: WuNotif): Boolean {
        val sent = n.intent != null && runCatching {
            val options = if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    .toBundle()
            } else null
            n.intent.send(context, 0, null, null, null, null, options)
        }.isSuccess
        val opened = sent || Installed.launch(context, n.pkg)
        // Seen: it goes (a permanent one stays, its app keeps it).
        if (opened) done(n)
        return opened
    }

    /** One of its buttons, as if touched in Android's shade: dealt with, it goes. */
    fun act(context: Context, n: WuNotif, action: Notification.Action): Boolean {
        val pi = action.actionIntent ?: return false
        return runCatching { pi.send(context, 0, null, null, null, null, lend()) }.isSuccess.also { if (it) done(n) }
    }

    /** Seen, answered or dealt with from WuOS: gone from the panel and from Android, unless permanent. */
    private fun done(n: WuNotif) { if (n.clearable) dismiss(n.key) }

    /** Answers [text] through the app's own « Répondre » (what Android's shade does). */
    fun reply(context: Context, n: WuNotif, text: String): Boolean {
        val action = n.reply ?: return false
        val inputs = action.remoteInputs ?: return false
        val pi = action.actionIntent ?: return false
        val intent = Intent()
        RemoteInput.addResultsToIntent(inputs, intent, Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } })
        return runCatching { pi.send(context, 0, intent, null, null, null, lend()) }.isSuccess.also { if (it) done(n) }
    }

    /** WuOS is in front: it lends its right to start an activity (Android 14+). */
    private fun lend(): Bundle? = if (Build.VERSION.SDK_INT >= 34) {
        ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
    } else null

    /** « Tout effacer » : dismiss every clearable notification. */
    fun clearAll() {
        runCatching { service?.cancelAllNotifications() }
        items.removeAll { it.clearable }
    }

    private fun toWuNotif(context: Context, sbn: StatusBarNotification): WuNotif? {
        val extras = sbn.notification?.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        // The long text when there is one (« … » cut short otherwise).
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return null // group summaries, media-only, etc.
        val all = sbn.notification.actions.orEmpty().toList()
        val reply = all.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
        return WuNotif(
            key = sbn.key,
            pkg = sbn.packageName,
            channel = sbn.notification.channelId.orEmpty(),
            app = appLabel(context, sbn.packageName),
            title = title,
            text = text,
            whenMs = sbn.notification.`when`.takeIf { it > 0 } ?: sbn.postTime,
            clearable = sbn.isClearable,
            intent = sbn.notification.contentIntent,
            messages = messagesOf(extras),
            actions = all.filter { it !== reply && it.actionIntent != null && !it.title.isNullOrBlank() }.take(3),
            reply = reply,
        )
    }

    /** A conversation's messages (Android's « MessagingStyle »): the last four, who wrote each. */
    @Suppress("DEPRECATION")
    private fun messagesOf(extras: Bundle): List<Pair<String, String>> {
        val list = runCatching { extras.getParcelableArray(Notification.EXTRA_MESSAGES) }.getOrNull() ?: return emptyList()
        return list.mapNotNull { it as? Bundle }.mapNotNull { b ->
            val text = b.getCharSequence("text")?.toString()?.trim().orEmpty()
            if (text.isEmpty()) return@mapNotNull null
            val who = b.getCharSequence("sender")?.toString()
                ?: runCatching { (b.getParcelable<android.os.Parcelable>("sender_person") as? android.app.Person)?.name?.toString() }.getOrNull()
                ?: "Moi"
            who to text
        }.takeLast(4)
    }

    /** Apps' names, asked of Android once each. */
    private val labels = HashMap<String, String>()

    private fun appLabel(context: Context, pkg: String): String = labels.getOrPut(pkg) {
        runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
    }
}

/** Reads the phone's notifications for the WuOS panel. Bound by Android only after « accès aux notifications ». */
class WuNotificationService : NotificationListenerService() {
    override fun onListenerConnected() = NotificationStore.attach(this)
    override fun onListenerDisconnected() = NotificationStore.detach()
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) NotificationStore.posted(this, sbn) else NotificationStore.refreshFrom(this)
        app.wuos.bubble.ClaudeBubble.tell(this)
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null) NotificationStore.removed(sbn.key) else NotificationStore.refreshFrom(this)
        app.wuos.bubble.ClaudeBubble.tell(this)
    }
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
