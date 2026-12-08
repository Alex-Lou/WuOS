package app.wuos.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveTest {
    private fun shown(text: String) = Sensitive.find(text).map { text.substring(it.start, it.end) to it.kind }

    @Test fun oneTimeCodeFrench() {
        assertEquals(listOf("482913" to "Code"), shown("Votre code de vérification est 482913. Il expire dans 10 minutes."))
        assertEquals(listOf("1234" to "Code"), shown("Ton code PIN : 1234"))
    }

    @Test fun oneTimeCodeEnglish() {
        assertEquals(listOf("739201" to "Code"), shown("Your verification code is 739201"))
        assertEquals(listOf("5566" to "Code"), shown("5566 is your OTP"))
        assertEquals(listOf("123 456" to "Code"), shown("Security code: 123 456"))
    }

    @Test fun ordinaryNumbersAreNotCodes() {
        assertTrue(shown("Rendez-vous le 12/03/2025 à 14h30, total 49,90 €").isEmpty())
        assertTrue(shown("Code postal 75001 Paris").isEmpty())
        assertTrue(shown("Commande n° 12345678 expédiée").isEmpty())
        assertTrue(shown("Le code a été utilisé en 2024").isEmpty())
        assertTrue(shown("Appelez le 01 23 45 67 89").isEmpty())
    }

    @Test fun passwords() {
        assertEquals(listOf("Xk9#mPq2" to "Mot de passe"), shown("Mot de passe : Xk9#mPq2"))
        assertEquals(listOf("hunter42" to "Mot de passe"), shown("password: hunter42"))
        assertEquals(listOf("Abc123xy" to "Mot de passe"), shown("Votre mot de passe temporaire est Abc123xy."))
        assertTrue(shown("Mot de passe oublié ? Cliquez ici").isEmpty())
        assertTrue(shown("Votre mot de passe est le suivant").isEmpty())
        assertTrue(shown("password reset requested").isEmpty())
    }

    @Test fun ibanChecksum() {
        assertTrue(Sensitive.validIban("FR76 3000 6000 0112 3456 7890 189"))
        assertTrue(Sensitive.validIban("GB82WEST12345698765432"))
        assertFalse(Sensitive.validIban("FR76 3000 6000 0112 3456 7890 188"))
        assertEquals(listOf("FR76 3000 6000 0112 3456 7890 189" to "IBAN"), shown("Mon IBAN : FR76 3000 6000 0112 3456 7890 189 merci"))
        assertTrue(shown("Réf FR76 3000 6000 0112 3456 7890 188").isEmpty())
    }

    @Test fun cardLuhn() {
        assertTrue(Sensitive.luhn("4111 1111 1111 1111"))
        assertFalse(Sensitive.luhn("4111 1111 1111 1112"))
        assertEquals(listOf("4111 1111 1111 1111" to "Carte"), shown("Carte 4111 1111 1111 1111 exp 12/27"))
        assertEquals(listOf("5500-0000-0000-0004" to "Carte"), shown("5500-0000-0000-0004"))
        assertTrue(shown("Carte 4111 1111 1111 1112").isEmpty())
        // A long plain number is no card (order, tracking, phone).
        assertTrue(shown("Suivi 1234567890123456 colis").isEmpty())
        assertTrue(shown("Tel +33 6 12 34 56 78").isEmpty())
    }

    @Test fun keys() {
        val ghp = "ghp_" + "a1B2c3D4e5F6g7H8i9J0k1L2m3N4o5P6q7R8"
        assertEquals(listOf(ghp to "Clé"), shown("token $ghp fin"))
        assertEquals(listOf("AKIAIOSFODNN7EXAMPLE" to "Clé"), shown("AWS AKIAIOSFODNN7EXAMPLE"))
        assertEquals(listOf("sk-abcdefghijklmnopqrstuv123456" to "Clé"), shown("OPENAI sk-abcdefghijklmnopqrstuv123456"))
        assertEquals(listOf("9f8e7d6c5b4a39281706af" to "Clé"), shown("API key: 9f8e7d6c5b4a39281706af"))
        assertEquals(listOf("abcd1234efgh5678ijkl9012" to "Clé"), shown("Clé secrète = abcd1234efgh5678ijkl9012"))
        assertTrue(shown("token: internationalisation").isEmpty())
        assertTrue(shown("clé : https://example.com/une/adresse/longue").isEmpty())
    }

    @Test fun recoveryCodes() {
        val text = "Vos codes de secours :\n\n1. ab12-cd34\n2. ef56-gh78\n3. ij90-kl12\n\nGardez-les."
        assertEquals(listOf("ab12-cd34", "ef56-gh78", "ij90-kl12"), shown(text).map { it.first })
        assertTrue(shown(text).all { it.second == "Code" })
        assertTrue(shown("Backup codes are useful\nHello world").isEmpty())
    }

    @Test fun overlapsAreMerged() {
        val merged = Sensitive.merge(listOf(
            Sensitive.Hit(10, 20, "Code"), Sensitive.Hit(15, 30, "Clé"), Sensitive.Hit(40, 45, "Carte"), Sensitive.Hit(2, 5, "IBAN")))
        assertEquals(listOf(Sensitive.Hit(2, 5, "IBAN"), Sensitive.Hit(10, 30, "Code"), Sensitive.Hit(40, 45, "Carte")), merged)
        // The same value found by two rules gives one hit.
        val t = "Mot de passe : Xk9#mPq2"
        assertEquals(1, Sensitive.find(t).size)
    }

    @Test fun segments() {
        val text = "Code 123456 ok"
        val hits = listOf(Sensitive.Hit(5, 11, "Code"))
        val s = Sensitive.segments(text, hits)
        assertEquals(listOf("Code ", "123456", " ok"), s.map { it.text })
        assertEquals(listOf(false, true, false), s.map { it.hit != null })
        assertEquals(listOf(Sensitive.Seg("abc", null)), Sensitive.segments("abc", emptyList()))
        // Hits out of range never crash.
        assertEquals("ab", Sensitive.segments("ab", listOf(Sensitive.Hit(1, 99, "Code"))).joinToString("") { it.text })
        assertEquals(4, Sensitive.mask(1).length)
        assertEquals(24, Sensitive.mask(100).length)
    }
}
