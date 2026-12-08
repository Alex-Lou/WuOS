package app.wuos.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreTest {
    // ------------------------------------------------------------ catalogue's « desc »

    @Test
    fun aDescriptionIsReadWhenItIsText() {
        val apps = Catalog.parse("""{ "apps": [ { "name": "Lumo", "pkg": "app.lumo", "repo": "MemoPlay", "desc": "  Le lecteur.  " } ] }""")!!
        assertEquals("Le lecteur.", apps.single().description)
    }

    @Test
    fun aStrangeDescriptionIsIgnoredNotTheCatalogue() {
        val text = """{ "apps": [
            { "name": "A", "pkg": "a", "repo": "A", "desc": 12 },
            { "name": "B", "pkg": "b", "repo": "B", "desc": { "fr": "x" } },
            { "name": "C", "pkg": "c", "repo": "C", "desc": "" },
            { "name": "D", "pkg": "d", "repo": "D", "desc": null, "later": [1, 2] },
            { "name": "E", "pkg": "e", "repo": "E" }
        ] }"""
        val apps = Catalog.parse(text)!!
        assertEquals(5, apps.size)
        assertTrue(apps.all { it.description == null })
    }

    @Test
    fun theShippedCatalogueHasADescriptionForEachApp() {
        val file = listOf("catalog.json", "../catalog.json").map { java.io.File(it) }.first { it.exists() }
        val apps = Catalog.parse(file.readText())!!
        assertTrue(apps.size >= 12)
        apps.forEach { assertNotNull(it.name, it.description) }
    }

    @Test
    fun theDescriptionFollowsTheMerge() {
        val builtIn = listOf(FamilyApp("Lumo", "app.lumo", null, "MemoPlay"))
        val online = listOf(
            CatalogEntry("Lumo", "app.lumo", "MemoPlay", desc = kotlinx.serialization.json.JsonPrimitive("Musique")),
            CatalogEntry("New", "app.new", "New", desc = kotlinx.serialization.json.JsonPrimitive("Nouvelle")),
        )
        val merged = Catalog.merge(builtIn, online)
        assertEquals("Musique", merged[0].desc)
        assertEquals("Nouvelle", merged[1].desc)
    }

    // ------------------------------------------------------------ versions.json

    private val sha = "a".repeat(64)

    @Test
    fun versionsAreReadNewestFirstSkippingBadLines() {
        val text = """[
            { "version": "1.0.5", "build": 5, "apk": "WuPad-5.apk", "sha256": "$sha", "size": 100, "date": "2026-12-01T10:00:00Z" },
            { "version": "1.0.7", "build": 7, "apk": "WuPad-7.apk", "sha256": "${sha.uppercase()}", "size": 300, "extra": true },
            { "build": 6, "apk": "WuPad-6.apk", "sha256": "$sha", "size": 200, "date": "nonsense" },
            { "build": 8, "apk": "../evil.apk", "sha256": "$sha", "size": 1 },
            { "build": 9, "apk": "WuPad-9.apk", "size": 1 },
            { "build": 0, "apk": "WuPad-0.apk", "sha256": "$sha", "size": 1 },
            "junk"
        ]"""
        val list = StoreVersions.parse(text)!!
        assertEquals(listOf(7, 6, 5), list.map { it.build })
        assertEquals(sha, list[0].sha256)
        assertNull(list[1].version)
        assertNull(list[1].date)
        assertEquals(1_796_119_200_000L, list[2].date)
        assertEquals("1.0.5 · build 5", list[2].label)
        assertEquals("build 6", list[1].label)
    }

    @Test
    fun versionsOfWuLinkAreExes() {
        val list = StoreVersions.parse("""[{ "build": 3, "exe": "WuLink-3.exe", "sha256": "$sha", "size": 10 }]""")!!
        assertEquals("WuLink-3.exe", list.single().file)
        assertTrue(!list.single().isApk)
    }

    @Test
    fun notAListIsNoHistory() {
        assertNull(StoreVersions.parse("<html>404</html>"))
        assertNull(StoreVersions.parse("""{ "build": 3 }"""))
        assertEquals(emptyList<PastVersion>(), StoreVersions.parse("[]"))
    }

    @Test
    fun aPastVersionInstallsFromItsFolderChecked() {
        val v = PastVersion("1.0.5", 5, "WuPad-5.apk", sha, 100, 42)
        val r = StoreVersions.release(v, "wupad")
        assertEquals("https://apps.memocat.fr/wupad/WuPad-5.apk", r.apkUrl)
        assertEquals(sha, r.sha256)
        assertEquals(100L, r.size)
        assertEquals("v1.0.5-build.5", r.tag)
    }

    // ------------------------------------------------------------ chips and sections

    @Test
    fun eachAppHasItsChip() {
        assertEquals(Store.Chip.MISSING, Store.chip(installed = false, update = true))
        assertEquals(Store.Chip.UPDATE, Store.chip(installed = true, update = true))
        assertEquals(Store.Chip.INSTALLED, Store.chip(installed = true, update = false))
        assertEquals("Mise à jour dispo", Store.Chip.UPDATE.label)
    }

    @Test
    fun sectionsComeInOrderKeepingTheListsOrderAndSkippingEmptyOnes() {
        val chips = mapOf("a" to Store.Chip.INSTALLED, "b" to Store.Chip.MISSING, "c" to Store.Chip.UPDATE, "d" to Store.Chip.INSTALLED)
        val s = Store.sections(listOf("a", "b", "c", "d")) { chips.getValue(it) }
        assertEquals(listOf(Store.Section.UPDATES, Store.Section.INSTALLED, Store.Section.DISCOVER), s.map { it.first })
        assertEquals(listOf("a", "d"), s[1].second)
        val none = Store.sections(listOf("a", "d")) { chips.getValue(it) }
        assertEquals(listOf(Store.Section.INSTALLED), none.map { it.first })
    }

    // ------------------------------------------------------------ going back

    private fun v(build: Int, file: String = "X-$build.apk") = PastVersion(null, build, file, sha, 1, null)

    @Test
    fun goingBackNeedsUninstallingFirst() {
        assertEquals(Store.Rollback.UNINSTALL_FIRST, Store.rollback(v(5), installedCode = 7, self = false))
        assertEquals(Store.Rollback.CURRENT, Store.rollback(v(7), installedCode = 7, self = false))
        assertEquals(Store.Rollback.UPDATE, Store.rollback(v(8), installedCode = 7, self = false))
        assertEquals(Store.Rollback.INSTALL, Store.rollback(v(5), installedCode = null, self = false))
    }

    @Test
    fun neverForWuOSItselfNorAnExe() {
        assertEquals(Store.Rollback.REFUSED, Store.rollback(v(5), installedCode = 7, self = true))
        assertEquals(Store.Rollback.REFUSED, Store.rollback(v(5, "WuLink-5.exe"), installedCode = null, self = false))
    }

    @Test
    fun afterTheUninstallWindowTheOlderBuildOrNothing() {
        assertEquals(Store.AfterUninstall.INSTALL, Store.afterUninstall(stillInstalled = false, backSinceMs = 0))
        assertEquals(Store.AfterUninstall.WAIT, Store.afterUninstall(stillInstalled = true, backSinceMs = 1_000))
        assertEquals(Store.AfterUninstall.CANCELLED, Store.afterUninstall(stillInstalled = true, backSinceMs = Store.GRACE_MS))
        assertTrue("données" in Store.ROLLBACK_WARNING)
    }

    // ------------------------------------------------------------ lines

    @Test
    fun versionsAsPeopleReadThem() {
        assertEquals("1.4.2 (build 25)", Store.tagLine("v1.4.2-build.25"))
        assertEquals("0.1.12 (build 12)", Store.tagLine("v0.1.12-build.12"))
        assertEquals("build 5", Store.tagLine("v0-build.5"))
        assertEquals("1.3.0", Store.tagLine("messenger-v1.3.0"))
        assertEquals("build 12", Store.tagLine("build-12"))
        assertNull(Store.tagLine(null))
        assertEquals("2.0 (build 40)", Store.versionLine("2.0", 40))
        assertEquals("build 40", Store.versionLine(null, 40))
        assertNull(Store.versionLine(null, null))
    }

    @Test
    fun wuLinkLinkPrefersTheInstaller() {
        assertEquals("https://apps.memocat.fr/wulink/WuLink-Setup.exe", Store.wulinkUrl(true))
        assertEquals("https://apps.memocat.fr/wulink/WuLink.exe", Store.wulinkUrl(false))
    }
}
