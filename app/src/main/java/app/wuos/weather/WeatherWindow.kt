package app.wuos.weather

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import java.io.ByteArrayInputStream
import java.util.Locale

/**
 * The weather on the home: a little wooden window onto a 3D world living the town's real weather and
 * hour (assets/meteo/, validated with Alex), a gentle line under it. A touch opens it big: the world
 * turned with a finger, the day hour by hour. Off (Personnaliser › Widgets › Météo): not composed at
 * all, nothing runs; on, it runs only while the home is seen, and pauses in power saving.
 */
@Composable
fun WeatherWindow(prefs: WeatherPrefs, size: app.wuos.home.HomeFlow.Size = app.wuos.home.HomeFlow.Size.WIDE, modifier: Modifier = Modifier) {
    val town = prefs.town
    if (!prefs.on || town == null) return
    val context = LocalContext.current
    val resumed by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = resumed.isAtLeast(Lifecycle.State.RESUMED)
    // Power saving: the window stays drawn, once a second (paused before its first image, it stayed empty)
    val sparing = app.wuos.ui.rememberSparing(context)
    var trouble by remember { mutableStateOf<String?>(null) }
    var forecast by remember(town) { mutableStateOf(Forecasts.cached(context)?.takeIf { it.lat == Math.round(town.lat * 100) / 100.0 }) }
    var tick by remember { mutableIntStateOf(0) }
    // Fresh weather at most once an hour, only while the home is seen; the hour moves on every minute.
    LaunchedEffect(town, active) { if (active) { forecast = Forecasts.refresh(context, town) ?: forecast; while (true) { kotlinx.coroutines.delay(60_000); tick++; if (tick % 30 == 0) forecast = Forecasts.refresh(context, town) ?: forecast } } }
    var big by remember { mutableStateOf(false) }
    val f = forecast
    val now = remember(f, tick) { f?.let { Forecasts.nowIndex(it) } ?: 0 }
    val hour = remember(f, tick) { f?.let { Forecasts.localHour(it) } ?: 12.0 }
    val h = f?.hours?.getOrNull(now)
    val kind = h?.let { Weather.kind(it.code, it.wind) } ?: Kind.CLOUDS
    val island = Weather.isIsland(town, prefs.landscape)
    val night = hour < 6.5 || hour > 19.5
    Column(modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Frame(when (size) { app.wuos.home.HomeFlow.Size.SMALL -> 120.dp; app.wuos.home.HomeFlow.Size.BIG -> 290.dp; else -> 190.dp }, Modifier.semantics { contentDescription = "La fenêtre météo de ${town.name} : touche pour la voir en grand" }.clickable(role = Role.Button) { big = true }) {
            Scene(big = false, active = active && !big, look = Look(hour, kind, island, prefs.pixel, sparing), Modifier.fillMaxSize()) { trouble = it }
            trouble?.let { Text("La fenêtre ne s'affiche pas sur ce téléphone : $it", color = Color.White, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center).padding(16.dp)) }
        }
        Text(f?.let { Weather.line(it.hours, now, night) } ?: "La météo arrive…", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(start = 2.dp, top = 10.dp))
        Text(town.name + (h?.let { " · " + Weather.degrees(it.temp) } ?: ""), color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(start = 2.dp))
    }
    if (big && f != null) Big(town, f, now, island, prefs.pixel, active) { big = false }
}

/** What the scene is told: the town's hour (14.5 = 14:30), its weather, the landscape, pixel art. */
private data class Look(val hour: Double, val kind: Kind, val island: Boolean, val pixel: Boolean, val slow: Boolean = false) {
    fun js() = String.format(Locale.US, "window.meteoSet && meteoSet({hour:%.3f,kind:'%s',island:%b,pixel:%b,slow:%b})", hour, kind.id, island, pixel, slow)
}

