package app.wuos.keyboard

import app.wuos.keyboard.Keys.Kind
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Typing fast on a mid-range phone: no letter lost, none late, no word appearing by itself. */
class FastTypingTest {
    private val fr get() = SpellerTest.fr
    private val key = 100f

    // --- One finger seen twice, or a real double letter? ---

    @Test fun aGhostTouchBesideAFingerStillDownIsOneLetter() {
        assertTrue(Keys.twin(ms = 12, distance = 8.0, keyWidth = key, firstStillDown = true))
    }

    @Test fun aQuickDoubleLetterAfterTheFirstLiftedIsTwoLetters() {
        // « ll », « ss »: the same spot, very quick, but the first finger is already up.
        assertFalse(Keys.twin(ms = 20, distance = 3.0, keyWidth = key, firstStillDown = false))
    }

    @Test fun anotherThumbOrALaterTouchIsAlwaysALetter() {
        assertFalse(Keys.twin(ms = 15, distance = 120.0, keyWidth = key, firstStillDown = true)) // the key beside
        assertFalse(Keys.twin(ms = 45, distance = 5.0, keyWidth = key, firstStillDown = true)) // not at once
        assertFalse(Keys.twin(ms = -5, distance = 5.0, keyWidth = key, firstStillDown = true)) // the clock went back
    }

    // --- Written as the finger comes down, changed afterwards ---

    @Test fun onlyLettersAndSignsAreWrittenAtDown() {
        assertTrue(Keys.writesAtDown(Kind.CHAR))
        assertTrue(Keys.writesAtDown(Kind.CHAR, "e"))
        // The signs ending a word (and holding their popups : ; …) wait for the finger to lift.
        assertFalse(Keys.writesAtDown(Kind.CHAR, ","))
        assertFalse(Keys.writesAtDown(Kind.CHAR, "."))
        for (k in Kind.entries - Kind.CHAR) assertFalse("$k", Keys.writesAtDown(k))
    }

    @Test fun theAccentChosenReplacesTheLetterJustWritten() {
        assertEquals("é", Keys.retype("Il a ete", "e", "é"))
        assertEquals("É", Keys.retype("E", "E", "É"))
    }

    @Test fun theKeySlidToReplacesTheLetterJustWritten() {
        assertEquals("z", Keys.retype("bonjour a", "a", "z"))
    }

    @Test fun nothingIsTouchedOnceTheTextMovedOn() {
        // The next letter already came, a correction rewrote it, or the cursor moved: the letter stays.
        assertNull(Keys.retype("bonjour ab", "a", "z"))
        assertNull(Keys.retype("", "a", "z"))
        assertNull(Keys.retype(null, "a", "z"))
        // The key's own (first in the accents): nothing to change.
        assertNull(Keys.retype("le", "e", "e"))
        assertNull(Keys.retype("le", "", "e"))
    }

    @Test fun theShiftKeepsItsCapitalsForTheLetterMeant() {
        assertEquals("Z", Keys.cased("z", upper = true))
        assertEquals("z", Keys.cased("z", upper = false))
    }

    // --- ⌫ keeps the text known when it takes exactly one character ---

    @Test fun aPlainBackspaceTakesOneCharacter() {
        assertTrue(Keys.erasesOne("bonjour"))
        assertTrue(Keys.erasesOne("ça va ?"))
        assertTrue(Keys.erasesOne("a "))
        assertFalse(Keys.erasesOne("")) // nothing known
        assertFalse(Keys.erasesOne("salut 😀")) // an emoji: two characters, or more
        assertFalse(Keys.erasesOne("é")) // an accent added on its own
        assertFalse(Keys.erasesOne("❤️"))
    }

    // --- The text before the cursor, kept without asking the app ---

    @Test fun ourOwnEditsAreRecognisedEvenWhenToldLate() {
        val e = OwnEdits()
        e.reset(10, 10)
        e.edited(1); e.edited(1); e.edited(1)
        // Android tells only the last two, late: still ours.
        assertTrue(e.moved(12, 12))
        assertTrue(e.moved(13, 13))
        // A tap elsewhere in the text: not ours.
        assertFalse(e.moved(4, 4))
    }

