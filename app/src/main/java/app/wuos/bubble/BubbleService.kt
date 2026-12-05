package app.wuos.bubble

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.wuos.R
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import app.wuos.system.Safety
import app.wuos.ui.applyLook
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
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
    private val prefs by lazy { getSharedPreferences("claude_bubble", Context.MODE_PRIVATE) }

    private var bubble: BubbleFrame? = null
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

    private val news = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { received(intent.getIntExtra(ClaudeBubble.COUNT, 0)) }
    }
    private var listening = false

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        // Android wants the notification within seconds of the start, whatever comes next.
        val shown = foreground()
        // Switched off (a crash of the bubble or of WuOS), or no permission: nothing shows.
        if (!shown || !android.provider.Settings.canDrawOverlays(this) || Safety.bubblePaused(this)) { stopSelf(); return }
        // WuOS's theme and fonts, read here: the bubble lives in a process of its own.
        runCatching { applyLook(JsonStore(this, "prefs.json", Prefs.serializer()).load() ?: Prefs()) }
        owner.start()
        if (!addBubble()) { stopSelf(); return }
        runCatching {
            ContextCompat.registerReceiver(this, news, IntentFilter(ClaudeBubble.UNREAD), ContextCompat.RECEIVER_NOT_EXPORTED)
            listening = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Each start by WuOS (startForegroundService) wants its notification again.
        foreground()
        if (bubble == null) return START_NOT_STICKY
        intent?.takeIf { it.hasExtra(ClaudeBubble.COUNT) }?.let { received(it.getIntExtra(ClaudeBubble.COUNT, 0)) }
        if (intent?.action == SHOW && hidden) setHidden(false)
        if (intent?.action == SIGNED_IN) signedIn(intent.getBooleanExtra(OK, false))
        return START_STICKY
    }

    private fun foreground(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTE, notification())
    }.isSuccess

    /** A new message from Claude brings a closed bubble back. */
    private fun received(n: Int) {
        if (n > unread && hidden) setHidden(false)
        unread = n
    }

    override fun onDestroy() {
        if (listening) runCatching { unregisterReceiver(news) }
        closeMenu()
        hideBin()
        mini?.let { if (it.isAttachedToWindow) runCatching { wm.removeView(it) } }
        bubble?.let { if (it.isAttachedToWindow) runCatching { wm.removeView(it) } }
        runCatching { CookieManager.getInstance().flush() }
        runCatching { web?.destroy() }
        owner.stop()
        super.onDestroy()
    }

    // ---- the bubble ----

    /** The bubble's window; false if Android refuses it (permission taken back meanwhile). */
    private fun addBubble(): Boolean {
        val size = px(BUBBLE_DP)
        val (w, h) = screen()
        bubbleAt = overlay(size, size, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", w - size - px(6)).coerceIn(0, (w - size).coerceAtLeast(0))
            y = prefs.getInt("y", (h * 0.4f).toInt()).coerceIn(0, (h - size).coerceAtLeast(0))
        }
        // The touches are read by the frame, in screen coordinates (the window moves under the finger).
        val frame = BubbleFrame(this).also { f ->
            owned(f)
            f.onTap = { toggleMini() }
            f.onLong = { openMenu() }
            f.onDragStart = { closeMenu(); showBin() }
            f.onDrag = { dx, dy -> moveBy(dx, dy) }
            f.onDrop = { dropped() }
            f.addView(compose { WaterBubble(unread, open) })
        }
        bubble = frame
        return runCatching { wm.addView(frame, bubbleAt) }.isSuccess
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
        val v = bubble ?: return
        // Closed, its window goes altogether: nothing over the other apps, so Android's
        // « WuOS se superpose aux autres applis » goes too; it comes back with the bubble.
        if (h) { if (v.isAttachedToWindow) runCatching { wm.removeView(v) } }
        else if (!v.isAttachedToWindow && v.parent == null) runCatching { wm.addView(v, bubbleAt) }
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
        bin?.let { if (it.isAttachedToWindow) runCatching { wm.removeView(it) } }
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

    /** claude.ai's page, made once and kept while the bubble lives; null if Android's WebView is missing or updating. */
    private var webBroken by mutableStateOf(false)

    @SuppressLint("SetJavaScriptEnabled")
    private fun webView(): WebView? = web ?: runCatching { makeWeb() }.onFailure { webBroken = true }.getOrNull()

    @SuppressLint("SetJavaScriptEnabled")
    private fun makeWeb(): WebView = WebView(this).also { v ->
        web = v
        v.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
        }
        AsChrome.apply(v.settings)
        CookieManager.getInstance().setAcceptThirdPartyCookies(v, true)
        v.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (request.isForMainFrame && ClaudeBubble.signIn(u.scheme, u.host, u.path)) { toSignIn(u); return true }
                if (ClaudeBubble.allowedHost(u.scheme, u.host)) return false
                // Another site: in the phone's browser, the bubble keeps the conversation.
                if (u.scheme == "https" || u.scheme == "http") outside(Intent(Intent.ACTION_VIEW, u))
                return true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                val u = url?.let(Uri::parse) ?: return
                if (ClaudeBubble.signIn(u.scheme, u.host, u.path)) return
                if (ClaudeBubble.worthKeeping(u.scheme, u.host)) prefs.edit().putString("url", url).apply()
            }

            // claude.ai moves inside its own page too (no new load): its sign-in page is caught here.
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                val u = url?.let(Uri::parse) ?: return
                if (ClaudeBubble.signIn(u.scheme, u.host, u.path)) toSignIn(u)
            }

            // The page's own process died (memory, a WebView update): without this, the bubble would go with it.
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                if (web === view) web = null
                runCatching { (view.parent as? ViewGroup)?.removeView(view); view.destroy() }
                hideMini()
                return true
            }
        }
        v.loadUrl(prefs.getString("url", null) ?: ClaudeBubble.HOME)
    }

    private fun showMini() {
        if (open) return
        // Signing in: its screen comes back to the front (never the sign-in over the apps).
        if (signingIn) { outside(signInIntent()); return }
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
        if (runCatching { wm.addView(frame, miniAt) }.isFailure) return
        open = true
        runCatching { web?.onResume() }
        if (reloadOnOpen) {
            reloadOnOpen = false
            web?.loadUrl(prefs.getString("url", null) ?: ClaudeBubble.HOME)
        }
        // Opened: Claude's messages are being read.
        markRead()
    }

    /**
     * Signing in, away from the small window: it steps aside and the sign-in
     * goes on in [SignInActivity], a full screen like any app's (same
     * process, so same cookies). Leaving it to accept Google's prompt or read
     * a code, and coming back, keeps it where it was.
     */
    private var signingIn = false
    /** The page waits to be loaded again until the small window opens (never behind the user's back). */
    private var reloadOnOpen = false
    /** When the sign-in screen last closed signed in. */
    private var signedInAt = 0L
    /** Why the small window shows no conversation (a sign-in that did not hold), or null. */
    private var lost by mutableStateOf<String?>(null)

    private fun toSignIn(u: Uri) {
        later {
            web?.loadUrl("about:blank")
            // Only while the small window is open, i.e. asked for: a page loading on its
            // own (after « Annuler ») never brings the sign-in screen back by itself.
            if (!open) { reloadOnOpen = true; return@later }
            // Just signed in, and claude.ai asks again: no loop. The small window says so.
            if (System.currentTimeMillis() - signedInAt < 30_000) {
                val names = ClaudeBubble.cookieNames(runCatching { CookieManager.getInstance().getCookie("https://claude.ai") }.getOrNull())
                runCatching { app.wuos.dash.Journal.warn(this, "Bulle Claude", "connexion pas gardée ; renvoyée vers ${u.path} ; cookies : ${names.joinToString()}") }
                lost = "La connexion n'a pas été gardée par la bulle. « Réessayer » relance la connexion, « Ouvrir en grand » ouvre Claude." +
                    "\n\n(claude.ai a renvoyé vers ${u.path.orEmpty()} ; cookies vus : ${names.joinToString().ifEmpty { "aucun" }})"
                return@later
            }
            signingIn = true
            hideMini()
            outside(signInIntent().setData(u))
        }
    }

    /** The sign-in screen, told which page the bubble will show (it opens it there first). */
    private fun signInIntent() = Intent(this, SignInActivity::class.java)
        .putExtra(SignInActivity.TARGET, prefs.getString("url", null) ?: ClaudeBubble.HOME)

    /** [SignInActivity] closed: signed in ([ok]), the small window again; cancelled, nothing until the bubble is tapped. */
    private fun signedIn(ok: Boolean) {
        signingIn = false
        if (ok) {
            signedInAt = System.currentTimeMillis()
            lost = null
            reloadOnOpen = false
            web?.loadUrl(prefs.getString("url", null) ?: ClaudeBubble.HOME)
            if (!hidden) showMini()
        } else reloadOnOpen = true
    }

    /** Tells WuOS (its own process holds the notifications): Claude's go. */
    private fun markRead() {
        unread = 0
        runCatching { sendBroadcast(Intent(ClaudeBubble.READ).setPackage(packageName)) }
    }

    private fun hideMini() {
        if (!open) return
        mini?.let { if (it.isAttachedToWindow) runCatching { wm.removeView(it) } }
        open = false
        // Out of sight: claude.ai's page rests (its scripts, timers, connections) until the window opens again.
        // No cookie flush here (it writes to disk on the main thread): the web view saves them on its own, and at the end.
        runCatching { web?.onPause() }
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
                // The same page on a full screen (a cookie banner or a window too big for this one), the bubble's session kept.
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable(onClickLabel = "Plein écran", role = Role.Button) { later { fullScreen() } },
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
                        val w = size.width; val k = w * 0.34f; val st = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                        for ((x, y, dx, dy) in listOf(listOf(0f, 0f, 1f, 1f), listOf(w, 0f, -1f, 1f), listOf(0f, w, 1f, -1f), listOf(w, w, -1f, -1f))) {
                            val p = androidx.compose.ui.graphics.Path().apply { moveTo(x + dx * k, y); lineTo(x, y); lineTo(x, y + dy * k) }
                            drawPath(p, Wu.teal, style = st)
                        }
                    }
                }
                HeadButton("Ouvrir en grand") { openFull() }
                HeadButton("Réduire") { hideMini() }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Wu.line))
            val why = lost
            if (why != null) {
                Column(Modifier.padding(16.dp)) {
                    Text(why, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 20.sp)
                    Row(Modifier.padding(top = 12.dp)) {
                        HeadButton("Réessayer") { lost = null; signedInAt = 0L; web?.loadUrl(ClaudeBubble.LOGIN) }
                    }
                }
                return@Column
            }
            val page = if (webBroken) null else webView()
            if (page == null) {
                Text("claude.ai ne peut pas s'afficher ici pour l'instant. « Ouvrir en grand » ouvre la conversation.",
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(16.dp))
            } else AndroidView({ page.also { (it.parent as? ViewGroup)?.removeView(it) } }, Modifier.fillMaxSize())
        }
    }

    @Composable
    private fun HeadButton(label: String, onClick: () -> Unit) {
        Text(label, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { later(onClick) }.padding(horizontal = 10.dp, vertical = 8.dp))
    }

    /** The bubble's page on WuOS's full screen (same session); back in the bubble once closed. */
    private fun fullScreen() {
        signingIn = true
        hideMini()
        outside(signInIntent().putExtra(SignInActivity.PAGE, true))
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
        val (w, h) = screen()
        val size = px(BUBBLE_DP)
        val width = px(MENU_DP)
        val left = bubbleAt.x + size / 2 < w / 2
        // Below the bubble, or above it when there is no room below (its height, roughly).
        val below = bubbleAt.y + size + px(6) + px(MENU_HEIGHT_DP) < h
        val at = overlay(width, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (left) bubbleAt.x else (bubbleAt.x + size - width)
            y = if (below) bubbleAt.y + size + px(6) else (bubbleAt.y - px(6) - px(MENU_HEIGHT_DP)).coerceAtLeast(0)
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
        menuView?.let { if (it.isAttachedToWindow) runCatching { wm.removeView(it) } }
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
                closeMenu(); markRead()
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
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { later(onClick) }.padding(horizontal = 14.dp, vertical = 11.dp))
    }

    /**
     * After the touch is over: these actions close the very window that was
     * touched, which must not go while Compose is still handling the touch.
     */
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private fun later(action: () -> Unit) { main.post { runCatching(action) } }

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
        const val SIGNED_IN = "app.wuos.bubble.SIGNED_IN"
        const val OK = "ok"
        const val CHANNEL = "claude_bubble_wuos"
        private const val NOTE = 47
        private const val BUBBLE_DP = 60
        private const val BIN_DP = 88
        private const val MENU_DP = 230
        private const val MENU_HEIGHT_DP = 300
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

