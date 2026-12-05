package app.wuos.bubble

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.wuos.R
import app.wuos.panel.NotificationStore
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.hypot

/**
 * The bubble and its windows, over the other apps:
 * - the bubble: a tap opens or closes the small window; dragged, it goes
 *   where it is put and settles against the nearest side; dropped on the
 *   ✕ that shows at the bottom, it closes; held down, its menu;
 * - the small window: the claude.ai conversation, with « Ouvrir en grand »
 *   and « Réduire ». A touch outside gives the keyboard back to the app
 *   below (the window stays open), a touch inside takes it again;
 * - closed, the bubble comes back when Claude writes again.
 */
class BubbleService : Service() {
    private lateinit var wm: WindowManager
    private val owner = OverlayOwner()
    private val scope = MainScope()
    private val prefs by lazy { getSharedPreferences("claude_bubble", Context.MODE_PRIVATE) }

    private var bubble: ComposeView? = null
    private lateinit var bubbleAt: WindowManager.LayoutParams
    private var mini: MiniFrame? = null
    private lateinit var miniAt: WindowManager.LayoutParams
    private var menuView: OutsideFrame? = null
    private var bin: ComposeView? = null
    private var web: WebView? = null

    private var unread by mutableStateOf(0)
    private var open by mutableStateOf(false)
    private var overBin by mutableStateOf(false)
    private var hidden = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        val shown = runCatching {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(NOTE, notification())
        }.isSuccess
        // Restarted by Android after a crash of WuOS: it stays off ([app.wuos.system.Safety]).
        if (!shown || !android.provider.Settings.canDrawOverlays(this) || app.wuos.system.Safety.bubblePaused(this)) { stopSelf(); return }
        ClaudeBubble.running = true
        owner.start()
        addBubble()
        // The red dot: Claude's notifications; a new one brings a closed bubble back.
        scope.launch {
            snapshotFlow { ClaudeBubble.unread(NotificationStore.items).size }.collect { n ->
                if (n > unread && hidden) setHidden(false)
                unread = n
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == SHOW && hidden) setHidden(false)
        return START_STICKY
    }

    override fun onDestroy() {
        ClaudeBubble.running = false
        scope.cancel()
        closeMenu()
        hideBin()
        mini?.let { if (it.isAttachedToWindow) runCatching { wm.removeView(it) } }
        bubble?.let { runCatching { wm.removeView(it) } }
        CookieManager.getInstance().flush()
        web?.destroy()
        owner.stop()
        super.onDestroy()
    }

    // ---- the bubble ----

