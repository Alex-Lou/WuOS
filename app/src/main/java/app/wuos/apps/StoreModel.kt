package app.wuos.apps

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import app.wuos.BuildConfig
import app.wuos.MainActivity
import app.wuos.dash.Journal
import app.wuos.update.UpdateCheck
import app.wuos.update.UpdateWatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Wu Store's state and work, for its window ([app.wuos.OwnAppActivity]): the
 * catalogue (our server, else GitHub, else the copy on the phone), each app's
 * newest build and what the phone has, the history of builds kept on our
 * server, and the installs, one at a time, through WuOS's install card
 * ([InstallRun], [InstallFlow]). The choices themselves are in [Store].
 *
 * Nothing of the home's [app.wuos.ui.WuModel] lives here: WuOS updates itself
 * through the home (its existing path), everything else from this window.
 */
class StoreModel(private val app: Application, private val scope: CoroutineScope) {
    /** What a card is: one of our apps, WuOS itself, or WuPad (the keyboard on its own). */
    enum class Kind { APP, WUOS, WUPAD }

    data class Item(val app: FamilyApp, val kind: Kind) {
        val pkg get() = app.pkg

        /** Its folder on our server (latest.json, versions.json). */
        val folder get() = Catalog.folderOf(app.name)
    }

    /** What the phone has of an app. */
    data class OnPhone(val version: String?, val code: Long, val updatedAt: Long)

    var items by mutableStateOf(items(Family.apps))
        private set

    /** The catalogue shown is the copy kept on the phone (no network answered). */
    var cached by mutableStateOf(false)
        private set

    /** No server answered for the newest builds either: what is shown was remembered. */
    var offline by mutableStateOf(false)
        private set

    var refreshing by mutableStateOf(false)
        private set

    var releases by mutableStateOf<Map<String, Release>>(emptyMap())
        private set

    var onPhone by mutableStateOf<Map<String, OnPhone>>(emptyMap())
        private set

    /** The builds kept on our server, by package; absent: none known (the section stays hidden). */
    var versions by mutableStateOf<Map<String, List<PastVersion>>>(emptyMap())
        private set

    /** WuLink's link (the installer when there is one) and its builds kept on our server. */
    var wulinkUrl by mutableStateOf(Store.WULINK_EXE)
        private set
    var wulinkVersions by mutableStateOf<List<PastVersion>?>(null)
        private set

    /** The install on the card, and whether the card is shown. */
    var flow by mutableStateOf<InstallFlow?>(null)
        private set
    var panel by mutableStateOf(false)
        private set

    /** What Android is at once handed over (« 1/4 Touche « Installer » »…). */
    var step by mutableStateOf("")
        private set

    /** « Tout mettre à jour »: the apps still waiting their turn. */
    var queue by mutableStateOf<List<String>>(emptyList())
        private set

    /** Going back to an older build: waiting for Android to have uninstalled the app. */
    var rollbackWaiting by mutableStateOf<Pair<String, PastVersion>?>(null)
        private set

    /** « Mises à jour automatiques »: on or off, the last results, and « Mettre à jour maintenant » going on. */
    var autoOn by mutableStateOf(AutoUpdateRun.isOn(app))
        private set
    var autoLog by mutableStateOf(AutoUpdateRun.log(app))
        private set
    var autoGoing by mutableStateOf(false)
        private set

    /** The app being installed (downloading, or handed to Android), and its release for « Réessayer ». */
    private var going: String? = null
    private var handed = false
    private var job: Job? = null
    private val wanted = mutableMapOf<String, Release>()
    private val steps = InstallSteps()

    /** The store's window has the focus (nothing of Android's over it): told by its activity. */
    private val focused = MutableStateFlow(true)
    val front: StateFlow<Boolean> get() = focused

    private val self get() = app.packageName

    private val done: (String, Boolean) -> Unit = { pkg, ok -> scope.launch { finished(pkg, ok) } }

