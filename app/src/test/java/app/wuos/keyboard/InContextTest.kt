package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The words around the one just ended, with the real dictionary: the apostrophe typed as a space
 * (« l heure »), a first letter on the key beside (« t zcris »), « a » or « à », « pâtes » or « pâtés ».
 */
class InContextTest {
    private val fr get() = SpellerTest.fr

    /** What the word ended at the end of [before] becomes (as at a space), or null. */
    private fun fixed(before: String, learned: Learned = Learned(), kept: String? = null) =
        InContext.atEnd(before, InContext.lastWord(before, fr), fr, learned, kept)

    /** [before] once its last word ended: rewritten, or as it was. */
    private fun after(before: String, learned: Learned = Learned()) =
        fixed(before, learned)?.let { before.dropLast(it.word.length) + it.replacement } ?: before

    /**
     * [typed] as the keyboard leaves it, key after key: at each space or mark what [InContext.atEnd] puts
     * right, else the sure fix of a slip ([Speller.guessed], as the keyboard writes it just after the space,
     * the next letter not typed yet), and at the end ↵ (a message sent).
     */
    private fun type(typed: String, learned: Learned = Learned()): String {
        var text = ""
        for (ch in typed) {
            if (ch !in Corrector.ENDS) { text += ch; continue }
            val before = text.takeLast(48)
            val word = InContext.lastWord(before, fr)
            val known = word != null && learned.knows(word)
            val fix = if (!known) InContext.atEnd(before, word, fr, learned, null) else null
            if (fix != null) { text = text.dropLast(fix.word.length) + fix.replacement + ch; continue }
            text += ch
            if (word == null || known || fr.isWord(word)) continue
            val prev = Learned.wordBefore(before, word) ?: InContext.elidedBefore(before, word)
            val g = fr.guessed(word, prev, learned)
            val sure = g.sure ?: continue
            if (!fr.mayFixBehind(word, sure, 0, g.margin, learned)) continue
            val (was, now) = InContext.withElision(before.dropLast(word.length), word, sure)
            text = text.dropLast(was.length + 1) + now + ch
        }
        val word = InContext.lastWord(text, fr)
        val fix = InContext.atEnd(text.takeLast(48), word, fr, learned, null) ?: return text
        return text.dropLast(fix.word.length) + fix.replacement
    }

    // ——— The user's second fast try, measured ———

    @Test fun theMeasuredMessageComesOutAsMeant() {
        val typed = "Je t zcris vite ce soir : on mange quoi ? J'aimerais bien des pates, mais il n'y en a plus. " +
            "Tu peux passer au magasin avant de rentrer ? Merci a tout a l heure"
        // As meant: « Je t'écris vite ce soir : on mange quoi ? J'aimerais bien des pâtes, mais il n'y en a plus.
        // Tu peux passer au magasin avant de rentrer ? Merci, à tout à l'heure ! », less what was never typed:
        // the comma after « Merci » and the final « ! » (nothing guesses those; they are left to her).
        val meant = "Je t'écris vite ce soir : on mange quoi ? J'aimerais bien des pâtes, mais il n'y en a plus. " +
            "Tu peux passer au magasin avant de rentrer ? Merci à tout à l'heure"
        assertEquals(meant, type(typed))
    }

    // ——— 1. The apostrophe typed as a space ———

    @Test fun aLoneLetterBeforeAVowelGetsItsApostrophe() {
        assertEquals("à l'heure", after("à l heure"))
        assertEquals("Je t'écris", after("Je t ecris")) // the accents of the word after put back too
        assertEquals("j'ai", after("j ai"))
        assertEquals("J'ai", after("J ai"))
        assertEquals("Je pense qu'il", after("Je pense qu il"))
        assertEquals("Lorsqu'on", after("Lorsqu on"))
        assertEquals("Puisqu'il", after("Puisqu il"))
        assertEquals("jusqu'à", after("jusqu a"))
        assertEquals("il m'aime", after("il m aime"))
    }

