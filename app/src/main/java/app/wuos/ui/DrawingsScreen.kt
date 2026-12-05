package app.wuos.ui

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * « Dessins »: the drawings' cloud (Adobe Creative Cloud, where Fresco keeps
 * them) inside WuOS. Adobe gives other apps no way in, so its own site is
 * shown here, and the person signs in there with their own account (Adobe,
 * or « Continuer avec Apple »): the password goes to Adobe or Apple only,
 * never through WuOS's code. What is downloaded comes to WuOS, which keeps
 * it in the phone (Téléchargements/Dessins, seen in Fold-Up).
 *
 * Kept safe: https only, only Adobe's and Apple's sign-in sites inside (any
 * other link is refused), no access to the phone's files from the page.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DrawingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("Dessins") }
    var loading by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf<String?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    fun keep(name: String, mime: String?, read: suspend () -> InputStream?) {
        saving = name
        scope.launch {
            val where = withContext(Dispatchers.IO) { runCatching { read()?.use { Drawings.save(context, name, mime, it) } }.getOrNull() }
            saving = null
            say(if (where != null) "Gardé dans le téléphone : $where" else "Pas gardé : $name n'a pas pu être téléchargé")
        }
    }

    val web = remember {
        WebView(context).apply {
            settings.apply {
                javaScriptEnabled = true // Adobe's site needs it
                domStorageEnabled = true
                allowFileAccess = false // the page never reaches the phone's files
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                setSupportMultipleWindows(false) // a « new window » (sign-in) opens here
                javaScriptCanOpenWindowsAutomatically = false
                // Seen as the phone's browser (« wv » makes some sign-ins refuse).
                userAgentString = userAgentString.replace("; wv", "")
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) // Apple's sign-in, back to Adobe
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url
                    if (Drawings.allowed(url)) return false
                    say("Lien refusé : ${url.host ?: url.scheme} n'est pas Adobe ni Apple")
                    return true
                }
                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { loading++ }
                override fun onPageFinished(view: WebView, url: String?) {
                    loading = (loading - 1).coerceAtLeast(0)
                    title = view.title?.takeIf { it.isNotBlank() && !it.startsWith("http") } ?: "Dessins"
                    canGoBack = view.canGoBack()
                }
            }
            // A file made in the page (« blob: »): handed over by the page itself, as text.
            addJavascriptInterface(object {
                @JavascriptInterface
                fun file(name: String, mime: String, dataUrl: String) {
                    val bytes = runCatching { Base64.decode(dataUrl.substringAfter(','), Base64.DEFAULT) }.getOrNull()
                    post { if (bytes == null) say("Pas gardé : fichier illisible") else keep(name, mime) { bytes.inputStream() } }
                }
            }, "WuOS")
            setDownloadListener { url, agent, disposition, mime, _ ->
                val name = URLUtil.guessFileName(url, disposition, mime)
                if (url.startsWith("blob:")) {
                    evaluateJavascript(Drawings.blobScript(url, name, mime.orEmpty()), null)
                } else if (url.startsWith("https://")) {
                    keep(name, mime) { Drawings.download(url, agent) }
                } else say("Téléchargement refusé (pas https)")
            }
            loadUrl(Drawings.START)
        }
    }
    LifecycleResumeEffect(web) { web.onResume(); onPauseOrDispose { web.onPause() } }
    // Left: the page goes from memory (the sign-in stays, in its cookies).
    DisposableEffect(web) { onDispose { CookieManager.getInstance().flush(); web.stopLoading(); web.destroy() } }
    BackHandler { if (web.canGoBack()) web.goBack() else onBack() }

    Column(Modifier.fillMaxSize().background(Wu.bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Round(onClickLabel = "Revenir") { if (web.canGoBack()) web.goBack() else onBack() }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text("Dessins", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(saving?.let { "Je garde $it…" } ?: if (loading > 0) "Chargement…" else title, color = if (saving != null) Wu.teal else Wu.muted,
                    fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Recharger", role = Role.Button) { web.reload() }, contentAlignment = Alignment.Center) {
                if (loading > 0 || saving != null) PawSpinner(20.dp)
                else Icon(Icons.Filled.Refresh, contentDescription = null, tint = Wu.text2, modifier = Modifier.size(20.dp))
            }
        }
        // A thin line of the theme while a page loads.
        Box(Modifier.fillMaxWidth().height(2.dp).background(if (loading > 0) Brush.horizontalGradient(listOf(Wu.teal, Wu.cyan)) else Brush.horizontalGradient(listOf(Wu.line, Wu.line))))
        AndroidView({ web }, Modifier.fillMaxWidth().weight(1f))
    }
}