    private fun addBubble() {
        val size = px(BUBBLE_DP)
        val (w, h) = screen()
        bubbleAt = overlay(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", w - size - px(6)).coerceIn(0, (w - size).coerceAtLeast(0))
            y = prefs.getInt("y", (h * 0.4f).toInt()).coerceIn(0, (h - size).coerceAtLeast(0))
        }
        val v = compose {
            Box(
                Modifier.size(BUBBLE_DP.dp)
                    .pointerInput(Unit) { detectTapGestures(onTap = { toggleMini() }, onLongPress = { openMenu() }) }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { closeMenu(); showBin() },
                            onDrag = { change, d -> change.consume(); moveBy(d.x, d.y) },
                            onDragEnd = { dropped() },
                            onDragCancel = { dropped() },
                        )
                    },
            ) { WaterBubble(unread, open) }
        }
        bubble = v
        wm.addView(v, bubbleAt)
    }

    private fun moveBy(dx: Float, dy: Float) {
        val v = bubble ?: return
        bubbleAt.x += dx.toInt(); bubbleAt.y += dy.toInt()
        runCatching { wm.updateViewLayout(v, bubbleAt) }
        overBin = nearBin()
    }

    /** Dropped: on the ✕ it closes, else it settles against the nearest side. */
    private fun dropped() {
        val close = nearBin()
        hideBin()
        if (close) {
            setHidden(true)
            Toast.makeText(this, "Bulle fermée. Elle revient quand Claude t'écrit.", Toast.LENGTH_SHORT).show()
            return
        }
        val size = px(BUBBLE_DP)
        val (w, h) = screen()
        bubbleAt.x = if (bubbleAt.x + size / 2 < w / 2) px(6) else w - size - px(6)
        bubbleAt.y = bubbleAt.y.coerceIn(px(24), (h - size - px(24)).coerceAtLeast(px(24)))
        bubble?.let { runCatching { wm.updateViewLayout(it, bubbleAt) } }
        prefs.edit().putInt("x", bubbleAt.x).putInt("y", bubbleAt.y).apply()
    }

    private fun setHidden(h: Boolean) {
        hidden = h
        if (h) { hideMini(); closeMenu() }
        bubble?.visibility = if (h) View.GONE else View.VISIBLE
    }

    // ---- the ✕ to close it, while dragging ----

    private fun showBin() {
        if (bin != null) return
        val v = compose {
            Box(Modifier.size(BIN_DP.dp), contentAlignment = Alignment.Center) {
                val big = overBin
                Box(
                    Modifier.size(if (big) 64.dp else 52.dp).clip(CircleShape)
                        .background(if (big) Wu.danger else Color(0xCC1A1F26))
                        .border(1.5.dp, Color.White.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Text("✕", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
            }
        }
        val at = overlay(px(BIN_DP), px(BIN_DP), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = px(48)
        }
        bin = v
        runCatching { wm.addView(v, at) }
    }

    private fun hideBin() {
        bin?.let { runCatching { wm.removeView(it) } }
        bin = null
        overBin = false
    }

    private fun nearBin(): Boolean {
        if (bin == null) return false
        val (w, h) = screen()
        val size = px(BUBBLE_DP)
        val bx = w / 2f; val by = h - px(48) - px(BIN_DP) / 2f
        return hypot(bubbleAt.x + size / 2f - bx, bubbleAt.y + size / 2f - by) < px(90)
    }

    // ---- the small window ----

    private fun toggleMini() { closeMenu(); if (open) hideMini() else showMini() }

    @SuppressLint("SetJavaScriptEnabled")
    private fun webView(): WebView = web ?: WebView(this).also { v ->
        web = v
        v.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            userAgentString = userAgentString.replace("; wv", "")
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(v, true)
        v.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (ClaudeBubble.allowedHost(u.scheme, u.host)) return false
                // Another site: in the phone's browser, the bubble keeps the conversation.
                if (u.scheme == "https" || u.scheme == "http") outside(Intent(Intent.ACTION_VIEW, u))
                return true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                val u = url?.let(Uri::parse) ?: return
                if (ClaudeBubble.worthKeeping(u.scheme, u.host)) prefs.edit().putString("url", url).apply()
            }
        }
        v.loadUrl(prefs.getString("url", null) ?: ClaudeBubble.HOME)
    }

    private fun showMini() {
        if (open) return
        val (w, h) = screen()
        miniAt = overlay(w - px(16), (h * 0.62f).toInt(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = px(10)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        val frame = mini ?: MiniFrame(this).also { f ->
            mini = f
            owned(f)
            f.onBack = { val v = web; if (v != null && v.canGoBack()) v.goBack() else hideMini() }
            f.onOutside = { focus(false) }
            f.onInside = { focus(true) }
            f.addView(compose { MiniWindow() })
        }
        runCatching { wm.addView(frame, miniAt) }
        open = true
        // Opened: Claude's messages are being read.
        ClaudeBubble.unread(NotificationStore.items).forEach { NotificationStore.dismiss(it.key) }
    }

    private fun hideMini() {
        if (!open) return
        mini?.let { runCatching { wm.removeView(it) } }
        open = false
        CookieManager.getInstance().flush()
    }

    /** The keyboard to the small window (a touch inside), or back to the app below (a touch outside). */
    private fun focus(take: Boolean) {
        val f = mini ?: return
        val flag = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val had = miniAt.flags and flag == 0
        if (had == take) return
        miniAt.flags = if (take) miniAt.flags and flag.inv() else miniAt.flags or flag
        runCatching { wm.updateViewLayout(f, miniAt) }
    }

    @Composable
    private fun MiniWindow() {
        val shape = RoundedCornerShape(22.dp)
        Column(
            Modifier.fillMaxSize().clip(shape).background(Wu.bg.copy(alpha = 0.98f))
                .border(1.dp, Color(0xFF2A8F6C), shape),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp)) { WaterBubble(0, false) }
                Spacer(Modifier.width(8.dp))
                Text("Claude", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                HeadButton("Ouvrir en grand") { openFull() }
                HeadButton("Réduire") { hideMini() }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Wu.line))
            AndroidView({ webView().also { (it.parent as? ViewGroup)?.removeView(it) } }, Modifier.fillMaxSize())
        }
    }

    @Composable
    private fun HeadButton(label: String, onClick: () -> Unit) {
        Text(label, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp))
    }

    /** The Claude app if it is there, else the conversation in the browser. */
    private fun openFull() {
        hideMini(); closeMenu()
        val app = packageManager.getLaunchIntentForPackage(ClaudeBubble.PKG)
        outside(app ?: Intent(Intent.ACTION_VIEW, Uri.parse(prefs.getString("url", null) ?: ClaudeBubble.HOME)))
    }

    private fun outside(i: Intent) {
        runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Toast.makeText(this, "Impossible d'ouvrir", Toast.LENGTH_SHORT).show() }
    }

    // ---- the menu (held down) ----

    private fun openMenu() {
        if (menuView != null) return
        val (w, _) = screen()
        val size = px(BUBBLE_DP)
        val width = px(MENU_DP)
        val left = bubbleAt.x + size / 2 < w / 2
        val at = overlay(width, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (left) bubbleAt.x else (bubbleAt.x + size - width)
            y = bubbleAt.y + size + px(6)
        }
        val frame = OutsideFrame(this).also { f ->
            owned(f)
            f.onOutside = { closeMenu() }
            f.addView(compose { Menu() })
        }
        menuView = frame
        runCatching { wm.addView(frame, at) }
    }

    private fun closeMenu() {
        menuView?.let { runCatching { wm.removeView(it) } }
        menuView = null
    }

    @Composable
    private fun Menu() {
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier.width(MENU_DP.dp).clip(shape).background(Wu.elev1).border(1.dp, Wu.line, shape).padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Item(if (open) "Réduire la conversation" else "Ouvrir la conversation") { toggleMini() }
            Item("Ouvrir en grand") { openFull() }
            if (unread > 0) Item("Marquer comme lu") {
                closeMenu(); ClaudeBubble.unread(NotificationStore.items).forEach { NotificationStore.dismiss(it.key) }
            }
            Item("Changer de côté") { closeMenu(); otherSide() }
            Item("Fermer la bulle", Wu.danger) { closeMenu(); setHidden(true) }
            Text("Glisse-la pour la déplacer, ou sur ✕ pour la fermer. Pour de bon : Réglages › Bulle Claude.",
                color = Wu.muted, fontFamily = Fonts.body, fontSize = 11.sp, lineHeight = 14.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
        }
    }

    @Composable
    private fun Item(label: String, color: Color = Wu.text, onClick: () -> Unit) {
        Text(label, color = color, fontFamily = Fonts.body, fontWeight = FontWeight.Medium, fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp))
    }

    private fun otherSide() {
        val size = px(BUBBLE_DP)
        val (w, _) = screen()
        bubbleAt.x = if (bubbleAt.x + size / 2 < w / 2) w - size - px(6) else px(6)
        bubble?.let { runCatching { wm.updateViewLayout(it, bubbleAt) } }
        prefs.edit().putInt("x", bubbleAt.x).putInt("y", bubbleAt.y).apply()
    }

    // ---- helpers ----

    private fun compose(content: @Composable () -> Unit) = ComposeView(this).apply {
        owned(this)
        setContent(content)
    }

    /**
     * Compose looks for its owners from the window's root view, not from
     * the ComposeView itself: every root (bubble, small window, menu) gets them.
     */
    private fun owned(v: View) {
        v.setViewTreeLifecycleOwner(owner)
        v.setViewTreeSavedStateRegistryOwner(owner)
    }

    private fun overlay(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT,
    )

    private fun screen(): Pair<Int, Int> {
        val m = resources.displayMetrics
        return m.widthPixels to m.heightPixels
    }

    private fun px(dp: Int) = (dp * resources.displayMetrics.density).toInt()

    private fun notification(): Notification {
        val m = getSystemService(NotificationManager::class.java)
        // Discreet on Android's side (no icon at the top, nothing on the lock screen).
        if (m?.getNotificationChannel(CHANNEL) == null) {
            m?.createNotificationChannel(NotificationChannel(CHANNEL, "Bulle Claude", NotificationManager.IMPORTANCE_MIN).apply {
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(false)
            })
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Bulle Claude")
            .setContentText("Prête par-dessus tes applis")
            .setOngoing(true)
            .build()
    }

    companion object {
        const val SHOW = "app.wuos.bubble.SHOW"
        private const val CHANNEL = "claude_bubble_wuos"
        private const val NOTE = 47
        private const val BUBBLE_DP = 60
        private const val BIN_DP = 88
        private const val MENU_DP = 230
    }
}

