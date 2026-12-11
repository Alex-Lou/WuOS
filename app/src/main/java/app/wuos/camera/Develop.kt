package app.wuos.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import app.wuos.gallery.Media
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Photos that need work before they are kept: one taken with a filter or in
 * 1:1 (the camera's file → the filter, the centre square → a new photo in
 * Pictures/WuOS, its EXIF kept), and the Studio's copies (never over the
 * original). One at a time (a full photo takes tens of MB), off the screen's
 * thread; a photo taken is never lost: if the work fails, it is kept as taken.
 */
object Develop {
    /** Outlives the screen for the few seconds a photo still needs (the camera's process only). */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val one = Mutex()

    /** EXIF kept from the camera's file on the copy (the pixels' size is set apart). Names only: older phones just find none. */
    @SuppressLint("InlinedApi")
    private val KEPT = arrayOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_ISO_SPEED_RATINGS, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
        ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_FLASH, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
    )

    /**
     * The photo in [file] (just taken, in the cache) with [filter] and, when [square], only its
     * centre square, saved as a new photo; [done] then gets its address (null: not saved) on the
     * screen's thread. [file] is deleted once done.
     */
    fun photo(context: Context, file: File, filter: Filter, square: Boolean, done: (Uri?) -> Unit) {
        val app = context.applicationContext
        scope.launch {
            val uri = one.withLock {
                try {
                    runCatching { developed(app, file, filter, square) }.getOrNull()
                        ?: runCatching { publish(app, Shots.name("WuOS_", "jpg"), file) }.getOrNull()
                } finally {
                    file.delete()
                }
            }
            withContext(Dispatchers.Main) { runCatching { done(uri) } }
        }
    }

    private fun developed(context: Context, file: File, filter: Filter, square: Boolean): Uri? {
        var bmp = Render.decodeRaw(file, Render.FULL) ?: return null
        val tmp = File(context.cacheDir, "developed_${System.nanoTime()}.jpg")
        try {
            if (square) {
                // The centre square of the sensor's picture is the centre square once upright: its EXIF turn stays valid.
                val (x, y, side) = CropMath.centreSquare(bmp.width, bmp.height)
                val cut = Bitmap.createBitmap(bmp, x, y, side, side)
                if (cut !== bmp) bmp.recycle()
                bmp = cut
            }
            if (!filter.natural) {
                val out = Render.look(bmp, filter.matrix, filter.vignette)
                bmp.recycle()
                bmp = out
            }
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            exif(from = { ExifInterface(file.path) }, to = tmp, width = bmp.width, height = bmp.height, keepOrientation = true)
            return publish(context, Shots.name("WuOS_", "jpg"), tmp)
        } catch (_: OutOfMemoryError) {
            return null
        } finally {
            bmp.recycle()
            tmp.delete()
        }
    }

    /**
     * The Studio's copy of [original] through [state]: read at full size (at most [Render.FULL],
     * smaller again if memory runs short), saved as a new photo beside it. Null when it can't be.
     */
    suspend fun copy(context: Context, original: Uri, state: EditState): Uri? = withContext(Dispatchers.Default) {
        one.withLock {
            var max = Render.FULL
            while (max >= 1024) {
                val tmp = File(context.cacheDir, "studio_${System.nanoTime()}.jpg")
                var src: Bitmap? = null
                var out: Bitmap? = null
                try {
                    src = Render.decodeUpright(context, original, max) ?: return@withLock null
                    out = Render.apply(src, state)
                    src.recycle(); src = null
                    tmp.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                    exif(from = { context.contentResolver.openInputStream(original)?.use { ExifInterface(it) } }, to = tmp,
                        width = out.width, height = out.height, keepOrientation = false)
                    return@withLock publish(context, Shots.name("WuOS_Studio_", "jpg"), tmp)
                } catch (_: OutOfMemoryError) {
                    max /= 2
                } finally {
                    src?.recycle(); out?.recycle()
                    tmp.delete()
                }
            }
            null
        }
    }

    /** [to]'s EXIF: the dates, camera and place of [from]'s, its own size, upright unless [keepOrientation]. */
    private fun exif(from: () -> ExifInterface?, to: File, width: Int, height: Int, keepOrientation: Boolean) {
        runCatching {
            val src = runCatching { from() }.getOrNull()
            val dst = ExifInterface(to.path)
            if (src != null) for (tag in KEPT) src.getAttribute(tag)?.let { dst.setAttribute(tag, it) }
            val orientation = if (keepOrientation) src?.getAttribute(ExifInterface.TAG_ORIENTATION) else null
            dst.setAttribute(ExifInterface.TAG_ORIENTATION, orientation ?: ExifInterface.ORIENTATION_NORMAL.toString())
            if (src?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) == null) {
                dst.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).format(Date()))
            }
            dst.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, width.toString())
            dst.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, height.toString())
            dst.saveAttributes()
        }
    }

    /** [file] copied into a new photo [name] in Pictures/WuOS (hidden from other apps until whole). */
    fun publish(context: Context, name: String, file: File): Uri? {
        val r = context.contentResolver
        val v: ContentValues = Shots.values(name, "image/jpeg", Shots.PHOTOS)
        if (Build.VERSION.SDK_INT >= 29) v.put(MediaStore.MediaColumns.IS_PENDING, 1)
        val uri = r.insert(Media.images, v) ?: return null
        try {
            (r.openOutputStream(uri) ?: error("no stream")).use { out -> file.inputStream().use { it.copyTo(out) } }
            if (Build.VERSION.SDK_INT >= 29) r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            runCatching { r.delete(uri, null, null) }
            throw e
        }
    }
}
