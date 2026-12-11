package app.wuos.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.InputStream
import kotlin.math.hypot

/**
 * Pictures drawn through an [EditState] or a [Filter], with Android's own
 * graphics (never on the screen's thread). Every bitmap made here and not
 * returned is recycled; a picture too big for memory is read smaller.
 */
object Render {
    /** The Studio's preview: its long side at most this. */
    const val PREVIEW = 1600

    /** A saved photo's long side at most this (a copy from the Studio, a filtered photo). */
    const val FULL = 4096

    /** Turns that EXIF asks for (rotations and mirrors), or null when the picture is already upright. */
    fun exifMatrix(orientation: Int): Matrix? = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> Matrix().apply { postRotate(90f) }
        ExifInterface.ORIENTATION_ROTATE_180 -> Matrix().apply { postRotate(180f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> Matrix().apply { postRotate(270f) }
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> Matrix().apply { postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> Matrix().apply { postScale(1f, -1f) }
        ExifInterface.ORIENTATION_TRANSPOSE -> Matrix().apply { postRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> Matrix().apply { postRotate(270f); postScale(-1f, 1f) }
        else -> null
    }

    /** The power of two that brings a [w] × [h] picture's long side to at most [max]. */
    fun sampleFor(w: Int, h: Int, max: Int): Int {
        var s = 1
        while (maxOf(w, h) / s > max) s *= 2
        return s
    }

    /**
     * The photo at [uri], upright (its EXIF applied), its long side at most [max] px.
     * Too big for memory: read again at half the size, down to a quarter of [max].
     */
    fun decodeUpright(context: Context, uri: Uri, max: Int): Bitmap? {
        val r = context.contentResolver
        val orientation = runCatching {
            r.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        return decode(max, orientation) { r.openInputStream(uri) }
    }

    /** The JPEG [file] as it was taken (no EXIF turn: it is kept in the file), long side at most [max]. */
    fun decodeRaw(file: File, max: Int): Bitmap? = decode(max, ExifInterface.ORIENTATION_NORMAL) { file.inputStream() }

    private fun decode(max: Int, orientation: Int, open: () -> InputStream?): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var limit = max
        while (limit >= max / 4) {
            try {
                val sample = sampleFor(bounds.outWidth, bounds.outHeight, limit)
                val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
                var bmp = open()?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
                // Powers of two land between limit/2 and limit: brought down to the limit exactly.
                val long = maxOf(bmp.width, bmp.height)
                val m = exifMatrix(orientation) ?: Matrix()
                if (long > limit) m.postScale(limit.toFloat() / long, limit.toFloat() / long)
                if (!m.isIdentity) {
                    val turned = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                    if (turned !== bmp) bmp.recycle()
                    bmp = turned
                }
                return bmp
            } catch (_: OutOfMemoryError) {
                limit /= 2
            }
        }
        return null
    }

    /** [src] through [matrix] (a colour matrix, skipped when it changes nothing) and [vignette], as a new bitmap. */
    fun look(src: Bitmap, matrix: FloatArray, vignette: Float): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(src, 0f, 0f, paint(matrix))
        vignette(canvas, out.width, out.height, vignette)
        return out
    }

    /**
     * [src] through all of [state]. With [geometry] false (the crop tab, where the frame is
     * drawn over the whole picture): only its quarter turns, and no vignette.
     */
    fun apply(src: Bitmap, state: EditState, geometry: Boolean = true): Bitmap {
        val g = if (geometry) CropMath.geometry(src.width, src.height, state.quarter, state.straighten, state.crop)
        else CropMath.geometry(src.width, src.height, state.quarter, 0f, Crop.FULL)
        val out = Bitmap.createBitmap(g.width, g.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(android.graphics.Color.BLACK)
        canvas.drawBitmap(src, Matrix().apply { setValues(g.values()) }, paint(state.colorMatrix()))
        sharpen(out, state.sharpenWeight)
        if (geometry) vignette(canvas, out.width, out.height, state.vignetteTotal)
        return out
    }

    private fun paint(matrix: FloatArray) = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        if (!Colors.isIdentity(matrix)) colorFilter = ColorMatrixColorFilter(matrix)
    }

    /** [bmp] sharpened (or softened) in place, a row at a time ([Sharpen]). */
    fun sharpen(bmp: Bitmap, k: Float) {
        if (k == 0f || !bmp.isMutable) return
        val w = bmp.width
        Sharpen.image(w, bmp.height, k, read = { y, row -> bmp.getPixels(row, 0, w, 0, y, w, 1) }, write = { y, row -> bmp.setPixels(row, 0, w, 0, y, w, 1) })
    }

    /** The edges darkened (above 0) or lightened (below 0), [strength] −1…1, from the middle outwards. */
    fun vignette(canvas: Canvas, w: Int, h: Int, strength: Float) {
        if (strength == 0f || w <= 0 || h <= 0) return
        val edge = if (strength > 0f) android.graphics.Color.argb((strength.coerceAtMost(1f) * 200).toInt(), 0, 0, 0)
        else android.graphics.Color.argb((-strength.coerceAtLeast(-1f) * 170).toInt(), 255, 255, 255)
        val clear = edge and 0x00FFFFFF
        val radius = hypot(w.toFloat(), h.toFloat()) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = RadialGradient(w / 2f, h / 2f, radius, intArrayOf(clear, clear, edge), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }

    /** The brightness histogram of [bmp], read on a copy at most 256 px wide (« Améliorer »). */
    fun histogram(bmp: Bitmap): IntArray {
        val scale = minOf(1f, 256f / maxOf(bmp.width, bmp.height))
        val w = maxOf(1, (bmp.width * scale).toInt()); val h = maxOf(1, (bmp.height * scale).toInt())
        val small = if (scale < 1f) Bitmap.createScaledBitmap(bmp, w, h, true) else bmp
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        if (small !== bmp) small.recycle()
        return Enhance.histogram(px)
    }
}
