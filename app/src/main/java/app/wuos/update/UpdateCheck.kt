package app.wuos.update

import android.content.Context
import app.wuos.BuildConfig
import app.wuos.apps.Catalog
import app.wuos.apps.Release

/** "Is there a newer WuOS?" — down the same ladder as our other apps ([Catalog.latestRelease]). */
object UpdateCheck {
    /** GitHub's latest APK: what is installed when no check has answered yet. */
    const val APK_URL = "https://github.com/Alex-Lou/WuOS/releases/latest/download/WuOS.apk"

    fun buildOfTag(tag: String?): Int? = tag?.let { Regex("-build\\.(\\d+)$").find(it)?.groupValues?.get(1)?.toIntOrNull() }

    /** The version people see, from a tag (« v1.2.5-build.241 » → « 1.2.5 »). */
    fun versionOfTag(tag: String?): String? = tag?.removePrefix("v")?.substringBefore("-build.")?.takeIf { it.isNotBlank() }

    /** The last release found and when: asked again after a minute at most. A failure is not kept, the next time asks again. */
    // Written by the home, Réglages and the 15-minute look (another thread): always seen fresh.
    @Volatile private var last: Release? = null
    @Volatile private var lastAt = 0L
    private const val PAUSE_MS = 60_000L

    /** The last release found, by whoever asked (home, Réglages, the background look): the home's pill follows it at once. */
    val found = kotlinx.coroutines.flow.MutableStateFlow<Release?>(null)

    /** The APK to install: the one the last check found (our server or GitHub), else GitHub's latest. */
    val apkUrl: String get() = last?.apkUrl ?: APK_URL

    /** The release the last check found (its fingerprint and size are checked before installing). */
    val lastRelease: Release? get() = last

    fun isNewer(release: Release?): Boolean = (buildOfTag(release?.tag) ?: 0) > BuildConfig.BUILD_NUMBER

    suspend fun isUpdateAvailable(context: Context): Boolean {
        if (!BuildConfig.FROM_CI) return false // local build
        if (lastAt != 0L && System.currentTimeMillis() - lastAt < PAUSE_MS) return isNewer(last)
        return isNewer(latest(context))
    }

    /**
     * WuOS's newest release, asked right now (the « Vérifier » of Réglages),
     * or null if no step of the ladder answered. A real answer also refreshes
     * what the home's pill shows.
     */
    suspend fun latest(context: Context): Release? {
        // The « test » channel: every build of WuOS (its only user is the owner), and the builds brought back.
        val release = Catalog.latestRelease(context, "WuOS", "WuOS", "v", """\.apk$""", file = Channel.TEST)
        if (release != null) {
            last = release
            if (!release.remembered) lastAt = System.currentTimeMillis()
            found.value = release
        }
        return release
    }
}
