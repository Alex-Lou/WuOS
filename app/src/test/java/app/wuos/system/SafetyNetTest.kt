package app.wuos.system

import app.wuos.ui.QuitTaps
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyNetTest {
    @Test fun frozenOnlyPastTheLimit() {
        assertFalse(Watchdog.frozen(lastBeat = 1_000, now = 1_000 + Watchdog.LIMIT_MS))
        assertTrue(Watchdog.frozen(lastBeat = 1_000, now = 1_001 + Watchdog.LIMIT_MS))
    }

    @Test fun rescueAfterTwoCrashesInFiveMinutes() {
        val now = 10 * 60_000L
        assertFalse(Safety.tooMany(listOf(now), now))
        assertTrue(Safety.tooMany(listOf(now - 60_000, now), now))
        assertFalse(Safety.tooMany(listOf(now - 6 * 60_000, now), now))
    }

    @Test fun threeQuickTapsAndNotTwo() {
        val t = QuitTaps()
        assertFalse(t.add(2, 0))       // a double tap: not yet
        assertTrue(t.add(1, 400))      // then one more: three
        assertFalse(t.add(1, 2_000))   // alone, later: starts again
        assertFalse(t.add(1, 2_300))
        assertTrue(t.add(1, 2_600))    // three singles
        assertFalse(t.add(2, 5_000))
        assertFalse(t.add(1, 6_500))   // too late after the double: starts again
    }
}
