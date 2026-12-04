package app.wuos.apps

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle

/**
 * The settings one of our apps shows on its page in WuOS (« Applications »).
 * Each of our apps that has some answers at content://<package>.wuos
 * (signature checked on its side: WuOS only):
 *   call("list") → "version" 1, "rows": Bundles (key, label, kind, value, choices, labels, note, confirm)
 *   call("set", key, extras "value") → "ok";  call("run", key) → "ok"
 * kind: "choice" (value is one of choices), "switch" ("true"/"false"), "action" (a button).
 * Off the main thread: it may start the app's process.
 */
object OurSettings {
    data class Row(
        val key: String,
        val label: String,
        val kind: String,
        val value: String,
        val choices: List<String>,
        val labels: List<String>,
        val note: String,
        val confirm: String,
    )

    private fun uri(pkg: String) = Uri.parse("content://$pkg.wuos")

    /** Its settings, or null when it has none for WuOS (or does not answer). */
    fun list(context: Context, pkg: String): List<Row>? = runCatching {
        val b = context.contentResolver.call(uri(pkg), "list", null, null) ?: return null
        if (b.getInt("version") != 1) return null
        rows(b).mapNotNull { r ->
            val key = r.getString("key") ?: return@mapNotNull null
            Row(
                key = key,
                label = r.getString("label") ?: key,
                kind = r.getString("kind") ?: return@mapNotNull null,
                value = r.getString("value").orEmpty(),
                choices = r.getStringArray("choices")?.toList().orEmpty(),
                labels = r.getStringArray("labels")?.toList().orEmpty(),
                note = r.getString("note").orEmpty(),
                confirm = r.getString("confirm").orEmpty(),
            )
        }
    }.getOrNull()

    fun set(context: Context, pkg: String, key: String, value: String): Boolean = runCatching {
        context.contentResolver.call(uri(pkg), "set", key, Bundle().apply { putString("value", value) })?.getBoolean("ok") == true
    }.getOrDefault(false)

    fun run(context: Context, pkg: String, key: String): Boolean = runCatching {
        context.contentResolver.call(uri(pkg), "run", key, null)?.getBoolean("ok") == true
    }.getOrDefault(false)

    private fun rows(b: Bundle): List<Bundle> =
        if (Build.VERSION.SDK_INT >= 33) b.getParcelableArrayList("rows", Bundle::class.java).orEmpty()
        else @Suppress("DEPRECATION") b.getParcelableArrayList<Bundle>("rows").orEmpty()
}
