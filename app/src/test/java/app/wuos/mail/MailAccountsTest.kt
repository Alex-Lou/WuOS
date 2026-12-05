package app.wuos.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MailAccountsTest {
    @Test
    fun anAccountIsAddedOnceWhateverItsCase() {
        val list = MailAccounts.added(listOf("lou@memocat.fr"), "Admin@memocat.fr")
        assertEquals(listOf("lou@memocat.fr", "Admin@memocat.fr"), list)
        // Typed again in another case: still one, at its place, as last typed.
        assertEquals(listOf("lou@memocat.fr", "admin@MEMOCAT.fr"), MailAccounts.added(list, "admin@MEMOCAT.fr"))
    }

    @Test
    fun removingTheOneShownShowsTheFirstLeft() {
        val list = listOf("lou@memocat.fr", "admin@memocat.fr")
        assertEquals("lou@memocat.fr", MailAccounts.next(list, "admin@memocat.fr", "admin@memocat.fr"))
        assertEquals("admin@memocat.fr", MailAccounts.next(list, "lou@memocat.fr", "admin@memocat.fr"))
        assertNull(MailAccounts.next(listOf("lou@memocat.fr"), "LOU@memocat.fr", "lou@memocat.fr"))
    }

    @Test
    fun namesAndInitials() {
        val one = listOf("lou@memocat.fr", "admin@memocat.fr")
        assertEquals("Perso", MailAccounts.name("lou@memocat.fr", one))
        assertEquals("Admin", MailAccounts.name("ADMIN@memocat.fr", one))
        assertEquals("Anya", MailAccounts.name("anya@memocat.fr", one + "anya@memocat.fr"))
        assertEquals("L", MailAccounts.initial("lou@memocat.fr"))
        assertEquals("?", MailAccounts.initial(null))
        assertTrue(MailAccounts.isAdmin("admin@memocat.fr"))
    }
}
