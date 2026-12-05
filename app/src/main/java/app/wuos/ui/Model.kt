package app.wuos.ui

import app.wuos.remote.Remote
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.widget.Toast
import app.wuos.apps.Catalog
import app.wuos.apps.Family
import app.wuos.apps.Installer
import app.wuos.update.UpdateCheck
import app.wuos.apps.Release
import app.wuos.apps.Installed
import app.wuos.home.AppInfo
import app.wuos.home.JsonStore
import app.wuos.home.Layout
import app.wuos.home.Prefs
import app.wuos.home.dockCamera
import app.wuos.home.placeNew
import app.wuos.home.recordLaunch
import app.wuos.look.LookProvider
import app.wuos.phone.PhoneStore
import app.wuos.security.SecurityStore
import app.wuos.system.Device
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The single source of truth: the installed apps (from Android), the layout
 * and the settings (ours, saved on the phone). Screens read [apps], [layout]
 * and [prefs], and change them only through [update] and [updatePrefs].
 */
class WuModel(app: Application) : AndroidViewModel(app) {
    private val layoutStore = JsonStore(app, "layout.json", Layout.serializer())
    private val prefsStore = JsonStore(app, "prefs.json", Prefs.serializer())

    /** Saves one at a time, in order: the files always end up with the latest values. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val saving = Dispatchers.IO.limitedParallelism(1)

    var apps by mutableStateOf<List<AppInfo>>(emptyList())
        private set
    var layout by mutableStateOf(Layout())
        private set
    var prefs by mutableStateOf(Prefs())
        private set

    /** MemoCat's security console (its link opens only while it is on screen). */
    val security = SecurityStore(app, viewModelScope)

    /** WuOS's Téléphone and Messages (read only while one of them is on screen). */
    val phone = PhoneStore(app, viewModelScope)

    /** Télécommande: the PC through KDE Connect (linked only while its screen is on). */
    val remote = Remote(app, viewModelScope)

    /** A screen of WuOS asked for by an app's icon (Téléphone, Messages); MainActivity opens it, then clears it. */
    enum class Want { PHONE, MESSAGES, SECURITY, CONTACTS, CONVERSATION, AGENDA, REMOTE, CALC, MAIL, VOICE, GALLERY, DRAWINGS }
    var want by mutableStateOf<Want?>(null)

    /** Our apps: those built into WuOS, plus the online list ([Catalog]). */
    var ours by mutableStateOf(Family.apps)
        private set

    /** The newest APK of each of our apps, by package, when GitHub told us. */
    var releases by mutableStateOf<Map<String, Release>>(emptyMap())
        private set

    /** Our installed apps with a newer APK out. */
    var updates by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Being downloaded (0..99 %, -1 unknown) or installed (100), by package. */
    var installing by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    /** « Tout mettre à jour »: the apps waiting their turn, one installed after the other. */
    var waiting by mutableStateOf<List<String>>(emptyList())
        private set

