package app.wuos.system

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyTest {
    @Test
    fun twoCrashesInAFewMinutesMeanRescue() {
        val now = 10_000_000L
        assertFalse(Safety.tooMany(listOf(now), now))
        assertTrue(Safety.tooMany(listOf(now - 60_000, now), now))
        assertFalse(Safety.tooMany(listOf(now - 6 * 60_000, now), now))
    }
}
