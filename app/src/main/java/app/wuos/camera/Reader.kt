package app.wuos.camera

import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

/**
 * The scanner's eye: looks at the camera's small frames (only their grey « Y »
 * plane, which is all ZXing needs), at most every [gapMs], on CameraX's own
 * background thread, and calls [found] (on that thread) with the first code read.
 * Nothing here runs once the scanner is left: the analysis is unbound then.
 */
class Reader(private val found: (String) -> Unit, private val gapMs: Long = 250) : ImageAnalysis.Analyzer {
    private val reader = MultiFormatReader().apply {
        setHints(mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(
                BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC,
                BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E,
                BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.ITF,
            ),
        ))
    }
    private var last = 0L
    private var bytes = ByteArray(0)
    private var turned = ByteArray(0)

    /** Every other look, the frame is also read turned a quarter: barcodes (lines) read only across. */
    private var tryTurned = false

    override fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - last < gapMs) return
            last = now
            val plane = image.planes[0]
            val w = image.width; val h = image.height
            val stride = plane.rowStride
            val buf = plane.buffer.apply { rewind() }
            if (bytes.size != w * h) bytes = ByteArray(w * h)
            // Rows copied one by one: the camera's rows can be longer than the picture (padding).
            for (y in 0 until h) {
                buf.position(y * stride)
                buf.get(bytes, y * w, minOf(w, buf.remaining()))
            }
            val text = read(bytes, w, h) ?: if (tryTurned) {
                if (turned.size != w * h) turned = ByteArray(w * h)
                for (y in 0 until h) for (x in 0 until w) turned[x * h + (h - 1 - y)] = bytes[y * w + x]
                read(turned, h, w)
            } else null
            tryTurned = !tryTurned
            if (text != null) found(text)
        } catch (_: Throwable) {
            // A bad frame is just skipped: the scanner never takes the window down.
        } finally {
            image.close()
        }
    }

    private fun read(data: ByteArray, w: Int, h: Int): String? = try {
        val source = PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false)
        reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
    }
}
