package app.wuos.panel

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The flashlight: the one toggle Android still lets a normal app flip itself.
 * [on] follows the real torch state (a system callback), so it stays right even
 * if another app changes it.
 */
object Torch {
    var on by mutableStateOf(false); private set
    var available by mutableStateOf(false); private set

    private var manager: CameraManager? = null
    private var cameraId: String? = null
    private var callback: CameraManager.TorchCallback? = null

    fun init(context: Context) {
        if (manager != null) return
        val m = context.applicationContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        manager = m
        cameraId = runCatching {
            m.cameraIdList.firstOrNull { id -> m.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        }.getOrNull()
        available = cameraId != null
        if (available) {
            val cb = object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(id: String, enabled: Boolean) { if (id == cameraId) on = enabled }
                override fun onTorchModeUnavailable(id: String) { if (id == cameraId) on = false }
            }
            callback = cb
            runCatching { m.registerTorchCallback(cb, null) }
        }
    }

    fun toggle() {
        val m = manager ?: return
        val id = cameraId ?: return
        runCatching { m.setTorchMode(id, !on) }
    }
}
