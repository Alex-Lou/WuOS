package app.wuos.viewer

import android.app.WallpaperManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * The viewer's image handed on to another app, read only, its permission passed
 * along (Fold-Up's links can be passed on). False when no app took it (never a crash).
 */
object Hand {
    /** « Partager »: Android's choice of app. */
    fun share(context: Context, uri: Uri, mime: String?): Boolean = runCatching {
        val send = Intent(Intent.ACTION_SEND).setType(mime ?: "image/*").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", uri)
        context.startActivity(Intent.createChooser(send, "Partager").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    }.getOrDefault(false)

    /**
     * « Fond d'écran »: WuOS draws its own backgrounds (themes, animated scenes) and has no
     * photo background of its own, so the image goes to Android's wallpaper: its own
     * cropper (WallpaperManager), else « Définir comme » for the apps that can.
     */
    fun wallpaper(context: Context, uri: Uri, mime: String?): Boolean {
        if (uri.scheme == "content") runCatching {
            val crop = WallpaperManager.getInstance(context).getCropAndSetWallpaperIntent(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            crop.clipData = ClipData.newRawUri("", uri)
            context.startActivity(crop)
            return true
        }
        return runCatching {
            val attach = Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(uri, mime ?: "image/*").putExtra("mimeType", mime ?: "image/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(attach, "Définir comme fond d'écran").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            true
        }.getOrDefault(false)
    }
}
