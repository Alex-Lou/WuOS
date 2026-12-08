package app.wuos.apps

import app.wuos.apps.AndroidPage.Way
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidPageTest {
    @Test
    fun wuOsScreensShownAsAppsOpenWuOsOwnPage() {
        // « wuos.mail » is no package Android knows: its page would close at once.
        assertEquals("app.wuos", AndroidPage.target(Family.MAIL, "app.wuos"))
        assertEquals("app.wuos", AndroidPage.target(Family.PHONE, "app.wuos"))
        assertEquals("com.spotify.music", AndroidPage.target("com.spotify.music", "app.wuos"))
    }

    @Test
    fun theLaunchersDoorFirstThenTheFallbacks() {
        assertEquals(listOf(Way.LAUNCHER, Way.DETAILS, Way.ALL_APPS, Way.SETTINGS), AndroidPage.ways(hasIcon = true))
        assertEquals(listOf(Way.DETAILS, Way.ALL_APPS, Way.SETTINGS), AndroidPage.ways(hasIcon = false))
    }

    @Test
    fun saysWhereItLandedWhenNotTheAppsPage() {
        assertNull(AndroidPage.note(Way.LAUNCHER, "Spotify"))
        assertNull(AndroidPage.note(Way.DETAILS, "Spotify"))
        assertNotNull(AndroidPage.note(Way.ALL_APPS, "Spotify"))
        assertNotNull(AndroidPage.note(Way.SETTINGS, "Spotify"))
        assertNotNull(AndroidPage.note(null, "Spotify"))
    }
}
