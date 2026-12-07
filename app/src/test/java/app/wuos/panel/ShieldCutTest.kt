package app.wuos.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** « Internet coupé »: who is cut, and never both cut and outside the Bouclier. */
class ShieldCutTest {
    private val cut = setOf(10123, 10456)

    @Test fun aCutAppIsBlocked() {
        assertTrue(ShieldCut.blocks(10123, cut))
        assertTrue(ShieldCut.blocks(10456, cut))
    }

    @Test fun unknownOrOtherAppsGoOn() {
        assertFalse(ShieldCut.blocks(-1, cut))
        assertFalse(ShieldCut.blocks(10999, cut))
        assertFalse(ShieldCut.blocks(10123, emptySet()))
        // Android itself (root, system, the resolver) is never cut, even if its uid slipped in.
        assertFalse(ShieldCut.blocks(1000, setOf(1000)))
        assertFalse(ShieldCut.blocks(0, setOf(0)))
    }

    @Test fun uidsSkipGoneAppsAndWuos() {
        val uids = mapOf("a" to 10123, "b" to 10123, "wuos" to 10050, "sys" to 1000)
        val got = ShieldCut.uids(setOf("a", "b", "gone", "wuos", "sys"), ownUid = 10050) { uids[it] ?: throw IllegalStateException(it) }
        assertEquals(setOf(10123), got)
    }

    @Test fun cutAndExcludedExcludeEachOther() {
        val outside = ShieldPrefs().withExcluded("x", true)
        val cutNow = outside.withCut("x", true)
        assertEquals(setOf("x"), cutNow.cut)
        assertTrue(cutNow.excluded.isEmpty())
        val outAgain = cutNow.withExcluded("x", true)
        assertEquals(setOf("x"), outAgain.excluded)
        assertTrue(outAgain.cut.isEmpty())
        // Undoing one leaves the other as it was.
        assertEquals(ShieldPrefs(cut = setOf("y")), ShieldPrefs(cut = setOf("y"), excluded = setOf("x")).withExcluded("x", false))
        assertEquals(ShieldPrefs(excluded = setOf("y")), ShieldPrefs(excluded = setOf("y"), cut = setOf("x")).withCut("x", false))
    }
}
