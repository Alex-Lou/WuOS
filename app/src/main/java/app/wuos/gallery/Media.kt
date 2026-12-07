package app.wuos.gallery

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wuos.apps.Family

/** A photo or a video of the phone, as MediaStore knows it. */
data class Item(
    val id: Long, val uri: Uri, val video: Boolean, val mime: String, val name: String,
    /** When it was taken (else added), in ms. */
    val at: Long,
    val bucket: Long, val album: String, val relPath: String, val path: String?,
    val duration: Long, val width: Int, val height: Int, val size: Long,
    val favorite: Boolean,
    /** In the bin: when Android deletes it for good (ms), else 0. */
    val expires: Long = 0,
)

/** A folder holding photos or videos. */
data class Album(val bucket: Long, val name: String, val relPath: String, val cover: Item, val photos: Int, val videos: Int, val path: String?)

/**
 * Reading and changing the phone's photos and videos. Bin, favourites, moves need
 * Android 11; with « Gestion des médias » (Android 12) they go without Android's
 * « Autoriser ? » window, else it shows once per action.
 */
object Media {
    val images: Uri get() = MediaStore.Images.Media.getContentUri(if (Build.VERSION.SDK_INT >= 29) MediaStore.VOLUME_EXTERNAL else "external")
    val videos: Uri get() = MediaStore.Video.Media.getContentUri(if (Build.VERSION.SDK_INT >= 29) MediaStore.VOLUME_EXTERNAL else "external")

    /** Bin, favourites, moves and copies: Android 11 and up. */
    val full get() = Build.VERSION.SDK_INT >= 30

