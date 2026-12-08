package app.wuos.mail

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/**
 * A mail too long to show, kept whole as a .txt in Téléchargements/WuMail
 * (seen by Fold-Up and the other apps), then offered to share or open.
 */
object MailExport {
    /** A file name from the mail's subject: letters, digits, spaces and dashes only. */
    fun fileName(subject: String): String {
        val base = subject.map { if (it.isLetterOrDigit() || it == ' ' || it == '-') it else ' ' }.joinToString("")
            .replace(Regex("\\s+"), " ").trim().take(50).ifBlank { "Mail" }
        return "$base.txt"
    }

    /** Writes [text]; its link (to share) and where it is, in words. Blocking: off the main thread. */
    fun save(context: Context, subject: String, text: String): Pair<Uri?, String> {
        val name = fileName(subject)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/WuMail")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val r = context.contentResolver
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("no place")
            try {
                r.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: error("not writable")
                r.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                r.delete(uri, null, null)
                throw e
            }
            return uri to "Téléchargements/WuMail/$name"
        }
        // Older Android: WuOS's own folder on the phone's storage (no link to share from there).
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "WuMail").apply { mkdirs() }
        File(dir, name).writeText(text)
        return null to "WuMail/$name"
    }

    /** Android's share sheet for the file at [uri] (to open it in Fold-Up, a notes app…). */
    fun share(context: Context, uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(Intent.createChooser(send, "Ouvrir en entier").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
