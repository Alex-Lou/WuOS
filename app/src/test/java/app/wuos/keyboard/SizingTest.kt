package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SizingTest {
    @Test fun portraitIsUnchanged() {
        val d = Sizing.of(false, 900f, 4, true)
        assertEquals(55.5f, d.row, 0f)
        assertEquals(40f, d.band, 0f)
        assertEquals(8f, d.reach, 0f)
    }

    @Test fun landscapeStaysUnderAboutAThirdToHalfOfTheScreen() {
        // 2000x924 px at ~2.6 density: about 355 dp high.
        val h = 355f
        val d = Sizing.of(true, h, 4, false)
        assertTrue(d.total(4) <= h * 0.47f)
        assertTrue(d.row >= Sizing.MIN_ROW)
        // With words shown, the keys stay finger-sized.
        assertTrue(Sizing.of(true, h, 4, true).row >= Sizing.MIN_ROW)
        // A taller landscape screen (tablet): the keys do not grow past their usual height.
        assertTrue(Sizing.of(true, 800f, 4, true).row <= Sizing.ROW)
    }

    @Test fun scaledKeysHitTheSameKeysAtTheSameRelativeSpot() {
        val rows = listOf("azertyuiop", "qsdfghjklm").map { r -> r.map { Keys.Key(Keys.Kind.CHAR, it.toString()) } }
        val big = Keys.place(rows, 1000f, 100f)
        val small = Keys.place(rows, 1000f, 100f * 38f / 55.5f)
        val k = 38f / 55.5f
        for (fx in listOf(0.05f, 0.33f, 0.5f, 0.77f, 0.95f)) for (fy in listOf(0.1f, 0.5f, 0.9f, 1.3f, 1.7f)) {
            val a = Keys.under(big, fx * 1000f, fy * 100f)?.key?.text
            val b = Keys.under(small, fx * 1000f, fy * 100f * k)?.key?.text
            assertEquals("at $fx,$fy", a, b)
            val likely: (Char) -> Int? = { if (it == 'e') 15 else -1 }
            assertEquals(Keys.aim(big, fx * 1000f, fy * 100f, 0f, likely)?.key?.text, Keys.aim(small, fx * 1000f, fy * 100f * k, 0f, likely)?.key?.text)
        }
    }

    @Test fun keySizeMakesTheKeysTallerOrShorterOnly() {
        // « Taille des touches »: Normal is as always; the others scale the keys' height, the band stays.
        assertTrue(Sizing.of(false, 900f, 4, true, 1f) === Sizing.PORTRAIT)
        val huge = Sizing.of(false, 900f, 4, true, app.wuos.home.Prefs.KeySize.HUGE.scale)
        assertEquals(55.5f * 1.2f, huge.row, 0.01f)
        assertEquals(40f, huge.band, 0f)
        assertEquals(55.5f * 0.9f, Sizing.of(false, 900f, 4, true, app.wuos.home.Prefs.KeySize.SMALL.scale).row, 0.01f)
        // The more air between the second row and the third counts in the keyboard's height, only with four rows.
        assertEquals(Sizing.PORTRAIT.total(4) - Sizing.SPLIT, Sizing.PORTRAIT.pad + Sizing.PORTRAIT.band + Sizing.PORTRAIT.reach + 55.5f * 4, 0.01f)
        // In landscape, a bigger size never takes more of the screen.
        val h = 355f
        val big = Sizing.of(true, h, 4, true, 1.2f)
        assertTrue(big.total(4) <= h * 0.47f)
        assertTrue(big.flat && !huge.flat)
    }
}
