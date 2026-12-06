package app.wuos.passwords

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import android.util.AtomicFile
import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.RandomAccessFile
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/** One login as kept: its password and note sealed ([Keychain.open] needs the fingerprint). */
@Serializable
data class Login(
    val id: String,
    val title: String,
    val site: String = "",
    val app: String = "",
    val username: String = "",
    val secret: String = "",
    val note: String = "",
    val updatedAt: Long = 0,
)

/**
 * WuOS's one password vault, on the phone only (never sent anywhere).
 *
 * Two keys, both in Android's Keystore (they never leave it):
 *  - the list (names, sites, user names) is sealed with an AES key that
 *    works only while the phone is unlocked;
 *  - each password and note is sealed for an RSA key whose private half
 *    opens only for 5 minutes after the fingerprint or the phone's code.
 *    Sealing needs only the public half: « Enregistrer » and the CSV import
 *    work without the fingerprint, reading never does.
 *
 * Shared by WuOS and its autofill service (another process): every change
 * reads, changes and writes the file under a lock on both sides.
 * A file that can't be read is never written over ([Unreadable]).
 */
class Keychain(context: Context) {
    private val ctx = context.applicationContext
    private val file = AtomicFile(File(ctx.filesDir, "passwords.wu"))
    private val lockFile = File(ctx.filesDir, "passwords.lock")
    private val json = Json { ignoreUnknownKeys = true }

    /** The fingerprint (or code) is needed first. */
    class Locked : Exception()

    /** The vault can't be read (key lost: Android's lock screen removed); nothing is written over it. */
    class Unreadable(cause: Throwable? = null) : Exception(cause)

