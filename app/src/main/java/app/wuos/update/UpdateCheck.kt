package app.wuos.update

import app.wuos.BuildConfig
import app.wuos.apps.Catalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** "Is there a newer APK?" — the app's only network call (as in Kit-nNote, MemoClock and Fold-Up). */
object UpdateCheck {
    private const val REPO = "Alex-Lou/WuOS"
    const val APK_URL = "https://github.com/$REPO/releases/latest/download/WuOS.apk"
    private const val LATEST_API = "https://api.github.com/repos/$REPO/releases/latest"

    fun buildOfTag(tag: String?): Int? = tag?.let { Regex("-build\\.(\\d+)$").find(it)?.groupValues?.get(1)?.toIntOrNull() }

    /** The last answer and when it came: GitHub allows 60 questions an hour, so at most one every 10 min. */
    private var last = false
    private var lastAt = 0L
    private const val PAUSE_MS = 10 * 60_000L

    suspend fun isUpdateAvailable(): Boolean = withContext(Dispatchers.IO) {
        if (!BuildConfig.FROM_CI) return@withContext false // local build
        val now = System.currentTimeMillis()
        if (lastAt != 0L && now - lastAt < PAUSE_MS) return@withContext last
        lastAt = now
        last = (latestBuild() ?: 0) > BuildConfig.BUILD_NUMBER
        last
    }

    /**
     * The build number of the newest release, asked right now (the « Vérifier »
     * of Réglages), or null if GitHub could not be reached. A real answer also
     * refreshes what the home's pill shows.
     */
    suspend fun latestBuild(): Int? = withContext(Dispatchers.IO) {
        // GitHub's web address first (not counted in the API's 60 an hour), the API if it fails.
        val build = buildOfTag(Catalog.latestTag("WuOS")) ?: runCatching {
            val c = URL(LATEST_API).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            try {
                if (c.responseCode != 200) null
                else buildOfTag(JSONObject(c.inputStream.bufferedReader().readText()).optString("tag_name"))
            } finally {
                c.disconnect()
            }
        }.getOrNull()
        if (build != null) {
            last = build > BuildConfig.BUILD_NUMBER
            lastAt = System.currentTimeMillis()
        }
        build
    }
}