/** The window: a wooden frame, two glazing bars, a sill; the world behind. */
@Composable
private fun Frame(height: androidx.compose.ui.unit.Dp, modifier: Modifier, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val wood = Brush.verticalGradient(listOf(Color(0xFF6B4A31), Color(0xFF45301F)))
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(wood).border(1.dp, Color(0x33000000), RoundedCornerShape(22.dp)).padding(10.dp)) {
            Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(12.dp)).background(Color(0xFF1B2140))) {
                content()
                Canvas(Modifier.fillMaxSize()) {
                    val bar = 8.dp.toPx()
                    drawRect(Brush.horizontalGradient(listOf(Color(0xFF3E2A1C), Color(0xFF7D5A3E), Color(0xFF3E2A1C)), size.width / 2 - bar / 2, size.width / 2 + bar / 2), Offset(size.width / 2 - bar / 2, 0f), Size(bar, size.height))
                    drawRect(Brush.verticalGradient(listOf(Color(0xFF7D5A3E), Color(0xFF3E2A1C)), size.height * .46f, size.height * .46f + bar), Offset(0f, size.height * .46f), Size(size.width, bar))
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 0.dp).height(12.dp).clip(RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)).background(Brush.verticalGradient(listOf(Color(0xFF9A7450), Color(0xFF45301F)))))
    }
}

/** The 3D world: its page in a WebView that loads nothing but assets/meteo/; [big]: the one turned with a finger. */
@Composable
private fun Scene(big: Boolean, active: Boolean, look: Look, modifier: Modifier, onTrouble: (String?) -> Unit = {}) {
    val trouble by androidx.compose.runtime.rememberUpdatedState(onTrouble)
    AndroidView(
        factory = { MeteoView(it, big).apply { open(); shown = look.js(); evaluateWhenReady(shown); onStatus = { st -> trouble(st.takeUnless { it == "ok" }) } } },
        update = { v -> val js = look.js(); if (js != v.shown) { v.shown = js; v.evaluateWhenReady(js) }; v.run(active) },
        onRelease = { it.destroy() },
        modifier = modifier,
    )
}

