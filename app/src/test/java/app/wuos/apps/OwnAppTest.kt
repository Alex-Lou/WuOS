package app.wuos.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnAppTest {
    @Test
    fun eachWindowFindsItsAppBackFromItsAddress() {
        for (app in OwnApp.entries) assertEquals(app, OwnApp.ofUri(app.uri))
        assertEquals("wuos://app/mail", OwnApp.MAIL.uri)
        assertEquals(OwnApp.CALC, OwnApp.ofUri("wuos://app/calc/"))
    }

    @Test
    fun anyOtherAddressOpensNothing() {
        assertNull(OwnApp.ofUri(null))
        assertNull(OwnApp.ofUri(""))
        assertNull(OwnApp.ofUri("wuos://app/"))
        assertNull(OwnApp.ofUri("wuos://app/phone")) // still inside the home
        assertNull(OwnApp.ofUri("https://app/mail"))
        assertNull(OwnApp.ofUri("wuos://app/mailx"))
    }

    @Test
    fun eachIsOneOfWuOSsOwnScreensFoundByItsTile() {
        for (app in OwnApp.entries) {
            val pkg = app.pkg ?: continue // Réglages: no tile
            assertTrue(pkg in Family.ownScreens)
            assertEquals(app, OwnApp.ofPkg(pkg))
        }
        assertEquals(OwnApp.entries.size, OwnApp.entries.map { it.id }.toSet().size)
        // Téléphone, Messages, Contacts, Mots de passe, Dash: inside the home for now; an installed app: never.
        for (pkg in listOf(Family.PHONE, Family.MESSAGES, Family.CONTACTS, Family.PASSWORDS, Family.DASH, Family.BROWSER, null)) assertNull(OwnApp.ofPkg(pkg))
    }

    @Test
    fun reglagesIsAWindowWithNoTile() {
        assertEquals(OwnApp.SETTINGS, OwnApp.ofUri("wuos://app/settings"))
        assertEquals("Réglages", OwnApp.SETTINGS.label)
        assertNull(OwnApp.SETTINGS.pkg)
        // No tile, so nothing found by a missing one either.
        assertNull(OwnApp.ofPkg(null))
    }
}
