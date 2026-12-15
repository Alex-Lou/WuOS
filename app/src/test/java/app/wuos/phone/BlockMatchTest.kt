package app.wuos.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockMatchTest {
    @Test fun normalizedTheInternationalWay() {
        assertEquals("+33612345678", BlockMatch.normalize("+33 6 12 34 56 78", "33"))
        assertEquals("+33612345678", BlockMatch.normalize("06 12 34 56 78", "33"))
        assertEquals("+33612345678", BlockMatch.normalize("0612345678", "33"))
        assertEquals("+33612345678", BlockMatch.normalize("0033 6 12 34 56 78", "33"))
        assertEquals("+33612345678", BlockMatch.normalize("06.12.34.56.78", "33"))
        assertEquals("+33612345678", BlockMatch.normalize("(+33) 6 12 34 56 78", null))
        assertEquals("+390612345678", BlockMatch.normalize("06 1234 5678", "39")) // Italy keeps its 0
        assertEquals("0612345678", BlockMatch.normalize("06 12 34 56 78", null)) // country not known
        assertEquals("3631", BlockMatch.normalize("3631", "33")) // short number
        assertEquals("", BlockMatch.normalize("", "33"))
        assertEquals("", BlockMatch.normalize("Inconnu", "33"))
    }

    @Test fun callingCodeOfTheSim() {
        assertEquals("33", BlockMatch.callingCode("fr"))
        assertEquals("33", BlockMatch.callingCode("FR"))
        assertEquals("32", BlockMatch.callingCode("be"))
        assertNull(BlockMatch.callingCode(""))
        assertNull(BlockMatch.callingCode(null))
        assertNull(BlockMatch.callingCode("zz"))
    }

    @Test fun sameNumberWrittenThreeWays() {
        val ways = listOf("+33 6 12 34 56 78", "06 12 34 56 78", "0612345678", "+33612345678", "0033612345678")
        for (code in listOf("33", null)) for (a in ways) for (b in ways) assertTrue("$a / $b ($code)", BlockMatch.same(a, b, code))
    }

    @Test fun differentNumbers() {
        assertFalse(BlockMatch.same("06 12 34 56 78", "06 12 34 56 79", "33"))
        assertFalse(BlockMatch.same("0612345678", "0712345678", null))
        // Same end, other country: both international, so not the same.
        assertFalse(BlockMatch.same("+33612345678", "+32612345678", "33"))
        // Short numbers: only exactly.
        assertTrue(BlockMatch.same("3631", "3631", "33"))
        assertFalse(BlockMatch.same("3631", "36 31 00", "33"))
        assertFalse(BlockMatch.same("112", "+33112", "33"))
        assertFalse(BlockMatch.same("", "", "33"))
        assertFalse(BlockMatch.same("Inconnu", "0612345678", "33"))
    }

    @Test fun belgianNumberWithTheBelgianSim() {
        assertTrue(BlockMatch.same("0471 23 45 67", "+32 471 23 45 67", "32"))
        assertFalse(BlockMatch.same("0471 23 45 67", "+33 471 23 45 67", "32"))
    }

    @Test fun sheetShowsTheRealState() {
        assertEquals(BlockState.BLOCKED, BlockSheet.state(true))
        assertEquals(BlockState.FREE, BlockSheet.state(false))
        assertEquals(BlockState.UNKNOWN, BlockSheet.state(null))
        assertEquals("Débloquer", BlockSheet.label(BlockState.BLOCKED))
        assertEquals("Bloquer", BlockSheet.label(BlockState.FREE))
        assertEquals("Débloquer ce numéro", BlockSheet.label(BlockState.BLOCKED, long = true))
        assertEquals("Bloquer ce numéro", BlockSheet.label(BlockState.FREE, long = true))
        assertEquals("Numéros bloqués d'Android", BlockSheet.label(BlockState.UNKNOWN))
        assertEquals("…", BlockSheet.label(null))
    }

    @Test fun buttonToggles() {
        assertEquals(BlockSheet.Action.BLOCK, BlockSheet.action(BlockState.FREE))
        assertEquals(BlockSheet.Action.UNBLOCK, BlockSheet.action(BlockState.BLOCKED))
        assertEquals(BlockSheet.Action.OPEN_ANDROID, BlockSheet.action(BlockState.UNKNOWN))
    }

    @Test fun saidAsItIs() {
        assertEquals("Numéro bloqué", BlockSheet.said(BlockSheet.Action.BLOCK, true, BlockState.BLOCKED))
        assertEquals("Numéro débloqué", BlockSheet.said(BlockSheet.Action.UNBLOCK, true, BlockState.FREE))
        // Android said yes but the number is not blocked: said so.
        assertTrue(BlockSheet.said(BlockSheet.Action.BLOCK, true, BlockState.FREE).startsWith("Impossible : "))
        assertTrue(BlockSheet.said(BlockSheet.Action.BLOCK, false, BlockState.FREE).startsWith("Impossible : "))
        // A line removed, but the number still blocked (another writing): not « débloqué ».
        assertTrue(BlockSheet.said(BlockSheet.Action.UNBLOCK, true, BlockState.BLOCKED).startsWith("Impossible : "))
        assertTrue(BlockSheet.said(BlockSheet.Action.UNBLOCK, false, BlockState.BLOCKED).startsWith("Impossible : "))
        // Done, then the state no longer known: Android's answer decides.
        assertEquals("Numéro bloqué", BlockSheet.said(BlockSheet.Action.BLOCK, true, BlockState.UNKNOWN))
        assertTrue(BlockSheet.said(BlockSheet.Action.BLOCK, false, BlockState.UNKNOWN).startsWith("Impossible : "))
        assertTrue(BlockSheet.said(BlockSheet.Action.OPEN_ANDROID, false, BlockState.UNKNOWN).startsWith("Impossible"))
        assertFalse(BlockSheet.said(BlockSheet.Action.OPEN_ANDROID, true, BlockState.UNKNOWN).startsWith("Impossible"))
    }
}
