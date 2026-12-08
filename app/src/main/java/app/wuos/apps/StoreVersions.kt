package app.wuos.apps

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant

/**
 * One build kept on our server for an app: a line of its folder's
 * versions.json. [file] is the APK (or, for WuLink, the .exe) in that folder;
 * [version] may be unknown for builds sent before the history existed;
 * [date] in epoch millis, when known.
 */
data class PastVersion(
    val version: String?,
    val build: Int,
    val file: String,
    val sha256: String,
    val size: Long,
    val date: Long?,
) {
    /** « 1.4.2 · build 25 », or « build 25 » when the version is unknown. */
    val label: String get() = listOfNotNull(version, "build $build").joinToString(" · ")

    val isApk: Boolean get() = file.endsWith(".apk")
}

/**
 * versions.json, written by our mirrors next to latest.json:
 * `[{ "version", "build", "apk" (or "exe"), "sha256", "size", "date" }, …]`,
 * newest first, the last 3 builds. Read loosely: a line that is not right
 * (no fingerprint, a file outside the folder…) is skipped, never the whole
 * list; unknown fields are ignored. Plain Kotlin (tested).
 */
object StoreVersions {
    private val json = Json { ignoreUnknownKeys = true }
    private val fileName = Regex("""^[A-Za-z0-9._-]+\.(apk|exe)$""")
    private val sha = Regex("^[0-9a-f]{64}$")

    /** The builds, newest first, one per build number. Null when [text] is not a JSON list at all. */
    fun parse(text: String): List<PastVersion>? {
        val list = runCatching { json.parseToJsonElement(text).jsonArray }.getOrNull() ?: return null
        return list.mapNotNull { (it as? JsonObject)?.let(::line) }
            .sortedByDescending { it.build }
            .distinctBy { it.build }
    }

    private fun line(o: JsonObject): PastVersion? = runCatching {
        fun text(key: String) = o[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val build = text("build")?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val file = (text("apk") ?: text("exe") ?: text("file"))?.takeIf { fileName.matches(it) && ".." !in it } ?: return null
        val sha256 = text("sha256")?.lowercase()?.takeIf { sha.matches(it) } ?: return null
        val size = text("size")?.toLongOrNull()?.takeIf { it > 0 } ?: return null
        val date = text("date")?.let { d -> runCatching { Instant.parse(d).toEpochMilli() }.getOrNull() ?: d.toLongOrNull() }
        PastVersion(text("version"), build, file, sha256, size, date)
    }.getOrNull()

    /** [v] as a release to install from our server's [folder]: its fingerprint and size are checked before installing. */
    fun release(v: PastVersion, folder: String): Release =
        Release("v${v.version ?: "0"}-build.${v.build}", "${Catalog.VPS}/$folder/${v.file}", v.date ?: 0L, sha256 = v.sha256, size = v.size)
}
