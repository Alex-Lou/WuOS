package app.wuos.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultCallersTest {
    private val cert = VaultCallers.CERT

    @Test fun onlyOurMemoCatAppsAsk() {
        assertTrue(VaultCallers.ours(listOf("com.memocat.mobile")))
        assertTrue(VaultCallers.ours(listOf("com.memocat.messenger")))
        assertTrue(VaultCallers.ours(listOf("com.memocat.mojilab")))
        assertFalse(VaultCallers.ours(emptyList()))
        assertFalse(VaultCallers.ours(listOf("app.nyx")))
        // a shared uid with a stranger in it: refused
        assertFalse(VaultCallers.ours(listOf("com.memocat.mobile", "com.evil.app")))
    }

    @Test fun signedByOurKeyOnly() {
        assertTrue(VaultCallers.signedByUs(listOf(cert)))
        assertTrue(VaultCallers.signedByUs(listOf(cert.uppercase())))
        assertFalse(VaultCallers.signedByUs(emptyList()))
        assertFalse(VaultCallers.signedByUs(listOf("00".repeat(32))))
        assertFalse(VaultCallers.signedByUs(listOf(cert, "00".repeat(32))))
    }

    @Test fun theCertificateAsBytesMatchesItsHex() {
        val bytes = VaultCallers.certBytes()
        assertEquals(32, bytes.size)
        assertEquals(cert, bytes.joinToString("") { "%02x".format(it) })
        // sha256 of "abc", the usual check
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", VaultCallers.sha256("abc".toByteArray()))
    }
}
