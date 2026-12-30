package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnedTest {
    private val fr get() = SpellerTest.fr

    @Test fun learnedTypedThriceOrKeptTwice() {
        val l = Learned()
        l.typed("Android")
        l.typed("Android")
        assertFalse(l.knows("android")) // a typo slipping through twice is not learned
        l.typed("Android")
        assertTrue(l.knows("android"))
        l.kept("Lumo")
        assertFalse(l.knows("lumo")) // one ⌫ may just be erasing it
        l.kept("Lumo")
        assertTrue(l.knows("lumo"))
        assertEquals(listOf("Android", "Lumo"), l.words())
    }

    @Test fun aSlipTakenBackIsNotLearned() {
        val l = Learned()
        l.typed("zndroid")
        l.slip("zndroid")
        l.typed("zndroid")
        assertFalse(l.knows("zndroid"))
    }

    @Test fun learnedWordsAreProposedAndNeverCorrected() {
        val l = Learned().apply { kept("Android"); kept("Android") }
        assertEquals("Android", fr.propose("zndroid", learned = l))
        assertNull(fr.propose("android", learned = l))
    }

    @Test fun theWordBeforeChooses() {
        val l = Learned()
        assertEquals("ce", fr.propose("cz"))
        assertEquals("ça", fr.propose("cz", prev = "comme", learned = l))
        assertEquals("comme", Learned.wordBefore("je fais comme cz", "cz"))
        assertNull(Learned.wordBefore("fin, cz", "cz")) // a comma between: no pair
        assertNull(Learned.wordBefore("fin.cz", "cz"))
    }

    @Test fun forgottenAndWrittenBack() {
        val l = Learned().apply { kept("Lumo"); kept("Lumo"); kept("Android"); kept("Android"); pair("mon", "lumo") }
        val back = Learned.read(l.write())
        assertEquals(listOf("Android", "Lumo"), back.words())
        assertEquals(1, back.follows("mon", "Lumo"))
        back.forget("lumo")
        assertEquals(listOf("Android"), back.words())
        assertEquals(0, back.follows("mon", "lumo"))
    }

    @Test fun aWordChosenIsKeptAtOnceAndComesBackFromTheFile() {
        val l = Learned()
        l.choose("wsh")
        assertTrue(l.knows("wsh"))
        assertEquals(listOf("wsh"), l.words())
        assertTrue(Learned.read(l.write()).knows("Wsh"))
        l.slip("wsh") // a word chosen is not lost to a proposal taken
        assertTrue(l.knows("wsh"))
        l.forget("wsh")
        assertFalse(l.knows("wsh"))
        assertEquals(listOf(true, true, true, false, false, false, false), listOf("jsp", "Fold-Up", "aujourd'hui", "l heure", "20h", "a", "mot'").map(Learned::choosable))
    }
}
