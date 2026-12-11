package app.wuos.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhanceTest {
    private fun flat(from: Int, to: Int, each: Int = 100) = IntArray(256).also { for (i in from..to) it[i] = each }

    @Test fun aDullPictureIsStretched() {
        assertEquals(50 to 200, Enhance.levels(flat(50, 200)))
    }

    @Test fun aFewStrayPixelsAreLetGo() {
        val h = flat(60, 190)
        // 0.3 % pure black and white (a speck, a lamp): under the 0.5 % let go at each end.
        val strays = (h.sum() * 0.003).toInt()
        h[0] += strays; h[255] += strays
        assertEquals(60 to 190, Enhance.levels(h))
    }

    @Test fun aFullRangePictureIsLeftAlone() {
        assertNull(Enhance.levels(flat(0, 255)))
        assertNull(Enhance.levels(IntArray(256)))
        assertNull(Enhance.levels(IntArray(10)))
    }

    @Test fun aFlatPictureIsNotBlownUp() {
        // Fog or a white wall: too little range to stretch.
        assertNull(Enhance.levels(flat(120, 140)))
    }

    @Test fun aNarrowPictureIsHeldBack() {
        // Everything between 85 and 150: black is not pulled past MAX_LO nor white below MIN_HI.
        assertEquals(Enhance.MAX_LO to Enhance.MIN_HI, Enhance.levels(flat(85, 150, 500)))
    }

    @Test fun autoSetsTheLevelsAndAMildBoost() {
        val s = Enhance.auto(EditState(), flat(40, 210))
        assertEquals(40f, s.levelsLo); assertEquals(210f, s.levelsHi)
        assertTrue(s.contrast in 1f..20f)
        assertTrue(s.saturation in 1f..25f)
        // Never stacked: a second touch gives the same, and stronger settings stay.
        assertEquals(s, Enhance.auto(s, flat(40, 210)))
        assertEquals(60f, Enhance.auto(EditState(contrast = 60f), flat(40, 210)).contrast)
    }

    @Test fun lumaAndHistogram() {
        assertEquals(0, Enhance.luma(0xFF000000.toInt()))
        assertEquals(255, Enhance.luma(0xFFFFFFFF.toInt()))
        val h = Enhance.histogram(intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()))
        assertEquals(1, h[0]); assertEquals(2, h[255])
    }
}
