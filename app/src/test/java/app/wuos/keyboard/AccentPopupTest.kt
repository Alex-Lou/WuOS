package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class AccentPopupTest {
    private val count = 5

    private fun at(x: Float, left: Float, cell: Float, slide: Boolean = true) = Keys.popupIndexAt(x, left, cell, count, slide)

    @Test fun fingerAtKeyCentreIsTheFirstAccent() {
        val cell = 100f
        val left = Keys.popupLeft(500f, cell, count, 1080f)
        assertEquals(350f, left, 0f)
        assertEquals(1, at(500f, left, cell, false))
        assertEquals(1, at(500f, left, cell))
    }

    @Test fun nearestCellWhenFingerIsOffCentre() {
        val left = 350f
        assertEquals(0, at(380f, left, 100f, false)) // over the key's own letter, left of the key
        assertEquals(2, at(590f, left, 100f, false))
    }

    @Test fun fingerFarOutsideOpensOnTheFirstAccent() {
        assertEquals(1, at(5f, 350f, 100f, false))
        assertEquals(1, at(1070f, 350f, 100f, false))
    }

    @Test fun slidingPastTheEndsKeepsTheEndCell() {
        assertEquals(0, at(-50f, 350f, 100f))
        assertEquals(4, at(2000f, 350f, 100f))
    }

    @Test fun clampedAtTheLeftEdge() {
        val left = Keys.popupLeft(20f, 100f, count, 1080f)
        assertEquals(0f, left, 0f)
        // The bubble is pushed against the edge: cells are 0..99, 100..199, ...
        assertEquals(0, at(20f, left, 100f, false))
        assertEquals(1, at(150f, left, 100f))
        assertEquals(4, at(499f, left, 100f))
    }

    @Test fun clampedAtTheRightEdge() {
        val left = Keys.popupLeft(1060f, 100f, count, 1080f)
        assertEquals(580f, left, 0f)
        assertEquals(4, at(1060f, left, 100f, false))
        assertEquals(0, at(580f, left, 100f))
        assertEquals(3, at(979f, left, 100f))
    }

    @Test fun slidesToEachCell() {
        val left = 350f
        for (i in 0 until count) assertEquals(i, at(left + i * 100f + 50f, left, 100f))
    }

    @Test fun landscapeCompactCellsFollowTheirWidth() {
        // Landscape: wider screen, narrower cells; the bubble is the same function.
        val cell = 60f
        val left = Keys.popupLeft(900f, cell, count, 2000f)
        assertEquals(810f, left, 0f)
        for (i in 0 until count) assertEquals(i, at(left + i * cell + 30f, left, cell))
        assertEquals(1, at(900f, left, cell, false))
    }

    @Test fun neverCrashesOnOddInput() {
        assertEquals(0, Keys.popupIndexAt(1f, 0f, 10f, 0, true))
        assertEquals(0, Keys.popupIndexAt(1f, 0f, 10f, 1, false))
        assertEquals(1, Keys.popupIndexAt(Float.NaN, 0f, 10f, 3, true))
        assertEquals(1, Keys.popupIndexAt(5f, 0f, 0f, 3, true))
    }
}
