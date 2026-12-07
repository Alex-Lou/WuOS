package app.wuos.ui

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.PowerManager
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.wuos.home.Prefs
import app.wuos.ui.companion.SceneCompanion
import java.io.ByteArrayInputStream

/**
 * The home's animated background: one of Nyx's scenes (assets/scenes/, run
 * by a WebView that never takes a touch and loads nothing but those files),
 * in the theme's colours. It runs only while [running] (the home is shown)
 * and the app is in front; it is not drawn at all in power-save mode or at
 * 20 % battery or less (not charging): the theme's own background then.
 */
@Composable
fun LiveScene(scene: Prefs.LiveScene, running: Boolean, modifier: Modifier = Modifier, companion: Pair<String, String?>? = null) {
    if (scene == Prefs.LiveScene.NONE) return
    val context = LocalContext.current
    if (rememberSparing(context)) return
    val palette = Wu.palette
    val tokens = sceneTokens(palette)
    val resumed by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = running && resumed.isAtLeast(Lifecycle.State.RESUMED)

    // With the companion, a scene that has one comes with him: the same scene, plus him (SceneCompanion).
    val variant = companion   // the scene with its companion (SceneCompanion.part), or the scene alone
    key(scene, variant) {
        AndroidView(
            factory = { SceneView(it).apply {
                setBackgroundColor(palette.bg.toArgb())
                withCompanion = variant != null
                open("$PAGE?t=${Uri.encode(tokens)}" + (variant?.second?.let { "&c=$it" } ?: "") + "#" + (variant?.first ?: scene.id))
                shown = tokens
            } },
            update = { view ->
                if (view.shown != tokens && view.released) view.retint(tokens) // emptied: its new colours when it comes back
                if (view.shown != tokens && !view.released) { // the theme changed: new colours, same scene
                    view.shown = tokens
                    view.setBackgroundColor(palette.bg.toArgb())
                    view.evaluateJavascript("window.nyxApplyTokens && nyxApplyTokens(${jsString(tokens)})", null)
                }
                view.run(active)
            },
            onRelease = { SceneCompanion.detach(it); it.destroy() },
            modifier = modifier.graphicsLayer { alpha = if (running) 1f else 0f }, // kept, stopped and unseen elsewhere: no reload on the way back
        )
    }
}

private const val PAGE = "file:///android_asset/scenes/index.html"

/**
 * A WebView for the scenes alone: no touch, no link followed, nothing loaded but assets/scenes/.
 * Its memory: away from the home for 10 minutes, or as soon as Android asks for memory, the page is
 * emptied (scene, companion, their caches); it comes back, loaded again, when the home is seen.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
private class SceneView(context: Context) : WebView(context), android.content.ComponentCallbacks2 {
    var shown = ""
    var withCompanion = false
    var released = false
        private set
    private var url = ""
    private var running = true
    private val release = Runnable { empty() }

    fun open(address: String) {
        url = address; released = false
        loadUrl(address)
        if (withCompanion) SceneCompanion.attach(this)
    }

    /** Emptied while away and the theme changed: it comes back in the new colours. */
    fun retint(tokens: String) { url = url.replaceFirst(Regex("t=[^&#]*"), "t=" + Uri.encode(tokens)); shown = tokens }

    /** Frees what the page holds: about:blank (its scene and companion gone), its cache in memory; on disk once a day. */
    private fun empty() {
        if (released || running) return
        released = true
        runCatching {
            loadUrl("about:blank")
            clearCache(System.currentTimeMillis() - lastClear > DAY)
            if (System.currentTimeMillis() - lastClear > DAY) lastClear = System.currentTimeMillis()
        }
    }

    override fun onTrimMemory(level: Int) { if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !running) empty() }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) { super.onConfigurationChanged(newConfig) }
    @Deprecated("Deprecated in Java") override fun onLowMemory() { if (!running) empty() }

    override fun destroy() {
        removeCallbacks(release)
        runCatching { context.unregisterComponentCallbacks(this) }
        super.destroy()
    }

    init {
        context.registerComponentCallbacks(this)
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false // the phone's files; the app's assets stay readable
        settings.allowContentAccess = false
        settings.domStorageEnabled = false
        isFocusable = false
        isClickable = false
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (request.url.toString().startsWith("file:///android_asset/scenes/")) null
                else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
        }
    }

    /** Animates or stops (the page's frames and timers too). */
    fun run(on: Boolean) {
        if (on == running) return
        running = on
        if (on) {
            removeCallbacks(release)
            onResume(); resumeTimers()
            if (released) open(url) // emptied while away: loaded again
        } else {
            onPause(); pauseTimers()
            postDelayed(release, AWAY)
        }
    }

    private companion object {
        const val AWAY = 10 * 60 * 1000L
        const val DAY = 24 * 60 * 60 * 1000L
        var lastClear = 0L
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?) = false
    override fun dispatchTouchEvent(event: MotionEvent?) = false
}

