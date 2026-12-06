package app.wuos.keyboard

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** « Les miennes » with particles: the style's accents in them too (the keyboard's drawing needs Android, hence Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OwnAccentsTest {
    @Test
    fun ownParticlesColourTheStylesAccentsToo() {
        val green = 0xFF3DDC84; val gold = 0xFFFFC94D
        val look = keyLook(KeyboardStyle.NEON, colours = ColourMode.MINE, own = OwnColours(particles = green, particles2 = gold))
        val a = androidx.compose.ui.graphics.Color(green.toInt()); val b = androidx.compose.ui.graphics.Color(gold.toInt())
        // The tubes, the ring, the wall's lights: no pink of Néon left.
        assertEquals(a, look.glow); assertEquals(b, look.glow2); assertEquals(b, look.glowLit)
        assertEquals(a, look.ring); assertEquals(listOf(a, b), look.accents)
        // Without particles of one's own, the style keeps its accents.
        val plain = keyLook(KeyboardStyle.NEON, colours = ColourMode.MINE, own = OwnColours())
        assertNull(plain.accents)
        assertEquals(keyLook(KeyboardStyle.NEON, colours = ColourMode.ORIGINAL).ring, plain.ring)
    }

    @Test
    fun ownOutlinesColourTheTubesAndAddAFineOneElsewhere() {
        val pink = 0xFFFF3EA5; val blue = 0xFF3D7BFF
        val a = androidx.compose.ui.graphics.Color(pink.toInt()); val b = androidx.compose.ui.graphics.Color(blue.toInt())
        val neon = keyLook(KeyboardStyle.NEON, colours = ColourMode.MINE, own = OwnColours(outline = pink, outline2 = blue))
        assertEquals(a, neon.glow); assertEquals(b, neon.glow2); assertEquals(b, neon.glowLit)
        // Over the particles' colours, if both are chosen: the outline is the outline.
        val both = keyLook(KeyboardStyle.NEON, colours = ColourMode.MINE, own = OwnColours(particles = 0xFF3DDC84, outline = pink))
        assertEquals(a, both.glow); assertEquals(a, both.glowLit)
        // Carbone has none: a fine one, without a halo.
        val carbon = keyLook(KeyboardStyle.CARBON, colours = ColourMode.MINE, own = OwnColours(outline = pink))
        assertEquals(a.copy(alpha = 0.9f), carbon.glow)
        assertEquals(false, carbon.halo)
        assertNull(keyLook(KeyboardStyle.CARBON, colours = ColourMode.MINE, own = OwnColours()).glow)
    }
}