@Composable
private fun Round(onClickLabel: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(Wu.elev2).border(1.dp, Wu.line, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Wu.text, modifier = Modifier.size(18.dp))
        }
    }
}

/** The rules and the work of « Dessins », apart from its screen (testable without Android's views). */
object Drawings {
    const val START = "https://creativecloud.adobe.com/cc/files"

    /** Sites the page may go to: Adobe's, and Apple's and Google's sign-ins (« Continuer avec… »). */
    private val ALLOWED = listOf("adobe.com", "adobe.io", "adobelogin.com", "adobecc.com", "typekit.net", "apple.com", "icloud.com", "accounts.google.com")

    fun allowedHost(scheme: String?, host: String?): Boolean =
        scheme == "https" && host != null && ALLOWED.any { host == it || host.endsWith(".$it") }

    fun allowed(url: Uri) = allowedHost(url.scheme, url.host)

    /** A page's « blob: » file read by the page and handed to WuOS (the only way out of the page for it). */
    fun blobScript(url: String, name: String, mime: String): String {
        fun js(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'"
        return "fetch(${js(url)}).then(r => r.blob()).then(b => { const f = new FileReader(); " +
            "f.onloadend = () => WuOS.file(${js(name)}, b.type || ${js(mime)}, f.result); f.readAsDataURL(b); });"
    }

    /** Downloads [url] with the page's sign-in (its cookies), on https only, following https redirects. */
    fun download(url: String, agent: String): InputStream? {
        var at = URL(url)
        repeat(5) {
            val c = at.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000; c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", agent)
            CookieManager.getInstance().getCookie(at.toString())?.let { c.setRequestProperty("Cookie", it) }
            when (c.responseCode) {
                in 200..299 -> return c.inputStream
                in 300..399 -> {
                    val next = URL(at, c.getHeaderField("Location") ?: return null)
                    c.disconnect()
                    if (next.protocol != "https") return null
                    at = next
                }
                else -> { c.disconnect(); return null }
            }
        }
        return null
    }

    /** Kept in Téléchargements/Dessins (seen by Fold-Up and the other apps); where, in words. */
    fun save(context: Context, name: String, mime: String?, input: InputStream): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                if (!mime.isNullOrBlank()) put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Dessins")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val r = context.contentResolver
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("no place")
            try {
                r.openOutputStream(uri)?.use { input.copyTo(it) } ?: error("not writable")
                r.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                r.delete(uri, null, null)
                throw e
            }
            return "Téléchargements/Dessins/$name"
        }
        // Older Android: WuOS's own folder on the phone's storage.
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Dessins").apply { mkdirs() }
        File(dir, name).outputStream().use { input.copyTo(it) }
        return "Dessins/$name"
    }
}

/** « Dessins »'s icon, in the theme's colours: a tile, a sheet, a brush stroke. */
@Composable
fun DrawingsIcon(size: Dp) {
    val tile = listOf(Wu.elev3, Wu.elev1)
    val lit = listOf(Wu.teal, Wu.cyan)
    val sheet = Wu.text.copy(alpha = 0.9f)
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 108f
        drawRect(Brush.linearGradient(tile, Offset.Zero, Offset(this.size.width, this.size.height)))
        drawRoundRect(sheet, Offset(24 * u, 22 * u), Size(60 * u, 64 * u), CornerRadius(10 * u))
        val stroke = Path().apply { moveTo(34 * u, 70 * u); cubicTo(44 * u, 40 * u, 58 * u, 76 * u, 74 * u, 38 * u) }
        drawPath(stroke, Brush.linearGradient(lit, Offset(34 * u, 70 * u), Offset(74 * u, 38 * u)), style = Stroke(8 * u, cap = StrokeCap.Round))
    }
}
