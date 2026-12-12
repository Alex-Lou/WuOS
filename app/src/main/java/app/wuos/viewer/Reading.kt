// android.media.ExifInterface: fine from Android 8 (WuOS's oldest), as the camera's own code uses it.
@file:SuppressLint("ExifInterface")

package app.wuos.viewer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import app.wuos.camera.Render

/** An image read for the screen: a still one, or one that moves (GIF, animated WebP). */
sealed interface Picture {
    /** [whole]: read at its own full size (zooming in has nothing more to read). */
    class Still(val bitmap: Bitmap, val whole: Boolean) : Picture

    class Moving(val drawable: Drawable) : Picture
}

/**
 * Images read for the viewer, never on the screen's thread. Android 9 and later:
 * ImageDecoder (JPEG, PNG, WebP, GIF, HEIC; AVIF from Android 12), turned as its
 * EXIF says, GIFs and animated WebPs moving. Android 8: the first frame only, read
 * as the camera's Studio reads its photos ([Render.decodeUpright]). Too big for
 * memory: read again at half the size, twice; then nothing (never a crash).
 */
object Reading {
    fun read(context: Context, uri: Uri, boxW: Int, boxH: Int, zoom: Float = 1f): Picture? =
        try {
            if (Build.VERSION.SDK_INT >= 28) modern(context, uri, boxW, boxH, zoom) else legacy(context, uri, boxW, boxH, zoom)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }

    @RequiresApi(28)
    private fun modern(context: Context, uri: Uri, boxW: Int, boxH: Int, zoom: Float): Picture? {
        var halves = 0
        while (halves <= 2) {
            try {
                var whole = true
                val d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    var t = Sizing.target(info.size.width, info.size.height, boxW, boxH, zoom)
                    repeat(halves) { t = Sizing.half(t) }
                    if (t.width < info.size.width || t.height < info.size.height) {
                        decoder.setTargetSize(t.width, t.height)
                        whole = false
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    // A file cut short: what could be read, rather than nothing.
                    decoder.setOnPartialImageListener { true }
                }
                return when (d) {
                    is AnimatedImageDrawable -> Picture.Moving(d.apply { repeatCount = AnimatedImageDrawable.REPEAT_INFINITE })
                    is BitmapDrawable -> d.bitmap?.let { Picture.Still(it, whole) }
                    else -> null
                }
            } catch (_: OutOfMemoryError) {
                halves++
            }
        }
        return null
    }

    private fun legacy(context: Context, uri: Uri, boxW: Int, boxH: Int, zoom: Float): Picture? {
        val (w, h) = upright(context, uri) ?: return null
        val t = Sizing.target(w, h, boxW, boxH, zoom)
        val bmp = Render.decodeUpright(context, uri, maxOf(t.width, t.height)) ?: return null
        return Picture.Still(bmp, whole = maxOf(bmp.width, bmp.height) >= maxOf(w, h))
    }

    /** The image's size once upright (its EXIF turn applied), read from its header only. */
    fun upright(context: Context, uri: Uri): Pair<Int, Int>? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        if (turned(context, uri)) bounds.outHeight to bounds.outWidth else bounds.outWidth to bounds.outHeight
    }.getOrNull()

    /** Does its EXIF turn it a quarter (its width and height swap once upright)? */
    private fun turned(context: Context, uri: Uri): Boolean = runCatching {
        val o = context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        o == ExifInterface.ORIENTATION_ROTATE_90 || o == ExifInterface.ORIENTATION_ROTATE_270 ||
            o == ExifInterface.ORIENTATION_TRANSPOSE || o == ExifInterface.ORIENTATION_TRANSVERSE
    }.getOrDefault(false)
}
