package app.wuos.passwords

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The exported backup: the logins in clear, sealed with a phrase the person
 * chooses (PBKDF2-SHA256 then AES-256-GCM). Without the phrase the file is
 * useless, to anyone, WuOS included: there is no way back.
 */
object Backup {
    // WUPW2: 600 000 rounds (OWASP 2023); WUPW1 (210 000) still opens.
    private const val MAGIC = "WUPW2"
    private val ROUNDS = mapOf("WUPW1" to 210_000, "WUPW2" to 600_000)

    private fun key(phrase: CharArray, salt: ByteArray, magic: String = MAGIC): SecretKeySpec {
        val spec = PBEKeySpec(phrase, salt, ROUNDS.getValue(magic), 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun seal(text: String, phrase: CharArray): String {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(phrase, salt), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC.toByteArray())
        val b64 = Base64.getEncoder()
        return listOf(MAGIC, b64.encodeToString(salt), b64.encodeToString(iv), b64.encodeToString(cipher.doFinal(text.toByteArray()))).joinToString(":")
    }

    /** The text, or null: not a WuOS backup, or the wrong phrase. */
    fun open(sealed: String, phrase: CharArray): String? = runCatching {
        val parts = sealed.trim().split(":")
        require(parts.size == 4 && parts[0] in ROUNDS)
        val b64 = Base64.getDecoder()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(phrase, b64.decode(parts[1]), parts[0]), GCMParameterSpec(128, b64.decode(parts[2])))
        cipher.updateAAD(parts[0].toByteArray())
        String(cipher.doFinal(b64.decode(parts[3])))
    }.getOrNull()

    fun isBackup(text: String) = text.trimStart().let { t -> ROUNDS.keys.any { t.startsWith("$it:") } }
}