/** Open: the world big, turned with a finger; the day hour by hour under it (a touch: that hour). */
@Composable
private fun Big(town: Town, f: Forecasts.Forecast, now: Int, island: Boolean, pixel: Boolean, active: Boolean, onClose: () -> Unit) {
    val hours = f.hours.drop(now).take(24)
    var at by remember { mutableIntStateOf(0) }
    val h = hours.getOrNull(at) ?: return
    val hourOfDay = h.time.substring(11, 13).toInt() + if (at == 0) (Forecasts.localHour(f) % 1) else 0.0
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF120C17))) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Scene(big = true, active = active, look = Look(hourOfDay, Weather.kind(h.code, h.wind), island, pixel), Modifier.fillMaxSize())
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(town.name, color = Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                        Text(if (at == 0) "Maintenant" else "Aujourd'hui", color = Color(0xDDFFFFFF), fontFamily = Fonts.body, fontSize = 14.sp)
                    }
                    Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0x73120C17)).border(1.dp, Color(0x59FFFFFF), CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Refermer" }, contentAlignment = Alignment.Center) {
                        Text("×", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text("Glisse pour faire tourner le petit monde", color = Color(0xBFFFFFFF), fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp))
            }
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${h.time.substring(11, 13).toInt()} h · ${Weather.degrees(h.temp)}", color = Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp)
                    Text(Weather.line(f.hours, now + at, hourOfDay < 6.5 || hourOfDay > 19.5), color = Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 12.dp))
                }
                LazyRow(state = rememberLazyListState(), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 10.dp)) {
                    itemsIndexed(hours) { i, x ->
                        val on = i == at
                        Column(
                            Modifier.width(54.dp).clip(RoundedCornerShape(16.dp)).background(if (on) Color(0xFF2A1A30) else Color(0xFF1C1422))
                                .border(1.dp, if (on) Color(0xFFFF8FC6) else Color(0xFF33263B), RoundedCornerShape(16.dp)).clickable(role = Role.Button) { at = i }.padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val hd = x.time.substring(11, 13).toInt()
                            Text("$hd h", color = Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(glyph(Weather.kind(x.code, x.wind), hd < 7 || hd > 19), color = Color(0xFFFFD65C), fontSize = 18.sp, modifier = Modifier.padding(vertical = 2.dp))
                            Text(Weather.degrees(x.temp), color = Color(0xFFC9B8CF), fontFamily = Fonts.body, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

/** A small sign for an hour (text presentation: never an emoji picture). */
private fun glyph(k: Kind, night: Boolean) = when (k) {
    Kind.SUN -> if (night) "☾" else "☀︎"
    Kind.CLOUDS -> "☁︎"
    Kind.RAIN -> "☂︎"
    Kind.SNOW -> "❄︎"
    Kind.WIND -> "≈"
    Kind.FOG -> "≡"
    Kind.STORM -> "ϟ"
}

/**
 * A WebView for the weather's page alone: nothing loaded but assets/meteo/, no link followed; the small
 * window takes no touch (the card above it does). Away from the home for 10 minutes, or when Android asks
 * for memory, its page is emptied; it's loaded again when seen.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
private class MeteoView(context: Context, private val big: Boolean) : WebView(context), android.content.ComponentCallbacks2 {
    var shown = ""
    /** What the page says once loaded (ok, or why it shows nothing): checked a few seconds after it loads. */
    var onStatus: (String) -> Unit = {}
    private var ready = false
    private val check = Runnable {
        if (ready) evaluateJavascript("window.meteoStatus || 'nopage'") { r ->
            val st = r.trim('"')
            if (st != "ok") app.wuos.dash.Journal.error(context, "Météo", "Fenêtre vide : $st")
            onStatus(if (st == "loading") "la 3D ne démarre pas" else st)
        }
    }
    private var released = false
    private var running = true
    private val release = Runnable { empty() }

    init {
        context.registerComponentCallbacks(this)
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.domStorageEnabled = false
        isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        if (!big) { isFocusable = false; isClickable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        setBackgroundColor(0xFF1B2140.toInt())
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (request.url.toString().startsWith("file:///android_asset/meteo/")) null
                else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            override fun onPageFinished(view: WebView, url: String) { ready = url.startsWith("file:///android_asset/meteo/"); if (ready && shown.isNotEmpty()) evaluateJavascript(shown, null); if (ready) { removeCallbacks(check); postDelayed(check, 4000) } }
        }
        // The page's errors go to WuOS's journal (Dash), to know why a window stays empty.
        webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) app.wuos.dash.Journal.error(context, "Météo", m.message().take(300))
                return true
            }
        }
    }

    fun open() { released = false; ready = false; loadUrl("file:///android_asset/meteo/index.html" + if (big) "?big=1" else "") }
    fun evaluateWhenReady(js: String) { if (ready) evaluateJavascript(js, null) }

    fun run(on: Boolean) {
        if (on == running) return
        running = on
        if (on) { removeCallbacks(release); onResume(); resumeTimers(); if (released) open() }
        else { onPause(); postDelayed(release, 10 * 60 * 1000L) }
    }

    private fun empty() { if (released || running) return; released = true; ready = false; runCatching { loadUrl("about:blank"); clearCache(false) } }
    override fun onTrimMemory(level: Int) { if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !running) empty() }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) { super.onConfigurationChanged(newConfig) }
    @Deprecated("Deprecated in Java") override fun onLowMemory() { if (!running) empty() }
    override fun destroy() { removeCallbacks(release); removeCallbacks(check); runCatching { context.unregisterComponentCallbacks(this) }; super.destroy() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent?) = if (big) super.onTouchEvent(event) else false
    override fun dispatchTouchEvent(event: MotionEvent?) = if (big) super.dispatchTouchEvent(event) else false
}
