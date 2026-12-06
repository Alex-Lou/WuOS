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
        // Shared suffixes: each one's own site.
        assertFalse(Sites.sameSite("bank.com.mx", "evil.com.mx"))
        assertFalse(Sites.sameSite("alex.github.io", "evil.github.io"))
        assertTrue(Sites.sameSite("www.ovh.com", "ovh.com"))
        // IP addresses: only the same one.
        assertFalse(Sites.sameSite("192.168.1.1", "10.0.1.1"))
        assertTrue(Sites.sameSite("192.168.1.1", "http://192.168.1.1/admin"))
    }

    @Test fun onlyBrowsersAreBelievedForPages() {
        // Nyx on memocat.fr: offered.
        assertTrue(Sites.matches("memocat.fr", "", "io.nyx.browser", "www.memocat.fr"))
        // A browser whose page isn't believed: nothing.
        assertFalse(Sites.matches("memocat.fr", "", "io.nyx.browser", null))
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

class RescueTest {
    @Test fun codeShape() {
        val code = Rescue.newCode()
        assertTrue(Regex("^[A-Z2-9]{4}(-[A-Z2-9]{4}){5}$").matches(code))
        assertFalse(code.any { it in "01OIL" })
        assertEquals(code, Rescue.normalize(code.lowercase().replace("-", " ")))
        assertTrue(Rescue.looksLikeCode(code.replace("-", "")))
        assertFalse(Rescue.looksLikeCode("ABCD"))
    }

    @Test fun ownCode() {
        assertFalse(Rescue.acceptable("trop court"))
        assertFalse(Rescue.acceptable("aaaaaaaaaaaaaaaaaaaaaaaa")) // long but all the same
        // « é » typed composed or decomposed: the same code.
        assertEquals(Rescue.normalize("caf\u00e9 cr\u00e8me br\u00fbl\u00e9e 2024"), Rescue.normalize("cafe\u0301 cre\u0300me bru\u0302le\u0301e 2024"))
        val own = "Mon chat Wu a 7 ans et dort"
        assertTrue(Rescue.acceptable(own))
        val keys = Rescue.newKeys(Rescue.normalize(own))
        val file = Rescue.file(keys, listOf(Rescue.Item("x", secret = Rescue.sealSecret(keys.public, "pw", ""))), 1L)
        assertEquals("pw", Rescue.read(file, "MONCHATWU A7ANSETDORT")!!.single().password)
        assertNull(Rescue.read(file, "Mon chat Wu a 8 ans et dort"))
    }

    @Test fun copyComesBackWithTheCodeOnly() {
        val code = Rescue.newCode()
        val keys = Rescue.newKeys(code)
        val items = listOf(
            Rescue.Item("memocat.fr", "memocat.fr", "", "alex@memocat.fr", Rescue.sealSecret(keys.public, "s3cret,é", "note")),
            Rescue.Item("Banque", "", "fr.banque.app", "0612", ""),
        )
        val file = Rescue.file(keys, items, 1L)
        assertTrue(Rescue.isFile(file))
        assertFalse("alex@memocat.fr" in file) // names are sealed too
        val back = Rescue.read(file, code.lowercase())!!
        assertEquals(Plain("memocat.fr", "memocat.fr", "", "alex@memocat.fr", "s3cret,é", "note"), back[0])
        assertEquals("fr.banque.app", back[1].app)
        assertNull(Rescue.read(file, Rescue.newCode()))
        assertEquals(keys.public, Rescue.keysOf(file)!!.public)
    }
}

class MailCopyTest {
    @Test fun findsTheCopyInsideTheMail() {
        val copy = "WURS1:" + "QUJD".repeat(300)
        val mail = "Copie de secours…\nNe la supprimez pas.\n\n" + copy.chunked(76).joinToString("\r\n") + "\n"
        assertEquals(copy, MailCopy.extract(mail))
        assertNull(MailCopy.extract("Bonjour, rien ici"))
    }
}

class OtherManagersTest {
    @Test fun firefox() {
        val csv = "\"url\",\"username\",\"password\",\"httpRealm\",\"formActionOrigin\",\"guid\"\n" +
            "\"https://accounts.memocat.fr\",\"alex\",\"pw1\",,\"https://accounts.memocat.fr\",\"{1}\"\n"
        assertEquals(listOf(Plain("accounts.memocat.fr", "accounts.memocat.fr", "", "alex", "pw1", "")), Csv.logins(csv))
    }

    @Test fun bitwardenSkipsCardsAndDuplicates() {
        val csv = "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n" +
            ",,login,OVH,,,0,https://www.ovh.com/auth,alex,pw2,\n" +
            ",,card,Visa,,,0,,,,\n" +
            ",,login,OVH,,,0,https://www.ovh.com/auth,alex,pw2,\n"
        val got = Csv.logins(csv)!!
        assertEquals(1, got.size)
        assertEquals(Plain("OVH", "ovh.com", "", "alex", "pw2", ""), got[0])
    }

    @Test fun keepass() {
        val csv = "\"Account\",\"Login Name\",\"Password\",\"Web Site\",\"Comments\"\n\"Banque\",\"0612\",\"pw3\",\"https://banque.fr\",\"code\"\n"
        assertEquals(Plain("Banque", "banque.fr", "", "0612", "pw3", "code"), Csv.logins(csv)!!.single())
    }

    @Test fun notAPasswordFile() {
        assertNull(Csv.logins("nom,prénom\nDupont,Anne\n"))
        assertEquals(emptyList<Plain>(), Csv.logins("name,url,username,password\n"))
    }
}
