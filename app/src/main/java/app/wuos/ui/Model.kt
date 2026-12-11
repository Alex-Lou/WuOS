package app.wuos.ui

import app.wuos.control.ControlDevice
import app.wuos.dash.Journal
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
import app.wuos.apps.UpdateQueue
import app.wuos.apps.InstallFlow
import app.wuos.apps.InstallSteps
import app.wuos.apps.Catalog
import app.wuos.apps.Family
import app.wuos.apps.OwnApp
import app.wuos.apps.Installer
import app.wuos.update.UpdateCheck
import app.wuos.apps.Release
import app.wuos.apps.Installed
import app.wuos.home.AppInfo
import app.wuos.home.JsonStore
import app.wuos.home.Layout
import app.wuos.home.Prefs
import app.wuos.home.DOCK_START
import app.wuos.home.dockCamera
import app.wuos.home.useWuCamera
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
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

    /**
     * A screen of WuOS asked for by an app's icon (Téléphone, Messages); MainActivity opens it, then clears it.
     * WuOS's apps with a window of their own ([OwnApp]) are not here: [open] starts their window.
     */
    enum class Want { PHONE, MESSAGES, SECURITY, CONTACTS, CONVERSATION, KEYBOARD, PASSWORDS }
    var want by mutableStateOf<Want?>(null)

    /** Our apps: those built into WuOS, plus the online list ([Catalog]). */
    // Anya's standalone Wu Store is not one of the owner's apps here (WuOS has its own Store).
    var ours by mutableStateOf(Family.apps.filter { it.pkg != Family.WUSTORE })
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

    /** Each install of our apps as its screen shows it ([InstallFlow]), by package. */
    var flows by mutableStateOf<Map<String, InstallFlow>>(emptyMap())
        private set

    /** The app whose install screen is shown ([InstallScreen]), or null. */
    var shownInstall by mutableStateOf<String?>(null)
        private set

    /** « Masquer »: the install goes on, its screen closes (the pills and cards still show it). */
    fun hideInstall() {
        shownInstall = null
        Installer.onScreen = null
    }

    private fun showInstall(pkg: String) {
        shownInstall = pkg
        Installer.onScreen = pkg
    }

    /** One step of [pkg]'s install, for its screen. */
    private fun flow(pkg: String, change: (InstallFlow) -> InstallFlow) {
        flows[pkg]?.let { flows = flows + (pkg to change(it)) }
    }

    /** A new install of [pkg] for its screen: the version on the phone, the one coming, its announced size. */
    private fun newFlow(pkg: String, release: Release?): InstallFlow {
        val pm = getApplication<Application>().packageManager
        val from = runCatching { pm.getPackageInfo(pkg, 0).versionName }.getOrNull()
        return InstallFlow(pkg, nameOf(pkg), from, InstallFlow.version(release?.tag), total = release?.size ?: -1)
    }

    /** What Android is at for [pkg] once handed over (its window, the phone's scan…), for its screen. */
    fun installStep(pkg: String): String = when (pkg) {
        holding -> "La fenêtre d'Android s'ouvre dès que WuOS est seul à l'écran…"
        unanswered -> "La fenêtre d'Android s'est fermée sans réponse."
        asking, scanning -> askStep
        else -> "Installation…"
    }

    /** A toast, unless [pkg]'s install screen is shown (it says it there). */
    private fun say(pkg: String, text: String, long: Boolean = true) {
        if (shownInstall != pkg) Toast.makeText(getApplication(), text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }

    /** « Réessayer » on the install screen: as « Réessayer » in the queue when it stopped there, else a new install. */
    fun retryInstall(context: Context, pkg: String) {
        if (stopped == pkg) {
            flows = flows - pkg
            showInstall(pkg)
            retryStopped()
        } else install(context, pkg)
    }

    /** « Tout mettre à jour »: the apps waiting their turn, one installed after the other. */
    var waiting by mutableStateOf<List<String>>(emptyList())
        private set

    /**
     * WuOS's window in front (no screen of Android or of the phone's maker over
     * it): told by [app.wuos.MainActivity], and by Réglages' window while it is
     * the one in front ([app.wuos.OwnAppActivity]). The next update waits for it.
     */
    val front = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** The same, for the screens (« reviens sur WuOS »). */
    var inFront by mutableStateOf(false)
        private set

    /** The windows of WuOS that have the focus now (the home, Réglages): in front while one of them has it. */
    private var focused = emptySet<String>()

    /**
     * [who] got or lost the focus. Kept per window: going from the home to Réglages, Android
     * may tell the new one's « focus » before the old one's « lost », which must not win.
     */
    fun setFront(who: String, on: Boolean) {
        focused = if (on) focused + who else focused - who
        val any = focused.isNotEmpty()
        front.value = any
        inFront = any
    }

    /** One of ours not installed during « Tout mettre à jour » (cancelled, refused): the queue waits for « Réessayer » or « Passer ». */
    var stopped by mutableStateOf<String?>(null)
        private set

    /** Android's window for this app is open, waiting for « Installer ». */
    var asking by mutableStateOf<String?>(null)
        private set

    /** The install being answered: « 1/4 Touche « Installer » » … « 4/4 Installation… » (see [InstallSteps]). */
    var askStep by mutableStateOf("")
        private set
    private val steps = InstallSteps()

    /** Android said yes to this app; the phone's scan (« Sauter ») may still come over WuOS. */
    var scanning by mutableStateOf<String?>(null)
        private set

    /** Android's window for this app waits for WuOS to be in front, alone, before it opens. */
    var holding by mutableStateOf<String?>(null)
        private set

    /** Android's window for this app closed with no answer seen (a tap beside it?): « Rouvrir » or « Annuler ». */
    var unanswered by mutableStateOf<String?>(null)
        private set

    /** « Tout mettre à jour » is going on (a « not installed » then stops it instead of passing). */
    private var inRun = false

    /** The run goes past a failure by itself (the home's pill), keeping [run] for its summary. */
    private var skipping = false
    private var run: UpdateQueue.Run? = null

    /** « 1.3.0 → 1.4.2 » for the chooser of the home's pill. */
    fun updateLine(pkg: String): String {
        val from = runCatching { getApplication<Application>().packageManager.getPackageInfo(pkg, 0).versionName }.getOrNull()
        return InstallFlow.versions(from, InstallFlow.version(releases[pkg]?.tag))
    }

    /** When Android last answered about one of ours: the next one waits [MIN_GAP_MS] after it. */
    private var lastResultAt = 0L

    /** Android's window opened for an app: its session, and how far it was then (dismissed = never further). */
    private data class Ask(val session: Int, val progress: Float, val at: Long, val intent: Intent)
    private val asks = mutableMapOf<String, Ask>()

    /** Between two updates: Android, or the phone's maker (Xiaomi's scan), is still busy with the one before. */
    var settling by mutableStateOf(false)
        private set

    /** GitHub is being asked (the button "Vérifier" turns). */
    var checking by mutableStateOf(false)
        private set

    private var checkedAt = 0L

    /** At most one check of our apps every 10 min (each time the home comes back otherwise). */
    private val CHECK_PAUSE_MS = 10 * 60_000L

    /** Our apps' updates: at most one look a minute (each return to the home, then every 2 min in front). */
    private val UPDATES_PAUSE_MS = 60_000L

    /**
     * How long WuOS must stay in front without a break, after an install, before
     * the next one starts; and at least [MIN_GAP_MS] after Android's answer (a
     * silent update never leaves WuOS: the phone maker's scan screen may open
     * seconds later).
     */
    private val SETTLE_MS = 4_000L
    private val MIN_GAP_MS = 6_000L
    private val SCAN_MAX_MS = 20_000L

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

    /** Android finished with one of ours: installed or not, said; the next one, or the queue waits. */
    private val installed: (String, Boolean) -> Unit = { pkg, ok -> finished(pkg, ok) }

    /** Android's window for one of ours, while it is installed from here: opened by [ask], over nothing else. */
    private val asker: (String, Int, Intent) -> Boolean = { pkg, session, intent ->
        if (pkg !in installing) false else { viewModelScope.launch { ask(pkg, session, intent) }; true }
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
        Installer.asker = asker
        // Each screen over WuOS while an install is answered is one of its steps (Android's window, the phone's scan).
        viewModelScope.launch {
            front.collect { on ->
                if (asking == null && scanning == null) return@collect
                steps.focus(on)
                askStep = steps.text()
            }
        }
        // Back in front after Android's window: answered, or closed without a word (a tap beside it, Android 12–13)?
        viewModelScope.launch {
            front.collectLatest { on ->
                if (!on || asks.isEmpty()) return@collectLatest
                delay(4_000)
                asks.keys.toList().forEach { checkAsk(it) }
            }
        }
        refresh()
    }

    override fun onCleared() {
        getApplication<Application>().unregisterReceiver(packages)
        getApplication<Application>().unregisterReceiver(screenOff)
        Installer.onDone -= installed
        if (Installer.asker === asker) Installer.asker = null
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
            val withDash = installed + Family.ownScreenApps
            apps = withDash
            update(placeNew(layout, withDash, ourPackages, DOCK_START, firstDock(), listOfNotNull(Device.camera(getApplication()))))
            // Once: the camera in the dock (it was a shortcut on the home).
            val camera = Device.camera(getApplication())
            if (!prefs.cameraDocked && camera != null && apps.any { it.pkg == camera }) {
                update(dockCamera(layout, camera))
                updatePrefs(prefs.copy(cameraDocked = true))
            }
            // Once: WuOS's own camera takes the maker's place in the dock (same spot), or joins it.
            if (!prefs.wuCameraDocked) {
                update(useWuCamera(layout, camera, Family.CAMERA))
                updatePrefs(prefs.copy(wuCameraDocked = true))
            }
            ready = true
            findUpdates()
        }
    }

    val ourPackages get() = ours.map { it.pkg }

    /**
     * Reads the online list of our apps and their newest APKs on GitHub (at
     * most every minute unless [force], once one reached anything; each app down the ladder of
     * [Catalog.latestRelease]): new apps of ours
     * show up, and those installed with a newer APK are marked to update.
     * [onDone] gets the number of updates, or null when GitHub could not be reached.
     */
    fun checkOurApps(force: Boolean = false, onDone: ((Int?) -> Unit)? = null) {
        val now = System.currentTimeMillis()
        if (checking || (!force && now - checkedAt < UPDATES_PAUSE_MS)) return
        checking = true
        val app = getApplication<Application>()
        viewModelScope.launch {
            Catalog.fetch(app)?.let { online ->
                val merged = Catalog.merge(Family.apps, online)
                merged.filter { it.iconUrl != null }.forEach { Catalog.downloadIcon(app, it) } // before showing them
                ours = merged.filter { it.pkg != Family.WUSTORE }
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
    fun installAll(context: Context, pkgs: List<String>, skipFailures: Boolean = false) {
        val todo = UpdateQueue.order(pkgs, context.packageName).filter { it !in installing && it !in waiting }
        if (todo.isEmpty()) return
        if (!Installer.allowed(context)) {
            install(context, todo.first()) // asks for the permission first
            return
        }
        inRun = true
        // From the home's pill: a failure is passed over, and a summary closes the run.
        skipping = skipFailures
        run = if (skipFailures) UpdateQueue.Run(todo.size) else null
        stopped = null
        waiting = waiting + todo.drop(1)
        install(context, todo.first())
    }

    /** The app stopped on, again, then the others. */
    fun retryStopped() {
        val pkg = stopped ?: return
        stopped = null
        waiting = listOf(pkg) + waiting.filter { it != pkg }
        next()
    }

    /** On with the others; the stopped app keeps its « Mettre à jour ». */
    fun skipStopped() {
        stopped = null
        next()
    }

    /** The name of one of ours, as the lists show it. */
    fun nameOf(pkg: String): String = ours.firstOrNull { it.pkg == pkg }?.name ?: apps.firstOrNull { it.pkg == pkg }?.label ?: pkg

    private fun finished(pkg: String, ok: Boolean) {
        val mine = pkg in installing
        installing = installing - pkg
        asks.remove(pkg)
        val asked = asking == pkg
        if (asked) asking = null
        if (unanswered == pkg) unanswered = null
        if (holding == pkg) holding = null
        if (!mine) return // installed elsewhere (an app's own « Mettre à jour »): its card says it
        val why = Installer.reasons.remove(pkg)
        lastResultAt = System.currentTimeMillis()
        findUpdates()
        // Android said yes, yet the old version is still there: not done either.
        val done = ok && pkg !in updates
        flow(pkg) { it.finished(done, why ?: if (ok) "Android a dit oui, mais l'ancienne version est toujours là." else null) }
        val app = getApplication<Application>()
        if (asked) {
            if (done) waitForScan(pkg)
            else Journal.info(app, "Mise à jour", "$pkg étapes : ${steps.timeline()}")
        }
        if (inRun && skipping) run = run?.record(pkg, done)
        if (!done) {
            Journal.warn(app, "Mise à jour", "$pkg : pas installée (${if (ok) "version inchangée" else "annulée ou refusée"})")
            if (inRun && !skipping) {
                stopped = pkg
                say(pkg, "${nameOf(pkg)} n'est pas installée. Dans Nos apps : Réessayer, ou Passer à la suite.")
                return
            }
            say(pkg, "${nameOf(pkg)} n'est pas installée", long = false)
        }
        next()
    }

    /**
     * Android said yes to [pkg]: « 3/4 Scan : touche « Sauter » » stays shown
     * until WuOS has been in front, with nothing over it, for [SETTLE_MS] (the
     * phone's scan came and went, or never came), [SCAN_MAX_MS] at most. What
     * was seen, and when, goes to the journal.
     */
    private fun waitForScan(pkg: String) {
        steps.installed()
        askStep = steps.text()
        scanning = pkg
        viewModelScope.launch {
            withTimeoutOrNull(SCAN_MAX_MS) {
                while (true) {
                    front.first { it }
                    if (withTimeoutOrNull(SETTLE_MS) { front.first { !it } } == null) break
                }
            }
            if (scanning != pkg) return@launch // another install meanwhile
            steps.finished()
            Journal.info(getApplication(), "Mise à jour", "$pkg étapes : ${steps.timeline()}")
            scanning = null
        }
    }

    /**
     * The next app waiting its turn, if none is being installed. Android's
     * answer is not the end: some phones show more screens after it (a scan,
     * then « skip? »), sometimes seconds later. So the next one starts only
     * once WuOS has been in front, without a break, for [SETTLE_MS], and at
     * least [MIN_GAP_MS] after the answer: every screen of the one before is
     * closed, nothing gets mixed.
     */
    private fun next() {
        if (installing.isNotEmpty() || settling || stopped != null) return
        if (waiting.isEmpty()) {
            inRun = false
            run?.let { r -> UpdateQueue.summary(r, ::nameOf)?.let { say("", it) } }
            run = null
            skipping = false
            return
        }
        settling = true
        viewModelScope.launch {
            while (true) {
                front.first { it }
                // Any screen opening meanwhile (focus lost) starts the wait again.
                val broken = withTimeoutOrNull(SETTLE_MS) { front.first { !it } } != null
                if (broken) continue
                val gap = MIN_GAP_MS - (System.currentTimeMillis() - lastResultAt)
                if (gap <= 0) break
                delay(gap)
            }
            settling = false
            if (installing.isNotEmpty() || stopped != null) return@launch
            val pkg = waiting.firstOrNull() ?: return@launch next()
            waiting = waiting.drop(1)
            // An update, or one of ours not installed yet (« Tout installer »).
            if (releases[pkg] == null || (pkg !in updates && isInstalled(pkg))) return@launch next()
            install(getApplication(), pkg, show = shownInstall != null) // the screen follows the queue, if it is open
        }
    }

    /**
     * Android asks to confirm [pkg]: its window opens only with WuOS in
     * front, alone, for a moment (never over a scan screen still open, or
     * over another app); the queue says « Confirme dans la fenêtre d'Android ».
     */
    private suspend fun ask(pkg: String, session: Int, intent: Intent) {
        holding = pkg
        while (true) {
            front.first { it }
            if (withTimeoutOrNull(800) { front.first { !it } } == null) break
        }
        if (holding != pkg || pkg !in installing) return // ended meanwhile
        holding = null
        val installer = getApplication<Application>().packageManager.packageInstaller
        val progress = runCatching { installer.getSessionInfo(session)?.progress }.getOrNull() ?: 0f
        asks[pkg] = Ask(session, progress, System.currentTimeMillis(), intent)
        scanning = null
        steps.asked()
        askStep = steps.text()
        asking = pkg
        if (!Installed.start(getApplication(), intent)) {
            asks.remove(pkg)
            runCatching { installer.abandonSession(session) }
            return
        }
        // Left unanswered for 2 min: looked at again (closed without a word, or forgotten).
        viewModelScope.launch {
            delay(120_000)
            if (asks[pkg]?.session == session) checkAsk(pkg, force = true)
        }
    }

    /**
     * Android's window for [pkg] is gone and its session never went further:
     * on Android 12–13 a tap beside it closes it without a word, and the
     * install would wait forever. Not cancelled here (a slow install looks the
     * same): the queue asks « Rouvrir » or « Annuler », and the answer, if
     * Android gives one meanwhile, clears it.
     */
    private fun checkAsk(pkg: String, force: Boolean = false) {
        val a = asks[pkg] ?: return
        if (unanswered == pkg || (!force && System.currentTimeMillis() - a.at < 1_500)) return
        val installer = getApplication<Application>().packageManager.packageInstaller
        val info = runCatching { installer.getSessionInfo(a.session) }.getOrNull() ?: return // over: its answer is on its way
        if (!Installer.looksDismissed(a.progress, info.progress)) return // answered, installing
        Journal.info(getApplication(), "Mise à jour", "$pkg : fenêtre d'Android fermée sans réponse")
        unanswered = pkg
    }

    /** « Rouvrir »: Android's window again, for the app waiting an answer. */
    fun reopenAsk() {
        val pkg = unanswered ?: return
        val a = asks[pkg] ?: run { unanswered = null; return }
        unanswered = null
        asks[pkg] = a.copy(at = System.currentTimeMillis())
        steps.asked()
        askStep = steps.text()
        if (!Installed.start(getApplication(), a.intent)) unanswered = pkg
    }

    /** « Annuler »: that install is dropped; Android answers « cancelled » (said here after 3 s if it stays silent). */
    fun cancelAsk() {
        val pkg = unanswered ?: return
        val a = asks[pkg] ?: run { unanswered = null; return }
        unanswered = null
        runCatching { getApplication<Application>().packageManager.packageInstaller.abandonSession(a.session) }
        viewModelScope.launch {
            delay(3_000)
            if (asks[pkg]?.session == a.session) Installer.done(pkg, false)
        }
    }

    /**
     * Downloads the newest APK of [pkg] (or [url]) and hands it to Android's
     * installer. The first time, Android must allow WuOS to install apps:
     * its page opens, and the user taps again once allowed.
     */
    fun install(context: Context, pkg: String, url: String? = releases[pkg]?.apkUrl, show: Boolean = true) {
        if (url == null) return
        // The owner's Tower restricted this phone (only once it joined): nothing installed.
        if (!ControlDevice.installsAllowed(context)) {
            Toast.makeText(context, ControlDevice.NO_INSTALL, Toast.LENGTH_LONG).show()
            return
        }
        if ((installing[pkg] ?: 100) < 100) return // already downloading
        if (stopped == pkg) stopped = null
        // One of ours (not WuOS itself, whose pill says it): its install screen ([InstallScreen]).
        val screen = pkg != context.packageName
        val expected = releases.values.firstOrNull { it.apkUrl == url } ?: UpdateCheck.lastRelease?.takeIf { it.apkUrl == url }
        if (screen && (flows[pkg]?.ended != false || flows[pkg]?.phase == InstallFlow.Phase.ALLOW)) flows = flows + (pkg to newFlow(pkg, expected))
        if (screen && show) showInstall(pkg)
        if (!Installer.allowed(context)) {
            if (screen && show) {
                // Said on the screen, in its words; it carries on by itself once allowed.
                flow(pkg) { it.needsAllow() }
                return
            }
            Toast.makeText(context, "Autorise WuOS à installer des applications, puis reviens et touche à nouveau", Toast.LENGTH_LONG).show()
            Installed.start(context, Installer.allowIntent(context))
            return
        }
        installing = installing + (pkg to 0)
        Installer.reasons.remove(pkg) // an old refusal's words, never this one's
        viewModelScope.launch {
            val file = File(context.cacheDir, "apk/$pkg.apk")
            val ok = Installer.download(
                url, file,
                onBytes = { done, total -> viewModelScope.launch { flow(pkg) { it.downloaded(done, total, System.currentTimeMillis()) } } },
            ) { p -> viewModelScope.launch { if (pkg in installing) installing = installing + (pkg to p.coerceAtMost(99)) } }
            if (!ok) {
                installing = installing - pkg
                Journal.warn(context, "Mise à jour", "$pkg : téléchargement impossible")
                flow(pkg) { it.fail("Téléchargement impossible : vérifie la connexion et réessaie.") }
                say(pkg, "Téléchargement impossible : vérifie la connexion et réessaie")
                next()
                return@launch
            }
            flow(pkg) { it.verifying() }
            // Our server announced its fingerprint and size: a different file is not installed.
            val matches = withContext(Dispatchers.IO) { Installer.matches(file, expected?.sha256, expected?.size) }
            if (!matches) {
                file.delete()
                installing = installing - pkg
                Journal.error(context, "Mise à jour", "$pkg : fichier refusé (empreinte ou taille différente)")
                flow(pkg) { it.checked(InstallFlow.Check.BAD, InstallFlow.Check.WAITING) }
                say(pkg, "Fichier refusé : il ne correspond pas à la version annoncée")
                next()
                return@launch
            }
            val sha = if (expected?.sha256 != null) InstallFlow.Check.OK else InstallFlow.Check.NONE
            // Signed by the family's registered key for this app (FamilyTrust), and really this app inside.
            if (!withContext(Dispatchers.IO) { app.wuos.apps.FamilyTrust.apkAllowed(context, pkg, file) }) {
                file.delete()
                installing = installing - pkg
                Journal.error(context, "Mise à jour", "$pkg : fichier refusé (signature ou appli différente)")
                flow(pkg) { it.checked(sha, InstallFlow.Check.BAD) }
                say(pkg, "Fichier refusé : il n'est pas signé par nous")
                next()
                return@launch
            }
            flow(pkg) { it.checked(sha, if (pkg in app.wuos.apps.FamilyTrust.CERTS) InstallFlow.Check.OK else InstallFlow.Check.NONE).installing() }
            installing = installing + (pkg to 100)
            Journal.info(context, "Mise à jour", "$pkg : téléchargé, confié à Android")
            runCatching { Installer.install(context, pkg, file) }.onFailure {
                Journal.error(context, "Mise à jour", "$pkg : installation impossible (${it.javaClass.simpleName})")
                installing = installing - pkg
                flow(pkg) { f -> f.fail("Installation impossible : Android n'a pas pris le fichier.") }
                say(pkg, "Installation impossible")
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
    /** « Faire un tour sur Android »: Android's own home now; the Home button brings WuOS back. False if there is none. */
    fun leaveNow(context: Context): Boolean {
        val home = Device.otherHomeIntent(context) ?: return false
        if (runCatching { context.startActivity(home) }.isFailure) return false
        away = true
        return true
    }

    /** « Revenir à mon Android »: Android's page of home screens, to choose its own one (Android does not let an app do it itself). */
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
        // WuOS's own Téléphone and Messages, always (the phone's own apps stay where they are).
        if (pkg == Family.PHONE || pkg == Family.MESSAGES) {
            want = if (pkg == Family.PHONE) Want.PHONE else Want.MESSAGES
            update(recordLaunch(layout, pkg))
            return true
        }
        if (pkg == Family.PASSWORDS) {
            want = Want.PASSWORDS
            update(recordLaunch(layout, pkg))
            return true
        }
        // Mail, Agenda, Calculatrice, Dictaphone, Galerie, Appareil photo, Dessins, Télécommande: each in its own
        // window, so that Android's recent apps show it as an app of its own (with its name and icon).
        OwnApp.ofPkg(pkg)?.let { own ->
            if (!app.wuos.OwnAppActivity.open(context, own)) return false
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
        return Installed.launch(context, pkg).also {
            if (it) update(recordLaunch(layout, pkg))
            // « Luminosité pour cette appli »: its level now, the phone's own back on the home.
            if (it) app.wuos.panel.AppBrightness.launched(context, pkg)
        }
    }

    fun isInstalled(pkg: String?) = pkg != null && apps.any { it.pkg == pkg }

    companion object {
        /** While WuOS is in front, our apps' updates are looked for this often. */
        const val UPDATES_EVERY_MS = 2 * 60_000L

        /** Kept for the whole run of WuOS's process: never cleared, like the home itself. */
        private val keeper = object : androidx.lifecycle.ViewModelStoreOwner {
            override val viewModelStore = androidx.lifecycle.ViewModelStore()
        }

        /**
         * The one model of WuOS's process, shared by the home ([app.wuos.MainActivity]) and
         * Réglages' window ([app.wuos.OwnAppActivity]): both show and change the same apps,
         * layout and settings, saved once. Only on the main thread (as any screen).
         */
        fun shared(app: Application): WuModel =
            androidx.lifecycle.ViewModelProvider(keeper, androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.getInstance(app))[WuModel::class.java]
    }
}
