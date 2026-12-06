package app.wuos.look

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.wuos.apps.Family
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import java.io.File
import java.io.FileNotFoundException

/**
 * Shares WuOS's look with our own apps only (the packages of [Family]):
 * read-only, nothing private (a theme, two fonts).
 *   content://app.wuos.look/look          one row: Look.COLUMNS
 *   content://app.wuos.look/font/text     the text's font file (read)
 *   content://app.wuos.look/font/digits   the numbers' font file (read)
 * When the look changes, WuOS calls [changed]: Android tells the apps watching.
 */
class LookProvider : ContentProvider() {
    override fun onCreate() = true

    private fun prefs(): Prefs = JsonStore(context!!, "prefs.json", Prefs.serializer()).load() ?: Prefs()

    /** One of ours (signed with its registered certificate, [app.wuos.apps.FamilyTrust]), or WuOS itself; anyone else reads nothing. */
    private fun allowed(): Boolean {
        val caller = callingPackage ?: return false
        val ctx = context ?: return false
        return caller == ctx.packageName || app.wuos.apps.FamilyTrust.isFamilyOrUnpinned(ctx, caller)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? {
        if (!allowed() || uri.path != "/look") return null
        return MatrixCursor(Look.COLUMNS.toTypedArray(), 1).apply { addRow(Look.row(prefs()).toTypedArray()) }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (!allowed() || mode != "r") throw FileNotFoundException()
        val prefs = prefs()
        val res = when (uri.path) {
            "/font/text" -> Look.fontRes(prefs.font, forText = true)
            "/font/digits" -> Look.fontRes(prefs.digits, forText = false)
            else -> throw FileNotFoundException()
        }
        return ParcelFileDescriptor.open(copied(context!!, res), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** A font of WuOS as a file (resources are inside the APK): copied once per WuOS version. */
    private fun copied(context: Context, res: Int): File {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        val file = File(context.cacheDir, "look/${context.resources.getResourceEntryName(res)}-$version.ttf")
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            context.resources.openRawResource(res).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(file)
        }
        return file
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "app.wuos.look"
        val LOOK: Uri = Uri.parse("content://$AUTHORITY/look")

        /** The look changed (theme, main colour, fonts): the apps watching read it again. */
        fun changed(context: Context) = runCatching { context.contentResolver.notifyChange(LOOK, null) }
    }
}
