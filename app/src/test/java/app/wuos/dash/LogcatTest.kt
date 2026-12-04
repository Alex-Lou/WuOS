package app.wuos.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogcatTest {
    @Test fun aLineIsRead() {
        val l = Logcat.parse("1700000000.123  1234  1240 W ActivityManager: Slow operation: 120ms")!!
        assertEquals(1_700_000_000_123, l.at)
        assertEquals(1234, l.pid)
        assertEquals('W', l.level)
        assertEquals("ActivityManager", l.tag)
        assertEquals("Slow operation: 120ms", l.message)
    }

    @Test fun separatorsAndBrokenLinesAreLeftOut() {
        assertNull(Logcat.parse("--------- beginning of main"))
        assertNull(Logcat.parse(""))
    }

    @Test fun levelsAreRanked() {
        assertTrue(Logcat.rank('E') > Logcat.rank('W'))
        assertTrue(Logcat.rank('W') > Logcat.rank('D'))
    }
}