private fun jsString(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ") + "'"

/** True while the phone saves its battery: power-save mode, or 20 % or less and not charging. */
@Composable
internal fun rememberSparing(context: Context): Boolean {
    var sparing by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val power = context.getSystemService(PowerManager::class.java)
        fun check(battery: Intent?) {
            val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            val low = level >= 0 && scale > 0 && level * 100 / scale <= 20 && !plugged
            if (level >= 0 && scale > 0) SceneCompanion.battery(level * 100 / scale, plugged) // (Mochi feels it)
            sparing = power?.isPowerSaveMode == true || low
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                check(if (intent.action == Intent.ACTION_BATTERY_CHANGED) intent else c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply { addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) }
        check(context.registerReceiver(receiver, filter)) // battery's last news comes back at once (sticky)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return sparing
}

/**
 * The --nyx-* tokens the scenes read (Nyx's ArtRoles::from_palette, same
 * formulas): main colour, second colour, their middle, highlights, shadows,
 * leaves, lines and warm light, each kept readable on the background.
 */
fun sceneTokens(p: Palette): String {
    val bg = p.bg.toArgb() or OPAQUE
    val text = p.text.toArgb() or OPAQUE
    val accent = p.accent.toArgb()
    val accent2 = p.accent2.toArgb()
    val guard = { c: Int -> guard(c, bg, p.light, text) }
    val a = guard(accent)
    val roles = listOf(
        "a" to a,
        "b" to guard(accent2),
        "mid" to guard(mix(accent, accent2, 0.5f)),
        "hi" to mix(a, WHITE, 0.3f),
        "shadow" to if (p.light) mix(a, text, 0.2f) else mix(a, bg, 0.35f),
        "leaf" to guard(mix(LEAF_GREEN, accent2, 0.4f)),
        "line" to mix(bg, p.line.toArgb(), p.line.alpha), // WuOS's line is see-through: as seen on the background
        "glow" to guard(if (p.light) mix(accent, text, 0.35f) else mix(accent, WHITE, 0.6f)),
    )
    return buildString {
        append(":root{--nyx-themed:1;--nyx-light:").append(if (p.light) 1 else 0)
        append(";--nyx-bg:").append(hex(bg))
        append(";--nyx-bg2:").append(hex(p.bg2?.toArgb() ?: bg))
        append(";--nyx-text:").append(hex(text))
        for ((name, c) in roles) append(";--nyx-art-").append(name).append(':').append(hex(c))
        append('}')
    }
}

private const val OPAQUE = 0xFF000000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
private const val BLACK = 0xFF000000.toInt()
private const val LEAF_GREEN = 0xFF3DBE7A.toInt()
private const val ART_MIN_CONTRAST = 3f
private const val GUARD_STEP = 0.12f
private const val GUARD_MAX_STEPS = 24

private fun hex(c: Int) = "#%06x".format(c and 0xFFFFFF)

private fun mix(a: Int, b: Int, t: Float): Int {
    fun m(shift: Int): Int {
        val x = (a shr shift) and 0xFF
        val y = (b shr shift) and 0xFF
        return Math.round(x + (y - x) * t)
    }
    return OPAQUE or (m(16) shl 16) or (m(8) shl 8) or m(0)
}

private fun luminance(c: Int): Float {
    fun lin(shift: Int): Float {
        val v = ((c shr shift) and 0xFF) / 255f
        return if (v <= 0.03928f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    }
    return 0.2126f * lin(16) + 0.7152f * lin(8) + 0.0722f * lin(0)
}

private fun contrast(a: Int, b: Int): Float {
    val la = luminance(a)
    val lb = luminance(b)
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/** Darkens (light theme) or lightens (dark theme) [c] step by step until it stands out on [bg]. */
private fun guard(c: Int, bg: Int, light: Boolean, text: Int): Int {
    val target = when {
        !light -> WHITE
        contrast(text, bg) >= 4.5f && luminance(text) < luminance(bg) -> text
        else -> BLACK
    }
    var out = c or OPAQUE
    repeat(GUARD_MAX_STEPS) {
        if (contrast(out, bg) >= ART_MIN_CONTRAST) return out
        out = mix(out, target, GUARD_STEP)
    }
    return out
}
