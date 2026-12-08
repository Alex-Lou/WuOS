package app.wuos.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.wuos.remote.Remote
import kotlinx.coroutines.delay

/** The bar over the full-screen picture folds back after this long untouched (ms). */
private const val BAR_MS = 3000L

/**
 * The picture alone on the whole screen, Android's bars hidden: with a small
 * ⋯ that unfolds the keys (see [ScreenOverlay]), or the gamepad (🎮, see
 * [GameScreen]). [locked] (⛶ or 🎮): the phone kept on its side; otherwise
 * (the phone turned on its side on « Écran ») turning it upright again gives
 * the usual screen back. The picture stays the same from one to the other
 * (no new video). Back or ✕ leaves.
 */
@Composable
fun RemoteFullScreen(remote: Remote, link: Remote.Link, locked: Boolean, onExit: () -> Unit) {
    if (locked) Immersive(onExit) else BarsHidden(onExit)
    ScreenStage(remote, link, onExit)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenStage(remote: Remote, link: Remote.Link, onExit: () -> Unit) {
    val game = remote.game
    val ask = remember { KeyboardAsk() }
    // The keyboard takes the bottom: the picture shrinks above it (still whole, in sight).
    Box(Modifier.fillMaxSize().background(Color.Black).imePadding()) {
        LiveScreen(remote, link, touch = !game, fill = game && remote.profile.fill)
        if (remote.sound) RemoteSound(remote, link, Modifier.align(Alignment.TopStart).padding(8.dp))
        if (game) GameScreen(remote, link, onExit = { remote.game(false) })
        else {
            // While typing, only the small ⋯ stays (the picture keeps all its height); it opens a short row of shortcuts.
            ScreenOverlay(remote, link, ask, onExit, WindowInsets.isImeVisible, Modifier.align(Alignment.TopEnd))
            PcKeyboard(remote, link, ask)
        }
    }
}

/**
 * Over the full-screen picture: a small ⋯; touched, the keys unfold
 * (🎮, the owner's shortcuts, ✎ to change them, ⌨, 🔊, ⚙ Souris, ✕), and
 * fold back after [BAR_MS] untouched (not while a panel is open). All the
 * rest of the picture stays the trackpad.
 */
@Composable
private fun ScreenOverlay(remote: Remote, link: Remote.Link, ask: KeyboardAsk, onExit: () -> Unit, typing: Boolean, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    var used by remember { mutableIntStateOf(0) }
    var mouse by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    // The keyboard coming or going starts afresh: folded.
    LaunchedEffect(typing) { open = false }
    LaunchedEffect(open, used, mouse, editing) { if (open && !mouse && !editing) { delay(BAR_MS); open = false } }
    /** Each touch on the bar keeps it unfolded a while longer. */
    fun tap(action: () -> Unit): () -> Unit = { used++; action() }
    Box(modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(8.dp)) {
        if (!open) Floating("⋯") { open = true }
        else if (typing) {
            // Keyboard up: one thin row over the picture; the buttons never take the focus, so the keyboard stays.
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                remote.shortcuts.forEach { s -> Floating(s.label, tap { remote.shortcut(link, s) }) }
                Floating("⌨", tap { ask.close() })
            }
        } else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Floating(gameLabel(false), tap { remote.game(true) })
            remote.shortcuts.forEach { s -> Floating(s.label, tap { remote.shortcut(link, s) }) }
            Floating("✎", tap { editing = true })
            Floating("⌨", tap { ask.open() })
            Floating(soundLabel(remote.sound), tap { remote.sound(!remote.sound) })
            Floating(MOUSE_LABEL, tap { mouse = true })
            Floating("✕", onExit)
        }
    }
    if (mouse) MouseDialog(remote) { mouse = false; used++ }
    if (editing) ShortcutEditor(remote) { editing = false; used++ }
}

private fun activityOf(context: Context): Activity? =
    generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

/** Android's bars hidden (a swipe from the edge shows them a moment), the picture under the notch too. Returns the notch's old mode. */
private fun hideBars(window: Window?, view: View): Int? {
    val bars = window?.let { WindowCompat.getInsetsController(it, view) }
    bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    bars?.hide(WindowInsetsCompat.Type.systemBars())
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || window == null) return null
    val notch = window.attributes.layoutInDisplayCutoutMode
    window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
    return notch
}

/** Android's bars and the notch as they were. */
private fun showBars(window: Window?, view: View, notch: Int?) {
    window?.let { WindowCompat.getInsetsController(it, view) }?.show(WindowInsetsCompat.Type.systemBars())
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && notch != null) window?.let { w ->
        w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = notch }
    }
}

/**
 * Plein écran (⛶, 🎮): the phone on its side (either way), Android's bars
 * hidden, the screen kept on. All put back on leaving.
 */
@Composable
private fun Immersive(onExit: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    BackHandler(onBack = onExit)
    DisposableEffect(Unit) {
        val activity = activityOf(context)
        val window = activity?.window
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val notch = hideBars(window, view)
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            // Turning the phone rebuilds the screen: stay as we are then.
            if (activity?.isChangingConfigurations != true) {
                showBars(window, view, notch)
                // Not « as it was before »: after the turn, that would be the landscape itself.
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
}

/**
 * The phone turned on its side on « Écran »: Android's bars hidden while it
 * is, the screen kept on; the phone free to turn back (all put back then).
 */
@Composable
private fun BarsHidden(onExit: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    BackHandler(onBack = onExit)
    DisposableEffect(Unit) {
        val window = activityOf(context)?.window
        val notch = hideBars(window, view)
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            showBars(window, view, notch)
        }
    }
}