    /**
     * WuOS's window in front (no screen of Android or of the phone's maker over
     * it): told by [app.wuos.MainActivity]. The next update waits for it.
     */
    val front = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Between two updates: Android, or the phone's maker (Xiaomi's scan), is still busy with the one before. */
    var settling by mutableStateOf(false)
        private set

    /** GitHub is being asked (the button "Vérifier" turns). */
    var checking by mutableStateOf(false)
        private set

    private var checkedAt = 0L

    /** At most one check of our apps every 10 min (each time the home comes back otherwise). */
    private val CHECK_PAUSE_MS = 10 * 60_000L

    /** How long WuOS must stay in front, alone, after an install, before the next one starts. */
    private val SETTLE_MS = 2_500L

    /** False until the apps, layout and settings are read (the splash covers that moment). */
    var ready by mutableStateOf(false)
        private set

    /** Apps installed, removed or updated while WuOS runs: read the list again. */
    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            intent.data?.schemeSpecificPart?.let(Installed::forgetIcon)
            refresh()
        }
    }

    /**
     * The screen turns off: WuOS comes back in front, on its home, so that
     * waking the phone shows it (the app that was open stays in the recent
     * apps). Never during a call: the screen also turns off at the ear.
     */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!prefs.backOnWake || away || Device.inCall(context)) return
            val home = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .setPackage(context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            Installed.start(context, home)
        }
    }

    /** Android finished installing one of ours: the next one, and the updates read again. */
    private val installed: (String, Boolean) -> Unit = { pkg, _ ->
        installing = installing - pkg
        findUpdates()
        next()
    }

    init {
        ContextCompat.registerReceiver(app, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(app, packages, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        Installer.onDone += installed
        refresh()
    }

    override fun onCleared() {
        getApplication<Application>().unregisterReceiver(packages)
        getApplication<Application>().unregisterReceiver(screenOff)
        Installer.onDone -= installed
    }

    private var refreshedAt = 0L

    /**
     * On each return to the home: the list read again only if it is old
     * (10 min). Installs, removals and updates are told at once by Android
     * (the receiver above): no need to read every app at every wake.
     */
    fun refreshIfOld() {
        if (System.currentTimeMillis() - refreshedAt > CHECK_PAUSE_MS) refresh()
    }

    /** Reads the app list again and puts away the apps never seen before (all of them, the very first time). */
    fun refresh() {
        refreshedAt = System.currentTimeMillis()
        viewModelScope.launch {
            val first = !ready
            val installed = withContext(Dispatchers.IO) { Installed.load(getApplication()) }
            if (first) {
                withContext(Dispatchers.IO) { layoutStore.load() to prefsStore.load() }.let { (l, p) ->
                    if (l != null) layout = l
                    if (p != null) prefs = p
                    applyLook(prefs)
                }
            }
            // Memo Dash and Contacts: WuOS's own screens shown as apps (opened inside WuOS, not packages).
            val withDash = installed + AppInfo(Family.DASH, "Dash") + AppInfo(Family.CONTACTS, "Contacts") + AppInfo(Family.AGENDA, "Agenda") + AppInfo(Family.REMOTE, "Télécommande") + AppInfo(Family.PHONE, "Téléphone") + AppInfo(Family.MESSAGES, "Messages") + AppInfo(Family.CALC, "Calculatrice") + AppInfo(Family.MAIL, "Mail") + AppInfo(Family.VOICE, "Dictaphone") + AppInfo(Family.GALLERY, "Galerie") + AppInfo(Family.DRAWINGS, "Dessins")
            apps = withDash
            update(placeNew(layout, withDash, ourPackages, prefs.dockSize, firstDock(), listOfNotNull(Device.camera(getApplication()))))
            // Once: the camera in the dock (it was a shortcut on the home).
            val camera = Device.camera(getApplication())
            if (!prefs.cameraDocked && camera != null && apps.any { it.pkg == camera }) {
                val (next, size) = dockCamera(layout, camera, prefs.dockSize)
                update(next)
                updatePrefs(prefs.copy(cameraDocked = true, dockSize = size))
            }
            ready = true
            findUpdates()
        }
    }

    val ourPackages get() = ours.map { it.pkg }

    /**
     * Reads the online list of our apps and their newest APKs on GitHub (at
     * most every 10 min unless [force], once one reached anything; each app down the ladder of
     * [Catalog.latestRelease]): new apps of ours
     * show up, and those installed with a newer APK are marked to update.
     * [onDone] gets the number of updates, or null when GitHub could not be reached.
     */
    fun checkOurApps(force: Boolean = false, onDone: ((Int?) -> Unit)? = null) {
        val now = System.currentTimeMillis()
        if (checking || (!force && now - checkedAt < CHECK_PAUSE_MS)) return
        checking = true
        val app = getApplication<Application>()
        viewModelScope.launch {
            Catalog.fetch(app)?.let { online ->
                val merged = Catalog.merge(Family.apps, online)
                merged.filter { it.iconUrl != null }.forEach { Catalog.downloadIcon(app, it) } // before showing them
                ours = merged
            }
            val found = mutableMapOf<String, Release>()
            for (a in ours.filter { it.tag != null }) {
                Catalog.latestRelease(app, a.name, a.repo, a.tag!!, a.asset)?.let { found[a.pkg] = it }
            }
            val reached = found.values.any { !it.remembered }
            if (reached) checkedAt = now // nothing reached (no network): the next return to the home asks again
            releases = releases + found // an app not reached keeps what we knew
            findUpdates()
            checking = false
            onDone?.invoke(if (reached) updates.size else null)
        }
    }

    private fun findUpdates() {
        val pm = getApplication<Application>().packageManager
        updates = releases.filter { (pkg, release) ->
            runCatching {
                val info = pm.getPackageInfo(pkg, 0)
                Catalog.isNewer(release, info.lastUpdateTime, androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info))
            }.getOrDefault(false)
        }.keys
    }

    /**
     * « Tout mettre à jour »: one app at a time. The next one starts only
     * once Android has finished with the one before (installed, refused or
     * cancelled), so its screens never pile up.
     */
    fun installAll(context: Context, pkgs: List<String>) {
        val todo = pkgs.filter { it !in installing && it !in waiting }
        if (todo.isEmpty()) return
        if (!Installer.allowed(context)) {
            install(context, todo.first()) // asks for the permission first
            return
        }
        waiting = waiting + todo.drop(1)
        install(context, todo.first())
    }

    /**
     * The next app waiting its turn, if none is being installed. Android's
     * answer is not the end: some phones show more screens after it (Xiaomi
     * scans the app, then asks whether to skip). So the next one starts only
     * once WuOS has been back in front, alone, for a moment: every screen
     * of the one before is closed, nothing gets mixed.
     */
    private fun next() {
        if (installing.isNotEmpty() || settling || waiting.isEmpty()) return
        settling = true
        viewModelScope.launch {
            while (true) {
                front.first { it }
                delay(SETTLE_MS)
                if (front.value) break // Still alone in front: the one before is over.
            }
            settling = false
            if (installing.isNotEmpty()) return@launch
            val pkg = waiting.firstOrNull() ?: return@launch
            waiting = waiting.drop(1)
            if (pkg !in updates || releases[pkg] == null) return@launch next()
            install(getApplication(), pkg)
        }
    }

    /**
     * Downloads the newest APK of [pkg] (or [url]) and hands it to Android's
     * installer. The first time, Android must allow WuOS to install apps:
     * its page opens, and the user taps again once allowed.
     */
    fun install(context: Context, pkg: String, url: String? = releases[pkg]?.apkUrl) {
        if (url == null) return
        if ((installing[pkg] ?: 100) < 100) return // already downloading
        if (!Installer.allowed(context)) {
            Toast.makeText(context, "Autorise WuOS à installer des applications, puis reviens et touche à nouveau", Toast.LENGTH_LONG).show()
            Installed.start(context, Installer.allowIntent(context))
            return
        }
        installing = installing + (pkg to 0)
        viewModelScope.launch {
            val file = File(context.cacheDir, "apk/$pkg.apk")
            val ok = Installer.download(url, file) { p -> viewModelScope.launch { if (pkg in installing) installing = installing + (pkg to p.coerceAtMost(99)) } }
            if (!ok) {
                installing = installing - pkg
                app.wuos.dash.Journal.warn(context, "Mise à jour", "$pkg : téléchargement impossible")
                Toast.makeText(context, "Téléchargement impossible : vérifie la connexion et réessaie", Toast.LENGTH_LONG).show()
                next()
                return@launch
            }
            // Our server announced its fingerprint and size: a different file is not installed.
            val expected = releases.values.firstOrNull { it.apkUrl == url } ?: UpdateCheck.lastRelease?.takeIf { it.apkUrl == url }
            if (!Installer.matches(file, expected?.sha256, expected?.size)) {
                file.delete()
                installing = installing - pkg
                app.wuos.dash.Journal.error(context, "Mise à jour", "$pkg : fichier refusé (empreinte ou taille différente)")
                Toast.makeText(context, "Fichier refusé : il ne correspond pas à la version annoncée", Toast.LENGTH_LONG).show()
                next()
                return@launch
            }
            installing = installing + (pkg to 100)
            app.wuos.dash.Journal.info(context, "Mise à jour", "$pkg : téléchargé, confié à Android")
            runCatching { Installer.install(context, pkg, file) }.onFailure {
                app.wuos.dash.Journal.error(context, "Mise à jour", "$pkg : installation impossible (${it.javaClass.simpleName})")
                installing = installing - pkg
                Toast.makeText(context, "Installation impossible", Toast.LENGTH_LONG).show()
                next()
            }
        }
    }

    /** The dock of a first start: the phone's call and SMS apps, MemoChat, MemoCat, then our other apps. */
    private fun firstDock(): List<String> {
        val app = getApplication<Application>()
        return listOfNotNull(Device.defaultDialer(app), Device.defaultSms(app), Family.MESSENGER, Family.SOCIAL) + ourPackages
    }

    fun update(next: Layout) {
        if (next == layout) return
        layout = next
        viewModelScope.launch(saving) { layoutStore.save(next) }
    }

    /** Left with "Quitter WuOS": it no longer comes back when the screen turns off, until it is opened again. */
    var away = false

    /**
     * "Quitter WuOS": Android's page "Application d'accueil", to pick the
     * phone's own home. Opening that home directly did nothing on a real
     * phone (Android keeps sending Home to the default one, WuOS).
     */
    fun leave(context: Context) {
        val other = Device.otherHomeName(context)
        if (other == null) {
            Toast.makeText(context, "Aucun autre écran d'accueil sur ce téléphone", Toast.LENGTH_LONG).show()
            return
        }
        val opened = Installed.start(context, Device.homeSettings) ||
            Installed.start(context, Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) ||
            Installed.start(context, Intent(android.provider.Settings.ACTION_SETTINGS))
        if (!opened) return
        away = true
        Toast.makeText(context, "Choisis « $other » pour revenir à Android. Pour revenir ensuite à WuOS : ouvre l'app WuOS.", Toast.LENGTH_LONG).show()
    }

    fun updatePrefs(next: Prefs) {
        if (next == prefs) return
        val before = prefs
        prefs = next
        applyLook(next)
        val lookChanged = before.palette() != next.palette() || before.font != next.font || before.digits != next.digits || before.weight != next.weight
        viewModelScope.launch(saving) {
            prefsStore.save(next)
            // Our other apps follow the look: told once it is saved (they read the file through LookProvider).
            if (lookChanged) LookProvider.changed(getApplication())
        }
    }

    /** Opens the app and counts it for "Souvent utilisées". False if it could not be opened. */
    fun open(context: Context, pkg: String): Boolean {
        if (pkg == Family.DASH) {
            want = Want.SECURITY
            update(recordLaunch(layout, pkg))
            return true
        }
        if (pkg == Family.CONTACTS) {
            want = Want.CONTACTS
            update(recordLaunch(layout, pkg))
            return true
        }
        if (pkg == Family.AGENDA) {
            want = Want.AGENDA
            update(recordLaunch(layout, pkg))
            return true
        }
        // WuOS's own Téléphone and Messages, always (the phone's own apps stay where they are).
        if (pkg == Family.PHONE || pkg == Family.MESSAGES) {
            want = if (pkg == Family.PHONE) Want.PHONE else Want.MESSAGES
            update(recordLaunch(layout, pkg))
            return true
        }
        if (pkg == Family.MAIL) {
            want = Want.MAIL
            update(recordLaunch(layout, pkg))
            return true
        }
        if (pkg == Family.VOICE || pkg == Family.GALLERY || pkg == Family.DRAWINGS) {
            want = when (pkg) { Family.VOICE -> Want.VOICE; Family.GALLERY -> Want.GALLERY; else -> Want.DRAWINGS }
            update(recordLaunch(layout, pkg))
            return true
        }
        if (pkg == Family.CALC) {
            want = Want.CALC
            update(recordLaunch(layout, pkg))
            return true
        }
        if (pkg == Family.REMOTE) {
            want = Want.REMOTE
            update(recordLaunch(layout, pkg))
            return true
        }
        if (prefs.wuPhone) {
            val inside = when (pkg) {
                Device.defaultDialer(context) -> Want.PHONE
                Device.defaultSms(context) -> Want.MESSAGES
                else -> null
            }
            if (inside != null) {
                want = inside
                update(recordLaunch(layout, pkg))
                return true
            }
        }
        return Installed.launch(context, pkg).also { if (it) update(recordLaunch(layout, pkg)) }
    }

    fun isInstalled(pkg: String?) = pkg != null && apps.any { it.pkg == pkg }
}
