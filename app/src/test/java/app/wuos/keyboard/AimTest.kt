package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class AimTest {
    // AZERTY's two first rows, 1000 px wide: keys of 100 px, 100 px high (« z » 100–200, « e » 200–300, « d » 200–300 below).
    private val rows = listOf("azertyuiop", "qsdfghjklm").map { r -> r.map { Keys.Key(Keys.Kind.CHAR, it.toString()) } }
    private val placed = Keys.place(rows, 1000f, 100f)
    private fun at(x: Float, y: Float, likely: (Char) -> Int?) = Keys.aim(placed, x, y, 0f, likely)?.key?.text

    @Test fun wellInsideAKeyIsThatKeyWhateverTheWords() {
        // In the middle of « z », a word wanting « e » changes nothing.
        assertEquals("z", at(150f, 50f) { if (it == 'e') 20 else -1 })
    }

    @Test fun nearTheBorderTheLetterThatMakesAWordWins() {
        // On the border between « z » (left) and « e » (right), a bit inside « z »: only « e » goes on with a word.
        assertEquals("e", at(192f, 50f) { if (it == 'e') 15 else -1 })
        // Same spot, the words want « z »: « z ».
        assertEquals("z", at(192f, 50f) { if (it == 'z') 15 else -1 })
    }

    @Test fun aboveOrBelowToo() {
        // Low on « e », near « d » below: only « d » makes a word.
        assertEquals("d", at(250f, 92f) { if (it == 'd') 12 else -1 })
    }

    @Test fun nothingKnownIsTheKeyDrawn() {
        assertEquals("z", at(192f, 50f) { null })
        assertEquals("z", at(192f, 50f) { 5 })
    }

    @Test fun farFromABorderAWeakWordDoesNotPull() {
        // Just past the sure zone of « z »: both letters are words, « e » a little more used: still « z » (nearer).
        assertEquals("z", at(185f, 50f) { if (it == 'e') 8 else 6 })
    }

    @Test fun dictionaryWeight() {
        val s = Speller.of("bonjour" to 18, "bonsoir" to 14, "bonne" to 19)
        assertEquals(18, s.prefixWeight("bonj"))
        assertEquals(19, s.prefixWeight("bon"))
        assertEquals(-1, s.prefixWeight("bonx"))
    }
}
