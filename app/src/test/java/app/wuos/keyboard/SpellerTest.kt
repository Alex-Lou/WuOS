package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SpellerTest {
    companion object {
        // The real list, as in the app.
        val fr: Speller by lazy { File("src/main/assets/fr_words.txt").bufferedReader().use { Speller.read(it) } }
    }

    @Test fun knowsTheWords() {
        assertTrue(fr.isWord("femme"))
        assertTrue(fr.isWord("Aujourd’hui"))
        assertFalse(fr.isWord("femle"))
        assertTrue(fr.startsAWord("fem"))
        assertFalse(fr.startsAWord("femle"))
    }

    @Test fun accentsWithOnlyOneWayAreFinished() {
        assertEquals("déjà", fr.accents("deja"))
        assertEquals("était", fr.accents("etait"))
        assertEquals("Déjà", fr.accents("Deja"))
        // A word already: left as it is (a / à, ou / où, la / là…).
        assertNull(fr.accents("a"))
        assertNull(fr.accents("ou"))
        assertNull(fr.accents("cote"))
    }

    // The examples typed by hand, on the phone.
    @Test fun proposesTheWordMeant() {
        assertEquals("femme", fr.propose("femle"))
        assertEquals("mieux", fr.propose("lmieux"))
        assertEquals("que je", fr.propose("quenje"))
        assertEquals("bonjour", fr.propose("bonjoir"))
        assertEquals("Merci", fr.propose("Mercu"))
    }

    @Test fun proposesNothingForAWordOrNoise() {
        assertNull(fr.propose("femme"))
        assertNull(fr.propose("xqzwkv"))
        assertNull(fr.propose("x"))
        assertNull(fr.propose("06123456"))
        assertNull(fr.propose("a@b"))
    }

    @Test fun smallLists() {
        val s = Speller.of("chat" to 15, "chien" to 15, "chaton" to 5)
        assertEquals("chat", s.propose("chzt"))
        assertNull(s.propose("chat"))
    }

    // From the messages typed on the phone.
    @Test fun gluedWordsWithTheirOwnSlips() {
        assertEquals("J'ai depuis", fr.propose("Jaindepuso"))
        assertEquals("corriger des", fr.propose("corrigerndes"))
        assertEquals("devrait", fr.propose("devrzit"))
        assertEquals("capable", fr.propose("czpable"))
        // A letter of the word, not a slip of the space bar: « oe » + « sss » made « le ses ».
        assertEquals("penses", fr.propose("oensss"))
    }

    @Test fun fullStopInsteadOfSpace() {
        assertEquals("Le correcteur", fr.spaces("Le.correcteur"))
        assertEquals("est le corrige propose", fr.spaces("est.le.corrige.propose"))
        assertNull(fr.spaces("fin.Puis")) // a sentence that starts: left alone
        assertNull(fr.spaces("correcteur"))
        assertNull(fr.spaces("le.xqzt"))
    }

    @Test fun upToThreeProposals() {
        val three = fr.proposals("maintnant")
        assertEquals("maintenant", three.first())
        assertTrue(three.size in 1..3)
        assertTrue(fr.proposals("maison").isEmpty())
    }

    @Test fun otherAccentsOfAWord() {
        assertEquals("à", fr.otherAccents("a").first())
        assertTrue("mangé" in fr.otherAccents("mange"))
        assertTrue("mange" in fr.otherAccents("mangé"))
        assertTrue("où" in fr.otherAccents("ou"))
    }

    @Test fun aPlainSlipIsWrittenAtOnce() {
        assertEquals("Je", fr.sure("Jje"))
        assertEquals("bonjour", fr.sure("bonjiur"))
        assertEquals(null, fr.sure("bichon")) // a word
    }
    @Test fun whatMayBeMeantAsItIsIsOnlyProposed() {
        for (w in listOf("tst", "jsuis", "oki", "pk", "mdr", "slt", "github")) assertNull(w, fr.sure(w))
    }
}
