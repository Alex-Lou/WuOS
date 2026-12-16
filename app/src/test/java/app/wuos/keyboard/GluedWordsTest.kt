package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A fast two-thumb typist, measured: of 28 spaces, 10 landed on the row just above the space bar
 * (7 « n », 2 « b », 1 « ' »). The space read at the finger's landing (Keys.spaceInstead), and the
 * glued words put apart at the word's end (Speller.glued), with the real dictionary.
 */
class GluedWordsTest {
    private val fr get() = SpellerTest.fr

    // The letters page, AZERTY, 1000 px wide, rows 100 px high: the row « w x c v b n ' » is 200–300, the space bar's 300–400.
    private val placed = Keys.place(Keys.rows(Keys.Page.LETTERS), 1000f, 100f)
    private fun key(c: String) = placed.first { it.key.text == c }

    /** A finger landing on [c] at [depth] key heights below its middle, after [word]: the space bar, or null (the letter). */
    private fun spaceAt(c: String, depth: Float, word: String, offset: (Char) -> Pair<Float, Float> = { Keys.NO_OFFSET }): Keys.Placed? {
        val k = key(c)
        return Keys.spaceInstead(placed, k.centerX, k.centerY + depth * k.height, 0f, word,
            complete = { fr.complete(it) }, goesOn = { fr.goesOn(it) }, offset = offset)
    }

    // ——— Letter or space, at the finger's landing ———

    @Test fun lowOnALetterAfterAFinishedWordThatCannotGoOnIsTheSpace() {
        assertEquals(Keys.Kind.SPACE, spaceAt("n", 0.2f, "vite")?.key?.kind) // « vitence » → vite ce
        assertNotNull(spaceAt("n", 0.2f, "rentrer"))
        assertNotNull(spaceAt("b", 0.2f, "il"))                 // « ilb… »: no word
        assertNull(spaceAt("'", 0.45f, "on"))                   // never the apostrophe: low on it is still « ' » (t', l', m' were lost)
        assertNotNull(spaceAt("n", 0.2f, "ecris"))              // typed without its accent: écris is finished all the same
    }

    @Test fun highOnTheKeyIsAlwaysTheLetter() {
        assertNull(spaceAt("n", 0f, "vite"))
        assertNull(spaceAt("n", -0.3f, "vite"))
    }

    @Test fun theLetterThatGoesOnARealWordIsKept() {
        assertNull(spaceAt("n", 0.45f, "bie"))   // « bie » + n: bien (not a word yet)
        assertNull(spaceAt("n", 0.45f, "bon"))   // bonne
        assertNull(spaceAt("n", 0.45f, "vie"))   // vienne, viens
        assertNull(spaceAt("n", 0.45f, "aime"))  // aiment
        assertNull(spaceAt("n", 0.45f, "ave"))   // avec, avez… (not a word)
        assertNull(spaceAt("b", 0.45f, "bon"))   // bonbon
        assertNull(spaceAt("n", 0.45f, "ve"))    // vent
        assertNull(spaceAt("n", 0.45f, "ete"))   // étendre: accents not needed to go on
        assertNull(spaceAt("'", 0.45f, "l"))     // l'heure: the apostrophe
        assertNull(spaceAt("'", 0.45f, "qu"))    // qu'il
        assertNull(spaceAt("'", 0.45f, "aujourd"))
        assertNull(spaceAt("n", 0.45f, "j"))     // a rare letter alone is the start of a word, not a word
    }

    @Test fun aCommonWordRarelyGoingOnNeedsTheLowestQuarter() {
        // « bien » 18, « bienn… » (biennale) 3: the space only from the key's lowest quarter.
        assertNull(spaceAt("n", 0.15f, "bien"))
        assertNotNull(spaceAt("n", 0.35f, "bien"))
    }

    @Test fun nothingKnownOrNoWordIsTheLetter() {
        assertNull(spaceAt("n", 0.45f, ""))                       // a word's start, or no dictionary (passwords, links…)
        val k = key("n")
        assertNull(Keys.spaceInstead(placed, k.centerX, k.centerY + 40f, 0f, "vite", complete = { null }, goesOn = { null }))
        assertNull(spaceAt("u", 0.45f, "vite"))                   // not the row above the space bar
        assertNull(spaceAt("m", 0.45f, "vite"))
    }

    @Test fun whereThisPersonUsuallyTouchesTheKeyCounts() {
        // She touches « n » a third of a key low anyway: 0.2 below the middle is her usual « n », not a space.
        assertNull(spaceAt("n", 0.2f, "vite") { if (it == 'n') Pair(0f, 0.3f) else Keys.NO_OFFSET })
        assertNotNull(spaceAt("n", 0.45f, "vite") { if (it == 'n') Pair(0f, 0.3f) else Keys.NO_OFFSET })
    }

    @Test fun theRule() {
        assertTrue(Keys.spaceRather(0.1f, 15, -1))
        assertTrue(!Keys.spaceRather(0.0f, 15, -1))     // upper part
        assertTrue(!Keys.spaceRather(0.4f, -1, -1))     // not a finished word
        assertTrue(!Keys.spaceRather(0.4f, 18, 16))     // the letter goes on a common word
        assertTrue(Keys.spaceRather(0.3f, 18, 3))       // far likelier space, deep
        assertTrue(!Keys.spaceRather(0.1f, 18, 3))      // … but not that deep
    }

    // ——— Glued words, at the word's end ———

    private fun sure(typed: String, learned: Learned? = null) = fr.guessed(typed, null, learned).sure

    @Test fun wordsGluedByAKeyAboveTheSpaceBarArePutApart() {
        assertEquals("écris vite", sure("ecrisnvite"))
        assertEquals("vite ce", sure("vitence"))
        assertEquals("bien des", sure("bienndes"))
        assertEquals("avant de", sure("avantnde"))
        assertEquals("il n'y en", sure("ilnyben"))
        assertEquals("il n'y", sure("ilny"))
        assertEquals("on mange", sure("on'mange"))
        assertEquals("Merci a", sure("Mercina"))
    }

    @Test fun aKeyAboveTheSpaceBarAtTheEndIsDropped() {
        assertEquals("rentrer", sure("rentrern"))
        assertEquals("a", sure("ab"))
    }

    @Test fun aSpaceMissedAltogether() {
        assertEquals("je suis", sure("jesuis"))
    }

    @Test fun aKeyBesideIsStillAKeyBeside() {
        assertEquals("heure", sure("heire"))
    }

    @Test fun realWordsAreNeverPutApart() {
        for (w in listOf("bonne", "vienne", "bonbon", "avant", "vent", "bien", "venir", "abandonne", "l'heure", "aujourd'hui", "qu'il")) {
            assertNull(w, fr.glued(w))
            assertNull(w, sure(w))
        }
        // A real elision is never a space: « l'heire » is l'heure's slip, not « l heire ».
        assertNull(fr.glued("l'heire"))
    }

    @Test fun herOwnWordIsNeverPutApart() {
        val l = Learned()
        repeat(3) { l.typed("bienndes") }
        assertNull(fr.glued("bienndes", l))
        assertNull(sure("bienndes", l))
    }

    @Test fun aSlipOfOneWordIsNotReadAsTwo() {
        // « sion » is son, soin… far more than « si on » (no key between them): not written as two words.
        assertTrue(sure("sion") != "si on")
    }

    @Test fun behindTheFingerOnlyWhileOneLetterOfTheNextWordIsTyped() {
        val g = fr.guessed("bienndes")
        assertTrue(fr.mayFixBehind("bienndes", g.sure!!, 1, g.margin))
        assertTrue(!fr.mayFixBehind("bienndes", g.sure!!, 2, g.margin))
    }

    // ——— The measured sentence, word by word ———

    private val target = "Je t'écris vite ce soir : on mange quoi ? J'aimerais bien des pâtes, mais il n'y en a plus. Tu peux passer au magasin avant de rentrer ? Merci, à tout à l'heure !"
    private val typed = "Je t'ecrisnvitence soir : on'mange quoi? J'aimerais bienndes pates m, mais ilnyben ab plus. Tu peux passer au magasin avantnde rentrern? Mercina tout a l'heire!"

    /** What the keyboard leaves of [run] (letters and apostrophes) once its end is typed, as WuKeyboard.typeNow then propose do. */
    private fun atEnd(run: String): String {
        if (fr.isWord(run)) return run
        Corrector.hand(run)?.let { return it }
        // Glued by an apostrophe (« on'mange »): the whole run.
        if ('\'' in run && fr.glued(run) != null) fr.guessed(run).sure?.let { return it }
        // « t'ecris… »: the word after the elision.
        val cut = run.lastIndexOf('\'')
        if (cut >= 0) return run.substring(0, cut + 1) + atEnd(run.substring(cut + 1))
        fr.accents(run)?.let { return it }
        return fr.guessed(run).sure ?: run
    }

    private fun corrected(text: String) = Regex("[\\p{L}']+").replace(text) { atEnd(it.value) }

    @Test fun theMeasuredSentenceComesOutFarCloser() {
        val out = corrected(typed)
        println("typed: $typed\nnow:   $out\naimed: $target")
        assertEquals(
            "Je t'écris vite ce soir : on mange quoi? J'aimerais bien des pates m, mais il n'y en a plus. " +
                "Tu peux passer au magasin avant de rentrer? Merci a tout a l'heure!",
            out,
        )
        val before = distance(typed, target)
        val after = distance(out, target)
        // From 33 changes away to 13 (the accents of « pâtes », « à », the comma typed as « m », and the spaces before ? !).
        assertTrue("$before → $after", after * 2 < before)
    }

    private fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }
}
