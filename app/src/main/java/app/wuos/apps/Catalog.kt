package app.wuos.apps

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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
)

@Serializable
data class CatalogFile(val apps: List<CatalogEntry> = emptyList())

/** The newest APK of an app on GitHub. [publishedAt]: epoch millis. */
data class Release(val tag: String, val apkUrl: String, val publishedAt: Long)

/**
 * "Nos apps", kept up to date from GitHub: the list itself (so a new app
 * shows up without a new WuOS) and each app's newest APK (to install it
 * or update it from WuOS). The parsing and comparing are plain Kotlin
 * (tested); the fetching is at the bottom.
 */
object Catalog {
    const val URL = "https://raw.githubusercontent.com/Alex-Lou/WuOS/main/catalog.json"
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
            byPkg[app.pkg]?.let { e -> app.copy(name = e.name, repo = e.repo, tag = e.tag, asset = e.asset) } ?: app
        }
        val builtInPkgs = builtIn.map { it.pkg }.toSet()
        val added = online.filter { it.pkg !in builtInPkgs }.map { FamilyApp(it.name, it.pkg, null, it.repo, it.tag, it.asset, it.icon) }
        return known + added
    }

    /**
     * The newest published APK among GitHub's [releases] (the API's JSON
     * list): a release, not a draft, whose tag starts with [tag], holding
     * an asset whose name matches [asset]. Null if none.
     */
    fun latest(releases: String, tag: String, asset: String): Release? {
        val list = runCatching { json.parseToJsonElement(releases).jsonArray }.getOrNull() ?: return null
        val pattern = Regex(asset)
        return list.mapNotNull { it as? JsonObject }.mapNotNull { r ->
            if (r["draft"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null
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

    /**
     * Is [release] newer than the installed app, last installed or updated
     * at [installedAt]? Published more than an hour after it: yes (an APK
     * installed from the release itself is always installed after it).
     */
    fun isNewer(release: Release, installedAt: Long): Boolean = release.publishedAt > installedAt + 3_600_000L

    // ------------------------------------------------------------- network

    /** The online list, saved for when there is no network; the saved one if the download fails. */
    suspend fun fetch(context: Context): List<CatalogEntry>? = withContext(Dispatchers.IO) {
        val saved = File(context.filesDir, "catalog.json")
        val text = get(URL)?.takeIf { parse(it) != null }?.also { runCatching { saved.writeText(it) } }
            ?: runCatching { saved.readText() }.getOrNull()
        text?.let(::parse)
    }

    /**
     * The newest APK of an app: from GitHub's web pages first (not counted),
     * from the API if they fail or if the newest release is of another tag
     * family (MemoCat and MemoChat share a repository). Null if neither answers.
     */
    suspend fun latestRelease(repo: String, tag: String, asset: String): Release? =
        latestFromSite(repo, tag, asset) ?: releases(repo)?.let { latest(it, tag, asset) }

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

    private fun get(url: String, accept: String? = null): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        accept?.let { c.setRequestProperty("Accept", it) }
        try {
            if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null
        } finally {
            c.disconnect()
        }
    }.getOrNull()
}
