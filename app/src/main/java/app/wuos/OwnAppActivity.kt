package app.wuos

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.wuos.apps.Installed
import app.wuos.apps.OwnApp
import app.wuos.apps.StoreModel
import app.wuos.apps.WuOsStore
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import app.wuos.remote.Remote
import app.wuos.system.Safety
import app.wuos.ui.AgendaScreen
import app.wuos.ui.AppIcon
import app.wuos.ui.CalcScreen
import app.wuos.ui.DrawingsScreen
import app.wuos.ui.GalleryScreen
import app.wuos.ui.MailScreen
import app.wuos.ui.ProvideLook
import app.wuos.ui.RemoteScreen
import app.wuos.ui.SettingsWindow
import app.wuos.ui.StoreScreen
import app.wuos.ui.VoiceScreen
import app.wuos.ui.WuModel
import app.wuos.ui.WuWindow
import app.wuos.ui.applyLook

/**
 * One of WuOS's own apps ([OwnApp]: Mail, Agenda, Calculatrice…) in a window of
 * its own, so that Android's recent apps (the square button) show it as an app
 * with its name and icon. One window per app, kept: its address (wuos://app/mail)
 * makes Android bring the same one back when it is opened again (a « document »,
 * see the manifest). Same look as the home ([WuWindow], [ProvideLook]), read from
 * Personnaliser's file: nothing of the home's [app.wuos.ui.WuModel] starts here,
 * except for Réglages ([OwnApp.SETTINGS]), which shows and changes the home's own
 * settings: it shares the home's model ([WuModel.shared], same process).
 * Back closes it (the home shows again); it stays in the recent apps.
 */
class OwnAppActivity : ComponentActivity() {
    /** What lives as long as the window, turning the phone included: the Télécommande's links. */
    class Keep(app: Application) : AndroidViewModel(app) {
        /** Made only for the Télécommande (the others never touch it). */
        val remote by lazy { Remote(app, viewModelScope) }

        /** Made only for Wu Store: its catalogue and installs, kept while the phone turns. */
        private val storeMade = lazy { StoreModel(app, viewModelScope, WuOsStore) }
        val store by storeMade

        override fun onCleared() {
            if (storeMade.isInitialized()) store.close()
        }
    }

    private val keep: Keep by viewModels()
    private lateinit var own: OwnApp

    /** Réglages only: the home's own model (made by the first of the two to ask, never twice). */
    private val model by lazy { WuModel.shared(application) }

    /** Personnaliser's choices (theme, fonts, text size), read again each time the window comes back. */
    private var prefs by mutableStateOf(Prefs())

