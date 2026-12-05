package app.wuos.bubble

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import app.wuos.panel.NotificationStore
import app.wuos.panel.WuNotif
import app.wuos.system.Safety

/**
 * The Claude bubble: a green water bubble over every app, a red dot when
 * Claude writes (the Claude app's notifications), and a small window of
 * the claude.ai conversation to read and answer without leaving what is
 * on screen. Switched on in Réglages; Android asks once to let WuOS show
 * over the other apps.
 *
 * The bubble runs in a process of its own (« :bubble »): whatever happens
 * to it, WuOS and the home screen go on. The two talk by broadcasts inside
 * WuOS: the count of Claude's messages one way, « lu » the other.
 */
object ClaudeBubble {
    /** The Claude app (its notifications light the red dot; « Ouvrir en grand » opens it). */
    const val PKG = "com.anthropic.claude"
    /** Where the small window opens the first time; afterwards, the last conversation seen. */
    const val HOME = "https://claude.ai/code"

    /** WuOS → bubble: how many messages from Claude wait (extra [COUNT]). */
    const val UNREAD = "app.wuos.bubble.UNREAD"
    /** Bubble → WuOS: they have been read (the small window opened, or « Marquer comme lu »). */
    const val READ = "app.wuos.bubble.READ"
    const val COUNT = "count"

    /** Claude's own sites, and the sign-in pages it may send to; anything else opens outside. */
    private val ALLOWED = listOf("claude.ai", "anthropic.com", "claudeusercontent.com", "accounts.google.com", "appleid.apple.com")

    fun allowedHost(scheme: String?, host: String?): Boolean =
        scheme == "https" && host != null && ALLOWED.any { host == it || host.endsWith(".$it") }

    /** A page of a conversation worth reopening next time (claude.ai only, not a sign-in page). */
    fun worthKeeping(scheme: String?, host: String?): Boolean = scheme == "https" && (host == "claude.ai" || host?.endsWith(".claude.ai") == true)

    /**
     * A sign-in page (claude.ai's, Google's, Apple's): done on a full screen
     * of its own, never in the small window over the apps — Google's « Est-ce
     * bien vous ? » and the code it sends open below that window, out of reach.
     */
    fun signIn(scheme: String?, host: String?, path: String?): Boolean {
        if (scheme != "https" || host == null) return false
        if (host == "accounts.google.com" || host == "appleid.apple.com") return true
        val p = path.orEmpty()
        return isClaude(host) && (p.startsWith("/login") || p.startsWith("/magic-link"))
    }

    /**
     * Where the sign-in screen starts: Google's or Apple's page, opened alone,
     * would have no claude.ai page to answer (a white page at the end); the
     * sign-in starts again from claude.ai's, which opens them itself.
     */
    fun signInStart(from: android.net.Uri?): android.net.Uri =
        if (from != null && isClaude(from.host.orEmpty()) && from.scheme == "https") from else android.net.Uri.parse(LOGIN)

    const val LOGIN = "https://claude.ai/login"

    /** The cookie claude.ai keeps the session in. */
    const val SESSION = "sessionKey"

    /** The cookies' names only (never their values): what the journal may say. */
    fun cookieNames(header: String?): List<String> =
        header.orEmpty().split(';').mapNotNull { it.substringBefore('=').trim().takeIf(String::isNotEmpty) }

    /** claude.ai's session is there (in the cookies WebView holds for claude.ai). */
    fun hasSession(header: String?): Boolean = SESSION in cookieNames(header)

    /** Signed in: back on a claude.ai page that is no sign-in step. */
    fun signedIn(scheme: String?, host: String?, path: String?): Boolean =
        scheme == "https" && host != null && isClaude(host) && !signIn(scheme, host, path) && !path.orEmpty().startsWith("/api/")

    private fun isClaude(host: String) = host == "claude.ai" || host.endsWith(".claude.ai")

    /** Claude's messages waiting (the Claude app's notifications). */
    fun unread(items: List<WuNotif>): List<WuNotif> = items.filter { it.pkg == PKG }

    // ---- WuOS's side (its main process) ----

    /** Asked to start in this run of WuOS (not again at each return to the home). */
    private var asked = false
    private var told = -1

    /** Bubble wanted, allowed and not switched off by a crash: started once; else stopped. */
    fun sync(context: Context, on: Boolean) {
        val i = Intent(context, BubbleService::class.java)
        if (on && Settings.canDrawOverlays(context) && !Safety.bubblePaused(context)) {
            if (asked) return
            asked = true
            told = unread(NotificationStore.items).size
            runCatching { context.startForegroundService(i.putExtra(COUNT, told)) }.onFailure { asked = false }
        } else {
            asked = false
            runCatching { context.stopService(i) }
        }
    }

    /** Shown again after « Fermer la bulle » (Réglages, the panel), started first if needed. */
    fun show(context: Context) {
        if (!Settings.canDrawOverlays(context)) return
        Safety.resumeBubble(context)
        asked = true
        runCatching { context.startForegroundService(Intent(context, BubbleService::class.java).setAction(BubbleService.SHOW)) }
    }

    /** Claude's notifications changed: the bubble's red dot follows (nobody listens if it is off). */
    fun tell(context: Context) {
        val n = unread(NotificationStore.items).size
        if (n == told) return
        told = n
        runCatching { context.sendBroadcast(Intent(UNREAD).setPackage(context.packageName).putExtra(COUNT, n)) }
    }
}

/** « Lu », from the bubble: Claude's notifications go (WuOS's process, where the notification access is). */
class BubbleReadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ClaudeBubble.READ) return
        ClaudeBubble.unread(NotificationStore.items).forEach { NotificationStore.dismiss(it.key) }
    }
}
