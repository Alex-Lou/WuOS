package app.wuos.ui.companion

import android.content.Context
import android.webkit.WebView
import androidx.compose.ui.geometry.Offset
import app.wuos.home.Prefs
import app.wuos.ui.Guide
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * The companions that live in a scene: the companion follows the theme, and with some of the animated
 * scenes he is made of the scene itself, drawn by its WebView (assets/scenes/compagnon-*.js, in a copy
 * of the scene: Nyx's own files stay as they are). The scene takes no touch: the home tells it where
 * its apps and its dock are, the taps on its background, and a drag that starts on the companion.
 * Anything that fails here is dropped: the home never pays for a companion.
 */
object SceneCompanion {
    /** The scene with its companion: its id in index.html, and the MemoChat companion its page starts (?c=), if any. */
    private val VARIANTS = mapOf(
        Prefs.LiveScene.MEDUSES to ("meduses-compagnon" to null), // the jellyfish (in the scene itself)
        Prefs.LiveScene.VORTEX to ("vortex-compagnon" to null),   // Pip, the shooting star (in the scene itself)
        Prefs.LiveScene.TOPO to ("topo" to "nuage"),              // MemoChat's Nuage (cybwuji-host.js)
        Prefs.LiveScene.SOLAIRE to ("solaire" to "luna"),         // MemoChat's Luna
        Prefs.LiveScene.SPHERE to ("sphere" to "mochi"),          // MemoChat's Mochi
    )

    /** The page's address end for [scene] with its companion (« ?c=nuage » part and « #id »), or null if it has none. */
    fun variant(scene: Prefs.LiveScene): Pair<String, String?>? = VARIANTS[scene]

    /** He replaces Miko: companion on, a scene that has one, and no passwords waiting (Miko asks for those). */
    fun wanted(prefs: Prefs, context: Context): Boolean =
        prefs.companion == "miko" && prefs.liveScene in VARIANTS && !Guide.pwPending(context)

    private var view: WeakReference<WebView>? = null
    private var sent = ""
    /** Where the companion was last seen, window px (null: unknown, or one that can't be taken). */
    @Volatile private var seen: Offset? = null

    fun attach(v: WebView) { view = WeakReference(v); sent = ""; seen = null }
    fun detach(v: WebView) { if (view?.get() === v) { view = null; seen = null } }

    /** The home's apps and the dock's top, in window px; sent only when they changed. Also asks where he is. */
    fun home(apps: List<CompanionApp>, dockTop: Float?) {
        val v = view?.get() ?: return
        runCatching {
            val (ox, oy, d) = frame(v)
            fun n(f: Float) = String.format(Locale.US, "%.0f", f)
            val list = apps.joinToString(",", "[", "]") { a ->
                "[" + jsKey(a.key) + "," + n((a.left - ox) / d) + "," + n((a.top - oy) / d) + "," + n(a.width / d) + "," + n((a.bottom - a.top) / d) + "]"
            }
            val js = "window.companionHome && companionHome($list," + (dockTop?.let { n((it - oy) / d) } ?: "0") + ")"
            if (js != sent) { sent = js; v.evaluateJavascript(js, null) }
            v.evaluateJavascript("window.companionWhere ? JSON.stringify(companionWhere()) : null") { r ->
                seen = runCatching {
                    val xy = r.trim('"').removePrefix("[").removeSuffix("]").split(",")
                    Offset(xy[0].trim().toFloat() * d + ox, xy[1].trim().toFloat() * d + oy)
                }.getOrNull()
            }
        }
    }

    /** True if [at] (window px) is on the companion, as last seen: a drag there takes him. */
    fun isOn(at: Offset, radius: Float): Boolean = seen?.let { (it - at).getDistance() < radius } == true

    /** A tap on the home's background, window px: he reacts if it was on him. */
    fun tap(at: Offset) = js(at, "companionTap")
    fun grab(at: Offset) = js(at, "companionGrab", ",true")
    fun drag(at: Offset) = js(at, "companionDrag")
    fun drop() { runCatching { view?.get()?.evaluateJavascript("window.companionDrop && companionDrop()", null) } }

    private fun js(at: Offset, fn: String, more: String = "") {
        val v = view?.get() ?: return
        runCatching {
            val (ox, oy, d) = frame(v)
            v.evaluateJavascript(String.format(Locale.US, "window.%s && %s(%.0f,%.0f%s)", fn, fn, (at.x - ox) / d, (at.y - oy) / d, more), null)
        }
    }

    /** The WebView's place in the window and its CSS pixel (= dp). */
    private fun frame(v: WebView): Triple<Float, Float, Float> {
        val at = IntArray(2).also { v.getLocationInWindow(it) }
        return Triple(at[0].toFloat(), at[1].toFloat(), v.resources.displayMetrics.density)
    }

    private fun jsKey(k: String) = "'" + k.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ") + "'"
}
