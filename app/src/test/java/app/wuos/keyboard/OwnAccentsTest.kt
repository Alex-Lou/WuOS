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
}
