package app.wustore

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.wuos.apps.StoreHost
import app.wuos.home.Prefs
import app.wuos.look.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BorrowedLookTest {
    private fun row(vararg extra: Pair<String, Any?>): Map<String, Any?> {
        val colors = Look.COLORS.mapIndexed { i, name -> name to (0xFF000000.toInt() or (i * 0x0A0A0A)).toLong() }
        return mapOf("version" to 1L, "theme" to "CYBWU", "light" to 0L, "font" to "SORA", "digits" to "WUOS", "weightBoost" to 150L) + colors + extra
    }

    @Test
    fun wuosLookIsTakenColourForColour() {
        val look = BorrowedLook.look(row())!!
        assertEquals(Color(0xFF000000.toInt() or (Look.COLORS.indexOf("accent") * 0x0A0A0A)).toArgb(), look.palette.accent.toArgb())
        assertEquals(Prefs.FontChoice.SORA, look.font)
        assertEquals(Prefs.FontChoice.WUOS, look.digits)
        assertEquals(150, look.boost)
        assertFalse(look.palette.light)
    }

    @Test
    fun aMissingColourOrAnotherContractIsNotALook() {
        assertNull(BorrowedLook.look(row() - "accent"))
        assertNull(BorrowedLook.look(row("version" to 0L)))
        assertNull(BorrowedLook.look(emptyMap()))
    }

    @Test
    fun anUnknownFontFallsBackToTheDefault() {
        val look = BorrowedLook.look(row("font" to "COMIC", "weightBoost" to 9999L, "light" to 1L))!!
        assertEquals(Prefs().font, look.font)
        assertEquals(300, look.boost)
        assertTrue(look.palette.light)
    }

    @Test
    fun wuOsAndWuPadAreOfferedAndWuOsIsMarkedInTest() {
        val cards = WuStoreSide.serverOnly
        assertEquals(listOf("app.wuos", "app.wupad"), cards.map { it.pkg })
        assertEquals("En test", cards.first().badge)
        assertTrue(cards.first().note!!.contains("réglages Android"))
    }

    @Test
    fun wuStoreIsItsOwnCardNeverTwice() {
        val ours = listOf(app.wuos.apps.FamilyApp("Wu Store", "app.wustore", null, "WuOS"), app.wuos.apps.FamilyApp("Lumo", "app.lumo", null, "MemoPlay"))
        val self = app.wuos.apps.FamilyApp(WuStoreSide.selfName, "app.wustore", null, "WuOS")
        val cards = StoreHost.cards(ours, self, WuStoreSide.serverOnly)
        assertEquals(listOf("app.lumo", "app.wustore", "app.wuos", "app.wupad"), cards.map { it.first.pkg })
    }
}
