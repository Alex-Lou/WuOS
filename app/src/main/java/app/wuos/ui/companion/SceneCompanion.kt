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
        Prefs.LiveScene.GEODE to ("geode" to "quartz"),           // Quartz, WuOS's own in MemoChat's way (cybwuji-wuos.js)
        Prefs.LiveScene.TESS to ("tess" to "cubo"),               // Cubo
        Prefs.LiveScene.FLUX to ("flux" to "ruban"),              // Ruban
    )

    /** « Selon la scène »: the scene's own companion (Miko when it has none, or with no scene). */
    const val AUTO = "auto"

    /** A companion to choose in Personnaliser: its id (Prefs.companion), name, what it is, the only scene it lives in (null: any). */
    data class Pick(val id: String, val name: String, val what: String, val only: Prefs.LiveScene? = null)

    val PICKS = listOf(
        Pick(AUTO, "Selon la scène", "Celui de la scène animée choisie (Miko s'il n'y en a pas)"),
        Pick("miko", "Miko", "Un petit chat, partout, même sans scène animée"),
        Pick("meduse", "La Méduse", "Une méduse de lumière, faite de la scène elle-même", Prefs.LiveScene.MEDUSES),
        Pick("pip", "Pip", "Une étoile filante, faite des points de la galaxie", Prefs.LiveScene.VORTEX),
        Pick("nuage", "Nuage", "Un petit nuage timide, sa météo c'est son humeur"),
        Pick("luna", "Luna", "Un croissant de lune rêveur, son étoile au bout d'un fil"),
        Pick("mochi", "Mochi", "Une petite gelée gourmande et toute molle"),
        Pick("bulle", "Bulle", "Une bulle de dialogue bavarde, sur deux petites pattes"),
        Pick("quartz", "Quartz", "Un petit cristal d'améthyste, timide, qui brille"),
        Pick("cubo", "Cubo", "Un petit cube qui roule, un tesseract dedans"),
        Pick("ruban", "Ruban", "Un ruban de lumière qui danse"),
    )

    /** MemoChat's companions (cybwuji-host.js): they go on any animated scene. */
    private val CYBWUJI = setOf("nuage", "luna", "mochi", "bulle", "quartz", "cubo", "ruban")

    /**
     * The page's address end for the companion [choice] with [scene]: « #id » and the MemoChat companion
     * to start (« ?c= »), or null when this companion doesn't live in the scene (then Miko, if one is chosen).
     */
    fun scenePart(choice: String?, scene: Prefs.LiveScene): Pair<String, String?>? = when {
        choice == null || scene == Prefs.LiveScene.NONE -> null
        choice == AUTO -> VARIANTS[scene]
        choice == "meduse" -> VARIANTS[scene].takeIf { scene == Prefs.LiveScene.MEDUSES }
        choice == "pip" -> VARIANTS[scene].takeIf { scene == Prefs.LiveScene.VORTEX }
        choice in CYBWUJI -> scene.id to choice
        else -> null
    }

    /** The scene's companion now: none while her passwords wait (Miko asks for those). */
    fun part(prefs: Prefs, context: Context): Pair<String, String?>? =
        if (Guide.pwPending(context)) null else scenePart(prefs.companion, prefs.liveScene)

    /** He lives in the scene, instead of Miko. */
    fun wanted(prefs: Prefs, context: Context): Boolean = part(prefs, context) != null

    private var view: WeakReference<WebView>? = null
    private var sent = ""
    /** Where the companion was last seen, window px (null: unknown, or one that can't be taken). */
    @Volatile private var seen: Offset? = null

    fun attach(v: WebView) { view = WeakReference(v); sent = ""; sentPower = ""; seen = null }

    /** The battery, as the scene's companion may feel it (Mochi): sent with the next news to the scene. */
    @Volatile private var power = ""
    private var sentPower = ""
    fun battery(pct: Int, plugged: Boolean) { power = "window.companionBattery && companionBattery($pct,$plugged)" }

    /** A new message came to the app at [at] (window px, its icon): the companion goes to it. */
    fun news(at: Offset) = js(at, "companionNews")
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
            if (power.isNotEmpty() && power != sentPower) { sentPower = power; v.evaluateJavascript(power, null) }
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