    @Test fun anEditOfUnknownSizeForgetsWhereTheCursorIs() {
        val e = OwnEdits()
        e.reset(5, 5)
        e.edited(null)
        e.edited(1)
        assertFalse(e.moved(6, 6))
        // Then known again from what Android told.
        e.edited(1)
        assertTrue(e.moved(7, 7))
    }

    @Test fun aSelectionIsNeverOurs() {
        val e = OwnEdits()
        e.reset(3, 3)
        e.edited(2)
        assertFalse(e.moved(3, 5))
    }

    @Test fun theKeptTextIsRewrittenOrForgotten() {
        assertEquals("ça va ", rewritten("ca va ", 6, "ça va "))
        assertEquals("bonjou", rewritten("bonjour", 1, ""))
        // A full one shrinking below its size would look like the start of the field: forgotten instead.
        assertNull(rewritten("x".repeat(48), 1, ""))
        assertNull(rewritten("ab", 3, ""))
    }

    // --- No word appearing by itself ---

    @Test fun aRealWordIsNeverRewrittenBehindTheFinger() {
        for (ahead in 0..4) assertFalse(fr.mayFixBehind("bichon", "bichons", ahead, 20.0))
    }

    @Test fun aWordOfHersIsNeverRewrittenBehindTheFinger() {
        val mine = Learned().apply { kept("Zorglub"); kept("Zorglub") }
        assertFalse(fr.mayFixBehind("zorglub", "zorglob", 0, 20.0, mine))
    }

    @Test fun justAfterTheSpaceTheSureFixStillComes() {
        val g = fr.guessed("bonjoir")
        assertEquals("bonjour", g.sure)
        assertTrue(fr.mayFixBehind("bonjoir", "bonjour", 0, g.margin))
        assertTrue(fr.mayFixBehind("bonjoir", "bonjour", 1, g.margin))
    }

    @Test fun twoLettersIntoTheNextWordOnlyANearCertainFix() {
        // A key right beside, on a long word, far ahead of anything else: still fixed.
        val sure = fr.guessed("bonjiur")
        assertEquals("bonjour", sure.sure)
        assertTrue(fr.mayFixBehind("bonjiur", "bonjour", 2, sure.margin))
        // The same slip, but a close call: left as typed.
        val close = fr.guessed("bonjoir")
        assertFalse(fr.mayFixBehind("bonjoir", "bonjour", 2, close.margin))
        // Letters swapped or one too many: left as typed once she typed on.
        assertFalse(fr.mayFixBehind("comemnt", "comment", 3, 20.0))
        assertFalse(fr.mayFixBehind("jje", "je", 2, 20.0))
        // A short word: too easily another one meant.
        assertFalse(fr.mayFixBehind("tqs", "tas", 2, 20.0))
        // A key far from the one meant: not a slip of the finger.
        assertFalse(fr.mayFixBehind("bonjaur", "bonjour", 2, 20.0))
        // Only the accents put back: always.
        assertTrue(fr.mayFixBehind("deja", "déjà", 4, 0.0))
    }

    @Test fun aWordOfHersIsOfferedNeverWrittenByItself() {
        // One of her own words (kept twice) may be proposed for a slip near it, never written alone.
        val mine = Learned().apply { kept("zorglub"); kept("zorglub") }
        assertNull(fr.sure("zorglib", learned = mine))
        assertEquals("zorglub", fr.propose("zorglib", learned = mine))
    }

    // --- The particles never pile up ---

    @Test fun theParticlesAreCapped() {
        val s = Sparks()
        repeat(200) { i ->
            for (fx in listOf(Fx.GOLD, Fx.CONFETTI, Fx.GRIND, Fx.PETALS))
                s.burst(fx, Color.White, 100f, 100f, 40f, 50f, 400f, emptyList(), 1f, 1f, 1_000L + i * 20)
            assertTrue(s.count <= Sparks.MAX)
        }
        // Each new touch still shows: the oldest go first.
        assertEquals(Sparks.MAX, s.count)
    }
}
