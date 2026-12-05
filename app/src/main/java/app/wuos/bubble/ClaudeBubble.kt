package app.wuos.bubble

import android.content.Context
import android.content.Intent
import android.provider.Settings
import app.wuos.panel.WuNotif

/**
 * The Claude bubble: a green water bubble over every app, a red dot when
 * Claude writes (the Claude app's notifications), and a small window of
 * the claude.ai conversation to read and answer without leaving what is
 * on screen. Switched on in Réglages; Android asks once to let WuOS show
 * over the other apps.
 */
object ClaudeBubble {
    /** The Claude app (its notifications light the red dot; « Ouvrir en grand » opens it). */
    const val PKG = "com.anthropic.claude"
    /** Where the small window opens the first time; afterwards, the last conversation seen. */
    const val HOME = "https://claude.ai/code"

    /** Claude's own sites, and the sign-in pages it may send to; anything else opens outside. */
    private val ALLOWED = listOf("claude.ai", "anthropic.com", "claudeusercontent.com", "accounts.google.com", "appleid.apple.com")

    fun allowedHost(scheme: String?, host: String?): Boolean =
        scheme == "https" && host != null && ALLOWED.any { host == it || host.endsWith(".$it") }

    /** A page of a conversation worth reopening next time (claude.ai only, not a sign-in page). */
    fun worthKeeping(scheme: String?, host: String?): Boolean = scheme == "https" && (host == "claude.ai" || host?.endsWith(".claude.ai") == true)

    /** Claude's messages waiting (the Claude app's notifications). */
    fun unread(items: List<WuNotif>): List<WuNotif> = items.filter { it.pkg == PKG }

    /** Running now (the service sets it). */
    @Volatile var running = false
        internal set

    /** Bubble wanted and allowed: started if not there; not wanted: stopped. */
    fun sync(context: Context, on: Boolean) {
        val i = Intent(context, BubbleService::class.java)
        // Switched off by a crash of WuOS, until switched on again in Réglages.
        if (on && Settings.canDrawOverlays(context) && !app.wuos.system.Safety.bubblePaused(context)) {
            if (!running) runCatching { context.startForegroundService(i) }
        } else if (running) runCatching { context.stopService(i) }
    }

    /** Shown again after « Fermer la bulle » (Réglages). */
    fun show(context: Context) {
        if (running) runCatching { context.startService(Intent(context, BubbleService::class.java).setAction(BubbleService.SHOW)) }
    }
}
