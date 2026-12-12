package app.wuos

import android.app.ActivityManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import app.wuos.system.Safety
import app.wuos.ui.ImageViewerScreen
import app.wuos.ui.ProvideLook
import app.wuos.ui.WuTheme
import app.wuos.ui.applyLook
import app.wuos.viewer.Handed

/**
 * WuOS's image viewer, for the images other apps open (Android's « Ouvrir avec »:
 * ACTION_VIEW of an image), and Fold-Up's folders ([Handed.ACTION_VIEW_IMAGES]:
 * see [ImageViewerResultActivity]). In a process of its own (« :viewer », see the
 * manifest), as the camera is: a huge image, a broken file or a decoder's crash only
 * ever closes the viewer, never the home. Nothing of the home's state is used: its
 * look is read from Personnaliser's file (read only), the images only through the
 * links handed over. It never deletes a file itself (see [Handed]). Turning the
 * phone does not rebuild the window.
 */
open class ImageViewerActivity : ComponentActivity() {
    /** Personnaliser's choices (theme, fonts, text size): the Infos sheet and the Studio follow them. */
    private var prefs by mutableStateOf(Prefs())
    private var applied = false
    private var opened = Handed.Opened(emptyList(), 0)

    /** The links taken out with « Supprimer » (their paths go back to Fold-Up). */
    private val deleted = mutableStateListOf<String>()

    /** « Supprimer » shown: only for an app that waits for the answer and gave the paths (Fold-Up). */
    private var canDelete = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // WuOS in rescue (crashed twice): none of its screens.
        if (runCatching { Safety.inRescue(this) }.getOrDefault(false)) {
            close()
            return
        }
        opened = runCatching { read(intent) }.getOrNull() ?: Handed.Opened(emptyList(), 0)
        if (opened.items.isEmpty()) {
            runCatching { Toast.makeText(applicationContext, "Aucune image à montrer", Toast.LENGTH_SHORT).show() }
            close()
            return
        }
        canDelete = intent?.action == Handed.ACTION_VIEW_IMAGES && callingActivity != null && opened.items.any { it.path != null }
        savedInstanceState?.getStringArrayList(KEY_DELETED)?.let { deleted.addAll(it); answer() }
        describe()
        look()
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        runCatching { window.setBackgroundDrawable(ColorDrawable(Color.BLACK)) }
        setContent {
            WuTheme {
                ProvideLook(prefs) {
                    BackHandler { close() }
                    ImageViewerScreen(
                        items = opened.items.filter { it.uri !in deleted },
                        start = opened.start,
                        canDelete = canDelete,
                        onDelete = { item -> delete(item) },
                        onClose = { close() },
                        onSystemBars = { shown, darkIcons -> systemBars(shown, darkIcons) },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Back from the recent apps: the look may have changed in Personnaliser meanwhile.
        if (opened.items.isNotEmpty()) look()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_DELETED, ArrayList(deleted))
    }

    /** Left in the background and Android needs memory: the window goes (the answer, if any, is already set). */
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND && !isChangingConfigurations) close()
    }

    /** The images asked for: Fold-Up's list (links, paths, the one touched), or another app's one image. */
    private fun read(intent: Intent?): Handed.Opened? {
        if (intent == null) return null
        val clip = intent.clipData
        val fromClip = if (clip == null) emptyList() else (0 until clip.itemCount).map { clip.getItemAt(it)?.uri?.toString() }
        return if (intent.action == Handed.ACTION_VIEW_IMAGES) {
            val uris = fromClip.ifEmpty { listOf(intent.dataString) }
            Handed.build(uris, intent.getStringArrayExtra(Handed.EXTRA_PATHS)?.toList(), intent.getIntExtra(Handed.EXTRA_INDEX, 0))
        } else {
            Handed.build(listOf(intent.dataString ?: fromClip.firstOrNull()), null, 0)
        }
    }

    /** Out of the list (never deleted here); the answer to Fold-Up kept up to date, whatever closes the window. */
    private fun delete(item: Handed.Shown) {
        if (!canDelete || item.path == null || item.uri in deleted) return
        deleted.add(item.uri)
        answer()
        if (opened.items.all { it.uri in deleted }) close()
    }

    private fun answer() {
        val paths = Handed.toDelete(opened.items, deleted)
        if (paths.isEmpty()) setResult(RESULT_CANCELED)
        else setResult(RESULT_OK, Intent().putStringArrayListExtra(Handed.EXTRA_DELETE, paths))
    }

    /** Fold-Up's viewer lives in Fold-Up's task (to answer it): only it goes. Another app's: its own task too. */
    protected open fun close() {
        if (callingActivity != null) finish() else finishAndRemoveTask()
    }

    private fun systemBars(shown: Boolean, darkIcons: Boolean) {
        runCatching {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                isAppearanceLightStatusBars = darkIcons
                isAppearanceLightNavigationBars = darkIcons
                if (shown) show(WindowInsetsCompat.Type.systemBars()) else hide(WindowInsetsCompat.Type.systemBars())
            }
        }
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

    /** Its name and icon in the recent apps (Fold-Up's viewer leaves Fold-Up's own). */
    private fun describe() {
        if (callingActivity != null) return
        runCatching {
            val label = "Visionneuse"
            val icon = R.drawable.ic_gallery
            val description = when {
                Build.VERSION.SDK_INT >= 33 -> ActivityManager.TaskDescription.Builder().setLabel(label).setIcon(icon).build()
                Build.VERSION.SDK_INT >= 28 -> @Suppress("DEPRECATION") ActivityManager.TaskDescription(label, icon, 0)
                else -> @Suppress("DEPRECATION") ActivityManager.TaskDescription(label, ContextCompat.getDrawable(this, icon)?.toBitmap(192, 192))
            }
            setTaskDescription(description)
        }
    }

    private companion object {
        const val KEY_DELETED = "viewer.deleted"
    }
}

/**
 * The same viewer for Fold-Up ([Handed.ACTION_VIEW_IMAGES], opened for a result): a
 * second entry because an answer only comes back from a window in the asking app's
 * own task, while other apps' images open in a task of their own (see the manifest).
 */
class ImageViewerResultActivity : ImageViewerActivity()
