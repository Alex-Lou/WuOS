package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PalettesTest {
    @Test
    fun aPaletteFillsEveryColourAndIsRecognised() {
        val p = KeyPalettes.all.first { it.name == "Néon Tokyo" }
        val own = KeyPalettes.applied(OwnColours(), p)
        assertEquals(Backdrop.SOLID, own.backdrop)
        assertEquals(p.keys, own.keys)
        assertEquals(0xFFFF3EA5, own.particles)
        assertEquals(0xFF00E5FF, own.particles2)
        assertEquals(p, KeyPalettes.wearing(own))
        // Touched afterwards: no longer that palette.
        assertNull(KeyPalettes.wearing(own.copy(keys = 0xFF000000)))
    }

    @Test
    fun aOneColourPaletteLeavesNoSecondColour() {
        val own = KeyPalettes.applied(OwnColours(particles2 = 0xFF123456), KeyPalettes.all.first { it.name == "Forêt" })
        assertNull(own.particles2)
    }

    @Test
    fun everyPaletteKeepsItsKeysVisible() {
        KeyPalettes.all.forEach { assertTrue(it.name, KeyPalettes.keysShow(KeyPalettes.applied(OwnColours(), it))) }
    }

    @Test
    fun keysMeltingIntoTheBackgroundAreCorrected() {
        val own = OwnColours(backdrop = Backdrop.SOLID, bg1 = 0xFF101010, keys = 0xFF121212)
        assertFalse(KeyPalettes.keysShow(own))
        val fixed = KeyPalettes.fixed(own)
        assertTrue(KeyPalettes.keysShow(fixed))
        // Lighter on a dark background.
        assertTrue(KeyPalettes.luminance(fixed.keys!!) > KeyPalettes.luminance(own.keys!!))
        // The style's own keys or background: nothing to judge.
        assertTrue(KeyPalettes.keysShow(own.copy(backdrop = Backdrop.STYLE)))
    }

    @Test
    fun theFreeColourComesBackFromItsHueAndLightness() {
        val c = KeyPalettes.hsl(200f, 0.5f)
        val (h, l) = KeyPalettes.hueLight(c)
        assertEquals(200f, h, 2f)
        assertEquals(0.5f, l, 0.02f)
    }
}
