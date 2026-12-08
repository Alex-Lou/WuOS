package app.wuos.apps

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.wuos.dash.Journal
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import app.wuos.ui.AppIcon
import app.wuos.ui.InstallPanel
import app.wuos.ui.WuTheme
import app.wuos.ui.applyLook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * « Mettre à jour » in one of our apps: the app asks WuOS (action
 * app.wuos.action.UPDATE_APP, extra "package"), WuOS downloads that app's
 * newest APK (our server, else its own GitHub releases) and hands it to Android, which
 * asks « Mettre à jour ? ». Only the apps of [Family], only from their
 * repository: the caller chooses nothing else. A small card over the app,
 * in a task of its own (Android closes the app to replace it): it stays until
 * Android has finished, then opens the app again. The card is WuOS's install
 * screen ([InstallPanel]): the same steps as an install from WuOS.
 */
class UpdateActivity : ComponentActivity() {
    /** The card's state: WuOS's install screen ([InstallPanel]), the same as from WuOS. */
    private var flow by mutableStateOf<InstallFlow?>(null)
    /** What Android is at, once handed over (« 1/4 Touche « Installer » »…). */
    private var step by mutableStateOf("")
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
        step = said()
    }

    /** Android's answer: installed, the app opens again; else the card says so. */
    private val done: (String, Boolean) -> Unit = { pkg, ok ->
        if (pkg == app?.pkg) runOnUiThread {
            if (ok) {
                // The phone's scan (« Sauter ») may still come: the app opens once this card has stayed in front, alone, a moment.
                steps.installed()
                step = said()
                lifecycleScope.launch {
                    val start = System.currentTimeMillis()
                    var calm = 0L
                    while (calm < CALM_MS && System.currentTimeMillis() - start < SCAN_MAX_MS) {
                        kotlinx.coroutines.delay(250)
                        calm = if (hasWindowFocus()) calm + 250 else 0L
                    }
                    installing = false
                    steps.finished()
                    flow = flow?.finished(true)
                    Journal.info(this@UpdateActivity, "Mise à jour", "$pkg étapes : ${steps.timeline()}")
                    Installed.launch(this@UpdateActivity, pkg)
                    finish()
                }
            } else {
                installing = false
                flow = flow?.finished(false, Installer.reasons.remove(pkg))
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
        // The first time, or back from Android's page « installer des apps »: carry on.
        val f = flow
        if (job?.isActive != true && app != null && !installing && (f == null || f.phase == InstallFlow.Phase.ALLOW)) start()
    }

    private fun start() {
        val app = app ?: return
        val from = runCatching { packageManager.getPackageInfo(app.pkg, 0).versionName }.getOrNull()
        if (!Installer.allowed(this)) {
            flow = InstallFlow(app.pkg, app.name, from, null).needsAllow()
            return
        }
        flow = InstallFlow(app.pkg, app.name, from, null)
        Installer.reasons.remove(app.pkg) // an old refusal's words, never this one's
        job = lifecycleScope.launch {
            val entry = Catalog.fetch(this@UpdateActivity)?.let { Catalog.merge(Family.apps, it) }?.firstOrNull { it.pkg == app.pkg } ?: app
            val tag = entry.tag
            val release = if (tag == null) null else Catalog.latestRelease(this@UpdateActivity, entry.name, entry.repo, tag, entry.asset)
            if (release == null) {
                flow = flow?.fail("Impossible de trouver la dernière version pour l'instant. Réessaie dans un moment.")
                return@launch
            }
            flow = flow?.copy(to = InstallFlow.version(release.tag), total = release.size ?: -1)
            val file = File(cacheDir, "apk/${app.pkg}.apk")
            val ok = Installer.download(
                release.apkUrl, file,
                onBytes = { done, total -> lifecycleScope.launch { flow = flow?.downloaded(done, total, System.currentTimeMillis()) } },
            ) { }
            if (!ok) {
                flow = flow?.fail("Téléchargement impossible : vérifie la connexion et réessaie.")
                return@launch
            }
            flow = flow?.verifying()
            if (!withContext(Dispatchers.IO) { Installer.matches(file, release.sha256, release.size) }) {
                file.delete()
                flow = flow?.checked(InstallFlow.Check.BAD, InstallFlow.Check.WAITING)
                return@launch
            }
            val sha = if (release.sha256 != null) InstallFlow.Check.OK else InstallFlow.Check.NONE
            // Signed by the family's registered key for this app, as from WuOS ([FamilyTrust]).
            if (!withContext(Dispatchers.IO) { FamilyTrust.apkAllowed(this@UpdateActivity, app.pkg, file) }) {
                file.delete()
                flow = flow?.checked(sha, InstallFlow.Check.BAD)
                return@launch
            }
            flow = flow?.checked(sha, if (app.pkg in FamilyTrust.CERTS) InstallFlow.Check.OK else InstallFlow.Check.NONE)?.installing()
            steps.asked()
            step = said()
            installing = true
            runCatching { Installer.install(this@UpdateActivity, app.pkg, file) }
                .onFailure { installing = false; flow = flow?.fail("Installation impossible : Android n'a pas pris le fichier.") }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Card() {
        val f = flow ?: return
        val pkg = f.pkg
        InstallPanel(
            flow = f,
            icon = { AppIcon(pkg, 56.dp, badge = false) },
            step = step,
            onAllow = { Installed.start(this, Installer.allowIntent(this)) },
            onOpen = { Installed.launch(this, pkg); finish() },
            onRetry = { start() },
            onClose = { job?.cancel(); finish() },
            closeLabel = "Annuler",
        )
    }

    companion object {
        const val ACTION = "app.wuos.action.UPDATE_APP"
        const val EXTRA_PACKAGE = "package"
        private const val CALM_MS = 4_000L
        private const val SCAN_MAX_MS = 20_000L
    }
}