    /** Android has a code, pattern or fingerprint: without one, no vault. */
    fun deviceSecure(): Boolean = ctx.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    // ---- the keys

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun indexKey(): SecretKey {
        (store().getKey(INDEX, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(INDEX, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .apply { if (Build.VERSION.SDK_INT >= 28) setUnlockedDeviceRequired(true) }
                .build(),
        )
        return gen.generateKey()
    }

    private fun ensureSecretKey() {
        if (store().containsAlias(SECRET)) return
        val spec = KeyGenParameterSpec.Builder(SECRET, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(2048)
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
            .setUserAuthenticationRequired(true)
            .apply {
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= 30) setUserAuthenticationParameters(UNLOCK_SECONDS, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
                else setUserAuthenticationValidityDurationSeconds(UNLOCK_SECONDS)
                // A new fingerprint added in Android must not lose every password.
                setInvalidatedByBiometricEnrollment(false)
                if (Build.VERSION.SDK_INT >= 28) setUnlockedDeviceRequired(true)
            }
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply { initialize(spec) }.generateKeyPair()
    }

    /** The public half, outside the Keystore (sealing then needs no fingerprint). */
    private fun publicKey(): PublicKey {
        ensureSecretKey()
        val cert = store().getCertificate(SECRET)
        return KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(cert.publicKey.encoded))
    }

    private val oaep = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)

    /** The private half, ready: throws [Locked] outside the 5 minutes, [Unreadable] if the key is gone. */
    private fun openingCipher(): Cipher {
        val key = store().getKey(SECRET, null) as? PrivateKey ?: throw Unreadable()
        val cipher = Cipher.getInstance(RSA)
        try {
            cipher.init(Cipher.DECRYPT_MODE, key, oaep)
        } catch (e: UserNotAuthenticatedException) {
            throw Locked()
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw Unreadable(e)
        }
        return cipher
    }

    /** True within the 5 minutes after the fingerprint (or when there is nothing yet to open). */
    fun isUnlocked(): Boolean = try {
        ensureSecretKey(); openingCipher(); true
    } catch (e: Locked) { false }

    // ---- sealing one password: a fresh AES key, itself sealed for the RSA key

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    fun seal(plain: String): String {
        if (plain.isEmpty()) return ""
        val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, aes) }
        val data = c.doFinal(plain.toByteArray())
        val wrapped = Cipher.getInstance(RSA).apply { init(Cipher.ENCRYPT_MODE, publicKey(), oaep) }.doFinal(aes.encoded)
        return listOf("1", b64(wrapped), b64(c.iv), b64(data)).joinToString(":")
    }

    private fun open(sealed: String, rsa: Cipher): String {
        if (sealed.isEmpty()) return ""
        val p = sealed.split(":")
        if (p.size != 4 || p[0] != "1") throw Unreadable()
        val aes = SecretKeySpec(rsa.doFinal(unb64(p[1])), "AES")
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, aes, GCMParameterSpec(128, unb64(p[2]))) }
        return String(c.doFinal(unb64(p[3])))
    }

    // ---- the list

    private fun <T> exclusive(block: () -> T): T = synchronized(LOCK) {
        RandomAccessFile(lockFile, "rw").use { raf -> raf.channel.lock().use { block() } }
    }

    private fun read(): List<Login> {
        if (!file.baseFile.exists()) return emptyList()
        try {
            val text = String(file.readFully())
            val (iv, data) = text.split(":")
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, indexKey(), GCMParameterSpec(128, unb64(iv)))
            return json.decodeFromString<List<Login>>(String(c.doFinal(unb64(data))))
        } catch (e: Exception) {
            throw Unreadable(e)
        }
    }

    private fun write(list: List<Login>) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, indexKey()) }
        val text = b64(c.iv) + ":" + b64(c.doFinal(json.encodeToString(list).toByteArray()))
        val out = file.startWrite()
        try {
            out.write(text.toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    /** The list, by name (no password in it). Throws [Unreadable]. */
    fun logins(): List<Login> = exclusive { read() }.sortedBy { it.title.lowercase() }

    private fun sameAccount(l: Login, p: Plain) =
        l.site.equals(p.site, true) && l.app == p.app && l.username.trim().equals(p.username.trim(), true)

    private fun sealed(p: Plain, id: String) = Login(
        id = id,
        title = p.title.trim().ifEmpty { p.site.ifEmpty { p.app.ifEmpty { p.username } } },
        site = Sites.host(p.site), app = p.app.trim(), username = p.username.trim(),
        secret = seal(p.password), note = seal(p.note), updatedAt = System.currentTimeMillis(),
    )

    /** Adds [p], or changes the login [id] (or the one of the same site and user name). */
    fun put(p: Plain, id: String? = null): Login = exclusive {
        val list = read().toMutableList()
        val at = list.indexOfFirst { if (id != null) it.id == id else sameAccount(it, p.copy(site = Sites.host(p.site))) }
        val login = sealed(p, if (at >= 0) list[at].id else UUID.randomUUID().toString())
        if (at >= 0) list[at] = login else list.add(login)
        write(list)
        login
    }

    fun delete(id: String) = exclusive { write(read().filterNot { it.id == id }) }

    /** Many at once (CSV, backup): a login already here for the same site and name gets the new password. */
    fun merge(items: List<Plain>): Int = exclusive {
        val list = read().toMutableList()
        items.forEach { p0 ->
            val p = p0.copy(site = Sites.host(p0.site))
            val at = list.indexOfFirst { sameAccount(it, p) }
            if (at >= 0) list[at] = sealed(p, list[at].id) else list.add(sealed(p, UUID.randomUUID().toString()))
        }
        write(list)
        items.size
    }

    /** The login in clear. Throws [Locked] outside the 5 minutes. */
    fun reveal(l: Login): Plain {
        val rsa = openingCipher()
        return Plain(l.title, l.site, l.app, l.username, open(l.secret, rsa), open(l.note, rsa))
    }

    /** Everything in clear, for the backup. Throws [Locked]. */
    fun all(): List<Plain> = logins().let { list -> val rsa = openingCipher(); list.map { Plain(it.title, it.site, it.app, it.username, open(it.secret, rsa), open(it.note, rsa)) } }

    companion object {
        private const val INDEX = "wuos-passwords-index"
        private const val SECRET = "wuos-passwords-secret"
        private const val RSA = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
        const val UNLOCK_SECONDS = 300
        private val LOCK = Any()
    }
}
