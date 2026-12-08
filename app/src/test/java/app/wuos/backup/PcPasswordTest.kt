package app.wuos.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/** The kept password's logic without the Keystore (an ordinary AES key stands in for it). */
class PcPasswordTest {
    @Test fun stateFollowsTheLockScreenAndTheKey() {
        assertEquals(PcPassword.State.None, PcPassword.state(stored = false, keyThere = true, secure = true))
        assertEquals(PcPassword.State.Ready, PcPassword.state(stored = true, keyThere = true, secure = true))
        // Lock screen removed, or the key gone with it: asked again.
        assertEquals(PcPassword.State.Lost, PcPassword.state(stored = true, keyThere = true, secure = false))
        assertEquals(PcPassword.State.Lost, PcPassword.state(stored = true, keyThere = false, secure = true))
        assertEquals(PcPassword.State.None, PcPassword.state(stored = false, keyThere = false, secure = false))
    }

    @Test fun wrappedPasswordComesBackWhole() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val password = "une phrase de passe — avec des accents é ✓".toCharArray()
        val plain = PcPassword.bytesOf(password.copyOf())
        val enc = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val blob = PcPassword.pack(enc.iv, enc.doFinal(plain))
        val (iv, sealed) = PcPassword.unpack(blob)!!
        val back = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }.doFinal(sealed)
        assertArrayEquals(password, PcPassword.charsOf(back))
    }

    @Test fun foreignBlobsAreRefused() {
        assertNull(PcPassword.unpack(ByteArray(0)))
        assertNull(PcPassword.unpack(ByteArray(20)))
        assertNull(PcPassword.unpack(byteArrayOf(2) + ByteArray(40)))
    }
}
