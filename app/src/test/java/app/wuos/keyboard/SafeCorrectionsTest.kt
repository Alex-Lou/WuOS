package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * « Corrections sûres » (on even with « Correction des mots » off): only the accents and apostrophes that have one
 * way, and ⇧ touched as the « q » just above it. With the real dictionary, and a text typed for real on the phone
 * (AZERTY, French): what is sure comes back, nothing else is touched (wsh, jsp, mdr, Netflix stay).
 */
class SafeCorrectionsTest {
    private val fr get() = SpellerTest.fr
    private val forms get() = GrammarTest.fr

    /** [before] once its last word ended (a space), safe corrections only. */
    private fun after(before: String, learned: Learned = Learned()): String {
        val fix = InContext.atEnd(before, InContext.lastWord(before, fr), fr, learned, null, forms, safe = true)
        return fix?.let { before.dropLast(it.word.length) + it.replacement } ?: before
    }

    /** The touches of [word], each in its key's middle, but its « q »s [qLow] key heights below it. */
    private fun taps(word: String, qLow: Float): TouchTrail.Taps? {
        val trail = TouchTrail()
        for (c in word) trail.add(c, 0f, if (c == 'q' || c == 'Q') qLow else 0f)
        return trail.forWord(word)
    }

    private fun shift(word: String, qLow: Float = 0.35f, learned: Learned? = null) = InContext.shiftForQ(word, taps(word, qLow), fr, learned)

    /**
     * [typed] as the keyboard leaves it with « Corrections sûres » only, key after key: at each space or mark, ⇧ read
     * from a low « q » ([qLow] below its middle: every « q » of the text, the worst case), else [InContext.atEnd] safe;
     * at the end ↵ (what a space would have put right, as the keyboard does before sending).
     */
    private fun type(typed: String, qLow: Float = 0.35f): String {
        var text = ""
        val trail = TouchTrail()
        fun end(ch: Char?) {
            val before = text.takeLast(48)
            val word = InContext.lastWord(before, fr)
            val shifted = word?.let { InContext.shiftForQ(it, trail.forWord(it), fr, null) }
            val fix = shifted?.let { Corrector.Fix(word, it) } ?: InContext.atEnd(before, word, fr, Learned(), null, forms, safe = true)
            if (fix != null && text.endsWith(fix.word)) text = text.dropLast(fix.word.length) + fix.replacement
            if (ch != null) text += ch
            trail.clear()
        }
        for (ch in typed) {
            if (ch in Corrector.ENDS) { end(ch); continue }
            text += ch
            if (ch.isLetter() || ch == '\'') trail.add(ch, 0f, if (ch == 'q' || ch == 'Q') qLow else 0f) else trail.clear()
        }
        end(null)
        return text
    }

    // ——— Apostrophes ———

    @Test fun aLoneLetterBeforeAVowelGetsItsApostrophe() {
        assertEquals("à tout à l'heure", after("à tout à l heure"))
        assertEquals("Ilya t'envoie", after("Ilya t envoie"))
        assertEquals("il m'énerve", after("il m enerve"))
        assertEquals("c'est", after("c est"))
        assertEquals("d'accord", after("d accord"))
        assertEquals("s'il", after("s il"))
        assertEquals("j'ai", after("j ai"))
    }

    @Test fun theApostrophesNeighbourNReadAsTheApostrophe() {
        assertEquals("ce clavier m'énerve", after("ce clavier mnenerve"))
        assertEquals("avant mninuit", after("avant mninuit"))  // a stray « n » in minuit, not « m'inuit »
        assertEquals("j'ai", after("jnai"))
        assertEquals("qu'il", after("qunil"))
        assertEquals("t'envoie", after("tnenvoie"))
        assertEquals("l'heure", after("lnheure"))
    }

    @Test fun neverAnApostropheWhereNoneIsSure() {
        assertEquals("j a", after("j a"))            // nothing French
        assertEquals("il a", after("il a"))
        assertEquals("y a", after("y a"))
        assertEquals("un snob", after("un snob"))    // a word
        assertEquals("t encoie", after("t encoie"))  // « encoie » is no word: another word would be needed, never written
        assertEquals("3 m en hauteur", after("3 m en hauteur"))
    }

    // ——— Accents ———

    @Test fun accentsWithOneWayComeBack() {
        assertEquals("mais ça", after("mais ca"))
        assertEquals("on réessaie", after("on reessaie"))
        assertEquals("déjà", after("deja"))
    }

    @Test fun aParticipleAfterAvoir() {
        assertEquals("Salut Anya, j'ai lancé", after("Salut Anya, j'ai lance"))
        assertEquals("ça n'a pas marché", after("ça n'a pas marche"))
        assertEquals("il l'a lancé", after("il l'a lance"))
        assertEquals("on a jamais marché", after("on a jamais marche"))
        assertEquals("ça k a ps marché", after("ça k a ps marche"))  // « n' » and « pas » mistyped: still « avoir » there
    }

