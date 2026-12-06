package app.wuos.passwords

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * The safety net, independent of Android's Keystore: a « code de secours »
 * (made once, written on paper) opens a key pair of its own. Every password
 * is also sealed for that pair's public half, which needs neither the
 * fingerprint nor the code, so the rescue copy is written by itself at each
 * change. Reading it needs the code, and only the code: lost fingerprint,
 * removed lock screen, new phone, it all comes back.
 */
object Rescue {
    private const val MAGIC = "WURS1"
    // No 0/O, 1/I/L: read aloud or copied by hand without mistakes.
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()
    private val json = Json { ignoreUnknownKeys = true }
    private val oaep = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)

    /** « KRAV-MOTU-… »: 6 groups of 4, about 119 bits. */
    fun newCode(): String {
        val rnd = SecureRandom()
        return (1..6).joinToString("-") { String(CharArray(4) { ALPHABET[rnd.nextInt(ALPHABET.length)] }) }
    }

    /** What the person typed, as made: capitals, groups of 4 (spaces, dashes and small letters don't matter). */
    fun normalize(typed: String): String =
        java.text.Normalizer.normalize(typed, java.text.Normalizer.Form.NFC) // « é » typed one way or the other: the same
            .uppercase().filter { it.isLetterOrDigit() }.chunked(4).joinToString("-")

    /** A code of one's own: 16 letters or digits at least (spaces and dashes don't count). */
    const val MIN_OWN = 16

    /** Long and varied enough to be a code (made by WuOS, or chosen): 16 letters or digits, 10 different at least. */
    fun acceptable(typed: String): Boolean {
        val c = normalize(typed).filter { it != '-' }
        return c.length >= MIN_OWN && c.toSet().size >= 10
    }

    /** Made by WuOS (24 of its letters). */
    fun looksLikeCode(typed: String) = normalize(typed).replace("-", "").let { c -> c.length == 24 && c.all { it in ALPHABET } }

    /** The pair, its private half sealed with the code. */
    class Keys(val public: String, val sealedPrivate: String)

    fun newKeys(code: String): Keys {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val sealed = Backup.seal(b64.encodeToString(pair.private.encoded), normalize(code).toCharArray())
        return Keys(b64.encodeToString(pair.public.encoded), sealed)
    }

    /** The private half, or null: wrong code. */
    fun privateKey(sealedPrivate: String, code: String): PrivateKey? {
        val der = Backup.open(sealedPrivate, normalize(code).toCharArray()) ?: return null
        return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(unb64.decode(der)))
    }

    private fun publicKey(public: String): PublicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(unb64.decode(public)))

    /** Sealed for the rescue key: a fresh AES key, itself sealed with RSA. */
    fun seal(public: String, plain: String): String {
        val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val data = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, aes, GCMParameterSpec(128, iv)) }.doFinal(plain.toByteArray())
        val wrapped = Cipher.getInstance(RSA).apply { init(Cipher.ENCRYPT_MODE, publicKey(public), oaep) }.doFinal(aes.encoded)
        return listOf("R1", b64.encodeToString(wrapped), b64.encodeToString(iv), b64.encodeToString(data)).joinToString(":")
    }

    fun open(key: PrivateKey, sealed: String): String {
        val p = sealed.split(":")
        require(p.size == 4 && p[0] == "R1")
        val aes = SecretKeySpec(Cipher.getInstance(RSA).apply { init(Cipher.DECRYPT_MODE, key, oaep) }.doFinal(unb64.decode(p[1])), "AES")
        return String(Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, aes, GCMParameterSpec(128, unb64.decode(p[2]))) }.doFinal(unb64.decode(p[3])))
    }

    // ---- the rescue file: the sealed private key, then all the logins sealed for the public one

    @Serializable
    private data class FileBody(val v: Int = 1, val public: String, val sealedPrivate: String, val data: String, val at: Long)

    /** One login inside the rescue copy (its password is in [secret], sealed for the rescue key). */
    @Serializable
    data class Item(val title: String, val site: String = "", val app: String = "", val username: String = "", val secret: String = "")

    @Serializable
    private data class Secret(val p: String = "", val n: String = "")

    fun sealSecret(public: String, password: String, note: String) = seal(public, json.encodeToString(Secret(password, note)))

    /** The whole copy, written by itself after every change. Names and sites are sealed too. */
    fun file(keys: Keys, items: List<Item>, at: Long): String =
        MAGIC + ":" + b64.encodeToString(json.encodeToString(FileBody(1, keys.public, keys.sealedPrivate, seal(keys.public, json.encodeToString(items)), at)).toByteArray())

    fun isFile(text: String) = text.trimStart().startsWith("$MAGIC:")

    /**
     * Everything in clear with the code; null: not a rescue copy, or the wrong code. [cache]: keys already
     * opened (several copies of the same key: the slow PBKDF2 only once).
     */
    fun read(text: String, code: String, cache: MutableMap<String, PrivateKey?> = HashMap()): List<Plain>? = runCatching {
        val body = json.decodeFromString<FileBody>(String(unb64.decode(text.trim().removePrefix("$MAGIC:"))))
        val key = (if (cache.containsKey(body.sealedPrivate)) cache[body.sealedPrivate] else privateKey(body.sealedPrivate, code).also { cache[body.sealedPrivate] = it })
            ?: return null
        json.decodeFromString<List<Item>>(open(key, body.data)).map { item ->
            val s = if (item.secret.isEmpty()) Secret() else json.decodeFromString<Secret>(open(key, item.secret))
            Plain(item.title, item.site, item.app, item.username, s.p, s.n)
        }
    }.getOrNull()

    /** The keys kept in a rescue copy (to go on with the same code after a restore). */
    fun keysOf(text: String): Keys? = runCatching {
        val body = json.decodeFromString<FileBody>(String(unb64.decode(text.trim().removePrefix("$MAGIC:"))))
        Keys(body.public, body.sealedPrivate)
    }.getOrNull()

    /** A short mark of a copy's key (in the mail's subject): copies of another code are never deleted. */
    fun mark(public: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(public.toByteArray()).take(4).joinToString("") { "%02X".format(it) }

    private const val RSA = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
}
