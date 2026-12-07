package app.wuos.home

import app.wuos.apps.Catalog
import app.wuos.apps.CatalogEntry
import app.wuos.apps.FamilyApp
import app.wuos.apps.Release
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogTest {
    private val builtIn = listOf(
        FamilyApp("Kit-nNote", "app.kitnnote.notes", 1, "Kit-nNote"),
        FamilyApp("Nyx", "io.nyx.browser", 2, "Nyx", tag = null),
    )

    @Test
    fun theOnlineListUpdatesKnownAppsAndAddsNewOnes() {
        val online = listOf(
            CatalogEntry("MemoCalc", "app.memocalc", "MemoCalc", icon = "https://x/icon.png"),
            CatalogEntry("Nyx", "io.nyx.browser", "Nyx", tag = "v"),
        )
        val merged = Catalog.merge(builtIn, online)
        assertEquals(listOf("app.kitnnote.notes", "io.nyx.browser", "app.memocalc"), merged.map { it.pkg })
        assertEquals("v", merged[1].tag) // now published
        assertEquals(2, merged[1].icon) // keeps its built-in icon
        assertNull(merged[2].icon)
        assertEquals("https://x/icon.png", merged[2].iconUrl)
        assertEquals(builtIn, Catalog.merge(builtIn, emptyList()))
    }

    @Test
    fun theRepositoryCatalogParses() {
        val apps = Catalog.parse(File("../catalog.json").readText())!!
        assertTrue(apps.any { it.pkg == "com.memocat.messenger" && it.tag == "messenger-v" })
        assertEquals("v", apps.first { it.pkg == "com.alex.rpsls" }.tag)
        assertEquals("MemoPlay", apps.first { it.pkg == "app.lumo" }.repo)
        val nyx = apps.first { it.pkg == "io.nyx.browser" }
        assertEquals("nyx-releases" to "v", nyx.repo to nyx.tag)
        assertTrue(Regex(nyx.asset).containsMatchIn("Nyx.apk"))
        assertFalse(Regex(nyx.asset).containsMatchIn("Nyx.apk.sig"))
        assertNull(Catalog.parse("not json"))
    }

    @Test
    fun latestTakesTheNewestPublishedApkOfTheTag() {
        val json = """[
          {"tag_name":"messenger-v4","draft":false,"published_at":"2026-11-02T10:00:00Z",
           "assets":[{"name":"MemoChat-messenger-v4.apk","browser_download_url":"https://g/m4.apk"}]},
          {"tag_name":"memocat-v9","draft":false,"published_at":"2026-11-20T10:00:00Z",
           "assets":[{"name":"MemoCat-memocat-v9.apk","browser_download_url":"https://g/c9.apk"}]},
          {"tag_name":"messenger-v5","draft":true,"published_at":"2026-11-25T10:00:00Z",
           "assets":[{"name":"MemoChat-messenger-v5.apk","browser_download_url":"https://g/m5.apk"}]},
          {"tag_name":"messenger-v3","draft":false,"published_at":"2026-10-01T10:00:00Z",
           "assets":[{"name":"notes.txt","browser_download_url":"https://g/n.txt"}]}
        ]"""
        val r = Catalog.latest(json, "messenger-v", """\.apk$""")!!
        assertEquals("messenger-v4", r.tag)
        assertEquals("https://g/m4.apk", r.apkUrl)
        assertNull(Catalog.latest(json, "nothing-", """\.apk$"""))
        assertNull(Catalog.latest("{oops", "v", """\.apk$"""))
    }

    @Test
    fun aPreReleaseIsNeverTheAppsVersion() {
        // RPSLS: v0.4.48 a test build (pre-release, debug), v0.4.33 the public one.
        val json = """[
          {"tag_name":"v0.4.48","draft":false,"prerelease":true,"published_at":"2026-06-20T10:42:30Z",
           "assets":[{"name":"rpsls-android-arm64.apk","browser_download_url":"https://g/48.apk"}]},
          {"tag_name":"v0.4.33","draft":false,"prerelease":false,"published_at":"2026-06-05T13:14:13Z",
           "assets":[{"name":"rpsls-android-arm64.apk","browser_download_url":"https://g/33.apk"}]}
        ]"""
        assertEquals("v0.4.33", Catalog.latest(json, "v", """\.apk$""")!!.tag)
    }

    @Test
    fun aReleaseIsNewerOnlyWhenPublishedWellAfterTheInstall() {
        val release = Release("v1", "u", publishedAt = 10_000_000L)
        assertTrue(Catalog.isNewer(release, installedAt = 0L))
        assertFalse(Catalog.isNewer(release, installedAt = 9_000_000L)) // within the hour
        assertFalse(Catalog.isNewer(release, installedAt = 11_000_000L))
    }

    @Test
    fun ourAppsAreComparedByTheirBuildNumber() {
        // Lumo 8 out 44 min after Lumo 7 was installed: seen anyway.
        val lumo8 = Release("v0.1.8-build.8", "u", publishedAt = 10_000_000L)
        assertTrue(Catalog.isNewer(lumo8, installedAt = 9_000_000L, installedCode = 7))
        assertFalse(Catalog.isNewer(lumo8, installedAt = 0L, installedCode = 8))
        assertFalse(Catalog.isNewer(lumo8, installedAt = 0L, installedCode = 9))
        // No build number in the tag: by the dates, as before.
        assertTrue(Catalog.isNewer(Release("messenger-v38", "u", publishedAt = 10_000_000L), installedAt = 0L, installedCode = 1))
    }

    @Test
    fun theLatestTagIsReadFromTheWebRedirect() {
        assertEquals("v0.1.29-build.29", Catalog.tagOfLocation("https://github.com/Alex-Lou/WuOS/releases/tag/v0.1.29-build.29"))
        assertNull(Catalog.tagOfLocation("https://github.com/Alex-Lou/WuOS/releases"))
        assertNull(Catalog.tagOfLocation(null))
    }

    @Test
    fun theApkIsFoundInTheWebPageOfFiles() {
        // As GitHub's expanded_assets page has it: the APK, then the source archives (not "download" links).
        val html = """
          <a href="/Alex-Lou/Fold-Up/releases/download/v0.1.9-build.9/Fold-Up.apk" rel="nofollow">Fold-Up.apk</a>
          <span>12 MB</span><relative-time datetime="2026-12-03T22:03:51Z"></relative-time>
          <a href="/Alex-Lou/Fold-Up/archive/refs/tags/v0.1.9-build.9.zip">Source code</a>
          <relative-time datetime="2026-12-03T22:01:04Z"></relative-time>
        """
        val r = Catalog.assetFromPage(html, "v0.1.9-build.9", """\.apk$""")!!
        assertEquals("v0.1.9-build.9", r.tag)
        assertEquals("https://github.com/Alex-Lou/Fold-Up/releases/download/v0.1.9-build.9/Fold-Up.apk", r.apkUrl)
        assertEquals(java.time.Instant.parse("2026-12-03T22:03:51Z").toEpochMilli(), r.publishedAt)
        assertNull(Catalog.assetFromPage(html, "v0.1.9-build.9", """^Nyx\.apk$"""))
    }

    @Test
    fun eachAppHasItsFolderOnOurServer() {
        assertEquals("wuos", Catalog.folderOf("WuOS"))
        assertEquals("foldup", Catalog.folderOf("Fold-Up"))
        assertEquals("kitnnote", Catalog.folderOf("Kit-nNote"))
        assertEquals("wucine", Catalog.folderOf("WuCiné")) // accents dropped: a plain folder name
        assertEquals("memochat", Catalog.folderOf("MemoChat"))
    }

    @Test
    fun theLatestJsonOfOurServerIsRead() {
        val sha = "a".repeat(64)
        val text = """{ "version": "0.1.25", "build": 25, "apk": "WuOS-25.apk", "sha256": "$sha", "size": 21734912 }"""
        val r = Catalog.fromLatestJson(text, "wuos", modifiedAt = 1_000L)!!
        assertEquals("v0.1.25-build.25", r.tag)
        assertEquals("https://apps.memocat.fr/wuos/WuOS-25.apk", r.apkUrl)
        assertEquals(1_000L, r.publishedAt)
        assertEquals(sha, r.sha256)
        assertEquals(21734912L, r.size)
        // Without a fingerprint or a size it could not be checked: not taken.
        assertNull(Catalog.fromLatestJson("""{ "version": "1", "build": 2, "apk": "WuOS-2.apk", "size": 5 }""", "wuos", 1_000L))
        assertNull(Catalog.fromLatestJson("""{ "version": "1", "build": 2, "apk": "WuOS-2.apk", "sha256": "ab", "size": 5 }""", "wuos", 1_000L))
        assertNull(Catalog.fromLatestJson("""{ "version": "1", "build": 2, "apk": "WuOS-2.apk", "sha256": "$sha" }""", "wuos", 1_000L))
        // No date, no build, or a file outside the folder: not taken.
        assertNull(Catalog.fromLatestJson(text, "wuos", modifiedAt = 0L))
        assertNull(Catalog.fromLatestJson("""{ "version": "1", "apk": "WuOS-25.apk" }""", "wuos", 1_000L))
        assertNull(Catalog.fromLatestJson("""{ "version": "1", "build": 2, "apk": "../evil.apk" }""", "wuos", 1_000L))
        assertNull(Catalog.fromLatestJson("""{ "version": "1", "build": 2, "apk": "https://x/evil.apk" }""", "wuos", 1_000L))
        assertNull(Catalog.fromLatestJson("<html>", "wuos", 1_000L))
    }

    @Test
    fun anApkIsCheckedAgainstItsFingerprintAndSize() {
        val f = java.io.File.createTempFile("apk", ".apk").apply { writeText("abc"); deleteOnExit() }
        val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad" // SHA-256 of "abc"
        assertTrue(app.wuos.apps.Installer.matches(f, sha, 3L))
        assertTrue(app.wuos.apps.Installer.matches(f, sha.uppercase(), null))
        assertTrue(app.wuos.apps.Installer.matches(f, null, null)) // GitHub: nothing announced
        assertFalse(app.wuos.apps.Installer.matches(f, sha, 4L))
        assertFalse(app.wuos.apps.Installer.matches(f, "0".repeat(64), 3L))
    }

    @Test
    fun memoCatAndMemoChatAskForTheirOwnFolders() {
        // app.wuos.action.UPDATE_APP with package com.memocat.mobile / com.memocat.messenger.
        val names = app.wuos.apps.Family.apps.associate { it.pkg to it.name }
        assertEquals("memocat", Catalog.folderOf(names.getValue("com.memocat.mobile")))
        assertEquals("memochat", Catalog.folderOf(names.getValue("com.memocat.messenger")))
    }
}