    /** The permissions to read photos and videos. */
    val reading: Array<String>
        get() = if (Build.VERSION.SDK_INT >= 33) arrayOf(android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_VIDEO)
        else arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)

    fun canRead(context: Context) = reading.all { context.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }

    /** « Gestion des médias » given (or not asked for: before Android 12). */
    fun managing(context: Context) = Build.VERSION.SDK_INT < 31 || MediaStore.canManageMedia(context)

    fun askManaging(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA).setData(Uri.parse("package:" + context.packageName))

    // ------------------------------------------------------------------ reading

    /** All photos and videos, newest first; [bin]: only those in the bin. */
    fun all(context: Context, bin: Boolean = false): List<Item> =
        (read(context, images, false, bin) + read(context, videos, true, bin)).sortedByDescending { it.at }

    private fun read(context: Context, collection: Uri, video: Boolean, bin: Boolean): List<Item> {
        if (bin && !full) return emptyList()
        val cols = buildList {
            add(MediaStore.MediaColumns._ID); add(MediaStore.MediaColumns.MIME_TYPE); add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.DATE_ADDED); add(MediaStore.Images.ImageColumns.DATE_TAKEN)
            add(MediaStore.Images.ImageColumns.BUCKET_ID); add(MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME)
            @Suppress("DEPRECATION") add(MediaStore.MediaColumns.DATA)
            add(MediaStore.MediaColumns.WIDTH); add(MediaStore.MediaColumns.HEIGHT); add(MediaStore.MediaColumns.SIZE)
            if (video) add(MediaStore.Video.VideoColumns.DURATION)
            if (Build.VERSION.SDK_INT >= 29) add(MediaStore.MediaColumns.RELATIVE_PATH)
            if (Build.VERSION.SDK_INT >= 30) { add(MediaStore.MediaColumns.IS_FAVORITE); add(MediaStore.MediaColumns.DATE_EXPIRES) }
        }.toTypedArray()
        val cursor: Cursor? = if (Build.VERSION.SDK_INT >= 30) {
            val args = Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, if (bin) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE)
            }
            runCatching { context.contentResolver.query(collection, cols, args, null) }.getOrNull()
        } else runCatching { context.contentResolver.query(collection, cols, null, null, null) }.getOrNull()
        val out = ArrayList<Item>()
        cursor?.use { c ->
            fun i(name: String) = c.getColumnIndex(name)
            val id = i(MediaStore.MediaColumns._ID); val mime = i(MediaStore.MediaColumns.MIME_TYPE); val name = i(MediaStore.MediaColumns.DISPLAY_NAME)
            val added = i(MediaStore.MediaColumns.DATE_ADDED); val taken = i(MediaStore.Images.ImageColumns.DATE_TAKEN)
            val bucket = i(MediaStore.Images.ImageColumns.BUCKET_ID); val album = i(MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME)
            @Suppress("DEPRECATION") val data = i(MediaStore.MediaColumns.DATA)
            val w = i(MediaStore.MediaColumns.WIDTH); val h = i(MediaStore.MediaColumns.HEIGHT); val size = i(MediaStore.MediaColumns.SIZE)
            val dur = if (video) i(MediaStore.Video.VideoColumns.DURATION) else -1
            val rel = if (Build.VERSION.SDK_INT >= 29) i(MediaStore.MediaColumns.RELATIVE_PATH) else -1
            val fav = if (Build.VERSION.SDK_INT >= 30) i(MediaStore.MediaColumns.IS_FAVORITE) else -1
            val exp = if (Build.VERSION.SDK_INT >= 30) i(MediaStore.MediaColumns.DATE_EXPIRES) else -1
            while (c.moveToNext()) {
                val key = c.getLong(id)
                val path = if (data >= 0) c.getString(data) else null
                val t = if (taken >= 0) c.getLong(taken) else 0L
                out += Item(
                    id = key, uri = ContentUris.withAppendedId(collection, key), video = video,
                    mime = c.getString(mime) ?: if (video) "video/*" else "image/*", name = c.getString(name) ?: "",
                    at = if (t > 0) t else c.getLong(added) * 1000,
                    bucket = c.getLong(bucket), album = c.getString(album) ?: "",
                    relPath = (if (rel >= 0) c.getString(rel) else null) ?: path?.let { relFrom(it) } ?: "",
                    path = path, duration = if (dur >= 0) c.getLong(dur) else 0, width = c.getInt(w), height = c.getInt(h), size = c.getLong(size),
                    favorite = fav >= 0 && c.getInt(fav) == 1, expires = if (exp >= 0) c.getLong(exp) * 1000 else 0,
                )
            }
        }
        return out
    }

    private fun relFrom(path: String): String? =
        path.substringAfter("/emulated/0/", "").substringBeforeLast('/', "").takeIf { it.isNotEmpty() }?.let { "$it/" }

    /** [items] gathered by folder, the fullest first (Camera, Screenshots…). */
    fun albums(items: List<Item>): List<Album> = items.groupBy { it.bucket }.map { (b, list) ->
        val first = list.first()
        Album(b, first.album.ifEmpty { "Sans nom" }, first.relPath, first, list.count { !it.video }, list.count { it.video },
            first.path?.substringBeforeLast('/'))
    }.sortedWith(compareByDescending<Album> { it.relPath.startsWith("DCIM/Camera") }.thenByDescending { it.photos + it.videos })

    // ------------------------------------------------------------------ changing (Android's say)

    /** Into the bin ([on]) or back out of it. */
    fun trash(context: Context, uris: List<Uri>, on: Boolean): IntentSender =
        MediaStore.createTrashRequest(context.contentResolver, uris, on).intentSender

    /** Gone for good. */
    fun delete(context: Context, uris: List<Uri>): IntentSender =
        MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender

    fun favorite(context: Context, uris: List<Uri>, on: Boolean): IntentSender =
        MediaStore.createFavoriteRequest(context.contentResolver, uris, on).intentSender

    /** Leave to change them (move, rename); then [moveTo]. */
    fun write(context: Context, uris: List<Uri>): IntentSender =
        MediaStore.createWriteRequest(context.contentResolver, uris).intentSender

    /** Before Android 11: deleted at once (WuOS asks first). False when Android said no. */
    fun deleteOld(context: Context, uris: List<Uri>): Boolean =
        uris.all { runCatching { context.contentResolver.delete(it, null, null) > 0 }.getOrDefault(false) }

    /** Moved into [relPath] (leave given by [write]); how many could not be. */
    fun moveTo(context: Context, items: List<Item>, relPath: String): Int = items.count { item ->
        val v = ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, relPath) }
        runCatching { context.contentResolver.update(item.uri, v, null, null) > 0 }.getOrDefault(false).not()
    }

    /** Copied into [relPath]; how many could not be. */
    fun copyTo(context: Context, items: List<Item>, relPath: String): Int = items.count { item ->
        val r = context.contentResolver
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
            put(MediaStore.MediaColumns.MIME_TYPE, item.mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (!item.video) put(MediaStore.Images.ImageColumns.DATE_TAKEN, item.at)
        }
        val made = runCatching { r.insert(if (item.video) videos else images, v) }.getOrNull() ?: return@count true
        val ok = runCatching {
            r.openInputStream(item.uri)!!.use { input -> r.openOutputStream(made)!!.use { input.copyTo(it) } }
            r.update(made, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }.isSuccess
        if (!ok) runCatching { r.delete(made, null, null) }
        !ok
    }

    // ------------------------------------------------------------------ our other apps

    /** Shared to the app the user picks (MemoChat among them). */
    fun share(context: Context, items: List<Item>) {
        if (items.isEmpty()) return
        val send = if (items.size == 1) Intent(Intent.ACTION_SEND).setType(items[0].mime).putExtra(Intent.EXTRA_STREAM, items[0].uri)
        else Intent(Intent.ACTION_SEND_MULTIPLE).setType(if (items.all { it.video }) "video/*" else if (items.none { it.video }) "image/*" else "*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(items.map { it.uri }))
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(Intent.createChooser(send, "Partager").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** A video (or a recording) plays in Lumo; Android's player only when Lumo is not on the phone. */
    fun play(context: Context, uri: Uri, mime: String) {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val lumo = Intent(view).setPackage(LUMO)
        runCatching { context.startActivity(if (lumo.resolveActivity(context.packageManager) != null) lumo else Intent.createChooser(view, "Ouvrir avec").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Fold-Up opens on [path] (a file, pointed at in its folder, or a folder); null when Fold-Up is not there. */
    fun inFoldUp(context: Context, path: String?): Intent? {
        if (path.isNullOrBlank()) return null
        val i = Intent(FOLDUP_SHOW).setPackage(Family.FILES).putExtra(FOLDUP_PATH, path).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return i.takeIf { it.resolveActivity(context.packageManager) != null }
    }

    const val LUMO = "app.lumo"
    private const val FOLDUP_SHOW = "app.foldup.action.SHOW_FILE"
    private const val FOLDUP_PATH = "app.foldup.extra.PATH"
}

/**
 * A photo or video another WuOS screen asks the Galerie to show (« Appareil photo »'s
 * last shot): its MediaStore id, taken by the Galerie once its list is read. Both
 * windows live in WuOS's one process, so a plain value is enough.
 */
object GalleryOpen {
    data class Target(val id: Long, val video: Boolean)

    var pending by mutableStateOf<Target?>(null)
}
