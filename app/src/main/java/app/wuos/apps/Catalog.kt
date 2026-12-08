package app.wuos.apps

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/** One app of the online list (`catalog.json` in the WuOS repository): the same fields as [FamilyApp], plus an icon to download. */
@Serializable
data class CatalogEntry(
    val name: String,
    val pkg: String,
    val repo: String,
    val tag: String? = "v",
    val asset: String = """\.apk$""",
    val icon: String? = null,
    /**
     * One line saying what the app is, for Wu Store. Read loosely: anything but
     * a text (a number, a list…) is as if absent, never a catalogue thrown away.
     * Older WuOS skip it (they ignore unknown fields).
     */
    val desc: JsonElement? = null,
) {
    /** [desc] as a clean line, or null. */
    val description: String?
        get() = (desc as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
}

@Serializable
data class CatalogFile(val apps: List<CatalogEntry> = emptyList())

/**
 * The newest APK of an app (on our server or GitHub). [publishedAt]: epoch
 * millis. [remembered]: no step answered, this is the last answer kept on the phone.
 */
@Serializable
data class Release(
    val tag: String,
    val apkUrl: String,
    val publishedAt: Long,
    @Transient val remembered: Boolean = false,
    /** From our server's latest.json: the APK's SHA-256 (hex) and size, checked before installing. Null from GitHub. */
    val sha256: String? = null,
    val size: Long? = null,
)

/**
 * "Applications", kept up to date from GitHub: the list itself (so a new app
 * shows up without a new WuOS) and each app's newest APK (to install it
 * or update it from WuOS). The parsing and comparing are plain Kotlin
 * (tested); the fetching is at the bottom.
 */
object Catalog {
    const val URL = "https://raw.githubusercontent.com/Alex-Lou/WuOS/main/catalog.json"
    /**
     * Our own server (the VPS), asked first: a folder per app with its
     * latest.json, and the list itself. Until it is set up it does not
     * answer, and the next step is asked.
     */
    const val VPS = "https://apps.memocat.fr"
    private const val API = "https://api.github.com/repos/Alex-Lou"
    /** GitHub's web pages: unlike the API (60 questions an hour per connection), they are not counted. */
    private const val SITE = "https://github.com"
    private const val WEB = "$SITE/Alex-Lou"

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): List<CatalogEntry>? = runCatching { json.decodeFromString(CatalogFile.serializer(), text).apps }.getOrNull()

    /**
     * Our apps: those built into WuOS, updated by the online list (same
     * [FamilyApp.pkg]: the online one wins, keeping the built-in icon),
     * then the apps only the online list knows, in its order.
     */
    fun merge(builtIn: List<FamilyApp>, online: List<CatalogEntry>): List<FamilyApp> {
        val byPkg = online.associateBy { it.pkg }
        val known = builtIn.map { app ->
            byPkg[app.pkg]?.let { e -> app.copy(name = e.name, repo = e.repo, tag = e.tag, asset = e.asset, desc = e.description ?: app.desc) } ?: app
        }
        val builtInPkgs = builtIn.map { it.pkg }.toSet()
        val added = online.filter { it.pkg !in builtInPkgs }.map { FamilyApp(it.name, it.pkg, null, it.repo, it.tag, it.asset, it.icon, it.description) }
        return known + added
    }

    /**
     * The newest published APK among GitHub's [releases] (the API's JSON
     * list): a release, not a draft nor a pre-release, whose tag starts with [tag], holding
     * an asset whose name matches [asset]. Null if none.
     */
    fun latest(releases: String, tag: String, asset: String): Release? {
        val list = runCatching { json.parseToJsonElement(releases).jsonArray }.getOrNull() ?: return null
        val pattern = Regex(asset)
        return list.mapNotNull { it as? JsonObject }.mapNotNull { r ->
            if (r["draft"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null
            // A pre-release is a test build (RPSLS's are debug, ~286 MB): never offered as the app's version.
            if (r["prerelease"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null
            val name = r["tag_name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            if (!name.startsWith(tag)) return@mapNotNull null
            val at = r["published_at"]?.jsonPrimitive?.contentOrNull?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
                ?: return@mapNotNull null
            val apk = (r["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.firstOrNull { a ->
                a["name"]?.jsonPrimitive?.contentOrNull?.let(pattern::containsMatchIn) == true
            }?.get("browser_download_url")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            Release(name, apk, at)
        }.maxByOrNull { it.publishedAt }
    }

    /** The tag in the address GitHub sends to for « latest » (…/releases/tag/<tag>), or null. */
    fun tagOfLocation(location: String?): String? =
        location?.substringAfter("/releases/tag/", "")?.takeIf { it.isNotEmpty() }?.let { java.net.URLDecoder.decode(it, "UTF-8") }

    /**
     * The APK of release [tag] in its web page of files (…/releases/expanded_assets/<tag>):
     * the first link whose file name matches [asset], with its upload time
     * (the first `datetime` after the link). Null if none.
     */
    fun assetFromPage(html: String, tag: String, asset: String): Release? {
        val pattern = Regex(asset)
        val link = Regex("""href="(/[^"]*/releases/download/[^"]+)"""").findAll(html)
            .firstOrNull { pattern.containsMatchIn(it.groupValues[1].substringAfterLast('/')) } ?: return null
        val at = Regex("""datetime="([^"]+)"""").find(html, link.range.last)?.groupValues?.get(1)
            ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return null
        return Release(tag, SITE + link.groupValues[1], at)
    }

    /** An app's folder on our server: its name in lower case, accents dropped, letters and digits only (Fold-Up → foldup, WuCiné → wucine). */
    fun folderOf(name: String): String =
        java.text.Normalizer.normalize(name.lowercase(), java.text.Normalizer.Form.NFD).filter { it in 'a'..'z' || it in '0'..'9' }

    /**
     * An app's latest.json on our server (`{ "version": "0.1.25", "build": 25,
     * "apk": "WuOS-25.apk", … }`), put up at [modifiedAt] (the file's
     * Last-Modified): the release, its APK in the same folder. Null if it is
     * not that, or names a file outside the folder.
     */
    fun fromLatestJson(text: String, folder: String, modifiedAt: Long): Release? {
        if (modifiedAt <= 0L) return null
        val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val build = o["build"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val version = o["version"]?.jsonPrimitive?.contentOrNull ?: return null
        val apk = o["apk"]?.jsonPrimitive?.contentOrNull?.takeIf { Regex("""^[A-Za-z0-9._-]+\.apk$""").matches(it) && ".." !in it } ?: return null
        // Without its fingerprint and size the APK could not be checked: not taken (GitHub next).
        val sha256 = o["sha256"]?.jsonPrimitive?.contentOrNull?.lowercase()?.takeIf { Regex("^[0-9a-f]{64}$").matches(it) } ?: return null
        val size = o["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return Release("v$version-build.$build", "$VPS/$folder/$apk", modifiedAt, sha256 = sha256, size = size)
    }

    /**
     * Is [release] newer than the installed app? Its tag ends with « -build.N »
     * (our apps: N is their versionCode): N above [installedCode]. Otherwise
     * (MemoChat, RPSLS…): published more than an hour after the app was last
     * installed or updated, at [installedAt] (an APK installed from the release
     * itself is always installed after it). By the dates alone, a release out
     * less than an hour after the one installed was never seen (Lumo 7 → 8).
     */
    fun isNewer(release: Release, installedAt: Long, installedCode: Long? = null): Boolean {
        val build = Regex("""-build\.(\d+)$""").find(release.tag)?.groupValues?.get(1)?.toLongOrNull()
        if (build != null && installedCode != null) return build > installedCode
        return release.publishedAt > installedAt + 3_600_000L
    }

    // ------------------------------------------------------------- network

    /** The online list (our server, else GitHub), saved for when there is no network; the saved one if both fail. */
    suspend fun fetch(context: Context): List<CatalogEntry>? = fetchList(context)?.apps

    /** The list, and whether it is the copy saved on the phone ([cached]: no network answered). */
    data class Fetched(val apps: List<CatalogEntry>, val cached: Boolean)

    /** As [fetch], saying where the list came from (Wu Store says when it is the saved copy). */
    suspend fun fetchList(context: Context): Fetched? = withContext(Dispatchers.IO) {
        val saved = File(context.filesDir, "catalog.json")
        val online = get("$VPS/catalog.json", timeout = VPS_TIMEOUT)?.takeIf { parse(it) != null } ?: get(URL)?.takeIf { parse(it) != null }
        if (online != null) {
            runCatching { saved.writeText(online) }
            return@withContext parse(online)?.let { Fetched(it, cached = false) }
        }
        runCatching { saved.readText() }.getOrNull()?.let(::parse)?.let { Fetched(it, cached = true) }
    }

    /**
     * The builds kept on our server for an app ([StoreVersions]: its folder's
     * versions.json), newest first. Null when there is none (404: not mirrored
     * with a history yet) or no answer: the history is then not shown.
     */
    suspend fun versions(folder: String): List<PastVersion>? = withContext(Dispatchers.IO) {
        get("$VPS/$folder/versions.json", timeout = VPS_TIMEOUT)?.let(StoreVersions::parse)
    }

    /** Whether [url] is there (HEAD answered 200). False on any failure. */
    suspend fun exists(url: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(url).openConnection() as HttpURLConnection
            c.requestMethod = "HEAD"
            c.connectTimeout = VPS_TIMEOUT; c.readTimeout = VPS_TIMEOUT
            try { c.responseCode == 200 } finally { c.disconnect() }
        }.getOrDefault(false)
    }

    /**
     * The newest APK of an app, down a ladder, each step only if the one
     * before fails:
     *  1. our server (latest.json in the app's folder; [file] first when given,
     *     e.g. WuOS's « test » channel, latest.json if it has none);
     *  2. GitHub's web pages (not counted in the API's 60 an hour);
     *  3. GitHub's API (also when the newest release is of another tag
     *     family: MemoCat and MemoChat share a repository);
     *  4. the last answer kept on the phone ([Release.remembered]).
     * A real answer is kept for step 4. Null if there is none at all.
     */
    suspend fun latestRelease(context: Context, name: String, repo: String, tag: String, asset: String, file: String = LATEST): Release? {
        val key = "$repo $tag $asset"
        val folder = folderOf(name)
        val found = latestFromVps(folder, file)
            ?: (if (file != LATEST) latestFromVps(folder) else null)
            ?: latestFromSite(repo, tag, asset)
            ?: releases(repo)?.let { latest(it, tag, asset) }
        if (found != null) {
            Known.save(context, key, found)
            return found
        }
        return Known.load(context, key)?.copy(remembered = true)
    }

    /** Step 1 alone: [folder]'s latest.json (or another channel [file]) on our server (WuPad is only there). Null if it does not answer. */
    suspend fun latestFromVps(folder: String, file: String = LATEST): Release? = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL("$VPS/$folder/$file").openConnection() as HttpURLConnection
            c.connectTimeout = VPS_TIMEOUT; c.readTimeout = VPS_TIMEOUT
            try {
                if (c.responseCode != 200) null
                else fromLatestJson(c.inputStream.bufferedReader().readText(), folder, c.lastModified)
            } finally {
                c.disconnect()
            }
        }.getOrNull()
    }

    /** An app's file on our server for everyone (« famille », see [app.wuos.update.Channel]). */
    private const val LATEST = "latest.json"

    /** Our server is near: if it does not answer quickly, it is not there (yet). */
    private const val VPS_TIMEOUT = 4000

    /** Step 4: the last real answer for each app, in a small file. */
    private object Known {
        private val serializer = MapSerializer(String.serializer(), Release.serializer())

        private fun file(context: Context) = File(context.filesDir, "releases-known.json")

        @Synchronized
        fun load(context: Context, key: String): Release? =
            runCatching { json.decodeFromString(serializer, file(context).readText())[key] }.getOrNull()

        @Synchronized
        fun save(context: Context, key: String, release: Release) {
            val all = runCatching { json.decodeFromString(serializer, file(context).readText()) }.getOrDefault(emptyMap())
            if (all[key] == release) return
            runCatching { file(context).writeText(json.encodeToString(serializer, all + (key to release))) }
        }
    }

    private suspend fun latestFromSite(repo: String, tag: String, asset: String): Release? {
        val newest = latestTag(repo)?.takeIf { it.startsWith(tag) } ?: return null
        val page = withContext(Dispatchers.IO) { get("$WEB/$repo/releases/expanded_assets/$newest") } ?: return null
        return assetFromPage(page, newest, asset)
    }

    /** The tag of a repository's latest release, read from the web address « latest » sends to; null if it fails. */
    suspend fun latestTag(repo: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL("$WEB/$repo/releases/latest").openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.requestMethod = "HEAD"
            c.connectTimeout = 8000; c.readTimeout = 8000
            try {
                if (c.responseCode in 301..308) tagOfLocation(c.getHeaderField("Location")) else null
            } finally {
                c.disconnect()
            }
        }.getOrNull()
    }

    /** A repository's latest releases (GitHub's JSON list), or null. */
    suspend fun releases(repo: String): String? = withContext(Dispatchers.IO) {
        get("$API/$repo/releases?per_page=30", "application/vnd.github+json")
    }

    /** The icon of an app only the online list knows, downloaded once. */
    fun iconFile(context: Context, pkg: String) = File(context.filesDir, "icons/$pkg.png")

    suspend fun downloadIcon(context: Context, app: FamilyApp) = withContext(Dispatchers.IO) {
        val url = app.iconUrl ?: return@withContext
        val file = iconFile(context, app.pkg)
        if (file.exists()) return@withContext
        runCatching {
            file.parentFile?.mkdirs()
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000
            try {
                if (c.responseCode == 200) c.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
            } finally {
                c.disconnect()
            }
        }
    }

    private fun get(url: String, accept: String? = null, timeout: Int = 8000): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout; c.readTimeout = timeout
        accept?.let { c.setRequestProperty("Accept", it) }
        try {
            if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null
        } finally {
            c.disconnect()
        }
    }.getOrNull()
}
