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

        /** Our apps and their keys' certificates (SHA-256, public: keytool -list shows them). */
        val FAMILY = mapOf(
            "app.foldup" to "B1:95:79:A8:14:36:0E:69:DC:82:B7:49:14:9E:11:D1:DA:B0:EE:64:7E:D1:EC:8A:8A:9F:A9:9F:3D:63:AA:66",
            "app.lumo" to "9B:06:3C:2B:A9:29:C7:05:80:C2:12:9C:50:21:B2:5F:05:59:1F:B5:E9:2E:EC:41:6F:9C:41:B1:2A:84:F5:0C",
            "app.memoclock" to "A5:00:45:71:4C:BD:A7:3E:15:F1:32:34:16:9D:EA:DE:32:31:99:9F:5D:A4:E9:51:CA:9F:10:6E:CA:C2:90:1F",
            "app.wushell" to "26:E2:0E:88:49:BE:6B:BD:7F:8C:A0:5B:86:A7:D3:A0:93:45:F0:7E:7B:9F:2F:8C:1A:90:53:90:60:31:0E:C8",
            "app.kitnnote.notes" to "14:11:4B:5B:57:C5:33:EA:FF:48:5F:24:CB:14:35:51:75:62:56:20:54:FE:16:04:11:FB:2B:2A:65:03:FE:73",
        )
    }
}
