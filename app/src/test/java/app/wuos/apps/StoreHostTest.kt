package app.wuos.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreHostTest {
    private fun app(name: String, pkg: String) = FamilyApp(name, pkg, null, name)

    @Test
    fun wuOsCardsKeepTheirOrderOursThenWuOsThenWuPad() {
        val cards = StoreHost.cards(listOf(app("Lumo", "app.lumo"), app("Nyx", "io.nyx.browser")), app("WuOS", "app.wuos"), WuOsStore.serverOnly)
        assertEquals(listOf("app.lumo", "io.nyx.browser", "app.wuos", "app.wupad"), cards.map { it.first.pkg })
        assertEquals(listOf(StoreModel.Kind.APP, StoreModel.Kind.APP, StoreModel.Kind.SELF, StoreModel.Kind.SERVER), cards.map { it.second })
    }

    @Test
    fun thisAppIsNeverAlsoOneOfOurs() {
        val cards = StoreHost.cards(listOf(app("Wu Store", "app.wustore"), app("WuPad", "app.wupad")), app("Wu Store", "app.wustore"), listOf(StoreHost.WUPAD_CARD))
        assertEquals(1, cards.count { it.first.pkg == "app.wustore" })
        assertEquals(StoreModel.Kind.SELF, cards.first { it.first.pkg == "app.wustore" }.second)
        // Named by the online list too: one card only, as one of ours.
        assertEquals(1, cards.count { it.first.pkg == "app.wupad" })
    }

    @Test
    fun onlyACiBuildLooksForANewerSelf() {
        assertTrue(StoreHost.newerBuild("v1.0.30-build.30", 29, fromCi = true))
        assertFalse(StoreHost.newerBuild("v1.0.29-build.29", 29, fromCi = true))
        assertFalse(StoreHost.newerBuild("v1.0.30-build.30", 1, fromCi = false))
        assertFalse(StoreHost.newerBuild("v1.0.30", 1, fromCi = true))
        assertFalse(StoreHost.newerBuild(null, 1, fromCi = true))
    }

    @Test
    fun wuOsKeepsItsOwnWordsAndWuStoreIsInTheFamilyByName() {
        assertEquals(AutoUpdate.WUOS_SELF, WuOsStore.selfNightWhy)
        assertTrue(Family.WUSTORE in Family.packages)
        assertTrue(Family.WUSTORE in FamilyTrust.CERTS) // pinned since its first signed build (318)
    }

    @Test
    fun theStoreAppIsNamedInTheReasonsWhenGiven() {
        val f = AutoUpdate.Facts(newer = true, self = false, ourInstall = false, ownedByOther = false, sdk = 34, trusted = true, inFront = false)
        assertTrue(AutoUpdate.why(f)!!.contains("Pas installée par WuOS"))
        assertTrue(AutoUpdate.why(f, "Wu Store")!!.contains("Pas installée par Wu Store"))
    }
}