    @Test fun noParticipleWhereAvoirIsNotThere() {
        assertEquals("j'ai envie", after("j'ai envie"))          // said as a noun
        assertEquals("j'ai classe", after("j'ai classe"))
        assertEquals("il y a marche", after("il y a marche"))    // « il y a »
        assertEquals("je pense a marche", after("je pense a marche"))
        assertEquals("il marche", after("il marche"))
        assertEquals("la marche", after("la marche"))
        assertEquals("j'ai une lance", after("j'ai une lance"))
        assertEquals("il me les change", after("il me les change"))
    }

    @Test fun aOrAInItsSureCases() {
        assertEquals("Bisous à tout à l'heure", after("Bisous a tout a l heure"))
        assertEquals("Bisous, à tout à l'heure", after("Bisous, a tout a l heure"))
        assertEquals("il a tout à l'heure", after("il a tout a l heure"))   // « il a »: the verb
        assertEquals("merci à", after("merci a"))
        assertEquals("il a", after("il a"))
    }

    @Test fun safeNeverChangesAWordForAnother() {
        for (w in listOf("wsh", "jsp", "mdr", "Netflix", "ps", "cment", "fe", "xe", "Wucine", "WuStore", "parceque", "tour seul")) {
            assertEquals(w, after(w))
        }
        assertEquals("ça ke se fera pas", after("ça ke se fera pas"))
        // An apostrophe is never taken away either (« donne' » is left to her).
        assertNull(InContext.atEnd("ça donne'", "donne", fr, Learned(), null, forms, safe = true))
    }

    // ——— ⇧ touched as « q » ———

    @Test fun aLowQBeforeALetterNoWordTakesIsTheShift() {
        assertEquals("Youtube", shift("qyoutube"))
        assertEquals("Lumo", shift("qlumo"))
        assertEquals("PatotTube", shift("qpatotqtube"))  // only the « q » goes: no letter typed is ever taken away
        assertEquals("superRoad", shift("superqroad"))
        assertEquals("bigGame", shift("bigqgame"))
        assertEquals("wuStore", shift("wuqstore"))
    }

    @Test fun aQTouchedInItsMiddleStays() {
        assertNull(shift("qyoutube", qLow = 0f))
        assertNull(shift("qlumo", qLow = Keys.SURE / 3))
        assertNull(InContext.shiftForQ("qlumo", null, fr, null))  // where the finger landed is not known
    }

    @Test fun realWordsWithQAreNeverTouched() {
        for (w in listOf("quand", "qui", "quoi", "que", "qatar", "Qatar", "coqs", "cinq", "qwerty", "qcm", "qdm", "qqch", "qlq", "qlqun", "Iraq")) {
            assertNull(w, shift(w))
        }
        // One of hers, even when it looks like a slip.
        val learned = Learned()
        repeat(5) { learned.typed("qlumo") }
        assertNull(shift("qlumo", learned = learned))
    }

    // ——— The text typed on the phone ———

    private val typed = "Salut Anya, j'ai lance Wucine ce soir mais ca k a ps marche, du coup on reessaie demain vers 20h ? " +
        "Ilya t encoie le lien du WuStore et Fold-Up m. franchement, fe clavier mnenerve : quand je tape \"wsh\", \"jsp\" ou \"mdr\", " +
        "il me les change. Est xe qu'il connaît Netflix, qyoutube, qlumo et qpatotqtube ? Bisous a tout a l heure"

    @Test fun theTextTypedGetsWhatIsSureBack() {
        val out = type(typed)
        for (sure in listOf(
            "j'ai lancé", "mais ça", "marché", "on réessaie demain", "m'énerve", "qu'il connaît", "Youtube", "Lumo", "PatotTube",
            "Bisous à tout à l'heure",
        )) assertTrue("« $sure » in « $out »", sure in out)
    }

    @Test fun theTextTypedLosesNothingThatWasMeant() {
        val out = type(typed)
        // Left as typed: her words, names, what only she can say (a word for another is never written).
        for (kept in listOf(
            "Salut Anya,", "Wucine", "\"wsh\"", "\"jsp\"", "\"mdr\"", "Netflix,", "quand je tape", "il me les change.",
            "WuStore", "Fold-Up", "t encoie", "fe clavier", "Est xe", "vers 20h ?",
        )) assertTrue("« $kept » in « $out »", kept in out)
        // Exactly what changed, nothing more.
        val expected = "Salut Anya, j'ai lancé Wucine ce soir mais ça k a ps marché, du coup on réessaie demain vers 20h ? " +
            "Ilya t encoie le lien du WuStore et Fold-Up m. franchement, fe clavier m'énerve : quand je tape \"wsh\", \"jsp\" ou \"mdr\", " +
            "il me les change. Est xe qu'il connaît Netflix, Youtube, Lumo et PatotTube ? Bisous à tout à l'heure"
        assertEquals(expected, out)
    }

    @Test fun withEveryQTouchedInItsMiddleNothingIsShifted() {
        val out = type(typed, qLow = 0f)
        assertTrue("qyoutube" in out && "qlumo" in out && "qpatotqtube" in out)
    }
}