    /** For the Watchdog and the mail's live link: this window, not the home (see OnScreen). */
    private val who get() = "app/" + own.id

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val asked = OwnApp.ofUri(intent?.dataString)
        // An address we don't know (never ours), or WuOS in rescue (crashed twice): no screen of
        // WuOS here; the window goes, and its entry in the recent apps with it.
        if (asked == null || Safety.inRescue(this)) {
            finishAndRemoveTask()
            return
        }
        // Appareil photo has its own window, in its own process (an old entry of the recent apps lands here).
        if (asked == OwnApp.CAMERA) {
            Installed.start(this, intent(this, OwnApp.CAMERA))
            finishAndRemoveTask()
            return
        }
        own = asked
        describe()
        // From a notification (a mail to open), unless Android brings back the window from the recent apps
        // (the same intent again) or rebuilds it (the phone turned): only once.
        if (savedInstanceState == null) take(intent)
        enableEdgeToEdge()
        setContent {
            WuWindow(window) {
                // Réglages: the home's settings live, as they change (Personnaliser inside it).
                ProvideLook(if (own == OwnApp.SETTINGS) model.prefs else prefs) {
                    // Back closes the window, back to the home (the screen's own Back, if any, comes first).
                    val back = { finish() }
                    BackHandler { back() }
                    when (own) {
                        OwnApp.MAIL -> MailScreen(admin = remember { app.wuos.security.SecurityStore.isAdmin(this@OwnAppActivity) }, onBack = back)
                        OwnApp.AGENDA -> AgendaScreen(onBack = back)
                        OwnApp.CALC -> CalcScreen(onBack = back)
                        OwnApp.VOICE -> VoiceScreen(onBack = back)
                        OwnApp.GALLERY -> GalleryScreen(onBack = back)
                        OwnApp.CAMERA -> Unit // its own window: CameraActivity (see onCreate)
                        OwnApp.DRAWINGS -> DrawingsScreen(onBack = back)
                        OwnApp.REMOTE -> RemoteScreen(keep.remote, onBack = back)
                        OwnApp.STORE -> StoreScreen(keep.store, onBack = back, appIcon = { pkg, size -> AppIcon(pkg, size, badge = false) })
                        OwnApp.SETTINGS -> SettingsWindow(model, onClose = back)
                    }
                }
            }
        }
    }

    /** Opened again (its icon, a notification) while its window is still there: the same window, and what it asks. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (::own.isInitialized) take(intent)
    }

    // What the home keeps on while WuOS is in front, kept on here too: this is WuOS on screen as well.
    override fun onStart() {
        super.onStart()
        if (!::own.isInitialized) return
        app.wuos.mail.MailPush.start(this, who)
        // Its look, before the first frame; and again back from the recent apps (changed in Personnaliser meanwhile?).
        // Réglages has the home's model instead, whose settings are always the latest.
        if (own != OwnApp.SETTINGS) look()
    }

    override fun onResume() {
        super.onResume()
        // Watched as the home is: a frozen screen gives the phone back to Android (Watchdog).
        if (::own.isInitialized) app.wuos.system.Watchdog.start(who)
        // Wu Store: back from Android's pages (an uninstall answered, an install allowed).
        if (::own.isInitialized && own == OwnApp.STORE) keep.store.resumed()
    }

    /**
     * Wu Store: Android's windows over it (install, the phone's scan) are steps of its install card.
     * Réglages: WuOS in front, as the home tells it (an update started here waits for it).
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (::own.isInitialized && own == OwnApp.STORE) keep.store.focus(hasFocus)
        if (::own.isInitialized && own == OwnApp.SETTINGS) model.setFront(who, hasFocus)
    }

    override fun onPause() {
        if (::own.isInitialized) app.wuos.system.Watchdog.stop(who)
        super.onPause()
    }

    override fun onStop() {
        if (::own.isInitialized) app.wuos.mail.MailPush.stop(who)
        // Réglages out of sight: surely no longer in front, even if its « focus lost » never came.
        if (::own.isInitialized && own == OwnApp.SETTINGS) model.setFront(who, false)
        super.onStop()
    }

    /**
     * Left in the recent apps and Android needs memory: the window goes (its entry stays,
     * it opens afresh), as nothing of ours keeps memory away from its screen.
     */
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && !isChangingConfigurations) finish()
    }

    /** A mail touched in its notification: WuMail opens it once shown (MailOpen). */
    private fun take(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (own == OwnApp.MAIL) app.wuos.mail.MailOpen.from(intent)
        // A photo or video to show, asked by the camera (its own process: told through this intent).
        if (own == OwnApp.GALLERY && intent.hasExtra(EXTRA_MEDIA)) {
            val id = intent.getLongExtra(EXTRA_MEDIA, -1L)
            if (id >= 0) runCatching { app.wuos.gallery.GalleryOpen.pending = app.wuos.gallery.GalleryOpen.Target(id, intent.getBooleanExtra(EXTRA_VIDEO, false)) }
        }
    }

    /**
     * Personnaliser's file, small, read at once (as the update card does): the
     * first frame already in the right colours. Nothing if it can't be read.
     */
    private fun look() {
        runCatching {
            val read = JsonStore(this, "prefs.json", Prefs.serializer()).load() ?: Prefs()
            if (read != prefs) {
                prefs = read
                applyLook(read)
            }
        }
    }

    /** Its name and icon in the recent apps (else Android shows « WuOS » and WuOS's icon). */
    private fun describe() {
        runCatching {
            val description = when {
                Build.VERSION.SDK_INT >= 33 -> ActivityManager.TaskDescription.Builder().setLabel(own.label).setIcon(own.icon).build()
                Build.VERSION.SDK_INT >= 28 -> @Suppress("DEPRECATION") ActivityManager.TaskDescription(own.label, own.icon, 0)
                else -> @Suppress("DEPRECATION") ActivityManager.TaskDescription(own.label, ContextCompat.getDrawable(this, own.icon)?.toBitmap(192, 192))
            }
            setTaskDescription(description)
        }
    }

    companion object {
        private const val EXTRA_MEDIA = "app.wuos.media"
        private const val EXTRA_VIDEO = "app.wuos.media.video"

        /**
         * The window of [app]: Android's own document per address, so opening Mail twice brings back
         * the same one (with its state), and each is its own entry in the recent apps. Appareil photo:
         * [CameraActivity], in its own process.
         */
        fun intent(context: Context, app: OwnApp): Intent =
            Intent(context, if (app == OwnApp.CAMERA) CameraActivity::class.java else OwnAppActivity::class.java)
                .setData(Uri.parse(app.uri))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Opens [app] in its window. False if Android refused (never a crash). */
        fun open(context: Context, app: OwnApp): Boolean = Installed.start(context, intent(context, app))

        /** The Galerie showing the photo or video [id] of MediaStore (or just the Galerie when null). */
        fun openMedia(context: Context, id: Long?, video: Boolean): Boolean =
            Installed.start(context, intent(context, OwnApp.GALLERY).apply { if (id != null) putExtra(EXTRA_MEDIA, id).putExtra(EXTRA_VIDEO, video) })
    }
}
