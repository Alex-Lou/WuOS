package app.wuos.apps

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStopTest {
    private val self = "app.wuos"

    @Test
    fun anOrdinaryAppCanBeStopped() {
        assertTrue(AppStop.canStop("com.spotify.music", self, installed = true, persistent = false))
    }

    @Test
    fun neverWuOsItselfNorItsScreensInsideTheHome() {
        assertFalse(AppStop.canStop(self, self, installed = true, persistent = false))
        assertFalse(AppStop.canStop(Family.PHONE, self, installed = false, persistent = false))
        assertFalse(AppStop.canStop(Family.DASH, self, installed = false, persistent = false))
    }

    @Test
    fun wuOsAppsWithAWindowOfTheirOwnClose() {
        assertTrue(AppStop.canStop(Family.MAIL, self, installed = false, persistent = false))
        assertTrue(AppStop.canStop(Family.REMOTE, self, installed = false, persistent = false))
    }

    @Test
    fun neverThePhonesCoreNorAnAppNotInstalled() {
        assertFalse(AppStop.canStop("com.android.systemui", self, installed = true, persistent = false))
        assertFalse(AppStop.canStop("com.android.phone", self, installed = true, persistent = false))
        assertFalse(AppStop.canStop("com.vendor.modem", self, installed = true, persistent = true))
        assertFalse(AppStop.canStop("com.gone.app", self, installed = false, persistent = false))
    }

    @Test
    fun androidFourteenIgnoresIt() {
        assertTrue(AppStop.canEndOthers(33))
        assertFalse(AppStop.canEndOthers(34))
        assertFalse(AppStop.canEndOthers(35))
    }

    @Test
    fun eachOutcomeIsSaidHonestly() {
        assertTrue(AppStop.said(AppStop.Outcome.LIGHT, "Spotify").startsWith("Arrêt léger"))
        assertTrue(AppStop.said(AppStop.Outcome.ANDROID_ONLY, "Spotify").contains("Forcer l'arrêt (Android)"))
        assertTrue(AppStop.said(AppStop.Outcome.WINDOW_CLOSED, "Mail").contains("Mail"))
    }
}
