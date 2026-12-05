package app.wuos.apps

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import app.wuos.dash.Journal
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import app.wuos.ui.WuTheme
import app.wuos.ui.applyLook
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/**
 * « Mettre à jour » in one of our apps: the app asks WuOS (action
 * app.wuos.action.UPDATE_APP, extra "package"), WuOS downloads that app's
 * newest APK (our server, else its own GitHub releases) and hands it to Android, which
 * asks « Mettre à jour ? ». Only the apps of [Family], only from their
 * repository: the caller chooses nothing else. A small card over the app,
 * in a task of its own (Android closes the app to replace it): it stays until
 * Android has finished, then opens the app again.
 */
class UpdateActivity : ComponentActivity() {
    private var status by mutableStateOf("")
    private var percent by mutableIntStateOf(-1)
    private var needsAllow by mutableStateOf(false)
    private var job: Job? = null
    private var app: FamilyApp? = null
    /** Handed to Android: wait for its answer, never start again by itself. */
    private var installing = false

    /** Android's window, the phone's scan, then the install: said on the card as they come. */
    private val steps = InstallSteps()

    private fun said() = "${steps.text()}\nL'app se rouvrira toute seule."

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!installing) return
        steps.focus(hasFocus)
        status = said()
    }

    /** Android's answer: installed, the app opens again; else the card says so. */
    private val done: (String, Boolean) -> Unit = { pkg, ok ->
        if (pkg == app?.pkg) runOnUiThread {
            if (ok) {
                // The phone's scan (« Sauter ») may still come: the app opens once this card has stayed in front, alone, a moment.
                steps.installed()
                status = said()
                lifecycleScope.launch {
                    val start = System.currentTimeMillis()
                    var calm = 0L
                    while (calm < CALM_MS && System.currentTimeMillis() - start < SCAN_MAX_MS) {
                        kotlinx.coroutines.delay(250)
                        calm = if (hasWindowFocus()) calm + 250 else 0L
                    }
                    installing = false
                    steps.finished()
                    Journal.info(this@UpdateActivity, "Mise à jour", "$pkg étapes : ${steps.timeline()}")
                    Installed.launch(this@UpdateActivity, pkg)
                    finish()
                }
            } else {
                installing = false
                percent = -1
                status = "Pas installé. Tu peux réessayer depuis l'app."
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLook(JsonStore(this, "prefs.json", Prefs.serializer()).load() ?: Prefs())
        val pkg = intent.getStringExtra(EXTRA_PACKAGE)
        app = Family.apps.firstOrNull { it.pkg == pkg }
        if (app == null) {
            finish()
            return
        }
        Installer.onDone += done
        setContent { WuTheme { Card() } }
    }

    override fun onDestroy() {
        Installer.onDone -= done
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        // Back from Android's page « installer des apps »: carry on.
        if (job?.isActive != true && app != null && percent < 0 && !installing) start()
    }

    private fun start() {
        val app = app ?: return
        if (!Installer.allowed(this)) {
            needsAllow = true
            status = "Autorise WuOS à installer des applications (une seule fois), puis reviens ici."
            return
        }
        needsAllow = false
        job = lifecycleScope.launch {
            status = "Recherche de la dernière version…"
            val entry = Catalog.fetch(this@UpdateActivity)?.let { Catalog.merge(Family.apps, it) }?.firstOrNull { it.pkg == app.pkg } ?: app
            val tag = entry.tag
            val release = if (tag == null) null else Catalog.latestRelease(this@UpdateActivity, entry.name, entry.repo, tag, entry.asset)
            if (release == null) {
                status = "Impossible de trouver la dernière version pour l'instant. Réessaie dans un moment."
                return@launch
            }
            percent = 0
            status = "Téléchargement…"
            val file = File(cacheDir, "apk/${app.pkg}.apk")
            val ok = Installer.download(release.apkUrl, file) { p -> lifecycleScope.launch { percent = p.coerceAtMost(99) } }
            if (!ok) {
                percent = -1
                status = "Téléchargement impossible : vérifie la connexion et réessaie."
                return@launch
            }
            if (!Installer.matches(file, release.sha256, release.size)) {
                file.delete()
                percent = -1
                status = "Fichier refusé : il ne correspond pas à la version annoncée. Réessaie dans un moment."
                return@launch
            }
            percent = 100
            steps.asked()
            status = said()
            installing = true
            runCatching { Installer.install(this@UpdateActivity, app.pkg, file) }
                .onFailure { installing = false; percent = -1; status = "Installation impossible." }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Card() {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(enabled = false) {}, contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.navigationBarsPadding().padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Wu.elev1).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Mise à jour de ${app?.name.orEmpty()}", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(status, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
                if (percent in 0..100) LinearProgressIndicator(
                    progress = { percent / 100f }, color = Wu.teal, trackColor = Wu.elev2,
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (needsAllow) Button("Autoriser", Modifier.weight(1f), main = true) { Installed.start(this@UpdateActivity, Installer.allowIntent(this@UpdateActivity)) }
                    Button("Annuler", Modifier.weight(1f)) { job?.cancel(); finish() }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Button(text: String, modifier: Modifier, main: Boolean = false, onClick: () -> Unit) {
        Box(
            modifier.clip(RoundedCornerShape(14.dp)).background(if (main) Wu.teal else Wu.elev2).clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) { Text(text, color = if (main) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
    }

    companion object {
        const val ACTION = "app.wuos.action.UPDATE_APP"
        const val EXTRA_PACKAGE = "package"
        private const val CALM_MS = 4_000L
        private const val SCAN_MAX_MS = 20_000L
    }
}