/** The green water bubble, Claude's spark inside, the red dot with the count when Claude wrote. */
@Composable
private fun WaterBubble(unread: Int, open: Boolean) {
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().padding(3.dp)) { water(open) }
        if (unread > 0) Box(
            Modifier.align(Alignment.TopEnd).size(18.dp).clip(CircleShape).background(Color(0xFFFF5A6E))
                .border(2.dp, Color(0xFF0D1117), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text(if (unread > 9) "9+" else "$unread", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
    }
}

private fun DrawScope.water(open: Boolean) {
    val r = size.minDimension / 2
    // A soft shadow, the green body (darker at its foot), the light through it.
    drawCircle(Color.Black.copy(alpha = 0.28f), r, center + Offset(0f, r * 0.10f))
    drawCircle(Brush.radialGradient(listOf(Color(0xFF5BE6AE), Color(0xFF1F9E74), Color(0xFF14684D)), center + Offset(0f, r * 0.1f), r * 1.1f), r, center)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.75f), Color.Transparent), center + Offset(-r * 0.36f, -r * 0.44f), r * 0.36f), r * 0.36f, center + Offset(-r * 0.36f, -r * 0.44f))
    drawCircle(Color.White.copy(alpha = if (open) 0.55f else 0.25f), r, center, style = androidx.compose.ui.graphics.drawscope.Stroke(r * 0.05f))
    // Claude's spark.
    val s = r * 0.5f
    val p = Path().apply {
        moveTo(center.x, center.y - s)
        quadraticTo(center.x + s * 0.12f, center.y - s * 0.12f, center.x + s, center.y)
        quadraticTo(center.x + s * 0.12f, center.y + s * 0.12f, center.x, center.y + s)
        quadraticTo(center.x - s * 0.12f, center.y + s * 0.12f, center.x - s, center.y)
        quadraticTo(center.x - s * 0.12f, center.y - s * 0.12f, center.x, center.y - s)
        close()
    }
    drawPath(p, Color(0xFFEAFFF6))
}

/** The window frame of the small window: back, and a touch inside or outside. */
private class MiniFrame(context: Context) : OutsideFrame(context) {
    var onBack: () -> Unit = {}
    var onInside: () -> Unit = {}

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) onBack()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) onInside()
        return super.dispatchTouchEvent(ev)
    }
}

/** A window frame told of a touch outside it (FLAG_WATCH_OUTSIDE_TOUCH). */
private open class OutsideFrame(context: Context) : FrameLayout(context) {
    var onOutside: () -> Unit = {}

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) { onOutside(); return true }
        return super.dispatchTouchEvent(ev)
    }
}

/** What Compose needs to live in a window of its own, outside an activity. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private var started = false
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    fun start() {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
        started = true
    }

    fun stop() { if (started) registry.currentState = Lifecycle.State.DESTROYED }
}
