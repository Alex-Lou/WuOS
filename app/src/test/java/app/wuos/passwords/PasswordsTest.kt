package app.wuos.passwords

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordsTest {
    @Test fun googleCsv() {
        val csv = "name,url,username,password,note\n" +
            "memocat.fr,https://www.memocat.fr/login,alex@memocat.fr,\"a,b\"\"c\",\n" +
            "Banque,android://abc==@fr.banque.app/,0612,secret,\"deux\nlignes\"\n" +
            "vide,https://x.fr,me,,\n"
        val got = Csv.google(csv)!!
        assertEquals(2, got.size)
        assertEquals(Plain("memocat.fr", "memocat.fr", "", "alex@memocat.fr", "a,b\"c", ""), got[0])
        assertEquals("fr.banque.app", got[1].app)
        assertEquals("", got[1].site)
        assertEquals("deux\nlignes", got[1].note)
        assertNull(Csv.google("a,b\n1,2"))
    }

    @Test fun sites() {
        assertEquals("memocat.fr", Sites.host("https://www.MemoCat.fr:443/login?x=1"))
        assertEquals("google.com", Sites.base("accounts.google.com"))
        assertEquals("bbc.co.uk", Sites.base("www.news.bbc.co.uk"))
        assertTrue(Sites.sameSite("mail.memocat.fr", "memocat.fr"))
        assertFalse(Sites.sameSite("memocat.fr", "memocat.fr.evil.com"))
    }

    @Test fun onlyBrowsersAreBelievedForPages() {
        // Nyx on memocat.fr: offered.
        assertTrue(Sites.matches("memocat.fr", "", "io.nyx.browser", "www.memocat.fr"))
        // Any other app claiming memocat.fr: not offered.
        assertFalse(Sites.matches("memocat.fr", "", "com.fake.app", "memocat.fr"))
        // An app's own login: by its package.
        assertTrue(Sites.matches("", "fr.banque.app", "fr.banque.app", null))
        assertFalse(Sites.matches("", "fr.banque.app", "fr.autre.app", null))
    }

    @Test fun backup() {
        val sealed = Backup.seal("[{\"title\":\"x\"}]", "une phrase longue".toCharArray())
        assertTrue(Backup.isBackup(sealed))
        assertEquals("[{\"title\":\"x\"}]", Backup.open(sealed, "une phrase longue".toCharArray()))
        assertNull(Backup.open(sealed, "mauvaise phrase".toCharArray()))
        assertNull(Backup.open("pas une sauvegarde", "x".toCharArray()))
    }

    @Test fun fieldKinds() {
        val pw = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        assertEquals("pass", Fields.kind(emptyList(), pw, null, emptyList()))
        assertEquals("pass", Fields.kind(emptyList(), InputType.TYPE_CLASS_TEXT, "password", emptyList()))
        assertEquals("user", Fields.kind(listOf("emailAddress"), InputType.TYPE_CLASS_TEXT, null, emptyList()))
        assertEquals("pass", Fields.kind(emptyList(), InputType.TYPE_CLASS_TEXT, null, listOf("Mot de passe")))
        assertEquals("user", Fields.kind(emptyList(), InputType.TYPE_CLASS_TEXT, null, listOf("login_identifiant")))
        assertNull(Fields.kind(emptyList(), InputType.TYPE_CLASS_TEXT, null, listOf("Recherche")))
    }
}
