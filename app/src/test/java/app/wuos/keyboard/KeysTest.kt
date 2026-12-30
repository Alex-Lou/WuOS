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
            assertTrue("nothing at $x,$y", Keys.under(placed, x.toFloat(), y.toFloat()) != null)
        }
    }

    @Test fun theTouchIsReadALittleHigher() {
        val placed = Keys.place(Keys.rows(Page.LETTERS), width, rowHeight)
        // Just under the top of the second row: with the lift, the first row.
        assertEquals("a", Keys.under(placed, 40f, 105f, lift = 10f)!!.key.text)
        assertEquals("q", Keys.under(placed, 40f, 105f)!!.key.text)
        // Never above the top row, never below the keyboard.
        assertEquals("a", Keys.under(placed, 40f, 2f, lift = 10f)!!.key.text)
        assertEquals(Kind.NUMBERS, Keys.under(placed, 10f, 999f)!!.key.kind)
    }

    @Test fun numbersOnlyIsThePadAlone() {
        val rows = Keys.rows(Page.PAD)
        val chars = rows.flatten().filter { it.kind == Kind.CHAR }.joinToString("") { it.text }
        assertTrue(chars.none { it.isLetter() })
        assertEquals("1234567890".toSet(), chars.filter { it.isDigit() }.toSet())
        assertTrue(rows.flatten().none { it.kind == Kind.LETTERS || it.kind == Kind.EMOJI })
        assertTrue(rows.flatten().any { it.kind == Kind.DELETE } && rows.flatten().any { it.kind == Kind.ENTER })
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

    // ——— The shift, the apostrophe, the bottom row reaching up ———

    @Test fun theShiftAndTheApostropheAreWiderAndTheRowStillTen() {
        val third = Keys.rows(Page.LETTERS)[2]
        assertEquals(10f, third.sumOf { it.width.toDouble() }.toFloat(), 0.001f)
        assertTrue(third.first().width > 1.5f)
        assertTrue(third.first { it.text == "'" }.width > 1f)
        assertEquals("wxcvbn'", third.filter { it.kind == Kind.CHAR }.joinToString("") { it.text })
    }

    /** The letters page with 10 px more air between the second row and the third, the third reaching 16 px up. */
    private val split = Keys.place(Keys.rows(Page.LETTERS), width, rowHeight, split = 10f, reach = 16f)
    private fun key(c: String) = split.first { it.key.text == c }

    @Test fun theThirdRowIsDrawnLowerAndAnswersHigher() {
        val n = key("n")
        val k = key("k")
        assertEquals(210f, n.drawTop, 0.01f)       // drawn 10 px lower
        assertEquals(310f, n.drawBottom, 0.01f)
        assertEquals(200f + 5f - 16f, n.top, 0.01f) // answers from the gap's middle less 16 px
        assertEquals(n.top, k.bottom, 0.01f)        // the bands still meet
        assertEquals(200f, k.drawBottom, 0.01f)     // the row above is drawn where it was
        assertEquals(260f, n.centerY, 0.01f)
        // A touch in the gap, or on the very bottom edge of k: n. In k's lower part above that: k.
        assertEquals("n", Keys.under(split, n.centerX, 204f)!!.key.text)
        assertEquals("n", Keys.under(split, n.centerX, 192f)!!.key.text)
        assertEquals("k", Keys.under(split, n.centerX, 185f)!!.key.text)
        // The shift too, below q.
        assertEquals(Kind.SHIFT, Keys.under(split, 20f, 192f)!!.key.kind)
        assertEquals("q", Keys.under(split, 20f, 170f)!!.key.text)
    }

    /** « m » is right above ⌫: low on it, or in the gap, a letter was erased instead of written. */
    @Test fun lowOnMIsNeverDelete() {
        val m = key("m")
        val delete = split.first { it.key.kind == Kind.DELETE }
        for (y in listOf(185f, 192f, 199f, 204f, 209f)) {
            assertEquals("at $y", "m", Keys.under(split, m.centerX, y)!!.key.text)
            assertEquals("at $y", "m", Keys.aim(split, m.centerX, y, 0f, { null })!!.key.text)
        }
        // ⌫ itself, from where it is drawn; its corner under « l » gives l above.
        for (y in listOf(210f, 215f, 260f, 305f)) assertEquals(Kind.DELETE, Keys.under(split, m.centerX, y)!!.key.kind)
        assertEquals("l", Keys.under(split, delete.left + 2f, 200f)!!.key.text)
        // The letters beside it still reach up, and the pad's ⌫ (nothing above it) is as it was.
        assertEquals("n", Keys.under(split, key("n").centerX, 192f)!!.key.text)
        val pad = Keys.place(Keys.rows(Page.PAD), width, rowHeight, split = 10f, reach = 16f)
        assertEquals(Kind.DELETE, Keys.under(pad, 990f, 1f)!!.key.kind)
    }

    @Test fun withTheSplitAFingerStillAlwaysHitsAKeyAndEveryKeyItsWholeSelf() {
        for (x in 0 until 1000 step 7) for (y in 0 until 410 step 11) {
            assertTrue("nothing at $x,$y", Keys.under(split, x.toFloat(), y.toFloat()) != null)
        }
        for (k in split.filter { it.key.kind == Kind.CHAR }) for (x in listOf(k.left + 1f, k.centerX, k.right - 1f)) {
            assertEquals(k, Keys.under(split, x, k.centerY))
        }
        // Without the split, as always (the pad of numbers alone, the other pages).
        assertEquals(Keys.place(Keys.rows(Page.LETTERS), width, rowHeight), Keys.place(Keys.rows(Page.LETTERS), width, rowHeight, 0f, 0f))
    }

    @Test fun theWordPullReadsTheBordersAsTheBandsSay() {
        val n = key("n")
        // Both letters about as likely: a touch the bands give to n stays n (the pull does not take it back up to k).
        val near: (Char) -> Int? = { if (it == 'k') 11 else 10 }
        assertEquals("n", Keys.aim(split, n.centerX + 20f, 195f, 0f, near)!!.key.text)
        assertEquals("k", Keys.aim(split, n.centerX + 20f, 170f, 0f, near)!!.key.text)
        // Only a word that really wants k there takes it.
        assertEquals("k", Keys.aim(split, n.centerX + 20f, 195f, 0f, { if (it == 'k') 20 else -1 })!!.key.text)
        // Elsewhere nothing moves: the warp is the touch itself away from a moved border.
        assertEquals(50f, Keys.warped(split, 50f), 0.001f)
        assertEquals(350f, Keys.warped(split, 350f), 0.001f)
        // The border of the bands reads as halfway between the two rows' middles.
        assertEquals((key("k").centerY + n.centerY) / 2, Keys.warped(split, n.top), 0.01f)
    }

    @Test fun herHabitStillMovesTheAimOnTop() {
        val n = key("n")
        // She touches n a third of a key high: a touch there, even inside k's band, is n.
        val habit: (Char) -> Pair<Float, Float> = { if (it == 'n') Pair(0f, -0.33f) else Keys.NO_OFFSET }
        assertEquals("n", Keys.aim(split, n.centerX + 20f, 182f, 0f, { 10 }, offset = habit)!!.key.text)
        assertEquals("k", Keys.aim(split, n.centerX + 20f, 182f, 0f, { 10 })!!.key.text)
    }
}
