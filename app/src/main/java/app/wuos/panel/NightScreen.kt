package app.wuos.panel

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import app.wuos.apps.Installed

/**
 * Écran nuit: a dark, warm veil over everything, that touches go through. A
 * window over the other apps, so it needs « Afficher par-dessus les autres
 * applis ». Kept on by [ToolsService]; [ToolsState] decides when.
 */
object NightScreen {
    /** The darkest it goes (%): the screen must stay readable. */
    const val MAX_DIM = 80
    /** The amber at full warmth, so that the text keeps its colours (a little). */
    private const val MAX_AMBER = 0.30f

    private var veil: FrameLayout? = null

    fun allowed(context: Context): Boolean = runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    fun openPermission(context: Context) {
        if (!Installed.start(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)))) {
            Installed.start(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
    }

    val shown get() = veil != null

    /** Shown (or its shade changed). False if Android refused the window. */
    fun show(context: Context, dim: Int, warmth: Int): Boolean {
        val app = context.applicationContext
        if (!allowed(app)) return false
        val wm = app.getSystemService(WindowManager::class.java) ?: return false
        // Android 12+ lets touches through a window of another app only if it is at most
        // this opaque as a whole (else every touch below is blocked): the window gets that
        // alpha, its layers are drawn stronger to make up for it.
        val ceiling = maxOpacity(app)
        veil?.let { v ->
            paint(v, dim, warmth, ceiling)
            return true
        }
        val v = FrameLayout(app).apply {
            addView(View(app))
            addView(View(app))
        }
        paint(v, dim, warmth, ceiling)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            alpha = ceiling
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return runCatching { wm.addView(v, params) }.onSuccess { veil = v }.isSuccess
    }

    fun hide(context: Context) {
        val v = veil ?: return
        veil = null
        runCatching { context.applicationContext.getSystemService(WindowManager::class.java)?.removeView(v) }
    }

    /** The amber layer under the black one, each its share of the window's own alpha. */
    private fun paint(v: FrameLayout, dim: Int, warmth: Int, ceiling: Float) {
        val amber = (warmth.coerceIn(0, 100) / 100f * MAX_AMBER / ceiling).coerceIn(0f, 1f)
        val dark = (dim.coerceIn(0, MAX_DIM) / 100f / ceiling).coerceIn(0f, 1f)
        v.getChildAt(0).setBackgroundColor(Color.argb((amber * 255).toInt(), 255, 138, 0))
        v.getChildAt(1).setBackgroundColor(Color.argb((dark * 255).toInt(), 0, 0, 0))
    }

    private fun maxOpacity(context: Context): Float {
        val system = if (Build.VERSION.SDK_INT >= 31) runCatching {
            context.getSystemService(InputManager::class.java)?.maximumObscuringOpacityForTouch
        }.getOrNull() else null
        return (system ?: 0.8f).coerceIn(0.1f, MAX_DIM / 100f)
    }
}
