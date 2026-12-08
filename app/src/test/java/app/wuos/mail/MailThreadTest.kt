package app.wuos.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MailThreadTest {
    private val ilya = Address("Ilya", "ilya@x.fr")
    private val me = Address("Moi", "moi@memocat.fr")

    private fun mail(id: String, subject: String, from: Address, refs: List<String> = emptyList(), text: String = "") =
        Mail(id, subject, from, emptyList(), emptyList(), "2026-12-05T10:00:00Z", text, false, "<$id>", refs, emptySet())

    @Test fun topic() {
        assertEquals("Test", MailThread.topic("Re: Test"))
        assertEquals("Test", MailThread.topic("RE: Tr: re[2]: Test"))
        assertEquals("Test", MailThread.topic("Fwd: Test"))
        assertEquals("Réunion", MailThread.topic("Réunion"))
    }

    @Test fun answeredByReferences() {
        val letters = listOf(
            mail("1", "Test", ilya),
            mail("2", "Re: Test", me, refs = listOf("<1>")),
            mail("3", "Re: Test", ilya, refs = listOf("<1>", "<2>")),
            mail("4", "Re: Test", me, refs = listOf("<1>")),
        )
        assertEquals(listOf(null, 0, 1, 0), MailThread.answered(letters))
    }

    @Test fun answeredWithoutReferences() {
        val letters = listOf(
            mail("1", "Test", ilya),
            mail("2", "Autre chose", me),
            mail("3", "Re: Test", me),
            // A reference to a mail not in this conversation: « Re: » decides.
            mail("4", "Re: Test", ilya, refs = listOf("<ailleurs>")),
        )
        assertEquals(listOf(null, null, 0, 2), MailThread.answered(letters))
    }

    @Test fun ownTextDropsTheQuote() {
        val ours = "Checkdouble\n\nLe 5 déc. à 11:15, Ilya a écrit :\n> Test\n> Check"
        assertEquals("Checkdouble", MailThread.ownText(ours))
        val gmail = "Merci !\n\nLe ven. 5 déc. 2026 à 11:15, Ilya <ilya@x.fr>\na écrit :\n\n> Check\n>\n> Ilya"
        assertEquals("Merci !", MailThread.ownText(gmail))
        val english = "Ok\n\nOn Fri, Dec 5, 2026 at 11:15 Ilya wrote:\n> Check"
        assertEquals("Ok", MailThread.ownText(english))
    }

    @Test fun ownTextKeepsAnswersBetweenQuotes() {
        val inline = "> Tu viens ?\nOui\n> À quelle heure ?\n10 h"
        assertEquals("Oui\n10 h", MailThread.ownText(inline))
    }

    @Test fun ownTextNeverEmpty() {
        assertEquals("> Seulement une citation", MailThread.ownText("> Seulement une citation"))
        assertEquals("Pas de citation\nLe 5 déc. Ilya a écrit : rien", MailThread.ownText("Pas de citation\nLe 5 déc. Ilya a écrit : rien"))
    }
}
