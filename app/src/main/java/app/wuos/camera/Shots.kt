package app.wuos.camera

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import app.wuos.apps.Family
import app.wuos.apps.Installed
import app.wuos.gallery.Media
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Where « Appareil photo » puts what it makes, and what it does with what it
 * reads. Photos and videos go through MediaStore into Pictures/WuOS and
 * Movies/WuOS, so the Galerie (which reads all of MediaStore) and every other
 * app see them at once. Scans go to Documents/WuOS Scans.
 */
object Shots {
    const val PHOTOS = "Pictures/WuOS/"
    const val MOVIES = "Movies/WuOS/"
    const val SCANS = "Documents/WuOS Scans/"

    /** A file name that sorts by time: WuOS_20261207_143005.jpg. */
    fun name(prefix: String, ext: String) =
        prefix + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + "." + ext

    /**
     * A new photo's or video's MediaStore entry in [relPath]. Before Android 10 there is
     * no « relative path »: the file's full path is given instead (folder made first).
     */
    fun values(name: String, mime: String, relPath: String): ContentValues = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
        else {
            val dir = File(Environment.getExternalStorageDirectory(), relPath).apply { mkdirs() }
            @Suppress("DEPRECATION") put(MediaStore.MediaColumns.DATA, File(dir, name).path)
        }
    }

    /** The small picture of what was just saved (photo or video), or null. Never on the main thread. */
    fun thumb(context: Context, uri: Uri, px: Int = 160): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 29) context.contentResolver.loadThumbnail(uri, Size(px, px), null)
        else context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 16 }) }
    }.getOrNull()

    // ------------------------------------------------------------------ document scans

    /**
     * The photo taken for a scan, read at most [max] px on its long side (a full 12 Mpx
     * photo would take ~50 MB of WuOS's memory) and turned upright from its EXIF.
     */
    fun readUpright(file: File, max: Int = 2048): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val turn = when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (turn == 0f) bmp
        else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(turn) }, true).also { if (it !== bmp) bmp.recycle() }
    }.getOrNull()

    /** The page inside [corners] (see [Corners]) drawn flat and square, with the « document » look. */
    fun straighten(photo: Bitmap, corners: FloatArray): Bitmap {
        val (w, h) = Corners.size(corners)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val m = Matrix()
        m.setPolyToPoly(corners, 0, Corners.target(w, h), 0, 4)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(Corners.documentLook())) }
        Canvas(out).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(photo, m, paint) }
        return out
    }

    /** A saved scan: its entry, and its path on the phone (for Fold-Up). */
    data class Saved(val uri: Uri?, val path: String)

    /**
     * [page] saved as a JPEG in Documents/WuOS Scans. Android 10+: through MediaStore (its
     * « Files » list is the one that accepts Documents/); before: written there directly.
     */
    fun saveScan(context: Context, page: Bitmap): Saved? = runCatching {
        val name = name("Scan_", "jpg")
        val path = File(File(Environment.getExternalStorageDirectory(), SCANS), name).path
        if (Build.VERSION.SDK_INT >= 29) {
            val r = context.contentResolver
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, SCANS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = r.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: return null
            try {
                r.openOutputStream(uri)!!.use { page.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                runCatching { r.delete(uri, null, null) }
                throw e
            }
            Saved(uri, path)
        } else {
            val file = File(path).apply { parentFile?.mkdirs() }
            file.outputStream().use { page.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            android.media.MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf("image/jpeg"), null)
            Saved(null, path)
        }
    }.getOrNull()

    /** Fold-Up showing the scan (its own « show this file », else its viewer); null when Fold-Up is not on the phone. */
    fun inFoldUp(context: Context, saved: Saved): Intent? =
        Media.inFoldUp(context, saved.path) ?: saved.uri?.let { uri ->
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/jpeg").setPackage(Family.FILES)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                .takeIf { it.resolveActivity(context.packageManager) != null }
        }

    // ------------------------------------------------------------------ what a code asks for

    /** A web address: in Nyx when it is on the phone (as WuOS's web search), else the phone's browser. */
    fun openUrl(context: Context, url: String): Boolean {
        val uri = Uri.parse(url)
        return Installed.start(context, Intent(Intent.ACTION_VIEW, uri).setPackage(Family.BROWSER)) ||
            Installed.start(context, Intent(Intent.ACTION_VIEW, uri))
    }

    /** Copied to the clipboard. */
    fun copy(context: Context, text: String) {
        runCatching { context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Scanner", text)) }
    }

    /**
     * Joining a Wi-Fi code's network. Android 11+: Android's own « Enregistrer ce réseau ? »
     * window (the person says yes, nothing joins behind her back, no permission needed).
     * Before, or if that window can't show: the password is copied and Android's Wi-Fi settings
     * open. Gives what to tell the person, or null when Android's window took over.
     */
    fun joinWifi(context: Context, wifi: Code.Wifi): String? {
        if (Build.VERSION.SDK_INT >= 30 && wifi.security != Code.Security.WEP) {
            val suggestion = runCatching {
                WifiNetworkSuggestion.Builder().setSsid(wifi.ssid).apply {
                    if (wifi.security == Code.Security.WPA) setWpa2Passphrase(wifi.password)
                    if (wifi.hidden) setIsHiddenSsid(true)
                }.build()
            }.getOrNull()
            if (suggestion != null) {
                val add = Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
                    .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(suggestion))
                if (Installed.start(context, add)) return null
            }
        }
        if (wifi.password.isNotEmpty()) copy(context, wifi.password)
        val opened = Installed.start(context, Intent(Settings.ACTION_WIFI_SETTINGS))
        return when {
            wifi.password.isNotEmpty() -> "Mot de passe copié : choisis « ${wifi.ssid} » et colle-le"
            opened -> null
            else -> "Android a refusé"
        }
    }
}
