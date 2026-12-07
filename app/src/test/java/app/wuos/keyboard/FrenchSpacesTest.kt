package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** French puts a no-break space before ? ! : ; ([FrenchSpaces]): added when a word is followed by one directly. */
class FrenchSpacesTest {
    @Test fun aMarkRightAfterAWordGetsItsSpace() {
        for (m in listOf("?", "!", ":", ";")) assertTrue(m, FrenchSpaces.before("on mange quoi", m))
        assertTrue(FrenchSpaces.before("Ça va", "?"))
        assertTrue(FrenchSpaces.before("déjà", "!"))
    }

    @Test fun notWhereItIsNotMeant() {
        assertFalse(FrenchSpaces.before("quoi ", "?"))            // a space already
        assertFalse(FrenchSpaces.before("quoi?", "!"))            // after another mark
        assertFalse(FrenchSpaces.before("à 12", ":"))             // a time, 12:30
        assertFalse(FrenchSpaces.before("", "?"))
        assertFalse(FrenchSpaces.before("quoi", ","))
        assertFalse(FrenchSpaces.before("quoi", "."))
        // In a link or an address.
        assertFalse(FrenchSpaces.before("va sur www.wuos.fr/page", "?"))
        assertFalse(FrenchSpaces.before("voir https://wuos.fr/aide", ":"))
        assertFalse(FrenchSpaces.before("wuos.fr/aide", "?"))
        assertFalse(FrenchSpaces.before("moi@wuos", "!"))
    }

    @Test fun anEmoticonTakesItsMarkBack() {
        // « ok:) », « ok;-) », « http:// »: the space added before : or ; goes when the face (or the link) goes on.
        assertEquals("ok:", FrenchSpaces.undone("ok :", ")"))
        assertEquals("ok;", FrenchSpaces.undone("ok ;", "-"))
        assertEquals("http:", FrenchSpaces.undone("http :", "/"))
        assertEquals(null, FrenchSpaces.undone("ok :", "a"))
        assertEquals(null, FrenchSpaces.undone("ok :", ")"))
        assertEquals(null, FrenchSpaces.undone("ok ?", ")"))
    }

    @Test fun noSpaceBeforeAFullStopOrAComma() {
        assertTrue(FrenchSpaces.dropsSpace("ça donne ", "."))
        assertTrue(FrenchSpaces.dropsSpace("ça donne ", ","))
        assertFalse(FrenchSpaces.dropsSpace("ça donne", "."))
        assertFalse(FrenchSpaces.dropsSpace("il y a 3 ", "."))
        assertFalse(FrenchSpaces.dropsSpace("ok ! ", "."))
        assertFalse(FrenchSpaces.dropsSpace("ok  ", "."))
        assertFalse(FrenchSpaces.dropsSpace("ok ", "?"))
    }
}
