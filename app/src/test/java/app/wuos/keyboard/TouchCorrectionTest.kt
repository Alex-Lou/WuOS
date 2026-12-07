package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Predictive key zones (Keys.aim) and the correction that knows where each letter was touched (TouchTrail, Speller). */
class TouchCorrectionTest {
    // AZERTY's two first rows, 1000 px wide: keys of 100 px, 100 px high (« z » 100–200, « e » 200–300).
    private val rows = listOf("azertyuiop", "qsdfghjklm").map { r -> r.map { Keys.Key(Keys.Kind.CHAR, it.toString()) } }
    private val placed = Keys.place(rows, 1000f, 100f)
    private fun at(x: Float, y: Float, offset: (Char) -> Pair<Float, Float> = { Keys.NO_OFFSET }, likely: (Char) -> Int?) =
        Keys.aim(placed, x, y, 0f, likely, offset)?.key?.text

    /** Only « e » goes on with a word; every other letter ends it. */
    private val wantsE: (Char) -> Int? = { if (it == 'e') 20 else -1 }

    // ——— A. Predictive key zones ———

    @Test fun nearTheBorderTheLetterThatGoesOnWins() {
        assertEquals("e", at(195f, 50f, likely = wantsE))
        assertEquals("e", at(182f, 50f, likely = wantsE))
    }

    @Test fun aDeadCentrePressNeverChanges() {
        for (x in listOf(150f, 140f, 160f)) assertEquals("z", at(x, 50f, likely = wantsE))
        assertEquals("z", at(150f, 50f) { if (it == 'z') -1 else 20 })
    }

    @Test fun theBiasIsBounded() {
        // Inside the sure zone (Keys.SURE of the key from its middle): never moved, however strong the word.
        assertEquals("z", at(150f + 100f * Keys.SURE - 1f, 50f, likely = wantsE))
        // So the border can move at most (0.5 - SURE) of a key into the key drawn: 20 %.
        assertTrue(0.5f - Keys.SURE <= 0.3f)
        // A letter two keys away is never reached from a border.
        assertEquals("z", at(150f + 100f * Keys.SURE + 1f, 50f) { if (it == 'r') 20 else -1 })
    }

    @Test fun habitsMoveTheZonesFirst() {
        // Her « z » is touched a third of a key to the right: 182 px is near its (moved) middle, sure « z ».
        val habit = { c: Char -> if (c == 'z') Pair(0.33f, 0f) else Keys.NO_OFFSET }
        assertEquals("z", at(182f, 50f, habit, wantsE))
        assertEquals("e", at(182f, 50f, likely = wantsE))
    }

    // ——— B. Touch-aware correction ———

    /** The touches of [word], each [dx] (key widths) off its key's middle, straight across. */
    private fun taps(word: String, vararg dx: Float): TouchTrail.Taps {
        val t = TouchTrail()
        word.forEachIndexed { i, c -> t.add(c, dx.getOrElse(i) { 0f }, 0f) }
        return t.forWord(word)!!
    }

    @Test fun aBorderTouchIsACheapSlipACentreOneADearOne() {
        val border = taps("z", 0.45f).cost(0, 'e')!!
        val centre = taps("z", 0f).cost(0, 'e')!!
        val wrongSide = taps("z", -0.45f).cost(0, 'e')!!
        assertTrue("$border", border < 1.0)
        assertEquals(TouchTrail.CENTRE_COST, centre, 1e-6)
        assertTrue(wrongSide > centre)
        assertTrue(wrongSide <= TouchTrail.MAX_COST)
        // The same key with an accent, or a sign off the keyboard: the old cost (null).
        assertNull(taps("e", 0.4f).cost(0, 'é'))
        assertNull(taps("e", 0.4f).cost(0, '-'))
    }

    @Test fun theTrailFollowsTheWord() {
        val t = TouchTrail()
        "bonj".forEach { t.add(it, 0.1f, 0f) }
        assertNotNull(t.forWord("bonj"))
        assertNotNull(t.forWord("onj")) // the end of it: « l'heure » read as « heure »
        assertNull(t.forWord("bonjo")) // a letter not touched
        assertNull(t.forWord("banj")) // other letters
        t.pop()
        assertNotNull(t.forWord("bon"))
        t.clear()
        assertNull(t.forWord("bon"))
        // Accents and capitals: the same keys.
        "ete".forEach { t.add(it, 0f, 0f) }
        assertTrue(t.forWord("Été")!!.matches("été"))
    }

    @Test fun theTouchChoosesBetweenTwoNeighbours() {
        val s = Speller.of("tare" to 10, "tere" to 10)
        assertEquals("tare", s.proposals("tzre", taps = taps("tzre", 0f, -0.45f))[0])
        assertEquals("tere", s.proposals("tzre", taps = taps("tzre", 0f, 0.45f))[0])
    }

    @Test fun borderTouchesWriteTheWordMeant() {
        // z on its border with e, e on its border with r: efforts, written at once.
        assertEquals("efforts", fr.guessed("zffoets", "des", taps = taps("zffoets", 0.45f, 0f, 0f, 0f, 0.45f)).sure)
        // Both dead in the middle of their keys: she may have meant them; never written without asking.
        assertNull(fr.guessed("zffoets", "des", taps = taps("zffoets", 0f, 0f, 0f, 0f, 0f)).sure)
        // A first letter typed dead in the middle of « z »: not rewritten to « écris » on its own.
        assertEquals("écris", fr.guessed("zcris", "t", taps = taps("zcris", 0.45f)).sure)
        assertNull(fr.guessed("zcris", "t", taps = taps("zcris", 0f)).sure)
    }

    @Test fun realWordsStayWhateverTheTouches() {
        for (w in listOf("efforts", "zeste", "rire")) {
            assertNull(fr.guessed(w, taps = taps(w, 0.45f, 0.45f, 0.45f, 0.45f, 0.45f)).sure)
            assertTrue(fr.proposals(w, taps = taps(w, 0.45f, 0.45f)).isEmpty())
        }
    }

    @Test fun withoutTouchesNothingChanges() {
        for (w in listOf("zffoets", "zcris", "jje", "bonjiur", "quenje", "tapenzu", "progrzsszr", "mninuit")) {
            val old = fr.guessed(w, "je")
            // No touches, or touches of other letters (the text changed under them): the old answer exactly.
            for (other in listOf(null, taps("abcdefghijklmn".take(w.length)))) {
                val now = fr.guessed(w, "je", taps = other)
                assertEquals(w, old.sure, now.sure)
                assertEquals(w, old.proposals, now.proposals)
                assertEquals(w, old.margin, now.margin, 1e-9)
            }
        }
    }

    private companion object {
        val fr: Speller by lazy { java.io.File("src/main/assets/fr_words.txt").bufferedReader().use { Speller.read(it) } }
    }
}
