package app.wuos.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerToolsTest {
    private val sha = "a".repeat(64)

    @Test
    fun linkIsTheDirectHttpsAddressOnOurServer() {
        assertEquals("https://apps.memocat.fr/lumo/Lumo-1.4.2.apk", OwnerTools.link("lumo", "Lumo-1.4.2.apk"))
        assertNull(OwnerTools.link("lumo", "../x.apk"))
        assertNull(OwnerTools.link("lu/mo", "a.apk"))
    }

    @Test
    fun aPastBuildGivesItsExactLinkAndText() {
        val v = PastVersion("1.4.2", 25, "Lumo-1.4.2.apk", sha, 1000, null)
        val t = OwnerTools.forPast("Lumo", "lumo", v)
        assertEquals("https://apps.memocat.fr/lumo/Lumo-1.4.2.apk", t.url)
        assertEquals("Lumo 1.4.2 — https://apps.memocat.fr/lumo/Lumo-1.4.2.apk", t.shareText)
        assertTrue(t.canSave)
        assertEquals("Lumo-1.4.2.apk", t.fileName)
    }

    @Test
    fun anUnknownVersionUsesTheBuildNumber() {
        val t = OwnerTools.forPast("Lumo", "lumo", PastVersion(null, 7, "a.apk", sha, 1, null))
        assertEquals("Lumo build 7 — https://apps.memocat.fr/lumo/a.apk", t.shareText)
        assertEquals("Lumo-build-7.apk", t.fileName)
    }

    @Test
    fun theNewestBuildIsSharedOnlyFromOurServer() {
        val ours = Release("v1.4.2-build.25", "https://apps.memocat.fr/lumo/Lumo.apk", 0, sha256 = sha, size = 5)
        assertEquals("Lumo 1.4.2 — https://apps.memocat.fr/lumo/Lumo.apk", OwnerTools.forRelease("Lumo", ours).shareText)
        val github = Release("v1.0", "https://github.com/x/y/releases/download/v1/a.apk", 0)
        val t = OwnerTools.forRelease("Lumo", github)
        assertNull(t.url)
        assertNull(t.shareText)
        assertFalse(t.canSave)
    }

    @Test
    fun fileNamesAreSafe() {
        assertEquals("Wu-Store-1.0.apk", OwnerTools.fileName("Wu Store", "1.0"))
        assertEquals("a-b.apk", OwnerTools.fileName("a/b", ""))
        assertEquals("app.apk", OwnerTools.fileName("", ""))
    }

    @Test
    fun anExeIsSharedButNotSaved() {
        val v = PastVersion("1.0", 3, "WuLink.exe", sha, 10, null)
        assertFalse(OwnerTools.forPast("WuLink", "wulink", v).canSave)
    }

    @Test
    fun ownerToolsAreOnlyInWuOs() {
        assertTrue(WuOsStore.ownerTools)
        val plain = object : StoreHost by WuOsStore { override val ownerTools = false }
        assertFalse(plain.ownerTools)
        // A host that says nothing has none.
        assertFalse(object : StoreHost {
            override val selfName = ""; override val selfDesc = ""; override val serverOnly = emptyList<FamilyApp>()
            override suspend fun selfLatest(context: android.content.Context): Release? = null
            override fun selfIsNewer(release: Release) = false
            override fun updateSelf(context: android.content.Context) = false
            override val selfNightWhy = ""
            override fun storeIntent(context: android.content.Context) = android.content.Intent()
            override val notificationIcon = 0
        }.ownerTools)
    }
}
