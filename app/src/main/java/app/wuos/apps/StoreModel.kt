package app.wuos.apps

import app.wuos.control.ControlDevice
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import app.wuos.dash.Journal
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * Wu Store's state and work, for its window ([app.wuos.OwnAppActivity]): the
 * catalogue (our server, else GitHub, else the copy on the phone), each app's
 * newest build and what the phone has, the history of builds kept on our
 * server, and the installs, one at a time, through WuOS's install card
 * ([InstallRun], [InstallFlow]). The choices themselves are in [Store].
 *
 * Nothing of the home's [app.wuos.ui.WuModel] lives here: what differs
 * between WuOS and Wu Store on its own is asked of [host] (this app's own card
 * and how it updates itself; WuOS updates itself through the home).
 */
class StoreModel(private val app: Application, private val scope: CoroutineScope, private val host: StoreHost) {
    /** What a card is: one of our apps, this app itself (WuOS, or Wu Store on its own), or one only on our server (WuPad). */
    enum class Kind { APP, SELF, SERVER }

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
        Installer.recover(app)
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

    /** Our apps, then this app (WuOS), then those only on our server (WuPad): [StoreHost.cards]. */
    // In the owner's WuOS, Anya's standalone Wu Store isn't offered (WuOS has its own Store).
    private fun items(ours: List<FamilyApp>): List<Item> =
        StoreHost.cards(if (host.ownerTools) ours.filter { it.pkg != Family.WUSTORE } else ours, FamilyApp(host.selfName, self, null, "WuOS", desc = host.selfDesc), host.serverOnly).map { (a, k) -> Item(a, k) }

    fun item(pkg: String): Item? = items.firstOrNull { it.pkg == pkg }

    /** Pull to refresh, and on opening: the catalogue, then each app's newest build, all at once. */
    fun refresh() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            try {
                // The owner's Tower: only once this phone joined it (at most once an hour).
                ControlDevice.refresh(app)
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
        Kind.SELF -> host.selfLatest(app)
        Kind.SERVER -> Catalog.latestFromVps(i.folder)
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

    /** A newer build is out for [pkg], installed. This app: only a build from CI looks for one (as everywhere). */
    fun hasUpdate(pkg: String): Boolean {
        val release = releases[pkg] ?: return false
        if (pkg == self) return host.selfIsNewer(release)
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
        if (i.kind == Kind.SELF && host.updateSelf(app)) return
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

    /** « Tout mettre à jour »: one after the other; this app last (it restarts). */
    fun updateAll() {
        val todo = items.map { it.pkg }.filter { hasUpdate(it) }
        if (todo.isEmpty()) return
        val apps = todo.filter { it != self }
        if (apps.isEmpty()) { install(self); return }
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
        install(next)
    }

    /** The switch of « Mises à jour automatiques »: the nightly job follows at once. */
    fun setAuto(on: Boolean) {
        autoOn = on
        AutoUpdateRun.setOn(app, on)
    }

    /**
     * « Mettre à jour maintenant »: the night's routine, now, each app on the
     * install card. What it did joins the log; this app stays on its own path.
     */
    fun updateNow() {
        if (autoGoing) return
        if (going != null) { say("Une installation est déjà en cours : patiente un instant."); return }
        autoGoing = true
        var shown = false
        scope.launch {
            try {
                val run = AutoUpdateRun.run(app, host, night = false) { f, s ->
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

    // ------------------------------------------------------------ owner's tools (WuOS only)

    /** Show the owner's tools ⋯ (the host says: WuOS only). */
    val ownerTools: Boolean get() = host.ownerTools

    /** An APK saved to Downloads: its progress, then where it is. */
    data class Grab(val flow: InstallFlow, val file: String, val uri: Uri? = null)

    var grab by mutableStateOf<Grab?>(null)
        private set
    private var grabJob: Job? = null

    /** « Télécharger l'APK »: that exact build into Downloads/WuOS APKs (not installed), checked like an install. */
    fun saveApk(pkg: String, t: OwnerTools.Target) {
        val url = t.url?.takeIf { t.canSave }
        if (!ownerTools || url == null) { say("Cette version n'est pas un APK de notre serveur."); return }
        if (grabJob?.isActive == true) { say("Un téléchargement est déjà en cours."); return }
        val start = InstallFlow(pkg, t.app, null, t.version, total = t.size ?: -1)
        grab = Grab(start, t.fileName)
        grabJob = scope.launch {
            fun change(edit: (InstallFlow) -> InstallFlow) { grab = grab?.let { it.copy(flow = edit(it.flow)) } }
            val cache = File(app.cacheDir, "apk/save-$pkg.apk")
            val got = Installer.fetch(url, cache, t.size, onBytes = { done, total ->
                change { it.downloaded(done, if (total > 0) total else (t.size ?: -1), System.currentTimeMillis()) }
            })
            when (got) {
                is Installer.Fetch.NoSpace -> { change { it.finished(false, "Pas assez de place : libère ${InstallFlow.bytes(got.needed)}.") }; return@launch }
                Installer.Fetch.Failed -> { change { it.finished(false, "Téléchargement impossible : réessaie plus tard.") }; return@launch }
                Installer.Fetch.Done -> Unit
            }
            change { it.verifying() }
            val good = withContext(Dispatchers.IO) { runCatching { Installer.matches(cache, t.sha256, t.size) }.getOrDefault(false) }
            change { it.checked(if (!good) InstallFlow.Check.BAD else if (t.sha256 == null) InstallFlow.Check.NONE else InstallFlow.Check.OK, InstallFlow.Check.NONE) }
            if (!good) { cache.delete(); return@launch }
            val uri = withContext(Dispatchers.IO) { OwnerFiles.save(app, cache, t.fileName) }
            cache.delete()
            if (uri == null) change { it.finished(false, "Impossible d'écrire dans Téléchargements (Android 10 ou plus).") }
            else { grab = grab?.copy(flow = grab!!.flow.finished(true), uri = uri); Journal.info(app, "Wu Store", "APK enregistré : ${t.fileName}") }
        }
    }

    fun closeGrab() {
        if (grab?.flow?.ended == true) grab = null
    }

    fun grabOpenInFoldUp(context: Context) {
        val g = grab ?: return
        val uri = g.uri ?: return
        if (!OwnerFiles.openInFoldUp(context, uri, OwnerFiles.pathOf(g.file))) {
            say("Fold-Up n'est pas installé : je propose de partager le fichier.")
            OwnerFiles.shareFile(context, uri)
        }
    }

    fun grabShareFile(context: Context) {
        val uri = grab?.uri ?: return
        if (!OwnerFiles.shareFile(context, uri)) say("Impossible de partager le fichier.")
    }

    /** « Partager le lien » / « Copier le lien » of [t]. */
    fun shareLink(context: Context, t: OwnerTools.Target) {
        if (!ownerTools) return
        if (!OwnerFiles.share(context, t)) say("Cette version n'est pas sur apps.memocat.fr : pas de lien à partager.")
    }

    fun copyLink(context: Context, t: OwnerTools.Target) {
        if (!ownerTools) return
        val url = t.url
        if (url == null) say("Cette version n'est pas sur apps.memocat.fr : pas de lien à copier.")
        else say(if (OwnerFiles.copy(context, t.app, url)) "Lien copié" else "Impossible de copier le lien")
    }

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
