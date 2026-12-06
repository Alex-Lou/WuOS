package app.wuos.passwords

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import app.wuos.apps.Family
import app.wuos.dash.Journal

/**
 * Nyx hands its saved passwords to WuOS, once, so WuOS keeps the only vault:
 *   call("ping")                         → { "v": 1 }
 *   call("import", extras "csv": text)   → { "added": n }, or { "error": reason } (nothing changed)
 *     + "replace": true → those WuOS already has get Nyx's password (a login just changed in Nyx)
 * [csv]: Google's columns (name, url, username, password, note), 512 kB at most. What WuOS already
 * has is never replaced; the rest is added (and sealed, with its rescue copy, as any other login).
 * Only Nyx may call, and only the real one: signed with Nyx's release certificate ([Sites.pinned]);
 * anyone else gets a SecurityException. In the autofill process: never WuOS's home.
 */
class NyxProvider : ContentProvider() {
    override fun onCreate() = true

    private fun check() {
        val ctx = context ?: throw SecurityException("Not allowed")
        val packages = ctx.packageManager.getPackagesForUid(Binder.getCallingUid())?.toList().orEmpty()
        // Nyx alone, signed with Nyx's own release certificate (pinned in Sites).
        if (packages != listOf(Family.BROWSER) || !Sites.pinned(ctx, Family.BROWSER)) throw SecurityException("Not allowed")
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        check()
        return when (method) {
            "ping" -> Bundle().apply { putInt("v", 1) }
            "import" -> try {
                val csv = extras?.getString("csv").orEmpty()
                require(csv.length <= MAX) { "too big" }
                val items = Csv.logins(csv) ?: throw IllegalArgumentException("not a password CSV")
                // Binder threads: Keychain's lock keeps it in order with the screen and the autofill.
                // Nyx sends by itself (family): once all, then each login saved or changed (replace).
                val added = Keychain(context!!).merge(items, replace = extras?.getBoolean("replace", false) == true)
                runCatching { Journal.info(context!!, "Mots de passe", "Nyx a transmis ${items.size} mots de passe ($added ajoutés)") }
                Bundle().apply { putInt("added", added) }
            } catch (e: Exception) {
                // Never a crash of this process: the reason goes back to Nyx (nothing was half written: one write, under the lock).
                Bundle().apply { putString("error", e.javaClass.simpleName) }
            }
            else -> null
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

    private companion object {
        const val MAX = 512 * 1024
    }
}