    /** An app installed, removed or updated: read the phone again; a going back may go on. */
    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            readPhone()
            val pkg = intent.data?.schemeSpecificPart ?: return
            if (intent.action == Intent.ACTION_PACKAGE_REMOVED && rollbackWaiting?.first == pkg && !installedNow(pkg)) installRollback()
        }
    }

    init {
        Installer.onDone += done
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        runCatching { ContextCompat.registerReceiver(app, packages, filter, ContextCompat.RECEIVER_NOT_EXPORTED) }
        readPhone()
        refresh()
    }

    /** The window is gone for good. */
    fun close() {
        Installer.onDone -= done
        runCatching { app.unregisterReceiver(packages) }
        if (Installer.onScreen == flow?.pkg) Installer.onScreen = null
    }

    // ------------------------------------------------------------ reading

    /** Our apps, then WuOS and WuPad. */
    private fun items(ours: List<FamilyApp>): List<Item> =
        ours.map { Item(it, Kind.APP) } + listOf(
            Item(FamilyApp("WuOS", self, null, "WuOS", desc = "L'écran d'accueil du téléphone, et toutes ses applis maison."), Kind.WUOS),
            Item(FamilyApp("WuPad", Store.WUPAD, null, "WuOS", tag = null, desc = "Le clavier de WuOS, tout seul, pour n'importe quel téléphone."), Kind.WUPAD),
        )

    fun item(pkg: String): Item? = items.firstOrNull { it.pkg == pkg }

    /** Pull to refresh, and on opening: the catalogue, then each app's newest build, all at once. */
    fun refresh() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            try {
                val fetched = Catalog.fetchList(app)
                if (fetched != null) {
                    val merged = Catalog.merge(Family.apps, fetched.apps)
                    merged.filter { it.iconUrl != null }.forEach { Catalog.downloadIcon(app, it) }
                    items = items(merged)
                }
                cached = fetched?.cached ?: true
                readPhone()
                val found = coroutineScope { items.map { i -> async { i.pkg to runCatching { latestOf(i) }.getOrNull() } }.awaitAll() }
                    .mapNotNull { (pkg, r) -> r?.let { pkg to it } }.toMap()
                releases = releases + found
                offline = found.values.none { !it.remembered }
                wulinkUrl = Store.wulinkUrl(Catalog.exists(Store.WULINK_SETUP))
                wulinkVersions = Catalog.versions(Store.WULINK_FOLDER)
            } finally {
                refreshing = false
            }
        }
    }

    private suspend fun latestOf(i: Item): Release? = when (i.kind) {
        Kind.WUOS -> UpdateCheck.latest(app)
        Kind.WUPAD -> Catalog.latestFromVps(i.folder)
        Kind.APP -> i.app.tag?.let { Catalog.latestRelease(app, i.app.name, i.app.repo, it, i.app.asset) }
    }

    /** The builds of [pkg] kept on our server, read once its page opens. */
    fun loadVersions(pkg: String) {
        val i = item(pkg) ?: return
        scope.launch { Catalog.versions(i.folder)?.let { versions = versions + (pkg to it) } }
    }

    /** What the phone has, read again (quick: a few packages). */
    fun readPhone() {
        val pm = app.packageManager
        onPhone = items.mapNotNull { i ->
            runCatching {
                val info = pm.getPackageInfo(i.pkg, 0)
                i.pkg to OnPhone(info.versionName, PackageInfoCompat.getLongVersionCode(info), info.lastUpdateTime)
            }.getOrNull()
        }.toMap()
    }

    private fun installedNow(pkg: String) = runCatching { app.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    fun installed(pkg: String) = pkg in onPhone

    /** A newer build is out for [pkg], installed. WuOS: only a build from CI looks for one (as everywhere). */
    fun hasUpdate(pkg: String): Boolean {
        val release = releases[pkg] ?: return false
        if (pkg == self) return BuildConfig.FROM_CI && UpdateCheck.isNewer(release)
        val phone = onPhone[pkg] ?: return false
        return Catalog.isNewer(release, phone.updatedAt, phone.code)
    }

    fun chip(pkg: String): Store.Chip = Store.chip(installed(pkg), hasUpdate(pkg))

    // ------------------------------------------------------------ installing

    /** The window has the focus, or not: Android's window, the phone's scan, as steps on the card. */
    fun focus(on: Boolean) {
        focused.value = on
        if (handed) {
            steps.focus(on)
            step = steps.text()
        }
    }

    /**
     * Back on the store (Android's « Désinstaller ? » answered): for a going
     * back, the app gone → its older build; still there a moment later → the
     * user said no ([Store.afterUninstall]).
     */
    fun resumed() {
        readPhone()
        val (pkg, _) = rollbackWaiting ?: return
        scope.launch {
            val since = System.currentTimeMillis()
            while (rollbackWaiting?.first == pkg) {
                when (Store.afterUninstall(installedNow(pkg), System.currentTimeMillis() - since)) {
                    Store.AfterUninstall.INSTALL -> { installRollback(); return@launch }
                    Store.AfterUninstall.CANCELLED -> {
                        rollbackWaiting = null
                        say("Désinstallation annulée : rien n'a changé.")
                        return@launch
                    }
                    Store.AfterUninstall.WAIT -> delay(250)
                }
            }
        }
    }

    /** « Installer » / « Mettre à jour »: the newest build, or [release] (an older one). */
    fun install(pkg: String, release: Release? = releases[pkg]) {
        val i = item(pkg) ?: return
        if (i.kind == Kind.WUOS) { updateWuos(); return }
        if (autoGoing) { say("Les mises à jour sont en cours : patiente un instant."); return }
        if (going != null) {
            if (going == pkg) showPanel() else say("Une installation est déjà en cours : patiente un instant.")
            return
        }
        if (release == null) {
            say("${i.app.name} : pas de version trouvée pour l'instant. Tire vers le bas pour réessayer.")
            return
        }
        wanted[pkg] = release
        val start = InstallFlow(pkg, i.app.name, onPhone[pkg]?.version, InstallFlow.version(release.tag), total = release.size ?: -1)
        flow = start
        showPanel()
        if (!Installer.allowed(app)) {
            flow = start.needsAllow() // the card asks; on again once allowed ([retry])
            return
        }
        going = pkg
        handed = false
        Journal.info(app, "Wu Store", "$pkg : ${release.tag}")
        job = scope.launch {
            val ok = InstallRun.run(
                app, scope, pkg, release, File(app.cacheDir, "apk/store-$pkg.apk"),
                change = { edit -> flow = flow?.takeIf { it.pkg == pkg }?.let(edit) ?: flow },
                onHandOff = {
                    handed = true
                    steps.asked()
                    step = steps.text()
                },
            )
            if (!ok) {
                going = null
                handed = false
                queue = emptyList()
            }
        }
    }

    /** « Réessayer », or back from Android's « Autoriser cette source »: the same build again. */
    fun retry() {
        val pkg = flow?.pkg ?: return
        if (going == pkg) return
        install(pkg, wanted[pkg] ?: releases[pkg])
    }

    /** « Tout mettre à jour »: one after the other; WuOS last (it restarts). */
    fun updateAll() {
        val todo = items.map { it.pkg }.filter { hasUpdate(it) }
        if (todo.isEmpty()) return
        val apps = todo.filter { it != self }
        if (apps.isEmpty()) { updateWuos(); return }
        queue = apps.drop(1) + todo.filter { it == self }
        install(apps.first())
    }

    /** Android has finished with [pkg]: said on the card; the next one, once the phone is calm. */
    private suspend fun finished(pkg: String, ok: Boolean) {
        readPhone()
        if (pkg != going) return
        going = null
        handed = false
        if (!ok) {
            flow = flow?.finished(false, Installer.reasons.remove(pkg))
            queue = emptyList()
            return
        }
        steps.installed()
        step = steps.text()
        flow = flow?.finished(true)
        Journal.info(app, "Wu Store", "$pkg installée (étapes : ${steps.timeline()})")
        steps.finished()
        val next = queue.firstOrNull() ?: return
        // The phone's scan (« Sauter ») may still come: the next one waits for the store alone in front.
        withTimeoutOrNull(SCAN_MAX_MS) {
            while (true) {
                front.first { it }
                if (withTimeoutOrNull(CALM_MS) { front.first { !it } } == null) break
            }
        }
        queue = queue.drop(1)
        if (next == self) updateWuos() else install(next)
    }

    /** The switch of « Mises à jour automatiques »: the nightly job follows at once. */
    fun setAuto(on: Boolean) {
        autoOn = on
        AutoUpdateRun.setOn(app, on)
    }

    /**
     * « Mettre à jour maintenant »: the night's routine, now, each app on the
     * install card. What it did joins the log; WuOS stays on its own path.
     */
    fun updateNow() {
        if (autoGoing) return
        if (going != null) { say("Une installation est déjà en cours : patiente un instant."); return }
        autoGoing = true
        var shown = false
        scope.launch {
            try {
                val run = AutoUpdateRun.run(app, night = false) { f, s ->
                    flow = f
                    step = s
                    if (!shown) { shown = true; showPanel() }
                    if (panel) Installer.onScreen = f.pkg
                }
                if (run == null) say("Des mises à jour sont déjà en cours.")
                else say(AutoUpdate.text(run).ifEmpty { "Tout est à jour." })
            } finally {
                autoGoing = false
                autoLog = AutoUpdateRun.log(app)
                readPhone()
            }
        }
    }

    /** WuOS updates through the home, as from its notification: the home's pill shows how far. */
    private fun updateWuos() {
        val home = Intent(app, MainActivity::class.java).putExtra(UpdateWatch.EXTRA_INSTALL, true)
        if (!Installed.start(app, home)) say("Impossible d'ouvrir l'accueil de WuOS pour sa mise à jour.")
    }

    fun showPanel() {
        if (flow == null) return
        panel = true
        Installer.onScreen = flow?.pkg
    }

    /** « Masquer »: the install goes on; the card comes back from the app's page. */
    fun hidePanel() {
        panel = false
        Installer.onScreen = null
        if (flow?.ended == true) flow = null
    }

    /** The app's install going on, if any. */
    fun busy(pkg: String) = going == pkg

    // ------------------------------------------------------------ the rest

    /** « Désinstaller »: Android asks itself. */
    fun uninstall(context: Context, pkg: String) {
        if (!Installed.uninstall(context, pkg)) say("Android n'a pas ouvert la désinstallation.")
    }

    /**
     * An older build of [pkg]: [Store.rollback] says what it takes. Called once
     * the user has confirmed the warning, when it needs uninstalling first.
     */
    fun installPast(context: Context, pkg: String, v: PastVersion) {
        val i = item(pkg) ?: return
        val release = StoreVersions.release(v, i.folder)
        when (Store.rollback(v, onPhone[pkg]?.code, pkg == self)) {
            Store.Rollback.INSTALL, Store.Rollback.UPDATE -> install(pkg, release)
            Store.Rollback.CURRENT -> say("C'est déjà la version installée.")
            Store.Rollback.REFUSED -> say("Cette version ne peut pas être installée d'ici.")
            Store.Rollback.UNINSTALL_FIRST -> {
                if (going != null) { say("Une installation est déjà en cours : patiente un instant."); return }
                rollbackWaiting = pkg to v
                Journal.info(app, "Wu Store", "$pkg : retour au build ${v.build}, désinstallation d'abord")
                if (!Installed.uninstall(context, pkg)) {
                    rollbackWaiting = null
                    say("Android n'a pas ouvert la désinstallation.")
                }
            }
        }
    }

    /** The app is gone: its older build, through the install card (fingerprint and signature checked). */
    private fun installRollback() {
        val (pkg, v) = rollbackWaiting ?: return
        rollbackWaiting = null
        readPhone()
        val i = item(pkg) ?: return
        install(pkg, StoreVersions.release(v, i.folder))
    }

    fun say(text: String) = Toast.makeText(app, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val CALM_MS = 4_000L
        const val SCAN_MAX_MS = 20_000L
    }
}