/**
 * The bubble's frame: it reads every touch itself, in screen coordinates
 * (the window follows the finger, so its own coordinates would slip):
 * a tap, a hold (the menu), or a drag past the touch slop.
 */
private class BubbleFrame(context: Context) : FrameLayout(context) {
    var onTap: () -> Unit = {}
    var onLong: () -> Unit = {}
    var onDragStart: () -> Unit = {}
    var onDrag: (Float, Float) -> Unit = { _, _ -> }
    var onDrop: () -> Unit = {}

    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private val holdMs = android.view.ViewConfiguration.getLongPressTimeout().toLong()
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var held = false
    private val hold = Runnable { if (!dragging) { held = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onLong() } }

    override fun onInterceptTouchEvent(ev: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX; downY = ev.rawY; lastX = downX; lastY = downY
                dragging = false; held = false
                postDelayed(hold, holdMs)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && !held && hypot(ev.rawX - downX, ev.rawY - downY) > slop) {
                    dragging = true
                    removeCallbacks(hold)
                    onDragStart()
                }
                if (dragging) {
                    onDrag(ev.rawX - lastX, ev.rawY - lastY)
                    lastX = ev.rawX; lastY = ev.rawY
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(hold)
                when {
                    dragging -> onDrop()
                    !held -> onTap()
                }
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                if (dragging) onDrop()
                dragging = false
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hold)
        super.onDetachedFromWindow()
    }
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
