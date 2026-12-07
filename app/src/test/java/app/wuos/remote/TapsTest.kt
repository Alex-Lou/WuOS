package app.wuos.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapsTest {
    @Test fun countsMapToActions() {
        assertEquals("click", Taps.action(1))
        assertEquals("doubleclick", Taps.action(2))
        assertEquals("rightclick", Taps.action(3))
        assertEquals("rightclick", Taps.action(5))
    }

    @Test fun aTapJoinsOnlyIfSoonAndNear() {
        assertTrue(Taps.joins(1, 200, 10f, 8f))
        assertTrue(Taps.joins(2, Taps.WINDOW, 0f, 8f))
        assertFalse(Taps.joins(1, Taps.WINDOW + 1, 0f, 8f))
        assertFalse(Taps.joins(1, 100, 100f, 8f))
        assertFalse(Taps.joins(0, 100, 0f, 8f))
        assertFalse(Taps.joins(3, 100, 0f, 8f))
    }

    @Test fun threeTapsAreFinal() {
        assertFalse(Taps.final(2))
        assertTrue(Taps.final(3))
    }
}
