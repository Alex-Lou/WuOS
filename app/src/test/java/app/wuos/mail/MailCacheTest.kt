package app.wuos.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MailCacheTest {
    private val line = MailLine("m1", "Ce soir ?", Address("Anya", "anya@memocat.fr"), "2026-12-05T10:42:00Z", "Je passe vers 19h", unread = true, flagged = false, mailboxIds = setOf("in"))
    private val cache = MailCache("cybwu@memocat.fr", listOf(Mailbox("in", "Inbox", "inbox", 1, 3)), "in", mapOf("in" to listOf(line)))

    @Test fun readsBackWhatWasKept() {
        assertEquals(cache, MailCache.decode(cache.encode(), "CybWu@memocat.fr"))
    }

    @Test fun anotherAccountsCacheIsNotShown() {
        assertNull(MailCache.decode(cache.encode(), "anya@memocat.fr"))
    }

    @Test fun aDamagedCacheIsIgnored() {
        assertNull(MailCache.decode("{not json", "cybwu@memocat.fr"))
        assertNull(MailCache.decode(null, "cybwu@memocat.fr"))
    }
}
