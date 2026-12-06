package app.wuos.dash

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle

/**
 * Our other apps (Lumo, Fold-Up, MemoClock…) write to Dash's journal:
 *   call("log", null, extras level = INFO | WARN | ERROR, text)  → ok
 * Only our apps, each checked against its own key's fingerprint (FAMILY); the source shown is the calling app's
 * name, read by WuOS (an app cannot write as another). Text cut at 2 000 characters.
 */
class JournalProvider : ContentProvider() {
    override fun onCreate() = true

    /** The calling app's name, if it is one of ours; else a SecurityException. */
    private fun caller(): String {
        val ctx = context!!
        val pm = ctx.packageManager
        val packages = pm.getPackagesForUid(Binder.getCallingUid())?.toList().orEmpty()
        // WuOS itself (its keyboard runs in a process of its own), or one of our apps signed by its own key.
        val self = Binder.getCallingUid() == android.os.Process.myUid()
        val pkg = packages.singleOrNull() ?: throw SecurityException("Not allowed")
        if (!self && FAMILY[pkg]?.let { Signed.by(pm, pkg, it) } != true) throw SecurityException("Not allowed")
        return runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != "log") return null
        val source = caller()
        val level = runCatching { Journal.Level.valueOf(extras?.getString("level").orEmpty()) }.getOrDefault(Journal.Level.INFO)
        val text = extras?.getString("text").orEmpty().take(MAX_TEXT)
        if (text.isBlank()) return Bundle().apply { putBoolean("ok", false) }
        Journal.log(context!!, level, source, text)
        return Bundle().apply { putBoolean("ok", true) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

    companion object {
        private const val MAX_TEXT = 2000

        /** Our apps and their keys' certificates: the family's one registry ([app.wuos.apps.FamilyTrust]). */
        val FAMILY get() = app.wuos.apps.FamilyTrust.CERTS
    }
}
