package app.wuos

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.wuos.ui.curtainTouch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import app.wuos.ui.CustomizeScreen
import app.wuos.ui.QuickPanel
import app.wuos.ui.SecurityLabyrinthScreen
import app.wuos.ui.SecurityReportScreen
import app.wuos.ui.DashScreen
import app.wuos.ui.DashTab
import app.wuos.ui.PhoneScreen
import app.wuos.ui.MessagesScreen
import app.wuos.ui.AppsScreen
import app.wuos.ui.ContactsScreen
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.apps.Family
import app.wuos.apps.Installed
import app.wuos.system.Device
import app.wuos.system.Safety
import app.wuos.ui.Carry
import app.wuos.ui.CarriedTile
import app.wuos.ui.LocalCarry
import app.wuos.ui.drop
import app.wuos.ui.carryHost
import app.wuos.ui.AppSheet
import app.wuos.ui.DrawerSheet
import app.wuos.ui.StoreSheet
import app.wuos.ui.DrawersScreen
import app.wuos.ui.HomeScreen
import app.wuos.ui.Splash
import app.wuos.ui.Wu
import app.wuos.ui.LiveScene
import app.wuos.ui.WuModel
import app.wuos.ui.WuWindow
import app.wuos.ui.ProvideLook
import app.wuos.apps.OwnApp

/**
 * What is on screen: the home, the drawers, or a screen the home opens. Réglages, Mail, Agenda,
 * Calculatrice, Dictaphone, Galerie, Dessins and Télécommande are not here: each opens in its
 * own window ([OwnAppActivity], its own entry in Android's recent apps). Personnaliser, Dash
 * and Applications are both: here when the home opens them, in Réglages' window from there.
 */
private enum class Screen { Home, Drawers, Customize, Security, Labyrinth, Report, Phone, Messages, Contacts, Apps, Passwords }

/** The sheet open over it, if any. */
private sealed interface Sheet {
    data class App(val pkg: String) : Sheet
    data class Drawer(val id: String?) : Sheet
    /** « Ranger »: which drawer an app carried off the home goes to. */
    data class Store(val pkg: String) : Sheet
}

class MainActivity : ComponentActivity() {
    /** Shared with Réglages' window ([OwnAppActivity]): one model for the whole of WuOS. */
    private val model: WuModel by lazy { WuModel.shared(application) }

    /** Bumped each time the Home button brings WuOS back: the screen goes back to the home. */
    private var homePresses by mutableIntStateOf(0)

    /** The boot screen shows once per start of the app, not each time it comes back. */
    private companion object {
        var booted = false

        /** Moved into a home task already in this run of the app (once only: never a loop). */
        var movedHome = false

        /** The home, for what runs while one of WuOS's windows is in front (Watchdog, MailPush; see OnScreen). */
        const val WHO = "home"
    }

    /** Started by Android's Home (a home task), not from WuOS's icon or another app. */
    private var startedAsHome = false

    /** In front or not (an installer's or a scan's window over WuOS): the updates wait for it. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!rescue) model.setFront(WHO, hasFocus)
    }

    /** WuOS crashed twice in a few minutes ([Safety]): only the rescue screen, and Home opens Android's. */
    private var rescue = false

    private fun androidHome() {
        val other = Device.otherHomeIntent(this)
        if (other == null || runCatching { startActivity(other) }.isFailure) Installed.start(this, Device.homeSettings)
    }

    // New mail at once while WuOS is on screen (the server tells of it); off screen, the 15-minute look.
    override fun onStart() {
        super.onStart()
        if (!rescue) app.wuos.mail.MailPush.start(this, WHO)
    }

    override fun onPause() {
        app.wuos.system.Watchdog.stop(WHO)
        // An app opened from the search, or WuOS left: not until that app's window is ready.
        app.wuos.keyboard.KeyboardAway.from(this)
        super.onPause()
    }

