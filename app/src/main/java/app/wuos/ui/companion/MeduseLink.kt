package app.wuos.ui.companion

import android.content.Context
import android.webkit.WebView
import app.wuos.home.Prefs
import app.wuos.ui.Guide
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * The jellyfish companion: the companion follows the theme, and with the « Méduses » scene she is
 * a jelly of the scene itself (assets/scenes/compagnon-meduse.js), drawn by its WebView. The scene
 * takes no touch: the home tells her where its apps and its dock are, and the taps on its background.
 * Anything that fails here is dropped: the home never pays for her.
 */
object MeduseLink {
    /** She replaces Miko: companion on, the « Méduses » scene, and no passwords waiting (Miko asks for those). */
    fun wanted(prefs: Prefs, context: Context): Boolean =
        prefs.companion == "miko" && prefs.liveScene == Prefs.LiveScene.MEDUSES && !Guide.pwPending(context)

    private var view: WeakReference<WebView>? = null
    private var sent = ""

    fun attach(v: WebView) { view = WeakReference(v); sent = "" }
    fun detach(v: WebView) { if (view?.get() === v) view = null }

    /** The home's apps and the dock's top, in window px; sent only when they changed. */
    fun home(apps: List<CompanionApp>, dockTop: Float?) {
        val v = view?.get() ?: return
        runCatching {
            val at = IntArray(2).also { v.getLocationInWindow(it) }
            val d = v.resources.displayMetrics.density
            fun x(px: Float) = String.format(Locale.US, "%.0f", (px - at[0]) / d)
            fun y(px: Float) = String.format(Locale.US, "%.0f", (px - at[1]) / d)
            val list = apps.joinToString(",", "[", "]") { a ->
                "[" + jsKey(a.key) + "," + x(a.left) + "," + y(a.top) + "," + String.format(Locale.US, "%.0f", a.width / d) + "," + String.format(Locale.US, "%.0f", (a.bottom - a.top) / d) + "]"
            }
            val js = "window.meduseHome && meduseHome($list," + (dockTop?.let { y(it) } ?: "0") + ")"
            if (js == sent) return
            sent = js
            v.evaluateJavascript(js, null)
        }
    }

    /** A tap on the home's background, window px: she shies away if it was on her. */
    fun tap(windowX: Float, windowY: Float) {
        val v = view?.get() ?: return
        runCatching {
            val at = IntArray(2).also { v.getLocationInWindow(it) }
            val d = v.resources.displayMetrics.density
            v.evaluateJavascript(String.format(Locale.US, "window.meduseTap && meduseTap(%.0f,%.0f)", (windowX - at[0]) / d, (windowY - at[1]) / d), null)
        }
    }

    private fun jsKey(k: String) = "'" + k.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ") + "'"
}
