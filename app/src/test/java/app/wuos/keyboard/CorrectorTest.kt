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
}
