package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CorrectorTest {
    private fun fixed(before: String, kept: String? = null) = Corrector.fixLast(before, kept)?.replacement

    @Test fun accentsCedillasAndApostrophesComeBack() {
        assertEquals("ça", fixed("Oui ca"))
        assertEquals("très", fixed("c'est tres"))
        assertEquals("j'ai", fixed("jai"))
        assertEquals("cœur", fixed("mon coeur"))
        assertEquals("parce que", fixed("parceque"))
        assertEquals(Corrector.Fix("ca", "ça"), Corrector.fixLast("ca"))
    }

    @Test fun capitalsAreKept() {
        assertEquals("Ça", fixed("Ca"))
        assertEquals("ÇA", fixed("CA"))
        assertEquals("J'ai", fixed("Jai"))
    }

    @Test fun afterAnApostropheOrAQuote() {
        assertEquals("école", fixed("l'ecole"))
        assertEquals("être", fixed("d’etre"))
        assertEquals("déjà", fixed("«deja"))
    }

    @Test fun rightWordsAndAmbiguousOnesAreLeftAlone() {
        listOf("a", "ou", "la", "sur", "du", "sa", "cote", "mais", "bonjour", "c'est").forEach { assertNull(it, fixed(it)) }
    }

    @Test fun partOfSomethingElseIsLeftAlone() {
        assertNull(fixed("site.com/ca"))
        assertNull(fixed("#ca"))
        assertNull(fixed("abc2ca"))
        assertNull(fixed("moi@ca"))
        assertNull(fixed("peut-etre")) // after a hyphen: left as typed
        assertNull(fixed(""))
        assertNull(fixed("ca ")) // the word must end at the cursor
    }

    @Test fun aWordPutBackIsNotCorrectedAgain() {
        assertNull(fixed("ca", kept = "ca"))
        assertEquals("très", fixed("tres", kept = "ca"))
    }

    @Test fun loneLetterThenVowelGetsItsApostrophe() {
        assertEquals(Corrector.Fix("t en", "t'en"), Corrector.fixLast("Alors t en"))
        assertEquals(Corrector.Fix("j ai", "j'ai"), Corrector.fixLast("j ai"))
        assertEquals(Corrector.Fix("c etait", "c'était"), Corrector.fixLast("Oui c etait"))
        assertEquals(Corrector.Fix("J y", "J'y"), Corrector.fixLast("J y"))
        assertEquals(Corrector.Fix("qu il", "qu'il"), Corrector.fixLast("Je pense qu il"))
        assertNull(Corrector.fixLast("t pas")) // not before a vowel
        assertNull(Corrector.fixLast("vit en")) // « t » is part of a word
        assertNull(Corrector.fixLast("t en", kept = "t en")) // put back with ⌫
    }
}
