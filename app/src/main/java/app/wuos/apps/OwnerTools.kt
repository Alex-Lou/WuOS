package app.wuos.apps

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * The owner's tools of the store (WuOS only, see [StoreHost.ownerTools]):
 * share or copy the direct link of an exact build on our server, or save its
 * APK in the phone's Downloads (no install). The choices are plain Kotlin
 * (tested); the phone's side is in [OwnerFiles].
 */
object OwnerTools {
    /** Where saved APKs go, in the phone's Downloads. */
    const val FOLDER = "WuOS APKs"

    /** One build, as the tools see it: [url] is null when it is not on our server (nothing to share). */
    data class Target(val app: String, val version: String, val url: String?, val sha256: String?, val size: Long?) {
        /** « Lumo 1.4.2 — https://… », or null without a link. */
        val shareText: String? get() = url?.let { "$app $version — $it" }

        /** « Lumo-1.4.2.apk » */
        val fileName: String get() = fileName(app, version)

        /** Only an APK is saved (WuLink's .exe is shared, not saved here). */
        val canSave: Boolean get() = url != null && url.substringBefore('?').endsWith(".apk")
    }

    /** Direct link of [file] in [folder] on our server; null when the name is not a plain file name. */
    fun link(folder: String, file: String): String? {
        val ok = Regex("""^[A-Za-z0-9._-]+$""")
        if (!ok.matches(folder) || !ok.matches(file) || ".." in folder || ".." in file) return null
        return "${Catalog.VPS}/$folder/$file"
    }

    /** The newest build's link: only when its APK is really on our server (a GitHub address is never given as ours). */
    fun linkOf(release: Release): String? =
        release.apkUrl.takeIf { it.startsWith("${Catalog.VPS}/") && "?" !in it && ".." !in it }

    /** « 1.4.2 » from « v1.4.2-build.25 »; « build 25 » when the tag has no version. */
    fun versionOf(tag: String): String {
        Regex("""^v?(.*)-build\.(\d+)$""").find(tag)?.let { m ->
            val v = m.groupValues[1].replace(Regex("""^\D*"""), "")
            return if (v.isNotBlank() && v != "0") v else "build ${m.groupValues[2]}"
        }
        return InstallFlow.version(tag) ?: tag
    }

    /** « Lumo-1.4.2.apk »: letters, digits, dot, dash and underscore only; the rest becomes a dash. */
    fun fileName(app: String, version: String): String {
        val clean = "$app-$version".replace(Regex("""[^A-Za-z0-9._-]+"""), "-").replace(Regex("-{2,}"), "-").trim('-', '.')
        return "${clean.ifEmpty { "app" }}.apk"
    }

    fun forRelease(app: String, r: Release) = Target(app, versionOf(r.tag), linkOf(r), r.sha256, r.size)

    fun forPast(app: String, folder: String, v: PastVersion) =
        Target(app, v.version ?: "build ${v.build}", link(folder, v.file), v.sha256, v.size)
}

/** The phone's side of [OwnerTools]: share sheet, clipboard, Downloads, Fold-Up. */
object OwnerFiles {
    const val FOLDUP = "app.foldup"
    const val FOLDUP_SHOW = "app.foldup.action.SHOW_FILE"
    const val FOLDUP_PATH = "app.foldup.extra.PATH"

    fun share(context: Context, t: OwnerTools.Target): Boolean {
        val text = t.shareText ?: return false
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        return start(context, Intent.createChooser(send, "Partager le lien").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun copy(context: Context, label: String, url: String): Boolean = runCatching {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, url)) != null
    }.getOrDefault(false)

    /** Copies [src] into Downloads/WuOS APKs/[name] (Android 10+); the file's address, or null. */
    fun save(context: Context, src: File, name: String): Uri? = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val dir = "${Environment.DIRECTORY_DOWNLOADS}/${OwnerTools.FOLDER}/"
        val table = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        // The same name again replaces our earlier copy (no « name (1).apk »).
        resolver.delete(table, "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?", arrayOf(name, dir))
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
            put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(table, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } } ?: error("no stream")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }.getOrNull()

    /** Where the saved file is, as a path (what Fold-Up asks for). */
    fun pathOf(name: String): String =
        File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), OwnerTools.FOLDER), name).path

    /** Opens the file in Fold-Up (its own action, else a plain view); false when Fold-Up is not there. */
    fun openInFoldUp(context: Context, uri: Uri, path: String): Boolean {
        val show = Intent(FOLDUP_SHOW).setPackage(FOLDUP).putExtra(FOLDUP_PATH, path).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (start(context, show)) return true
        val view = Intent(Intent.ACTION_VIEW).setPackage(FOLDUP).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return start(context, view)
    }

    /** The file through the share sheet (the reader may open it for the time of the share). */
    fun shareFile(context: Context, uri: Uri): Boolean {
        val send = Intent(Intent.ACTION_SEND).setType("application/vnd.android.package-archive")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("APK", uri)
        return start(context, Intent.createChooser(send, "Partager le fichier").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun start(context: Context, intent: Intent): Boolean =
        try { context.startActivity(intent); true } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
}
