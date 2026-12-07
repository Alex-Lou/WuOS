package app.wuos.panel

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The flashlight: the one toggle Android still lets a normal app flip itself.
 * [on] follows the real torch state (a system callback), so it stays right even
 * if another app changes it. Its strength where the phone allows it (Android 13+),
 * and its modes (SOS, stroboscope, bougie), played here while the tools'
 * service keeps WuOS awake ([ToolsService]).
 */
object Torch {
    var on by mutableStateOf(false); private set
    var available by mutableStateOf(false); private set
    /** The strongest level, or 1 when the strength cannot be chosen. */
    var maxLevel by mutableStateOf(1); private set
    /** The mode playing (never [TorchMode.CONTINUOUS]: that one needs nothing kept running), or null. */
    var playing by mutableStateOf<TorchMode?>(null); private set

    /** Lit for the person: on, or a mode blinking (its dark moments too). */
    val lit get() = on || playing != null
    val adjustable get() = maxLevel > 1

    private var manager: CameraManager? = null
    private var cameraId: String? = null
    private var callback: CameraManager.TorchCallback? = null
    private val handler = Handler(Looper.getMainLooper())
    private var steps: TorchSteps? = null
    private val tick = object : Runnable {
        override fun run() {
            val s = steps?.next() ?: return
            light(s.level)
            handler.postDelayed(this, s.ms)
        }
    }

    fun init(context: Context) {
        if (manager != null) return
        val m = context.applicationContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        manager = m
        cameraId = runCatching {
            m.cameraIdList.firstOrNull { id -> m.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        }.getOrNull()
        available = cameraId != null
        if (Build.VERSION.SDK_INT >= 33) cameraId?.let { id ->
            maxLevel = runCatching { m.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) }.getOrNull()?.coerceAtLeast(1) ?: 1
        }
        if (available) {
            val cb = object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(id: String, enabled: Boolean) { if (id == cameraId) on = enabled }
                override fun onTorchModeUnavailable(id: String) {
                    if (id != cameraId) return
                    on = false
                    // The camera taken by another app: a mode cannot go on blinking.
                    if (playing != null) stopMode(context.applicationContext)
                }
            }
            callback = cb
            runCatching { m.registerTorchCallback(cb, null) }
        }
    }

    /** The chosen strength, never above what the phone allows. */
    fun strength(context: Context): Int {
        val s = ToolsState.prefs(context).torchStrength
        return if (s <= 0) maxLevel else s.coerceIn(1, maxLevel)
    }

    fun toggle(context: Context) {
        init(context)
        if (lit) off(context) else turnOn(context)
    }

    /** On in the chosen mode: Continu at once, the others played by [tick] with the tools' service. */
    fun turnOn(context: Context) {
        init(context)
        if (!available) return
        stopSteps()
        when (val mode = ToolsState.prefs(context).torchMode) {
            TorchMode.CONTINUOUS -> { playing = null; light(strength(context)) }
            else -> {
                playing = mode
                steps = TorchSteps(mode, strength(context))
                handler.post(tick)
            }
        }
        ToolsState.changed(context)
    }

    /** Off, and its mode with it. */
    fun off(context: Context) {
        val was = playing != null
        stopSteps()
        playing = null
        light(0)
        if (was) ToolsState.changed(context)
    }

    /** The strength moved: felt at once when lit steadily; a mode takes it at its next start. */
    fun strengthChanged(context: Context) {
        if (playing != null) turnOn(context) else if (on) light(strength(context))
    }

    private fun stopMode(context: Context) {
        stopSteps()
        playing = null
        ToolsState.changed(context)
    }

    private fun stopSteps() {
        handler.removeCallbacks(tick)
        steps = null
    }

    /** 0: off; otherwise that strength where the phone allows it, plain on elsewhere. */
    private fun light(level: Int) {
        val m = manager ?: return
        val id = cameraId ?: return
        runCatching {
            if (level <= 0) m.setTorchMode(id, false)
            else if (Build.VERSION.SDK_INT >= 33 && maxLevel > 1) m.turnOnTorchWithStrengthLevel(id, level.coerceIn(1, maxLevel))
            else m.setTorchMode(id, true)
        }
    }
}