    @Test fun theApostropheOnlyWhenItMakesFrench() {
        assertNull(fixed("j azerty"))  // not a word after it
        assertNull(fixed("j a"))       // « j'a » is nothing
        assertNull(fixed("c a"))
        assertNull(fixed("3 m en"))    // a unit after a number
        assertNull(fixed("il y a"))    // « y », « a »: words of their own
        assertNull(fixed("Tu prends la l")) // « l » alone at the end of a message: left as it is
        assertEquals("Tu prends la l", type("Tu prends la l"))
        assertNull(fixed("t en", kept = "t en")) // put back with ⌫
    }

    @Test fun oneBackspacePutsBackAllThatWasTyped() {
        // One change, from the first word touched: what ⌫ puts back is exactly what was typed.
        assertEquals(Corrector.Fix("a l heure", "à l'heure"), fixed("Merci à tout a l heure"))
        assertEquals(Corrector.Fix("t ecris", "t'écris"), fixed("Je t ecris"))
    }

    // ——— 2. A first letter on the key beside ———

    @Test fun aFirstLetterOnTheKeyBesideAfterAnElision() {
        assertEquals("écris", fr.guessed("zcris", "t").sure)
        assertEquals("écris", fr.guessed("zcris", "t'").sure)
        // Written joined to the lone letter: « t zcris » → t'écris.
        assertEquals("t zcris" to "t'écris", InContext.withElision("Je t ", "zcris", "écris"))
        assertEquals("zcris" to "écris", InContext.withElision("Je ", "zcris", "écris"))
        assertEquals("t'", InContext.elidedBefore("Je t'zcris", "zcris"))
        assertEquals("Je t'écris vite", type("Je t'zcris vite"))
    }

    @Test fun aFirstLetterIsNotChangedWhenUnsure() {
        // Alone, « zcris » could as well be « cris »: only proposed, never written by itself.
        assertNull(fr.guessed("zcris").sure)
        // Too short to be sure of a key beside.
        assertNull(fr.guessed("zst", "t").sure)
        // A word of hers starting with another letter: never « corrected ».
        val mine = Learned().apply { kept("zcris"); kept("zcris") }
        assertNull(fr.guessed("zcris", "t", mine).sure)
        assertEquals("Je t zcris ", type("Je t zcris ", mine))
        // A real word is never touched.
        assertNull(fr.guessed("cris", "t").sure)
    }

    // ——— 3. Accents chosen by the word before ———

    @Test fun pastaAfterDes() {
        assertEquals("des pâtes", after("des pates"))
        assertEquals("Les pâtes", after("Les pates"))
        // She writes « des pâtés » too: unsure, left as typed (then proposed).
        val both = Learned().apply { pair("des", "pâtés") }
        assertNull(fixed("des pates", both))
        // No word before that chooses: left as typed.
        assertNull(fixed("pates"))
    }

    @Test fun aBecomesAGraveOnlyWhenSure() {
        assertEquals("Merci à", after("Merci a"))
        assertEquals("c'est à", after("c'est a"))
        assertEquals("je vais à", after("je vais a"))
        assertEquals("jusqu'à", after("jusqu'a"))
        assertEquals("tout à l'heure", after("tout a l'heure"))
        assertEquals("tout à fait", after("tout a fait"))
        assertEquals("À demain", after("A demain"))
        assertEquals("Ok. à plus", after("Ok. a plus"))
        assertEquals("à bientôt", after("a bientot"))
        assertEquals("Merci à tout à l'heure", type("Merci a tout a l heure"))
    }

    @Test fun theVerbAStaysA() {
        for (s in listOf("il a", "elle a", "on a", "qui a", "il y a", "il n'a", "Paul a")) assertNull(s, fixed(s))
        assertEquals("il a mangé", type("il a mangé"))
        assertEquals("Il a demain un rendez-vous", type("Il a demain un rendez-vous"))
        assertEquals("Paul a bientôt fini", type("Paul a bientot fini"))
        assertNull(fixed("tout a changé"))   // « tout a changé »: the verb
        assertNull(fixed("Paul, lui, a plus")) // after a comma: maybe its subject
        assertNull(fixed("il n'y en a plus"))
        assertNull(fixed("Merci a", kept = "a")) // put back with ⌫
    }
}
