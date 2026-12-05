package app.wuos.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MailNewsTest {
    private fun line(id: String) = MailLine(id, "s", null, "", "", unread = true, flagged = false, mailboxIds = emptySet())

    @Test fun firstLookOnlyLearns() {
        val r = MailNews.sort(listOf(line("a"), line("b")), null)
        assertTrue(r.fresh.isEmpty())
        assertEquals(listOf("a", "b"), r.known)
    }

    @Test fun onlyNewOnesAreNews() {
        val r = MailNews.sort(listOf(line("c"), line("a")), listOf("a", "b"))
        assertEquals(listOf("c"), r.fresh.map { it.id })
        assertEquals(listOf("c", "a", "b"), r.known)
        assertTrue(MailNews.sort(listOf(line("c")), r.known).fresh.isEmpty()) // never twice
    }

    @Test fun seenInTheAppIsNotNews() {
        val known = MailNews.learn(listOf("a"), listOf("d", "a"))
        assertEquals(listOf("d", "a"), known)
        assertTrue(MailNews.sort(listOf(line("d")), known).fresh.isEmpty())
    }

    @Test fun staysBounded() {
        val many = (1..400).map { "x$it" }
        assertEquals(MailNews.KEEP, MailNews.learn(many, listOf("new")).size)
        assertEquals("new", MailNews.learn(many, listOf("new")).first())
    }
}
