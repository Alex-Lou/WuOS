package app.wuos.backup

import app.wuos.passwords.Plain
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class BackupFileTest {
    // The lowest count accepted: the tests stay quick, the format is the same.
    private val rounds = BackupFile.MIN_ITERATIONS

    private fun pw(s: String = "une phrase assez longue") = s.toCharArray()

    @Test fun roundTrip() {
        val plain = "bonjour WuOS ✓".toByteArray()
        val sealed = BackupFile.seal(plain, pw(), rounds)
        val opened = BackupFile.open(sealed, pw())
        assertTrue(opened is BackupFile.Opened.Ok)
        assertArrayEquals(plain, (opened as BackupFile.Opened.Ok).plain)
        // Fresh salt and IV each time: the same input never gives the same file.
        assertFalse(sealed.contentEquals(BackupFile.seal(plain, pw(), rounds)))
    }

    @Test fun wrongPasswordFails() {
        val sealed = BackupFile.seal("secret".toByteArray(), pw(), rounds)
        assertEquals(BackupFile.Opened.WrongPassword, BackupFile.open(sealed, pw("une autre phrase")))
    }

    @Test fun tamperedByteFails() {
        val sealed = BackupFile.seal("secret".toByteArray(), pw(), rounds)
        // In the ciphertext, and in the header (salt, IV, iterations are all authenticated).
        for (at in listOf(sealed.size - 1, BackupFile.HEADER, 20, 35)) {
            val bad = sealed.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertEquals("byte $at", BackupFile.Opened.WrongPassword, BackupFile.open(bad, pw()))
        }
        // Cut short.
        assertEquals(BackupFile.Opened.WrongPassword, BackupFile.open(sealed.copyOf(sealed.size - 3), pw()))
    }

    @Test fun headerParsing() {
        val sealed = BackupFile.seal(ByteArray(0), pw(), rounds)
        assertEquals("WUOSBK1", String(sealed.copyOfRange(0, 7), Charsets.US_ASCII))
        val h = BackupFile.header(sealed)!!
        assertEquals(1, h.version)
        assertEquals(rounds, h.iterations)
        assertEquals(16, h.salt.size)
        assertEquals(12, h.iv.size)
        assertArrayEquals(sealed.copyOfRange(12, 28), h.salt)
        assertArrayEquals(sealed.copyOfRange(28, 40), h.iv)
        assertEquals(40 + 16, sealed.size) // header + GCM tag, nothing else for an empty text
        assertNull(BackupFile.header("WUOSBK1".toByteArray()))
        assertNull(BackupFile.header(ByteArray(64)))
        assertFalse(BackupFile.isBackup("WUPW2:abc".toByteArray()))
        assertEquals(BackupFile.Opened.NotBackup, BackupFile.open("pas une sauvegarde, assez longue pour un en-tête".toByteArray(), pw()))
    }

    @Test fun versions() {
        val sealed = BackupFile.seal("x".toByteArray(), pw(), rounds)
        // A newer WuOS's file: told as such, not as a wrong password.
        val newer = sealed.copyOf().also { it[7] = 2 }
        assertEquals(BackupFile.Opened.Newer, BackupFile.open(newer, pw()))
        // Iterations below the minimum, or absurdly high (a forged header): refused before any work.
        val weak = sealed.copyOf().also { ByteBuffer.wrap(it).putInt(8, 1000) }
        assertEquals(BackupFile.Opened.WrongPassword, BackupFile.open(weak, pw()))
        val huge = sealed.copyOf().also { ByteBuffer.wrap(it).putInt(8, Int.MAX_VALUE) }
        assertEquals(BackupFile.Opened.WrongPassword, BackupFile.open(huge, pw()))
    }

    @Test fun bundleRoundTripAndSummary() {
        val layout = """{"drawers":[{"id":"d0","name":"Argent","color":2,"apps":["fr.banque","com.here"]}],"dock":["com.here","app.foldup"],"free":[null,"com.gone"]}"""
        val words = "w\tWuOS\t3\nw\tpresque\t1\np\tcomme ça\t2\n"
        val bundle = Bundle(
            createdAt = 1_700_000_000_000, phone = "Google Pixel 8",
            files = mapOf("layout.json" to BackupFile.b64(layout.toByteArray()), "keyboard_words.txt" to BackupFile.b64(words.toByteArray()), "../evil" to BackupFile.b64(byteArrayOf(1))),
            passwords = listOf(Plain("memocat.fr", "memocat.fr", "", "alex", "s3cret", "")),
            labels = mapOf("fr.banque" to "Ma Banque"),
        )
        val sealed = BackupFile.seal(BackupFile.encode(bundle), pw(), rounds)
        val back = BackupFile.decode((BackupFile.open(sealed, pw()) as BackupFile.Opened.Ok).plain)
        assertEquals(bundle, back)
        // Only WuOS's own files are ever taken out of a bundle.
        assertEquals(setOf("layout.json", "keyboard_words.txt"), BackupFile.filesOf(back!!).keys)
        val s = BackupFile.summary(back, setOf("com.here", "app.foldup"))
        assertEquals(4, s.apps)
        assertEquals(listOf("com.gone", "fr.banque"), s.missing.sorted())
        assertEquals(1, s.words)
        assertEquals(1, s.passwords)
        assertNull(BackupFile.summary(bundle.copy(passwords = null), emptySet()).passwords)
        assertNull(BackupFile.decode("pas du json".toByteArray()))
    }

    @Test fun shieldKeepsOnlyExceptionsAndThisPhonesCounters() {
        val old = """{"enabled":true,"excluded":["a","b"],"blockedTotal":99,"blockedToday":5,"listUpdatedAt":7}"""
        val out = String(BackupFile.forExport("shield.json", old.toByteArray()))
        assertEquals("""{"excluded":["a","b"]}""", out)
        val here = """{"enabled":false,"excluded":["z"],"blockedTotal":3}"""
        assertEquals("""{"enabled":false,"blockedTotal":3,"excluded":["a","b"]}""", String(BackupFile.forImport("shield.json", out.toByteArray(), here.toByteArray())!!))
        // No exceptions in the backup: none here either, the counters stay.
        assertEquals("""{"enabled":false,"blockedTotal":3}""", String(BackupFile.forImport("shield.json", null, here.toByteArray())!!))
    }

    @Test fun toolsKeepThisPhonesBrightness() {
        val old = """{"nightDim":10,"brightnessBefore":{"level":40}}"""
        val out = String(BackupFile.forExport("tools.json", old.toByteArray()))
        assertEquals("""{"nightDim":10}""", out)
        assertEquals("""{"nightDim":10,"brightnessBefore":{"level":80}}""", String(BackupFile.forImport("tools.json", out.toByteArray(), """{"brightnessBefore":{"level":80}}""".toByteArray())!!))
        assertEquals("""{"nightDim":10}""", String(BackupFile.forImport("tools.json", out.toByteArray(), null)!!))
        assertNull(BackupFile.forImport("tools.json", null, null))
    }

    @Test fun otherFilesReplacedOrDeleted() {
        assertArrayEquals("x".toByteArray(), BackupFile.forImport("keyboard_touch.txt", "x".toByteArray(), "y".toByteArray()))
        assertNull(BackupFile.forImport("layout.json", null, "{}".toByteArray()))
        // A JSON file that doesn't read stops the import (nothing written).
        val broken = runCatching { BackupFile.forImport("prefs.json", "{oops".toByteArray(), null) }
        assertTrue(broken.isFailure)
        assertNotNull(BackupFile.forImport("prefs.json", "{}".toByteArray(), null))
    }

    @Test fun strength() {
        assertEquals(0, BackupFile.strength("court"))
        assertEquals(1, BackupFile.strength("abcdefgh"))
        assertEquals(2, BackupFile.strength("abcdefghijkl"))
        assertEquals(2, BackupFile.strength("Abcdef12"))
        assertEquals(3, BackupFile.strength("le chat dort sur le canapé"))
        assertEquals(3, BackupFile.strength("Tr0mbone-vert!"))
    }
}
