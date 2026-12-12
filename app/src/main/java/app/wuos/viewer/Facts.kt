// android.media.ExifInterface: fine from Android 8 (WuOS's oldest), as the camera's own code uses it.
@file:SuppressLint("ExifInterface")

package app.wuos.viewer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/** What « Infos » shows about an image; each part null when it can't be known. */
data class Facts(
    val name: String?, val bytes: Long?, val width: Int, val height: Int,
    val mime: String?, val taken: Long?, val path: String?,
) {
    val folder: String? get() = path?.substringBeforeLast('/', "")?.takeIf { it.isNotEmpty() }

    companion object {
        private const val EXIF_DATE = "yyyy:MM:dd HH:mm:ss"

        /** EXIF's « 2024:07:14 18:30:05 » (the phone's time zone), or null. */
        fun exifDate(text: String?): Long? {
            val t = text?.trim()?.takeIf { it.length >= EXIF_DATE.length && !it.startsWith("0000") } ?: return null
            return runCatching { SimpleDateFormat(EXIF_DATE, Locale.ROOT).apply { isLenient = false }.parse(t.take(EXIF_DATE.length))?.time }.getOrNull()
        }

        /** The type from the name's extension (« photo.HEIC » → image/heic), else null. */
        fun mimeOf(name: String?): String? {
            val ext = name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
            return when (ext) {
                "heic", "heif" -> "image/heif"
                "avif" -> "image/avif"
                else -> runCatching { MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) }.getOrNull()
            }
        }

        /** Read off the screen's thread; never throws. */
        fun read(context: Context, uri: Uri, knownPath: String?): Facts {
            val r = context.contentResolver
            var name: String? = null
            var bytes: Long? = null
            var path = knownPath ?: uri.takeIf { it.scheme == "file" }?.path
            var modified: Long? = null
            if (uri.scheme == "content") runCatching {
                r.query(uri, null, null, null, null)?.use { c ->
                    if (!c.moveToFirst()) return@use
                    fun col(n: String) = c.getColumnIndex(n).takeIf { it >= 0 && !c.isNull(it) }
                    col(OpenableColumns.DISPLAY_NAME)?.let { name = c.getString(it) }
                    col(OpenableColumns.SIZE)?.let { bytes = c.getLong(it).takeIf { s -> s > 0 } }
                    // MediaStore's own columns, when the link is one of its (seconds), or a document's (ms).
                    col("_data")?.let { i -> if (path == null) path = c.getString(i)?.takeIf { it.startsWith("/") } }
                    col("date_modified")?.let { modified = c.getLong(it).takeIf { s -> s > 0 }?.times(1000) }
                    col("last_modified")?.let { modified = c.getLong(it).takeIf { s -> s > 0 } }
                }
            }
            val file = path?.let(::File)
            if (name == null) name = file?.name ?: uri.lastPathSegment?.substringAfterLast('/')
            if (bytes == null) bytes = runCatching { file?.length()?.takeIf { it > 0 } }.getOrNull()

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching { r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
            var w = bounds.outWidth.coerceAtLeast(0)
            var h = bounds.outHeight.coerceAtLeast(0)
            var taken: Long? = null
            runCatching {
                r.openInputStream(uri)?.use { s ->
                    val exif = ExifInterface(s)
                    when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_270,
                        ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE -> { val t = w; w = h; h = t }
                    }
                    taken = exifDate(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)) ?: exifDate(exif.getAttribute(ExifInterface.TAG_DATETIME))
                }
            }
            if (taken == null) taken = modified ?: runCatching { file?.lastModified()?.takeIf { it > 0 } }.getOrNull()
            val mime = bounds.outMimeType ?: runCatching { r.getType(uri) }.getOrNull()?.takeIf { it.startsWith("image/") } ?: mimeOf(name)
            return Facts(name, bytes, w, h, mime, taken, path)
        }
    }
}
