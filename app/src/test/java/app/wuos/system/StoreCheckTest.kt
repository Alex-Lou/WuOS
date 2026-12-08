package app.wuos.system

import app.wuos.home.Layout
import app.wuos.home.Prefs
import app.wuos.system.StoreCheck.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreCheckTest {
    private val prefs = StoreCheck.parser(Prefs.serializer())

    @Test
    fun unknownFieldsAreNeverABreakage() {
        assertEquals(Verdict.FINE, StoreCheck.verdict("""{"someFutureField":42,"other":{"a":[1]}}""", prefs))
        assertEquals(Verdict.FINE, StoreCheck.verdict("{}", prefs))
        assertEquals(Verdict.FINE, StoreCheck.verdict("""{"drawers":[],"zzz":true}""", StoreCheck.parser(Layout.serializer())))
    }

    @Test
    fun onlyTrulyUnreadableIsBroken() {
        assertEquals(Verdict.MISSING, StoreCheck.verdict(null, prefs))
        assertEquals(Verdict.BROKEN, StoreCheck.verdict("""{"showAlarm": tru""", prefs))
        assertEquals(Verdict.BROKEN, StoreCheck.verdict("\u0000\u0000\u0000", prefs))
        assertEquals(Verdict.BROKEN, StoreCheck.verdict("""{"showAlarm":"not a boolean"}""", prefs))
    }

    @Test
    fun repairedOnlyIfBrokenTwiceAndUnchanged() {
        assertTrue(StoreCheck.shouldRepair(Verdict.BROKEN, Verdict.BROKEN, sameText = true))
        assertFalse(StoreCheck.shouldRepair(Verdict.BROKEN, Verdict.FINE, sameText = false)) // was being written
        assertFalse(StoreCheck.shouldRepair(Verdict.BROKEN, Verdict.BROKEN, sameText = false))
        assertFalse(StoreCheck.shouldRepair(Verdict.FINE, Verdict.FINE, sameText = true))
        assertFalse(StoreCheck.shouldRepair(Verdict.BROKEN, Verdict.MISSING, sameText = false))
    }
}