    override fun onStop() {
        app.wuos.mail.MailPush.stop(WHO)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Back from another app: its keyboard with it, before the home is even drawn.
        app.wuos.keyboard.KeyboardAway.everywhere(this)
        if (rescue) return
        // WuOS's screen in front: watched, so that a frozen WuOS gives the phone back to Android (Watchdog).
        app.wuos.system.Watchdog.start(WHO)
        // « Luminosité pour cette appli »: the home is back, so is the phone's own brightness.
        app.wuos.panel.AppBrightness.homeBack(this)
        // WuOS is the home screen but runs as an ordinary app (opened from its icon before):
        // the Home button then only brings this app back, and Android doesn't treat it as
        // going home (videos can't shrink into their little floating window). Start again as
        // the home screen, once.
        if (!startedAsHome && !movedHome && Device.isHome(this)) {
            movedHome = true
            finishAndRemoveTask()
            Installed.start(applicationContext, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(packageName))
        }
        if (isFinishing) return
        // « Assistant WuOS » found one of the screens that live inside the home (Téléphone, Contacts…): open it here.
        app.wuos.assist.Assistant.takePending()?.let { model.open(this, it) }
        // Another app asked to compose a number (WuOS is the phone app): the keypad, with it.
        app.wuos.call.Dial.take()?.let { number -> model.phone.dialing = number; model.want = WuModel.Want.PHONE }
        // An SMS notification, or another app (« send an SMS to… »): that conversation in WuOS.
        // A mail notification posted before WuMail had its own window: WuMail, which opens that mail.
        // (Theirs now open WuMail's window straight away; the mail waits in MailOpen.)
        if (openMail) { openMail = false; OwnAppActivity.open(this, OwnApp.MAIL) }
        // The Dictaphone's notification (an older one): back to the Dictaphone.
        if (openVoice) { openVoice = false; OwnAppActivity.open(this, OwnApp.VOICE) }
        // « Plus dans Personnaliser », from the keyboard's settings (space held): Personnaliser, on the keyboard.
        if (openKeyboard) { openKeyboard = false; model.want = WuModel.Want.KEYBOARD }
        // An Agenda reminder (an older one): the Agenda.
        if (openAgenda) { openAgenda = false; OwnAppActivity.open(this, OwnApp.AGENDA) }
        // A password file shared to WuOS (Google's « Exporter »): Mots de passe, on the list to tick.
        if (app.wuos.passwords.PasswordsInbox.waiting() && openPasswords) {
            openPasswords = false
            // During the guide (its passwords step): it steps aside for « Mots de passe », and comes back after.
            app.wuos.ui.Guide.stepAside()
            model.want = WuModel.Want.PASSWORDS
        }
        // « Mise à jour de WuOS » touched: the update starts at once (the home's pill shows how far).
        if (app.wuos.update.UpdateWatch.installAsked) {
            app.wuos.update.UpdateWatch.installAsked = false
            model.install(this, packageName, app.wuos.update.UpdateCheck.apkUrl)
        }
        app.wuos.sms.OpenThread.take()?.let { number ->
            if (number.isBlank()) { model.phone.close() } else model.phone.openWith(number)
            app.wuos.sms.OpenThread.draft?.let { model.phone.draft = it; app.wuos.sms.OpenThread.draft = null }
            model.want = WuModel.Want.CONVERSATION
        }
    }

