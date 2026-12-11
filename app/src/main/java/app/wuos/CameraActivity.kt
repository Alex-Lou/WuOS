package app.wuos

import android.app.ActivityManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import app.wuos.apps.OwnApp
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import app.wuos.system.Safety
import app.wuos.ui.CameraScreen
import app.wuos.ui.ProvideLook
import app.wuos.ui.WuWindow
import app.wuos.ui.applyLook

/**
 * « Appareil photo » ([OwnApp.CAMERA]) in a window of its own, like the other
 * [OwnAppActivity] windows (its own entry in the recent apps, the same one back
 * when opened again), but in a process of its own (« :camera », see the
 * manifest): the camera, the phone maker's camera libraries and full-size
 * photos in memory never share the home's process, so a crash or a memory
 * shortage here only ever closes the camera. Nothing of the home's state is
 * used here: its look is read from Personnaliser's file (read only), its own
 * settings from its own small file ([app.wuos.camera.CamSettings]). Turning the
 * phone does not rebuild the window (the camera stays open, a video goes on).
 */
class CameraActivity : ComponentActivity() {
    /** Personnaliser's choices (theme, fonts, text size), read again each time the window comes back. */
    private var prefs by mutableStateOf(Prefs())
    private var applied = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // WuOS in rescue (crashed twice): none of its screens; the window goes, and its entry with it.
        if (runCatching { Safety.inRescue(this) }.getOrDefault(false)) {
            finishAndRemoveTask()
            return
        }
        describe()
        look()
        enableEdgeToEdge()
        setContent {
            WuWindow(window) {
                ProvideLook(prefs) {
                    val back = { finish() }
                    BackHandler { back() }
                    CameraScreen(onBack = back)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Back from the recent apps: the look may have changed in Personnaliser meanwhile.
        look()
    }

    /** Left in the recent apps and Android needs memory: the window goes (its entry stays, it opens afresh). */
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && !isChangingConfigurations) finish()
    }

    /** Personnaliser's file, small, read at once: the first frame already in the right colours. */
    private fun look() {
        runCatching {
            val read = JsonStore(this, "prefs.json", Prefs.serializer()).load() ?: Prefs()
            // A fresh process starts from the default look: always applied the first time.
            if (read != prefs || !applied) {
                prefs = read
                applyLook(read)
                applied = true
            }
        }
    }

    /** Its name and icon in the recent apps. */
    private fun describe() {
        runCatching {
            val own = OwnApp.CAMERA
            val description = when {
                Build.VERSION.SDK_INT >= 33 -> ActivityManager.TaskDescription.Builder().setLabel(own.label).setIcon(own.icon).build()
                Build.VERSION.SDK_INT >= 28 -> @Suppress("DEPRECATION") ActivityManager.TaskDescription(own.label, own.icon, 0)
                else -> @Suppress("DEPRECATION") ActivityManager.TaskDescription(own.label, ContextCompat.getDrawable(this, own.icon)?.toBitmap(192, 192))
            }
            setTaskDescription(description)
        }
    }
}
