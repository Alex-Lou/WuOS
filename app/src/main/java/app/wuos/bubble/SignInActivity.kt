package app.wuos.bubble

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebChromeClient
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import app.wuos.ui.applyLook

/**
 * Signing in to Claude, on a full screen like any app's: in the bubble's
 * process (same cookies as its small window), never over the other apps.
 * Google's « Est-ce bien vous ? » or the code it sends: one leaves this
 * screen to answer, comes back, and it is where it was. Back on a claude.ai
 * page, it closes and the bubble's small window opens, signed in.
 */
class SignInActivity : ComponentActivity() {
    private var web: WebView? = null
    private var ended = false
    /** Google's sign-in window (window.open): shown over the page, which waits for its answer. */
    private var popup by mutableStateOf<WebView?>(null)
    private var loading by mutableIntStateOf(0)
    private var host by mutableStateOf("")
    private var failed by mutableStateOf(false)
    /** What the page itself says went wrong (its first errors, an HTTP status): shown, and kept in WuOS's journal. */
    private var problem by mutableStateOf<String?>(null)
    private var problems = 0
    /** Diagnostic: what the page did that does not show (sites blocked, its messages, what it holds); newest last. */
    private val seen = mutableStateListOf<String>()
    private var showSeen by mutableStateOf(false)
    /** Android's web engine and its version: an old one cannot run claude.ai (a blank page). */
    private val engine: String by lazy {
        runCatching { WebView.getCurrentWebViewPackage()?.let { "${it.packageName.substringAfterLast('.')} ${it.versionName}" } }.getOrNull() ?: "inconnu"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        runCatching { applyLook(JsonStore(this, "prefs.json", Prefs.serializer()).load() ?: Prefs()) }
        val page = runCatching { makeWeb(if (pageMode) target else ClaudeBubble.signInStart(intent?.data)) }.getOrNull()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val p = popup
                if (p != null) { if (p.canGoBack()) p.goBack() else closePopup(p); return }
                val v = web
                if (v != null && v.canGoBack()) v.goBack() else end(pageMode)
            }
        })
        setContent {
            Column(Modifier.fillMaxSize().background(Wu.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (pageMode) "Claude" else "Connexion à Claude", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                    Text(if (pageMode) "Revenir à la bulle" else "Annuler", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { end(pageMode) }.padding(horizontal = 12.dp, vertical = 10.dp))
                }
                Text(
                    if (pageMode) "La page de la bulle, en grand : ce que tu acceptes ici (les cookies…) vaut aussi pour la bulle."
                    else "Google te demande de valider ou t'envoie un code ? Va le voir, puis reviens ici : rien n'est perdu.",
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp))
                // Where it is and how far it loaded: a white page is never silent.
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (loading in 1..99) "$host · chargement $loading %" else host, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text("Recharger", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { failed = false; problem = null; (popup ?: web)?.reload() }.padding(horizontal = 10.dp, vertical = 6.dp))
                }
                // The engine, and the page's own errors: a blank page says why.
                Text(
                    "Moteur web : $engine" + (problem?.let { "\nErreur de la page : $it" } ?: ""),
                    color = if (problem != null) Wu.text2 else Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp))
                // Diagnostic: blocked sites, the page's messages, what it holds.
                if (seen.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (showSeen) "Masquer le diagnostic" else "Voir le diagnostic (${seen.size})", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(50)).clickable(role = Role.Button) { showSeen = !showSeen }.padding(horizontal = 10.dp, vertical = 6.dp))
                        // All of it at once, to paste where it helps (no cookie, nothing of the conversation in it).
                        Text("Copier", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { copySeen() }.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                    if (showSeen) Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 6.dp)) {
                        seen.forEach { Text(it, color = Wu.text2, fontFamily = Fonts.body, fontSize = 11.sp, lineHeight = 14.sp, modifier = Modifier.padding(bottom = 3.dp)) }
                    }
                }
                Box(Modifier.fillMaxWidth().height(2.dp).background(Wu.line)) {
                    if (loading in 1..99) Box(Modifier.fillMaxWidth(loading / 100f).height(2.dp).background(Wu.teal))
                }
                Box(Modifier.fillMaxSize()) {
                    if (page == null) {
                        Text("La page de connexion ne peut pas s'afficher pour l'instant (WebView d'Android absente ou en cours de mise à jour).",
                            color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(16.dp))
                    } else AndroidView({ page.also { (it.parent as? ViewGroup)?.removeView(it) } }, Modifier.fillMaxSize())
                    popup?.let { p ->
                        Column(Modifier.fillMaxSize().background(Wu.bg)) {
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Fenêtre de connexion", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                Text("Fermer", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { closePopup(p) }.padding(horizontal = 10.dp, vertical = 8.dp))
                            }
                            AndroidView({ p.also { (it.parent as? ViewGroup)?.removeView(it) } }, Modifier.fillMaxSize())
                        }
                    }
                    if (failed) Text("La page ne répond pas. Vérifie la connexion internet, puis « Recharger ».",
                        color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 20.sp,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Wu.elev2).padding(16.dp))
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setUp(v: WebView) {
        v.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Google's sign-in opens a window of its own, then answers the page that opened it.
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
        }
        AsChrome.apply(v.settings)
        CookieManager.getInstance().setAcceptThirdPartyCookies(v, true)
        v.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (ClaudeBubble.allowedHost(u.scheme, u.host)) return false
                note("bloqué (${if (request.isForMainFrame) "page" else "cadre"}) : ${u.scheme}://${u.host}${u.path.orEmpty().take(60)}")
                if (!request.isForMainFrame) return true // a frame inside the page: never opened outside
                if (u.scheme == "https" || u.scheme == "http") {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, u)) }
                        .onFailure { Toast.makeText(this@SignInActivity, "Impossible d'ouvrir", Toast.LENGTH_SHORT).show() }
                }
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                failed = false
                host = url?.let(Uri::parse)?.host.orEmpty()
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (view === web) { check(url); probe(view, 0) }
            }

            // claude.ai moves inside its own page too (no new load).
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) { if (view === web) check(url) }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) { failed = true; tell("chargement : ${error.description} (${error.errorCode})") }
                else note("échec : ${request.url.host}${request.url.path.orEmpty().take(60)} — ${error.description}")
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                if (request.isForMainFrame) tell("HTTP ${response.statusCode} sur ${request.url.host}${request.url.path}")
                else note("HTTP ${response.statusCode} : ${request.url.host}${request.url.path.orEmpty().take(60)}")
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                if (popup === view) popup = null
                if (web === view) web = null
                runCatching { (view.parent as? ViewGroup)?.removeView(view); view.destroy() }
                if (web == null) end(false)
                return true
            }
        }
        v.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) { loading = newProgress }

            // The page's own errors (a script that fails leaves it blank).
            override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                if (message.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) tell(message.message().take(180))
                note("console ${message.messageLevel().name.take(4).lowercase()} : ${message.message().take(160)}")
                return false
            }

            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
                popup?.let { closePopup(it) }
                val p = runCatching { WebView(this@SignInActivity).also { setUp(it) } }.getOrNull() ?: return false
                popup = p
                (resultMsg.obj as? WebView.WebViewTransport)?.webView = p
                resultMsg.sendToTarget()
                return true
            }

            // The sign-in window closes itself once it has answered.
            override fun onCloseWindow(window: WebView) { if (window === popup) closePopup(window) }
        }
    }

    private fun makeWeb(start: Uri): WebView = WebView(this).also { v ->
        web = v
        setUp(v)
        v.loadUrl(start.toString())
    }

    private fun closePopup(p: WebView) {
        if (popup === p) popup = null
        runCatching { (p.parent as? ViewGroup)?.removeView(p); p.destroy() }
    }

    private var told = false
    /** The try of the bubble's page after 8 s, taken back if the screen goes first. */
    private var retry: Runnable? = null

    /** The page the bubble will show (its last conversation, or Claude Code). */
    private val target: Uri by lazy {
        intent?.getStringExtra(TARGET)?.let(Uri::parse)?.takeIf { ClaudeBubble.signedIn(it.scheme, it.host, it.path) }
            ?: Uri.parse(ClaudeBubble.HOME)
    }
    /** Opened from the bubble's « plein écran » button: its page in big, no sign-in to watch. */
    private val pageMode by lazy { intent?.getBooleanExtra(PAGE, false) == true }

    /** Signed in, it seems: the bubble's own page is opened here first, to see that claude.ai keeps it. */
    private var proving = false
    private val confirm = Runnable { if (!ended) { journal("connectée, ${target.path} gardée"); end(true) } }

    /**
     * On a claude.ai page again: closed only once the bubble's own page
     * ([target]) opens here and stays (3 s) without claude.ai asking to sign
     * in again; if it does ask, the screen stays, to finish signing in. What
     * it saw goes to WuOS's journal.
     */
    private fun check(url: String?) {
        if (pageMode) return
        val u = url?.let(Uri::parse) ?: return
        val view = window.decorView
        if (ClaudeBubble.signIn(u.scheme, u.host, u.path)) {
            // Asked to sign in (again): not yet; the screen stays.
            view.removeCallbacks(confirm)
            if (proving) { proving = false; journal("${target.path} redemande la connexion (${u.path})") }
            return
        }
        if (!ClaudeBubble.signedIn(u.scheme, u.host, u.path)) return
        if (!proving) {
            val cookies = runCatching { CookieManager.getInstance().getCookie("https://claude.ai") }.getOrNull()
            if (!ClaudeBubble.hasSession(cookies)) {
                if (!told) {
                    told = true
                    journal("page ${u.path} sans session encore ; cookies : ${ClaudeBubble.cookieNames(cookies).joinToString()}")
                    // Never stuck here: after 8 s on claude.ai, the bubble's page is tried all the same.
                    retry = Runnable { if (!ended && !proving) prove(u) }.also { view.postDelayed(it, 8_000) }
                }
                return
            }
            prove(u)
            return
        }
        // On the bubble's page (or where claude.ai took it), still there in 3 s: kept.
        view.removeCallbacks(confirm)
        view.postDelayed(confirm, 3_000)
    }

    private fun prove(at: Uri) {
        proving = true
        journal("session vue sur ${at.path} ; essai de ${target.path}")
        if (at.path == target.path) { window.decorView.removeCallbacks(confirm); window.decorView.postDelayed(confirm, 3_000) }
        else web?.loadUrl(target.toString())
    }

    /** The first error seen is shown; the first five go to the journal, with the engine's version. */
    private fun tell(what: String) {
        if (problem == null) problem = what
        if (problems++ < 5) journal("page en erreur ($engine) : $what")
    }

    /** One line of the diagnostic (the same line twice is kept once); the first 25 also go to WuOS's journal. */
    private fun note(line: String) {
        if (line in seen || seen.size >= 80) return
        seen += line
        if (seen.size <= 25) journal("diagnostic : $line")
    }

    /**
     * What the page really holds, read 3 s and 10 s after it finished
     * loading: its address, title, how much text and how many elements, the
     * frames inside it (their sites only), and whether it looks like a
     * robot check. Nothing from the conversation, no cookie.
     */
    private fun probe(view: WebView, n: Int) {
        if (n > 1) return
        view.postDelayed({
            if (ended || view !== web) return@postDelayed
            runCatching {
                view.evaluateJavascript(PROBE) { r -> note("sonde ${if (n == 0) "3 s" else "10 s"} : ${r?.trim('"')?.replace("\\\"", "\"")?.take(700)}") }
            }
            probe(view, n + 1)
        }, if (n == 0) 3_000 else 7_000)
    }

    /** The diagnostic, the engine and the user agent it shows, in the clipboard. */
    private fun copySeen() {
        val agent = web?.settings?.userAgentString.orEmpty()
        val text = (listOf("Moteur web : $engine", "Agent : $agent") + seen).joinToString("\n")
        runCatching {
            (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Diagnostic de la bulle", text))
            Toast.makeText(this, "Diagnostic copié", Toast.LENGTH_SHORT).show()
        }
    }

    private fun journal(text: String) = runCatching { app.wuos.dash.Journal.info(this, "Bulle Claude", text) }

    /** Closes, and tells the bubble (signed in or not): its small window takes over. */
    private fun end(ok: Boolean) {
        if (ended) return
        ended = true
        runCatching { CookieManager.getInstance().flush() }
        if (ok && !pageMode) Toast.makeText(this, "Connecté à Claude", Toast.LENGTH_SHORT).show()
        runCatching { startService(Intent(this, BubbleService::class.java).setAction(BubbleService.SIGNED_IN).putExtra(BubbleService.OK, ok)) }
        finish()
    }

    override fun onDestroy() {
        window.decorView.removeCallbacks(confirm)
        retry?.let { window.decorView.removeCallbacks(it) }
        // Left another way (swiped from the recent apps): the bubble is told all the same.
        if (!ended && isFinishing) end(pageMode)
        popup?.let { closePopup(it) }
        runCatching { web?.destroy() }
        web = null
        super.onDestroy()
    }

    companion object {
        /** Read in the page: no text of it, only its shape. */
        private const val PROBE = """(function(){try{var d=document,b=d.body,w=window;var fr=[].slice.call(d.querySelectorAll('iframe')).map(function(f){try{return new URL(f.src,location.href).host}catch(e){return '?'}});var h=d.documentElement.outerHTML;var m=h.match(/challenge|cf-chl|turnstile|captcha/i);var r0=function(e){if(!e)return '-';var r=e.getBoundingClientRect(),c=getComputedStyle(e);return e.tagName.toLowerCase()+' '+Math.round(r.x)+','+Math.round(r.y)+' '+Math.round(r.width)+'x'+Math.round(r.height)+' op '+c.opacity+' '+c.visibility+' '+c.display};var vis=0,first=null;[].forEach.call(d.querySelectorAll('body *'),function(e){var t=false;for(var n=e.firstChild;n;n=n.nextSibling)if(n.nodeType==3&&n.nodeValue.trim())t=true;if(!t)return;var r=e.getBoundingClientRect();if(r.width>0&&r.height>0&&r.bottom>0&&r.right>0&&r.top<w.innerHeight&&r.left<w.innerWidth){vis++;if(!first)first=e}});return 'adresse '+location.pathname+' · titre '+(d.title||'-').slice(0,30)+' · état '+d.readyState+' · texte '+(b?b.innerText.length:0)+' car. · éléments '+d.getElementsByTagName('*').length+' · cadres ['+fr.join(', ')+'] · robot '+(m?m[0]:'non')+' · vue '+w.innerWidth+'x'+w.innerHeight+' (doc '+d.documentElement.clientWidth+'x'+d.documentElement.clientHeight+', page '+(b?b.scrollHeight:0)+' haut) · sombre '+w.matchMedia('(prefers-color-scheme: dark)').matches+' · fond '+(b?getComputedStyle(b).backgroundColor:'-')+' · racine '+r0(b&&b.firstElementChild)+' · main '+r0(d.querySelector('main'))+' · textes visibles '+vis+(first?' (1er : '+r0(first)+' couleur '+getComputedStyle(first).color+')':'')}catch(e){return 'erreur '+e}})()"""
        /** The page the bubble will show: proved here before closing. */
        const val TARGET = "target"
        /** Just the bubble's page, on a full screen (see [pageMode]). */
        const val PAGE = "page"
    }
}
