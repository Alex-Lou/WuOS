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
    /** The same password and note, sealed for the « code de secours » ([Rescue]); "" until it is set up. */
    val rescue: String = "",
)

/** The rescue key on this phone: its public half, its private half sealed with the code, the code sealed with the Keystore. */
@Serializable
data class RescueConfig(val public: String, val sealedPrivate: String, val code: String, val noted: Boolean = false)

/** One login of an import, against the vault: not there, there already, or there with another password. */
enum class Fresh { NEW, SAME, CHANGED }

/** How safe the passwords are, in a sentence for the person ([Keychain.health]). */
data class Health(val ready: Boolean, val noted: Boolean, val lastCopy: Long?, val missing: Int)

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
    private val rescueConf = AtomicFile(File(ctx.filesDir, "rescue.json"))
    private val rescueDir = File(ctx.filesDir, "rescue")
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
        atomic(file, b64(c.iv) + ":" + b64(c.doFinal(json.encodeToString(list).toByteArray())))
        // The rescue copy follows every change; if it fails, the save stands (Health tells it).
        runCatching { writeRescue(list) }
    }

    private fun atomic(f: AtomicFile, text: String) {
        val out = f.startWrite()
        try {
            out.write(text.toByteArray())
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
    }

    // ---- the safety net (« code de secours »): see [Rescue]

    fun rescue(): RescueConfig? =
        if (!rescueConf.baseFile.exists()) null else runCatching { json.decodeFromString<RescueConfig>(String(rescueConf.readFully())) }.getOrNull()

    private fun saveRescue(c: RescueConfig) = atomic(rescueConf, json.encodeToString(c))

    /** The copy of today, and those of the two days before (« copy.wurs », « copy-1 », « copy-2 »). */
    fun copies(): List<File> = listOf("copy.wurs", "copy-1.wurs", "copy-2.wurs").map { File(rescueDir, it) }.filter { it.exists() }

    private fun writeRescue(list: List<Login>) {
        val c = rescue() ?: return
        rescueDir.mkdirs()
        val now = System.currentTimeMillis()
        val current = File(rescueDir, "copy.wurs")
        if (current.exists() && current.lastModified() / DAY != now / DAY) {
            File(rescueDir, "copy-1.wurs").takeIf { it.exists() }?.renameTo(File(rescueDir, "copy-2.wurs"))
            current.renameTo(File(rescueDir, "copy-1.wurs"))
        }
        val items = list.map { Rescue.Item(it.title, it.site, it.app, it.username, it.rescue) }
        atomic(AtomicFile(current), Rescue.file(Rescue.Keys(c.public, c.sealedPrivate), items, now))
    }

    /**
     * The first time: a new code, its keys, every login sealed for them. Returns the code (shown once,
     * then kept sealed: « Voir le code de secours » after the fingerprint). Throws [Locked].
     */
    fun setUpRescue(): String = exclusive {
        rescue()?.let { return@exclusive open(it.code, openingCipher()) }
        val rsa = openingCipher()
        val list = read()
        val code = Rescue.newCode()
        val keys = Rescue.newKeys(code)
        saveRescue(RescueConfig(keys.public, keys.sealedPrivate, seal(code)))
        write(list.map { it.copy(rescue = Rescue.sealSecret(keys.public, open(it.secret, rsa), open(it.note, rsa))) })
        code
    }

    /** Logins kept before the code existed get their rescue seal (needs the unlock). Returns how many. */
    fun completeRescue(): Int = exclusive {
        val c = rescue() ?: return@exclusive 0
        val list = read()
        if (list.none { it.rescue.isEmpty() }) return@exclusive 0
        val rsa = openingCipher()
        write(list.map { if (it.rescue.isNotEmpty()) it else it.copy(rescue = Rescue.sealSecret(c.public, open(it.secret, rsa), open(it.note, rsa))) })
        list.count { it.rescue.isEmpty() }
    }

    /** The code, to see it again. Throws [Locked]. */
    fun rescueCode(): String? = rescue()?.let { open(it.code, openingCipher()) }

    fun markNoted() = exclusive { rescue()?.let { saveRescue(it.copy(noted = true)) } }

    /** Throws [Unreadable]. */
    fun health(): Health {
        val c = rescue()
        val list = logins()
        return Health(c != null, c?.noted == true, copies().firstOrNull()?.lastModified(), if (c == null) list.size else list.count { it.rescue.isEmpty() })
    }

    /**
     * Everything back from a rescue copy and its code (this phone's own copy, or one from elsewhere).
     * A vault that can't be read any more is put aside (never deleted) and a new one started.
     * Returns how many, or null for a wrong code.
     */
    fun restore(text: String, code: String): Int? {
        val items = Rescue.read(text, code) ?: return null
        val keys = Rescue.keysOf(text) ?: return null
        return exclusive {
            var lost = false
            val list = try { read().toMutableList() } catch (e: Unreadable) { startOver(); lost = true; mutableListOf() }
            // This phone's code stays if it has one and its vault was fine; else the copy's code (just typed) is taken.
            if (lost || rescue() == null) saveRescue(RescueConfig(keys.public, keys.sealedPrivate, seal(Rescue.normalize(code)), noted = true))
            mergeInto(list, items)
            write(list)
            items.size
        }
    }

    /** The old vault set aside (« passwords.wu.broken-… », kept), its keys forgotten, an empty one ready. */
    private fun startOver() {
        val base = file.baseFile
        if (base.exists()) base.renameTo(File(ctx.filesDir, "passwords.wu.broken-" + System.currentTimeMillis()))
        val ks = store()
        listOf(INDEX, SECRET).forEach { runCatching { ks.deleteEntry(it) } }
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
        rescue = rescue()?.let { Rescue.sealSecret(it.public, p.password, p.note) } ?: "",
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
        mergeInto(list, items)
        write(list)
        items.size
    }

    private fun mergeInto(list: MutableList<Login>, items: List<Plain>) = items.forEach { p0 ->
        val p = p0.copy(site = Sites.host(p0.site))
        val at = list.indexOfFirst { sameAccount(it, p) }
        if (at >= 0) list[at] = sealed(p, list[at].id) else list.add(sealed(p, UUID.randomUUID().toString()))
    }

    /** The login in clear. Throws [Locked] outside the 5 minutes. */
    fun reveal(l: Login): Plain {
        val rsa = openingCipher()
        return Plain(l.title, l.site, l.app, l.username, open(l.secret, rsa), open(l.note, rsa))
    }

    /** What an import would bring, each login against the vault: new, already here, or another password. Throws [Locked]. */
    fun compare(items: List<Plain>): List<Pair<Plain, Fresh>> {
        val mine = all().map { it.copy(site = Sites.host(it.site)) }
        return items.map { p0 ->
            val p = p0.copy(site = Sites.host(p0.site))
            val same = mine.firstOrNull { it.site.equals(p.site, true) && it.app == p.app && it.username.trim().equals(p.username.trim(), true) }
            p to when {
                same == null -> Fresh.NEW
                same.password == p.password -> Fresh.SAME
                else -> Fresh.CHANGED
            }
        }
    }

    /** Everything in clear, for the backup. Throws [Locked]. */
    fun all(): List<Plain> = logins().let { list -> val rsa = openingCipher(); list.map { Plain(it.title, it.site, it.app, it.username, open(it.secret, rsa), open(it.note, rsa)) } }

    companion object {
        private const val INDEX = "wuos-passwords-index"
        private const val SECRET = "wuos-passwords-secret"
        private const val RSA = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
        const val UNLOCK_SECONDS = 300
        private val LOCK = Any()
        private const val DAY = 24L * 3600 * 1000
    }
}
