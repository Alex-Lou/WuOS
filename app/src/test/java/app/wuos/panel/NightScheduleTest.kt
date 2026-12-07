package app.wuos.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightScheduleTest {
    private fun m(h: Int, min: Int = 0) = h * 60 + min

    @Test fun normalRange() {
        assertFalse(NightSchedule.isOn(m(12, 59), m(13), m(15)))
        assertTrue(NightSchedule.isOn(m(13), m(13), m(15)))
        assertTrue(NightSchedule.isOn(m(14, 30), m(13), m(15)))
        assertFalse(NightSchedule.isOn(m(15), m(13), m(15)))
    }

    @Test fun rangeCrossingMidnight() {
        assertTrue(NightSchedule.isOn(m(22), m(22), m(7)))
        assertTrue(NightSchedule.isOn(m(23, 59), m(22), m(7)))
        assertTrue(NightSchedule.isOn(m(0), m(22), m(7)))
        assertTrue(NightSchedule.isOn(m(6, 59), m(22), m(7)))
        assertFalse(NightSchedule.isOn(m(7), m(22), m(7)))
        assertFalse(NightSchedule.isOn(m(12), m(22), m(7)))
    }

    @Test fun sameHoursMeansOff() {
        for (now in listOf(0, m(8), m(8, 1), m(23, 59))) assertFalse(NightSchedule.isOn(now, m(8), m(8)))
    }

    @Test fun nextChange() {
        assertEquals(60 to true, NightSchedule.next(m(21), m(22), m(7)))
        assertEquals(m(7) - m(1) to false, NightSchedule.next(m(1), m(22), m(7)))
        // At the very minute it switched on: the next change is the end, not a day later.
        assertEquals(m(9) to false, NightSchedule.next(m(22), m(22), m(7)))
    }

    @Test fun label() {
        assertEquals("07:05", NightSchedule.label(m(7, 5)))
    }
}