    private var openMail = false
    private var openVoice = false
    private var openKeyboard = false
    private var openAgenda = false
    private var openPasswords = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startedAsHome = intent?.hasCategory(Intent.CATEGORY_HOME) == true
        // A new install: the guide (decided once, before anything of WuOS is written).
        app.wuos.ui.Guide.decide(this)
        // A newer build: a fresh start, out of rescue.
        Safety.newBuild(this, BuildConfig.BUILD_NUMBER)
        rescue = Safety.inRescue(this)
        if (rescue) {
            // The Home button, in rescue: Android's own home at once, nothing of WuOS's screens loaded.
            if (startedAsHome && Device.otherHomeIntent(this) != null) {
                androidHome()
                finish()
                return
            }
            setContent {
                app.wuos.ui.RescueScreen(
                    onAndroidHome = { androidHome() },
                    onHomeSettings = { Installed.start(this, Device.homeSettings) },
                    onRestart = { Safety.clear(this); recreate() },
                )
            }
            return
        }
        intent?.getStringExtra(app.wuos.sms.OpenThread.EXTRA)?.let { app.wuos.sms.OpenThread.pending = it }
        app.wuos.mail.MailOpen.from(intent)
        if (intent?.hasExtra(app.wuos.mail.MailWatch.EXTRA_OPEN) == true) openMail = true
        if (intent?.getBooleanExtra(app.wuos.voice.Voice.EXTRA_OPEN, false) == true) openVoice = true
        if (intent?.getBooleanExtra(app.wuos.keyboard.EXTRA_KEYBOARD_SETTINGS, false) == true) openKeyboard = true
        if (intent?.getBooleanExtra(app.wuos.system.AgendaAlerts.EXTRA_OPEN, false) == true) openAgenda = true
        if (intent?.getBooleanExtra(app.wuos.update.UpdateWatch.EXTRA_INSTALL, false) == true) app.wuos.update.UpdateWatch.installAsked = true
        if (intent?.getBooleanExtra(app.wuos.passwords.PasswordsInbox.EXTRA, false) == true) openPasswords = true
        // New mail while WuMail is closed: Android looks every 15 minutes (only when logged in).
        Thread { runCatching { app.wuos.mail.MailWatch.schedule(applicationContext) } }.start()
        // The Claude bubble is gone: its leftover notification channel and crash mark too (once, harmless after).
        Thread {
            runCatching { getSystemService(android.app.NotificationManager::class.java)?.deleteNotificationChannel("claude_bubble_wuos") }
            runCatching { java.io.File(filesDir, "bubble_paused").delete() }
        }.start()
        // A new WuOS: Android looks every 15 minutes too, even WuOS closed.
        Thread { runCatching { app.wuos.update.UpdateWatch.schedule(applicationContext) } }.start()
        // « Sauvegarde vers le PC » automatique: its nightly job is not kept across restarts, asked again here.
        Thread { runCatching { app.wuos.backup.PcBackupRun.schedule(applicationContext) } }.start()
        // Our apps updated at night (Wi-Fi, charging, at rest), unless switched off in Wu Store.
        Thread { runCatching { app.wuos.apps.AutoUpdateRun.schedule(applicationContext) } }.start()
        // Écran nuit's hours: Android forgets alarms when the phone restarts, and WuOS has no boot receiver.
        app.wuos.panel.NightSchedule.arm(applicationContext)
        // The Bouclier, if it was on: WuOS has no boot receiver, so it comes back with WuOS
        // (Android's « VPN permanent » brings it back by itself too). Nothing if it was off.
        runCatching { app.wuos.panel.ShieldState.restore(applicationContext) }
        if (savedInstanceState == null) sayIfUpdated()
        enableEdgeToEdge()
        setContent {
            // The theme, its background, the window and its bars in its colours: shared with OwnAppActivity.
            WuWindow(window) {
                    var splash by rememberSaveable { mutableStateOf(!booted) }
                    var screen by rememberSaveable { mutableStateOf(Screen.Home) }
                    /** The app whose page « Applications » opens on (from its menu), or null for the list. */
                    var appsStart by rememberSaveable { mutableStateOf<String?>(null) }
                    var query by rememberSaveable { mutableStateOf("") }
                    // Opened from the home's search bar: the drawers' search takes the keyboard at once.
                    var typing by remember { mutableStateOf(false) }
                    // Sheets are not kept across a rotation: one less state to restore.
                    var sheet by remember { mutableStateOf<Sheet?>(null) }
                    // The WuOS panel, pulled down from the top of the home screen.
                    var panelOpen by remember { mutableStateOf(false) }
                    val context = LocalContext.current

                    // Whether WuOS is the phone's home screen: then Back on the home does nothing.
                    var isHome by rememberSaveable { mutableStateOf(false) }
                    val updatesScope = rememberCoroutineScope()
                    LifecycleResumeEffect(Unit) {
                        isHome = Device.isHome(context)
                        model.away = false // opened again after "Quitter WuOS"
                        model.refreshIfOld()
                        // Our apps' updates: looked for at once, then every 2 min while WuOS stays in
                        // front; stopped as soon as it leaves the screen (nothing runs off screen).
                        val updates = updatesScope.launch {
                            while (true) {
                                model.checkOurApps()
                                kotlinx.coroutines.delay(WuModel.UPDATES_EVERY_MS)
                            }
                        }
                        onPauseOrDispose { updates.cancel() }
                    }
                    LaunchedEffect(homePresses) {
                        if (homePresses == 0) return@LaunchedEffect
                        screen = Screen.Home
                        query = ""
                        sheet = null
                        panelOpen = false
                        model.hideInstall() // it goes on behind, its pill still shows it
                    }

                    val becomeHome = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                        isHome = Device.isHome(context)
                    }
                    val askBecomeHome = {
                        Device.becomeHomeIntent(context)?.let { intent ->
                            runCatching { becomeHome.launch(intent) }.onFailure { Installed.start(context, Device.homeSettings) }
                        }
                        Unit
                    }
                    // The card "En faire l'accueil" on the home, until "Plus tard" (asked again at the next start).
                    var later by rememberSaveable { mutableStateOf(false) }
                    // The category Personnaliser opens on (the keyboard's, from the keyboard), then none.
                    var customizeStart by remember { mutableStateOf<String?>(null) }
                    // Dash's tab (kept when coming back from the labyrinth or the report).
                    var dashTab by rememberSaveable { mutableStateOf(DashTab.OVERVIEW) }

                    // An icon asked for WuOS's Téléphone or Messages (see WuModel.open).
                    LaunchedEffect(model.want) {
                        val want = model.want ?: return@LaunchedEffect
                        model.want = null
                        query = ""
                        when (want) {
                            WuModel.Want.PHONE -> screen = Screen.Phone
                            WuModel.Want.MESSAGES -> { model.phone.close(); screen = Screen.Messages }
                            WuModel.Want.SECURITY -> { dashTab = DashTab.OVERVIEW; screen = Screen.Security }
                            WuModel.Want.CONTACTS -> screen = Screen.Contacts
                            WuModel.Want.PASSWORDS -> screen = Screen.Passwords
                            WuModel.Want.KEYBOARD -> { customizeStart = "keyboard"; screen = Screen.Customize }
                            // A conversation already open in the store (OpenThread): shown as it is.
                            WuModel.Want.CONVERSATION -> screen = Screen.Messages
                        }
                    }

                    BackHandler(enabled = !splash && (screen != Screen.Home || query.isNotEmpty() || isHome)) {
                        when {
                            query.isNotEmpty() -> query = ""
                            screen == Screen.Labyrinth -> screen = Screen.Security
                            screen == Screen.Report -> screen = Screen.Security
                            screen == Screen.Messages && model.phone.threadWith.isNotEmpty() -> model.phone.close()
                            screen != Screen.Home -> screen = Screen.Home
                            // On the home screen of the phone, Back stays here.
                        }
                    }

                    if (splash || !model.ready) {
                        Splash(model.ours.count { model.isInstalled(it.pkg) }) {
                            booted = true
                            splash = false
                        }
                        return@WuWindow
                    }

                    // The guide (a new install, or « Refaire le guide »): over everything until it ends.
                    if (app.wuos.ui.Guide.open && !app.wuos.ui.Guide.away) {
                        app.wuos.ui.GuideScreen(model)
                        return@WuWindow
                    }

                    // An app carried out of a drawer: the home comes up to take it.
                    val carry = remember { Carry() }
                    // The menu opened by the long press closes when the finger slides on (the app follows it instead).
                    LaunchedEffect(carry.slides) { if (carry.slides > 0) sheet = null }
                    // The guide stepped aside for « Mots de passe »: any way out of it (Home button too) brings the guide back.
                    // (Only on leaving it: the guide steps aside a moment before « Mots de passe » shows.)
                    var inPasswords by remember { mutableStateOf(false) }
                    LaunchedEffect(screen) {
                        if (screen == Screen.Passwords) inPasswords = true
                        else if (inPasswords) { inPasswords = false; app.wuos.ui.Guide.comeBack() }
                    }
                    LaunchedEffect(carry.active) {
                        if (carry.active && carry.from == null) {
                            query = ""
                            screen = Screen.Home
                        }
                    }

                    LiveScene(
                        model.prefs.liveScene, running = screen == Screen.Home, Modifier.fillMaxSize(),
                        companion = app.wuos.ui.companion.SceneCompanion.part(model.prefs, androidx.compose.ui.platform.LocalContext.current),
                    )

                    // The two curtains held by the thumb: the drawers (raised from the home) and the panel (pulled from the top).
                    val curtainScope = rememberCoroutineScope()
                    val drawers = remember {
                        app.wuos.ui.Curtain(curtainScope, opensDown = false, open = screen == Screen.Drawers, stiffness = 700f) { open ->
                            if (!open) { query = ""; screen = Screen.Home } else if (screen != Screen.Drawers) screen = Screen.Drawers
                        }
                    }
                    val panel = remember { app.wuos.ui.Curtain(curtainScope, opensDown = true, open = false) { panelOpen = it } }
                    val homeCurtains = remember { app.wuos.ui.HomeCurtains(drawers, panel) }
                    val focus = androidx.compose.ui.platform.LocalFocusManager.current
                    LaunchedEffect(screen) {
                        // Before anything else: the keyboard goes as the drawers start to close (their field lives until
                        // their effect has played), and as any screen is left.
                        if (screen != Screen.Drawers) { focus.clearFocus(force = true); app.wuos.keyboard.KeyboardAway.from(this@MainActivity) }
                        when {
                            screen == Screen.Drawers -> drawers.settle(true)
                            screen == Screen.Home -> drawers.settle(false) // also when an app is carried out: it glides down as before
                            else -> drawers.snap(false) // another screen: at once
                        }
                    }
                    LaunchedEffect(panelOpen) { panel.settle(panelOpen) }
                    val drawersShown by remember { derivedStateOf { drawers.progress > 0f } }
                    val homeCovered by remember { derivedStateOf { drawers.progress >= 1f && !drawers.held } }
                    val panelShown by remember { derivedStateOf { panel.progress > 0f } }
                    // The drawers' passage (Personnaliser, « Menu des apps »): the silk sheet, a jellyfish, an origami, a black hole, or a slide.
                    val silk = app.wuos.ui.rememberSilk(drawers, app.wuos.ui.passageFor(model.prefs))
                    // Méduse, Origami, Trou noir: the thumb starts the effect, which plays at its pace (Personnaliser).
                    val passage = app.wuos.ui.passageFor(model.prefs)
                    SideEffect {
                        drawers.pace = if (silk.lively && passage != null && passage != app.wuos.ui.Passage.SILK) model.prefs.passagePace.ms else null
                    }
                    val blurs = app.wuos.ui.veilBlurs(silk.lively)

                    // Personnaliser's choices (icons, text size), shared with OwnAppActivity; and the app carried.
                    ProvideLook(model.prefs) { CompositionLocalProvider(LocalCarry provides carry) {
                      Box(
                          Modifier.fillMaxSize()
                              .onSizeChanged { drawers.height = it.height * 0.88f; panel.height = it.height * 0.5f }
                              .curtainTouch(drawers, panel)
                              .carryHost(carry) { pkg, at ->
                              drop(model, carry, pkg, at, onStore = { sheet = Sheet.Store(it) })?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                          },
                      ) {
                        AnimatedContent(
                            // The drawers are a curtain over the home (below), not a screen of their own here.
                            targetState = if (screen == Screen.Drawers) Screen.Home else screen,
                            transitionSpec = {
                                if (targetState != Screen.Home) {
                                    (slideInVertically { it / 3 } + fadeIn()) togetherWith fadeOut()
                                } else {
                                    fadeIn() togetherWith (slideOutVertically { it / 3 } + fadeOut())
                                }
                            },
                            label = "screen",
                        ) { current ->
                            when (current) {
                                Screen.Home, Screen.Drawers -> if (!homeCovered) Box(Modifier.fillMaxSize().graphicsLayer {
                                    // Under the water: seen through it, blurred, until the veil has covered it.
                                    alpha = 1f - app.wuos.ui.smooth(0.6f, 1f, drawers.progress)
                                    if (blurs) {
                                        // Decal: nothing smeared in from the screen's sides.
                                        val r = 22.dp.toPx() * maxOf(drawers.progress, panel.progress)
                                        renderEffect = if (r > 0.5f) androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Decal) else null
                                    }
                                }) {
                                  HomeScreen(
                                    model,
                                    onOpenDrawers = { query = ""; screen = Screen.Drawers },
                                    onSearch = { query = ""; typing = true; screen = Screen.Drawers },
                                    // Réglages: its own window, kept in the recent apps.
                                    onSettings = { query = ""; OwnAppActivity.open(context, OwnApp.SETTINGS) },
                                    onCustomize = { query = ""; screen = Screen.Customize },
                                    onAppMenu = { sheet = Sheet.App(it) },
                                    onBecomeHome = if (isHome || later) null else askBecomeHome,
                                    onLater = { later = true },
                                    onSecurity = { query = ""; dashTab = DashTab.MEMOCAT; screen = Screen.Security },
                                    onPullDown = { panelOpen = true },
                                    curtains = homeCurtains,
                                  )
                                }
                                Screen.Customize -> key(customizeStart) { CustomizeScreen(model, start = customizeStart, onBack = { customizeStart = null; screen = Screen.Home }) }
                                Screen.Security -> DashScreen(
                                    model.security, dashTab, { dashTab = it }, onBack = { screen = Screen.Home },
                                    onOpenLabyrinth = { screen = Screen.Labyrinth }, onOpenReport = { screen = Screen.Report },
                                )
                                Screen.Labyrinth -> SecurityLabyrinthScreen(model.security, onBack = { screen = Screen.Security })
                                Screen.Report -> SecurityReportScreen(model.security, onBack = { screen = Screen.Security })
                                Screen.Phone -> PhoneScreen(model.phone, onBack = { screen = Screen.Home }) { number ->
                                    model.phone.openWith(number)
                                    screen = Screen.Messages
                                }
                                Screen.Messages -> MessagesScreen(model.phone, onBack = { model.phone.close(); screen = Screen.Home })
                                // From an app's menu (« Infos »), on its page: back to the home.
                                Screen.Apps -> AppsScreen(model, appsStart, onBack = { screen = Screen.Home })
                                Screen.Passwords -> app.wuos.ui.PasswordsScreen(
                                    // Sent by the guide: back to it (at its step), once the file is in or given up.
                                    onBack = { app.wuos.ui.Guide.comeBack(); screen = Screen.Home },
                                    onImported = { n ->
                                        if (app.wuos.ui.Guide.away) {
                                            app.wuos.ui.Guide.imported(this@MainActivity, n)
                                            app.wuos.ui.Guide.comeBack()
                                            screen = Screen.Home
                                        }
                                    },
                                )
                                Screen.Contacts -> ContactsScreen(
                                    model.phone,
                                    onBack = { screen = Screen.Home },
                                    onMessage = { number -> model.phone.openWith(number); screen = Screen.Messages },
                                )
                            }
                        }

                        // Raised over the home as a silk sheet, from the thumb's point; still, the drawers themselves.
                        if (drawersShown || screen == Screen.Drawers || silk.draped) {
                            app.wuos.ui.SilkSheet(silk, fill = {
                                // See-through while it moves; gone once open (the drawers on WuOS's own background, as always).
                                Wu.elev1.copy(alpha = (if (blurs) 0.62f else 0.88f) * (1f - app.wuos.ui.smooth(0.7f, 1f, drawers.progress)))
                            }) {
                                DrawersScreen(
                                    model, query, { query = it },
                                    onClose = { query = ""; screen = Screen.Home },
                                    onAppMenu = { sheet = Sheet.App(it) },
                                    onEditDrawer = { sheet = Sheet.Drawer(it) },
                                    curtain = drawers,
                                    typing = typing,
                                    onTyping = { typing = false },
                                )
                            }
                        }

                        CarriedTile(carry)
                      }

                        when (val s = sheet) {
                            is Sheet.App -> AppSheet(model, s.pkg, onInfo = { appsStart = s.pkg; screen = Screen.Apps }) { sheet = null }
                            is Sheet.Drawer -> DrawerSheet(model, s.id) { sheet = null }
                            is Sheet.Store -> StoreSheet(model, s.pkg) { sheet = null }
                            null -> {}
                        }

                        BackHandler(enabled = panelOpen) { panelOpen = false }
                        if (panelOpen || panelShown) QuickPanel(
                            onClose = { panelOpen = false },
                            onOpenSettings = { panelOpen = false; query = ""; OwnAppActivity.open(context, OwnApp.SETTINGS) },
                            curtain = panel,
                        )
                        // Installing or updating one of our apps: its screen over everything (drawn in WuOS's window,
                        // never a dialog: Android's window waits for WuOS to have the focus).
                        model.shownInstall?.let { app.wuos.ui.InstallScreen(model, it) }
                    } }
            }
        }
    }

    /** The Home button, while WuOS is the home screen. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (rescue) { if (intent.hasCategory(Intent.CATEGORY_HOME)) androidHome(); return }
        if (intent.hasCategory(Intent.CATEGORY_HOME)) { homePresses++; app.wuos.keyboard.KeyboardAway.from(this) }
        intent.getStringExtra(app.wuos.sms.OpenThread.EXTRA)?.let { app.wuos.sms.OpenThread.pending = it }
        app.wuos.mail.MailOpen.from(intent)
        if (intent.hasExtra(app.wuos.mail.MailWatch.EXTRA_OPEN)) openMail = true
        if (intent.getBooleanExtra(app.wuos.voice.Voice.EXTRA_OPEN, false)) openVoice = true
        if (intent.getBooleanExtra(app.wuos.keyboard.EXTRA_KEYBOARD_SETTINGS, false)) openKeyboard = true
        if (intent.getBooleanExtra(app.wuos.system.AgendaAlerts.EXTRA_OPEN, false)) openAgenda = true
        if (intent.getBooleanExtra(app.wuos.update.UpdateWatch.EXTRA_INSTALL, false)) app.wuos.update.UpdateWatch.installAsked = true
        if (intent.getBooleanExtra(app.wuos.passwords.PasswordsInbox.EXTRA, false)) openPasswords = true
    }

    /**
     * Android closes WuOS while it updates itself, so its "installed" message
     * never shows: say it here, on the first start of a newer build.
     */
    private fun sayIfUpdated() {
        val seen = getSharedPreferences("wuos", MODE_PRIVATE)
        val last = seen.getInt("build", 0)
        val now = BuildConfig.BUILD_NUMBER
        if (last != 0 && now > last) Toast.makeText(this, "WuOS mis à jour (version ${BuildConfig.VERSION_NAME})", Toast.LENGTH_LONG).show()
        if (last != now) seen.edit().putInt("build", now).apply()
    }
}
