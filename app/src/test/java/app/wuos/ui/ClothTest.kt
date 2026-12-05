package app.wuos.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ClothTest {
    private val sw = 1080f
    private val sh = 2340f

    private fun cloth(gx: Float = 0.5f, gy: Float = 0.5f, closing: Boolean = true) =
        Cloth().apply { size(sw, sh); this.gx = gx; this.gy = gy; this.closing = closing }

    /** Runs [seconds] toward [s]; true if still moving at the end. */
    private fun Cloth.run(s: Float, seconds: Float): Boolean {
        var moving = true
        repeat((seconds * 60).toInt()) { moving = step(1 / 60f, s) }
        return moving
    }

    @Test
    fun laidOutItIsTheDrawersThemselves() {
        val c = cloth()
        c.place(0f)
        for (k in 0 until c.n) {
            assertEquals(c.rx[k], c.px[k], 0.5f)
            assertEquals(c.ry[k], c.py[k], 0.5f)
        }
    }

    @Test
    fun pulledOffItAllGoesToOnePointOnTheFloorUnderTheThumb() {
        val c = cloth(gx = 0.3f)
        c.place(1f)
        for (k in 0 until c.n) {
            assertTrue("near the floor", c.py[k] > sh * 0.97f)
            assertTrue("gathered under the thumb", abs(c.px[k] - 0.3f * sw) < sw * 0.1f)
        }
    }

    @Test
    fun thePartHeldGoesFirst() {
        // Taken at the top left: halfway, that corner is lower than the far one.
        val c = cloth(gx = 0.1f, gy = 0.1f)
        c.place(0f)
        c.run(0.5f, 0.6f)
        val nearCorner = 0
        val farCorner = Cloth.COLS
        assertTrue(c.py[nearCorner] > c.py[farCorner])
    }

    @Test
    fun unfoldingTheFarEdgeComesLast() {
        val c = cloth(gx = 0.5f, gy = 1f, closing = false)
        c.place(1f)
        c.run(0.5f, 0.6f)
        val bottomMiddle = Cloth.ROWS * (Cloth.COLS + 1) + Cloth.COLS / 2
        val topCorner = 0
        // The bottom (near the hand) is nearly home; the top corner still far from its place.
        assertTrue(abs(c.py[bottomMiddle] - c.ry[bottomMiddle]) < abs(c.py[topCorner] - c.ry[topCorner]))
    }

    @Test
    fun openingItComesOutOfThePointUnderTheThumb() {
        val c = cloth(gx = 0.3f, gy = 0.4f, closing = false)
        c.place(1f)
        for (k in 0 until c.n) {
            assertEquals(0.3f * sw, c.px[k], 1f)
            assertEquals(0.4f * sh, c.py[k], 1f)
        }
        c.place(0f)
        for (k in 0 until c.n) assertEquals(c.ry[k], c.py[k], 0.5f)
    }

    @Test
    fun itComesToRest() {
        val c = cloth()
        c.place(0.4f)
        assertFalse("settled after a while", c.run(0f, 4f))
        for (k in 0 until c.n) assertEquals(c.ry[k], c.py[k], 1f)
    }

    @Test
    fun foldsAreLitOnOneSideShadedOnTheOtherAndFlatWhenLaidOut() {
        val c = cloth()
        val light = FloatArray(c.n); val dark = FloatArray(c.n)
        c.place(0f); c.shade(light, dark)
        assertTrue(light.all { it < 0.01f } && dark.all { it < 0.01f })
        c.place(0.6f); c.shade(light, dark)
        assertTrue(light.any { it > 0.05f })
        assertTrue(dark.any { it > 0.05f })
        assertTrue(light.all { it in 0f..1f } && dark.all { it in 0f..0.9f })
    }
}
