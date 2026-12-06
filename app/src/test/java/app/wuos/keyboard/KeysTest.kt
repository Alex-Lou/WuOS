package app.wuos.keyboard

import app.wuos.keyboard.Keys.Kind
import app.wuos.keyboard.Keys.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeysTest {
    private val width = 1000f
    private val rowHeight = 100f

    @Test fun everyRowFillsTheWholeWidth() {
        for (page in Page.entries) {
            val placed = Keys.place(Keys.rows(page), width, rowHeight)
            placed.groupBy { it.top }.values.forEach { row ->
                assertEquals(0f, row.first().left, 0.01f)
                assertEquals(width, row.last().right, 0.01f)
                row.zipWithNext().forEach { (a, b) -> assertEquals(a.right, b.left, 0.01f) }
            }
        }
    }

    @Test fun theLettersAreAzerty() {
        val rows = Keys.rows(Page.LETTERS)
        assertEquals("azertyuiop", rows[0].joinToString("") { it.text })
        assertEquals("qsdfghjklm", rows[1].joinToString("") { it.text })
        assertEquals(Kind.SHIFT, rows[2].first().kind)
        assertEquals(Kind.DELETE, rows[2].last().kind)
    }

    @Test fun aFingerBetweenTwoKeysAlwaysHitsOne() {
        val placed = Keys.place(Keys.rows(Page.LETTERS), width, rowHeight)
        for (x in 0 until 1000 step 7) for (y in 0 until 400 step 13) {
            assertTrue("nothing at $x,$y", Keys.hit(placed, x.toFloat(), y.toFloat()) != null)
        }
    }

    @Test fun theTouchIsReadALittleHigher() {
        val placed = Keys.place(Keys.rows(Page.LETTERS), width, rowHeight)
        // Just under the top of the second row: with the lift, the first row.
        assertEquals("a", Keys.hit(placed, 40f, 105f, lift = 10f)!!.key.text)
        assertEquals("q", Keys.hit(placed, 40f, 105f)!!.key.text)
        // Never above the top row, never below the keyboard.
        assertEquals("a", Keys.hit(placed, 40f, 2f, lift = 10f)!!.key.text)
        assertEquals(Kind.NUMBERS, Keys.hit(placed, 10f, 999f)!!.key.kind)
    }

    @Test fun nearAnEdgeTheLetterThatMakesAWordWins() {
        val placed = Keys.place(Keys.rows(Page.LETTERS), width, rowHeight)
        // « e » spans 200..300, « r » 300..400 in the first row. Only « r » would make a word.
        val onlyR: (Keys.Key) -> Boolean = { it.text == "r" }
        // Right by the edge, on « e »'s side: « r ».
        assertEquals("r", Keys.hit(placed, 292f, 50f, fits = onlyR)!!.key.text)
        // In « e »'s middle, or a good part into it: « e » all the same (the finger is trusted).
        assertEquals("e", Keys.hit(placed, 250f, 50f, fits = onlyR)!!.key.text)
        assertEquals("e", Keys.hit(placed, 270f, 50f, fits = onlyR)!!.key.text)
        // Nothing known either way: the key under the finger.
        assertEquals("e", Keys.hit(placed, 292f, 50f)!!.key.text)
    }

    @Test fun aSlipToTheRowBelowIsCaughtByTheWord() {
        val placed = Keys.place(Keys.rows(Page.LETTERS), width, rowHeight)
        // « z » (100..200, row 1) above « s » (row 2): just under the line, only « z » makes a word.
        assertEquals("z", Keys.hit(placed, 150f, 106f, fits = { it.text == "z" })!!.key.text)
        assertEquals("s", Keys.hit(placed, 150f, 106f)!!.key.text)
        // Deep in « s »: « s ».
        assertEquals("s", Keys.hit(placed, 150f, 150f, fits = { it.text == "z" })!!.key.text)
    }

    @Test fun accentsFollowTheShift() {
        assertEquals(listOf("e", "é", "è", "ê", "ë"), Keys.accentsOf("e", upper = false))
        assertEquals(listOf("E", "É", "È", "Ê", "Ë"), Keys.accentsOf("E", upper = true))
        assertTrue(Keys.accentsOf("z", upper = false).isEmpty())
    }

    @Test fun sentences() {
        assertTrue(Keys.sentenceStarts(""))
        assertTrue(Keys.sentenceStarts("Coucou. "))
        assertTrue(Keys.sentenceStarts("Ça va ? "))
        assertTrue(Keys.sentenceStarts("ligne\n"))
        assertFalse(Keys.sentenceStarts("Coucou "))
        assertFalse(Keys.sentenceStarts("Coucou."))
        assertFalse(Keys.sentenceStarts("Coucou, "))
    }

    @Test fun twoSpacesMakeAFullStop() {
        assertTrue(Keys.doubleSpaceMakesStop("Bonjour "))
        assertFalse(Keys.doubleSpaceMakesStop("Bonjour. "))
        assertFalse(Keys.doubleSpaceMakesStop("Bonjour"))
        assertFalse(Keys.doubleSpaceMakesStop(" "))
    }

    @Test fun spanishIsQwertyWithN() {
        val rows = Keys.rows(Page.LETTERS, app.wuos.home.Prefs.KeyboardLayout.QWERTY_ES)
        assertEquals("qwertyuiop", rows[0].joinToString("") { it.text })
        assertEquals("asdfghjklñ", rows[1].joinToString("") { it.text })
        assertEquals("zxcvbnm", rows[2].filter { it.kind == Kind.CHAR }.joinToString("") { it.text })
        assertEquals("espacio", rows[3].first { it.kind == Kind.SPACE }.label)
        val placed = Keys.place(rows, width, rowHeight)
        assertEquals(width, placed.filter { it.top == 200f }.last().right, 0.01f)
    }

    @Test fun theGlobeKeyFitsTheBottomRow() {
        for (globe in listOf(false, true)) {
            val bottom = Keys.rows(Page.LETTERS, globe = globe).last()
            assertEquals(10f, bottom.sumOf { it.width.toDouble() }.toFloat(), 0.001f)
            assertEquals(globe, bottom.any { it.kind == Kind.GLOBE })
        }
    }

    @Test fun spanishHasItsOwnAccentsAndMarks() {
        val es = app.wuos.home.Prefs.KeyboardLayout.QWERTY_ES
        assertEquals("á", Keys.accentsOf("a", upper = false, layout = es)[1])
        assertEquals("à", Keys.accentsOf("a", upper = false)[1])
        // As on Android: ¿ and ¡ held down on ? and !.
        assertEquals("¿", Keys.accentsOf("?", upper = false, layout = es)[1])
        assertEquals("¡", Keys.accentsOf("!", upper = false, layout = es)[1])
        assertEquals("espacio", Keys.rows(Page.LETTERS, es).last().first { it.kind == Kind.SPACE }.label)
    }

    @Test fun aFingerRollingAsItLandsKeepsItsKey() {
        assertFalse(Keys.slidOff(8f, 6f, keyWidth = 40f)) // a few pixels: the same letter
        assertFalse(Keys.slidOff(23f, 0f, keyWidth = 40f))
        assertTrue(Keys.slidOff(40f, 0f, keyWidth = 40f)) // to the middle of the next key: that one
        assertTrue(Keys.slidOff(0f, 30f, keyWidth = 40f))
    }

    @Test fun everyLetterAnswersOnItsWholeKeyAndNoMore() {
        val placed = Keys.place(Keys.rows(Page.LETTERS), width, rowHeight)
        // From one edge of its key to the other, whatever the letter (an L as wide as a K), lifted or not.
        for (k in placed.filter { it.key.kind == Kind.CHAR }) for (x in listOf(k.left + 1f, k.centerX, k.right - 1f)) {
            assertEquals(k, Keys.under(placed, x, k.centerY))
            assertEquals(k, Keys.under(placed, x, k.centerY + 5f, lift = 5f))
        }
    }
}
