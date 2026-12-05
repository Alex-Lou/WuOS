package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardChoiceTest {
    @Test
    fun anOldSurMesureBecomesMyColours() {
        val old = KeyboardChoice(style = KeyboardStyle.CUSTOM, particles = Particles.LOW, custom = CustomKeys(top = 1, bottom = 2, way = GradientWay.ACROSS, key = 3, action = 4))
        val now = old.migrated()
        assertEquals(KeyboardStyle.MATCHED, now.style)
        assertEquals(ColourMode.MINE, now.colours)
        assertNull(now.themed)
        assertEquals(Particles.LOW, now.particles)
        assertEquals(OwnColours(Backdrop.GRADIENT, 1, 2, GradientWay.ACROSS, keys = 3, particles = 4), now.own)
        assertNull(now.custom)
    }

    @Test
    fun aChoiceOfToday_staysAsItIs() {
        val c = KeyboardChoice(style = KeyboardStyle.NEON, colours = ColourMode.ORIGINAL)
        assertEquals(c, c.migrated())
    }

    @Test
    fun theThemeSwitchOfYesterdayBecomesAColourMode() {
        assertEquals(ColourMode.MINE, KeyboardChoice(themed = false).migrated().colours)
        assertEquals(ColourMode.THEME, KeyboardChoice(themed = true).migrated().colours)
        assertNull(KeyboardChoice(themed = true).migrated().themed)
    }

    @Test
    fun surMesureIsNoLongerOffered() {
        assertFalse(KeyboardStyle.CUSTOM in KeyboardStyle.shown)
    }
}
