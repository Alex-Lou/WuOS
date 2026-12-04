package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class GrammarTest {
    companion object {
        // The real forms, as in the app.
        val fr: Grammar by lazy { File("src/main/assets/fr_forms.txt").bufferedReader().use { Grammar.read(it) } }
    }

    @Test fun theVerbFollowsItsSubject() {
        assertEquals("mangent", fr.fix("ils ", "mange"))
        assertEquals("mangeons", fr.fix("Demain nous ", "mange"))
        assertEquals("es", fr.fix("tu ", "est"))
        assertEquals("est", fr.fix("il ", "es"))
        assertEquals("suis", fr.fix("je ", "est"))
        assertEquals("allez", fr.fix("vous ", "allons"))
        // Past the little words between.
        assertEquals("mangent", fr.fix("ils ne le ", "mange"))
        assertEquals("mangeaient", fr.fix("elles ", "mangeait"))
        // Already right: nothing.
        assertNull(fr.fix("je ", "mange"))
        assertNull(fr.fix("il ", "mange"))
        assertNull(fr.fix("il nous ", "mange"))
        assertNull(fr.fix("j'", "ai"))
    }

    @Test fun nounsAndAdjectivesFollowTheDeterminer() {
        assertEquals("chats", fr.fix("les ", "chat"))
        assertEquals("chat", fr.fix("un ", "chats"))
        assertEquals("grande", fr.fix("une ", "grand"))
        assertEquals("beaux", fr.fix("des ", "beau"))
        // Over one adjective.
        assertEquals("chats", fr.fix("les petits ", "chat"))
        // Right already, or a noun of its own gender.
        assertNull(fr.fix("les ", "chats"))
        assertNull(fr.fix("la ", "maison"))
        assertNull(fr.fix("une ", "chat"))
        // A pronoun, not a determiner: « il les mange ».
        assertNull(fr.fix("il les ", "mange"))
    }

    @Test fun anotherSentenceDoesNotCount() {
        assertNull(fr.fix("ils. ", "mange"))
        assertNull(fr.fix("", "mange"))
    }

    @Test fun capitalsKept() {
        assertEquals("Chats", fr.fix("les ", "Chat"))
    }
}
