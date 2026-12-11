package app.wuos.camera

import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** The phone maker's own modes, as CameraX « extensions » offer them. */
enum class PhoneMode(val ext: Int, val title: String) {
    NIGHT(ExtensionMode.NIGHT, "Nuit"),
    PORTRAIT(ExtensionMode.BOKEH, "Portrait"),
    HDR(ExtensionMode.HDR, "HDR"),
    BEAUTY(ExtensionMode.FACE_RETOUCH, "Beauté"),
}

/**
 * Nuit, Portrait, HDR, Beauté: shown only when the phone's maker offers them to
 * CameraX for the lens in use. Anything going wrong (no maker library, a broken
 * one) just means none are shown: the camera itself never depends on them.
 */
class PhoneModes private constructor(private val manager: ExtensionsManager?) {
    /** The modes the lens of [base] (front or back) can do. */
    fun available(base: CameraSelector): Set<PhoneMode> {
        val m = manager ?: return emptySet()
        return PhoneMode.entries.filterTo(LinkedHashSet()) { mode -> runCatching { m.isExtensionAvailable(base, mode.ext) }.getOrDefault(false) }
    }

    /** The camera of [base] in [mode], or null if the phone can't (then the plain camera is used). */
    fun selector(base: CameraSelector, mode: PhoneMode): CameraSelector? {
        val m = manager ?: return null
        return runCatching { if (m.isExtensionAvailable(base, mode.ext)) m.getExtensionEnabledCameraSelector(base, mode.ext) else null }.getOrNull()
    }

    companion object {
        val NONE = PhoneModes(null)

        /** Asks CameraX (once the camera is ready); [NONE] on any failure. */
        suspend fun load(context: Context): PhoneModes = try {
            val provider = ProcessCameraProvider.awaitInstance(context)
            val future = ExtensionsManager.getInstanceAsync(context.applicationContext, provider)
            val manager = suspendCancellableCoroutine { cont ->
                future.addListener({ cont.resume(runCatching { future.get() }.getOrNull()) }, ContextCompat.getMainExecutor(context))
                cont.invokeOnCancellation { future.cancel(false) }
            }
            PhoneModes(manager)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // A maker library missing or broken (even a linkage error): no phone modes, the camera goes on.
            NONE
        }
    }
}
