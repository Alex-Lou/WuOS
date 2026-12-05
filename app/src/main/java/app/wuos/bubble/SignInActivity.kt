package app.wuos.bubble

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        runCatching { applyLook(JsonStore(this, "prefs.json", Prefs.serializer()).load() ?: Prefs()) }
        val page = runCatching { makeWeb(intent?.data ?: Uri.parse(ClaudeBubble.HOME)) }.getOrNull()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val v = web
                if (v != null && v.canGoBack()) v.goBack() else end(false)
            }
        })
        setContent {
            Column(Modifier.fillMaxSize().background(Wu.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Connexion à Claude", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                    Text("Annuler", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { end(false) }.padding(horizontal = 12.dp, vertical = 10.dp))
                }
                Text("Google te demande de valider ou t'envoie un code ? Va le voir, puis reviens ici : rien n'est perdu.",
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Wu.line))
                if (page == null) {
                    Text("La page de connexion ne peut pas s'afficher pour l'instant (WebView d'Android absente ou en cours de mise à jour).",
                        color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(16.dp))
                } else AndroidView({ page.also { (it.parent as? ViewGroup)?.removeView(it) } }, Modifier.fillMaxSize())
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun makeWeb(start: Uri): WebView = WebView(this).also { v ->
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
                if (u.scheme == "https" || u.scheme == "http") {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, u)) }
                        .onFailure { Toast.makeText(this@SignInActivity, "Impossible d'ouvrir", Toast.LENGTH_SHORT).show() }
                }
                return true
            }

            override fun onPageFinished(view: WebView, url: String?) = check(url)

            // claude.ai moves inside its own page too (no new load).
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = check(url)

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                if (web === view) web = null
                runCatching { (view.parent as? ViewGroup)?.removeView(view); view.destroy() }
                end(false)
                return true
            }
        }
        v.loadUrl(start.toString())
    }

    private fun check(url: String?) {
        val u = url?.let(Uri::parse) ?: return
        if (ClaudeBubble.signedIn(u.scheme, u.host, u.path)) end(true)
    }

    /** Closes, and tells the bubble (signed in or not): its small window takes over. */
    private fun end(ok: Boolean) {
        if (ended) return
        ended = true
        runCatching { CookieManager.getInstance().flush() }
        if (ok) Toast.makeText(this, "Connecté à Claude", Toast.LENGTH_SHORT).show()
        runCatching { startService(Intent(this, BubbleService::class.java).setAction(BubbleService.SIGNED_IN).putExtra(BubbleService.OK, ok)) }
        finish()
    }

    override fun onDestroy() {
        // Left another way (swiped from the recent apps): the bubble is told all the same.
        if (!ended && isFinishing) end(false)
        runCatching { web?.destroy() }
        web = null
        super.onDestroy()
    }
}
