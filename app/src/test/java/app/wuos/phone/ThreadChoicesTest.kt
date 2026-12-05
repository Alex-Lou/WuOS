package app.wuos.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadChoicesTest {
    private fun c(id: Long, at: Long) = Conversation(id, listOf("06 12 34 56 7$id"), "…", at, unread = false)

    @Test fun archivedUntilANewMessage() {
        val t = ThreadChoices(archived = mapOf(1L to 1000L))
        assertTrue(t.isArchived(c(1, 900)))
        assertFalse(t.isArchived(c(1, 1500))) // a new message: back in the list
        assertFalse(t.isArchived(c(2, 900)))
        val list = listOf(c(1, 900), c(2, 800))
        assertEquals(listOf(2L), t.shown(list, archivedOnes = false).map { it.threadId })
        assertEquals(listOf(1L), t.shown(list, archivedOnes = true).map { it.threadId })
    }

    @Test fun sameNumbersSameKey() {
        assertEquals(ThreadChoices.who(listOf("+33 6 12 34 56 78", "0700000000")), ThreadChoices.who(listOf("07 00 00 00 00", "0612345678")))
    }
}
