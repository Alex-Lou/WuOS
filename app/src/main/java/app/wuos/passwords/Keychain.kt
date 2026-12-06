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
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.RandomAccessFile
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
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
 *    Sealing needs only the public half: « Enregistrer » and the imports
 *    work without the fingerprint, reading never does.
 * Each password is also sealed for the « code de secours » ([Rescue]).
 *
 * Shared by WuOS and its autofill service (another process): everything is
 * read and written under one lock on both sides. Never lost:
 *  - only a real loss of key makes the vault [Unreadable]; a passing error is [Busy] (try again);
 *  - keys are never deleted: a restore after a loss starts a new generation of keys beside the old ones,
 *    and the old file is kept (« passwords.wu.broken-… »);
 *  - a key missing while the vault exists is never made again in silence.
 */
class Keychain(context: Context) {
    private val ctx = context.applicationContext
    private val file = AtomicFile(File(ctx.filesDir, "passwords.wu"))
    private val lockFile = File(ctx.filesDir, "passwords.lock")
    private val genFile = AtomicFile(File(ctx.filesDir, "passwords.gen"))
    private val rescueConf = AtomicFile(File(ctx.filesDir, "rescue.json"))
    private val rescueDir = File(ctx.filesDir, "rescue")
    private val json = Json { ignoreUnknownKeys = true }

    /** The fingerprint (or code) is needed first. */
    class Locked : Exception()

    /** The vault can't be read any more (its key is gone: lock screen removed…); the code de secours brings it back. */
    class Unreadable(cause: Throwable? = null) : Exception(cause)

    /** Something passing (the other process busy, the Keystore not answering): nothing changed, try again. */
    class Busy(cause: Throwable? = null) : Exception(cause)

    /** Android has a code, pattern or fingerprint: without one, no vault. */
    fun deviceSecure(): Boolean = ctx.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    // ---- the keys (one generation at a time; 0 keeps the first names)

    private fun generation(): Int = try {
        String(genFile.readFully()).trim().toInt()
    } catch (e: FileNotFoundException) {
        0
    } catch (e: Exception) {
        throw Busy(e) // never « 0 » by mistake: that would point at old keys
    }

    private fun alias(base: String) = generation().let { if (it == 0) base else "$base-$it" }

    private fun store() = try {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    } catch (e: Exception) { throw Busy(e) }

    /** The vault was written with the keys of this generation: a missing key then means it is lost, never « make one ». */
    private fun vaultExists() = file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()

    private fun indexKey(): SecretKey {
        val name = alias(INDEX)
        (store().getKey(name, null) as? SecretKey)?.let { return it }
        if (vaultExists()) throw Unreadable()
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .apply { if (Build.VERSION.SDK_INT >= 28) setUnlockedDeviceRequired(true) }
                .build(),
        )
        return gen.generateKey()
    }

    private fun ensureSecretKey() {
        val name = alias(SECRET)
        if (store().containsAlias(name)) return
        if (vaultExists() && read().any { it.secret.isNotEmpty() }) throw Unreadable()
        val spec = KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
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
        val cert = store().getCertificate(alias(SECRET)) ?: throw Unreadable()
        return KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(cert.publicKey.encoded))
    }

    private val oaep = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)

    /** The private half, ready: throws [Locked] outside the 5 minutes, [Unreadable] if the key is gone. */
    private fun openingCipher(): Cipher {
        ensureSecretKey()
        val key = store().getKey(alias(SECRET), null) as? PrivateKey ?: throw Unreadable()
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

    /** True within the 5 minutes after the fingerprint. Slow the first time (makes the key): not on the main thread. */
    fun isUnlocked(): Boolean = try {
        exclusive { openingCipher() }; true
    } catch (e: Locked) { false }

    // ---- sealing one password: a fresh AES key, itself sealed for the RSA key

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    private fun seal(plain: String): String {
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
        try {
            val aes = SecretKeySpec(rsa.doFinal(unb64(p[1])), "AES")
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, aes, GCMParameterSpec(128, unb64(p[2]))) }
            return String(c.doFinal(unb64(p[3])))
        } catch (e: BadPaddingException) {
            throw Unreadable(e) // sealed for another key: the code de secours brings it back
        }
    }

    // ---- one lock for both processes

    /**
     * [block] alone on the vault, in this process (synchronized) and against the other one (file lock).
     * Waits at most [waitMs], then [Busy]. Never nested (the file lock isn't reentrant): only public functions take it.
     */
    private fun <T> exclusive(waitMs: Long = 10_000, block: () -> T): T = synchronized(LOCK) {
        RandomAccessFile(lockFile, "rw").use { raf ->
            val until = System.currentTimeMillis() + waitMs
            var lock = raf.channel.tryLock()
            while (lock == null) {
                if (System.currentTimeMillis() > until) throw Busy()
                Thread.sleep(40)
                lock = raf.channel.tryLock()
            }
            lock.use { block() }
        }
    }

    // ---- the list

    private fun read(): List<Login> {
        val text = try {
            String(file.readFully()) // also brings back the « .bak » of a write cut short
        } catch (e: FileNotFoundException) {
            return emptyList()
        } catch (e: IOException) {
            throw Busy(e)
        }
        try {
            val (iv, data) = text.split(":").also { require(it.size == 2) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, indexKey(), GCMParameterSpec(128, unb64(iv)))
            return json.decodeFromString<List<Login>>(String(c.doFinal(unb64(data))))
        } catch (e: AEADBadTagException) {
            throw Unreadable(e)
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw Unreadable(e)
        } catch (e: SerializationException) {
            throw Unreadable(e)
        } catch (e: IllegalArgumentException) {
            throw Unreadable(e)
        } catch (e: Unreadable) {
            throw e
        } catch (e: Busy) {
            throw e
        } catch (e: Exception) {
            throw Busy(e)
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

    /** The list, by name (no password in it). Throws [Unreadable] or [Busy]. */
    fun logins(waitMs: Long = 10_000): List<Login> = exclusive(waitMs) { read() }.sortedBy { it.title.lowercase() }

    // ---- the safety net (« code de secours »): see [Rescue]

    private fun rescueNow(): RescueConfig? =
        try { json.decodeFromString<RescueConfig>(String(rescueConf.readFully())) } catch (e: Exception) { null }

    fun rescue(): RescueConfig? = exclusive { rescueNow() }

    private fun saveRescue(c: RescueConfig) = atomic(rescueConf, json.encodeToString(c))

    private fun copyFiles() = listOf("copy.wurs", "copy-1.wurs", "copy-2.wurs").map { File(rescueDir, it) }.filter { it.exists() }

    /** The rescue copies of this phone (today's, then the two days before), read whole, newest first. */
    fun copies(): List<Pair<String, Long>> = exclusive { copyFiles().mapNotNull { f -> runCatching { f.readText() to f.lastModified() }.getOrNull() } }

    private fun writeRescue(list: List<Login>) {
        val c = rescueNow() ?: return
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
     * The first time: a code (made, or [own]), its keys, every login sealed for them. Returns the code
     * (shown, then kept sealed: « Voir le code de secours » after the fingerprint). Throws [Locked].
     */
    fun setUpRescue(own: String? = null): String {
        rescueCode()?.let { return it }
        // The slow part (key pair, PBKDF2) before taking the lock: the autofill never waits for it.
        val code = own?.takeIf { Rescue.acceptable(it) }?.let { Rescue.normalize(it) } ?: Rescue.newCode()
        val keys = Rescue.newKeys(code)
        return exclusive {
            rescueNow()?.let { return@exclusive open(it.code, openingCipher()) }
            val rsa = openingCipher()
            val list = read()
            saveRescue(RescueConfig(keys.public, keys.sealedPrivate, seal(code)))
            write(list.map { it.copy(rescue = Rescue.sealSecret(keys.public, open(it.secret, rsa), open(it.note, rsa))) })
            code
        }
    }

    /** Logins kept before the code existed get their rescue seal (needs the unlock). Returns how many. */
    fun completeRescue(): Int = exclusive {
        val c = rescueNow() ?: return@exclusive 0
        val list = read()
        val missing = list.count { it.rescue.isEmpty() }
        if (missing == 0) return@exclusive 0
        val rsa = openingCipher()
        write(list.map { if (it.rescue.isNotEmpty()) it else it.copy(rescue = Rescue.sealSecret(c.public, open(it.secret, rsa), open(it.note, rsa))) })
        missing
    }

    /** The code, to see it again; null before it is set up. Throws [Locked]. */
    fun rescueCode(): String? = exclusive { rescueNow()?.let { open(it.code, openingCipher()) } }

    fun markNoted() = exclusive { rescueNow()?.let { saveRescue(it.copy(noted = true)) } }

    /** Throws [Unreadable] or [Busy]. */
    fun health(): Health = exclusive {
        val c = rescueNow()
        val list = read()
        Health(c != null, c?.noted == true, copyFiles().firstOrNull()?.lastModified(), if (c == null) list.size else list.count { it.rescue.isEmpty() })
    }

    /**
     * Everything back with the code, from the first of [texts] (rescue copies: this phone's, the mailbox's…)
     * that it opens. Logins already here stay as they are; the others are added. A vault whose key is lost
     * is set aside, never deleted, and a new generation of keys started. Returns how many came back, or
     * null when the code opens none of the copies.
     */
    fun restore(texts: List<String>, code: String): Int? {
        val cache = HashMap<String, PrivateKey?>()
        val (text, items) = texts.firstNotNullOfOrNull { t -> Rescue.read(t, code, cache)?.let { t to it } } ?: return null
        val keys = Rescue.keysOf(text) ?: return null
        return exclusive {
            var lost = false
            val list = try { read().toMutableList() } catch (e: Unreadable) { startOver(); lost = true; mutableListOf() }
            // The list opens but the passwords' key is lost: the same, a new start (the copy holds everything).
            if (!lost && !secretKeyOk()) { startOver(); lost = true; list.clear() }
            // This phone's code stays if it has one and its vault was fine; else the copy's code (just typed) is taken.
            if (lost || rescueNow() == null) saveRescue(RescueConfig(keys.public, keys.sealedPrivate, seal(Rescue.normalize(code)), noted = true))
            val n = mergeInto(list, items, replace = false)
            write(list)
            n
        }
    }

    /** The lost vault set aside (kept), a new generation of keys for a new one. Old keys are never deleted. */
    private fun startOver() {
        val gen = generation()
        // First the new generation, past every one ever made (never one whose keys still exist), written down;
        // only then the old vault set aside. Anything failing before: nothing moved.
        val used = store().aliases().toList().mapNotNull { a -> listOf(INDEX, SECRET).firstNotNullOfOrNull { b -> a.removePrefix("$b-").takeIf { a.startsWith("$b-") }?.toIntOrNull() } }
        atomic(genFile, (maxOf(gen, used.maxOrNull() ?: 0) + 1).toString())
        listOf(file.baseFile, File(file.baseFile.path + ".bak")).filter { it.exists() }
            .forEach { it.renameTo(File(ctx.filesDir, it.name + ".broken-$gen-" + System.currentTimeMillis())) }
    }

    /** The password key usable (unlocked or not)? Throws [Unreadable] when it is lost. */
    private fun secretKeyOk(): Boolean = try { openingCipher(); true } catch (e: Locked) { true } catch (e: Unreadable) { false }

    /** Throws [Unreadable] when the passwords' key is lost (even if the list still opens). */
    fun checkKeys() = exclusive { if (!secretKeyOk()) throw Unreadable() }

    // ---- logins

    /**
     * The account a login is for: its site or app and user name; without a user name, its site or app and
     * its name. Null when there is nothing to tell it apart (never « the same » as another empty one).
     */
    private fun keyOf(site: String, app: String, username: String, title: String): Triple<String, String, String>? {
        val u = username.trim().lowercase()
        val s = Sites.host(site)
        val t = title.trim().lowercase()
        return when {
            u.isNotEmpty() && (s.isNotEmpty() || app.isNotBlank()) -> Triple(s, app.trim(), u)
            t.isNotEmpty() -> Triple(s, app.trim(), "#$t")
            else -> null
        }
    }

    private fun keyOf(l: Login) = keyOf(l.site, l.app, l.username, l.title)
    private fun keyOf(p: Plain) = keyOf(p.site, p.app, p.username, p.title.trim().ifEmpty { Sites.host(p.site).ifEmpty { p.app.ifEmpty { p.username } } })

    private fun sealed(p: Plain, id: String, rescue: RescueConfig?) = Login(
        id = id,
        title = p.title.trim().ifEmpty { Sites.host(p.site).ifEmpty { p.app.ifEmpty { p.username } } },
        site = Sites.host(p.site), app = p.app.trim(), username = p.username.trim(),
        secret = seal(p.password), note = seal(p.note), updatedAt = System.currentTimeMillis(),
        rescue = rescue?.let { Rescue.sealSecret(it.public, p.password, p.note) } ?: "",
    )

    /**
     * Changes the login [id], or adds [p]. Without an id, the login of the same site, app and user name
     * gets the new password (« Enregistrer » after a sign-in); one without a user name is always added.
     */
    fun put(p: Plain, id: String? = null, waitMs: Long = 10_000): Login = exclusive(waitMs) {
        val list = read().toMutableList()
        // Without an id: only an account with a user name is « the same » (two of one app without one never replace each other).
        val key = if (p.username.isBlank()) null else keyOf(p)
        val at = if (id != null) list.indexOfFirst { it.id == id } else if (key == null) -1 else list.indexOfFirst { keyOf(it) == key }
        val login = sealed(p, if (at >= 0) list[at].id else UUID.randomUUID().toString(), rescueNow())
        if (at >= 0) list[at] = login else list.add(login)
        write(list)
        login
    }

    /** A new login, always added (the editor's « Nouveau »). */
    fun add(p: Plain): Login = exclusive {
        val list = read().toMutableList()
        val login = sealed(p, UUID.randomUUID().toString(), rescueNow())
        list.add(login)
        write(list)
        login
    }

    fun delete(id: String) = exclusive { write(read().filterNot { it.id == id }) }

    /**
     * Many at once. [replace]: those of an account already here get the password brought (an import the
     * person ticked); else they stay as they are (a backup: maybe older).
     */
    fun merge(items: List<Plain>, replace: Boolean = true): Int = exclusive {
        val list = read().toMutableList()
        val n = mergeInto(list, items, replace)
        write(list)
        n
    }

    /** Adds [items]; one of an account already here replaces it only if [replace]. Returns how many were added or replaced. */
    private fun mergeInto(list: MutableList<Login>, items: List<Plain>, replace: Boolean): Int {
        val rescue = rescueNow()
        var n = 0
        items.forEach { p ->
            val key = keyOf(p)
            val at = if (key == null) -1 else list.indexOfFirst { keyOf(it) == key }
            when {
                at < 0 -> { list.add(sealed(p, UUID.randomUUID().toString(), rescue)); n++ }
                replace -> { list[at] = sealed(p, list[at].id, rescue); n++ }
            }
        }
        return n
    }

    /** The login in clear. Throws [Locked] outside the 5 minutes. */
    fun reveal(l: Login): Plain = exclusive {
        val rsa = openingCipher()
        Plain(l.title, l.site, l.app, l.username, open(l.secret, rsa), open(l.note, rsa))
    }

    /** The login [id] in clear, read now (the autofill: never from a list kept). Throws [Locked]. */
    fun reveal(id: String, waitMs: Long): Pair<Login, Plain>? = exclusive(waitMs) {
        val l = read().firstOrNull { it.id == id } ?: return@exclusive null
        val rsa = openingCipher()
        l to Plain(l.title, l.site, l.app, l.username, open(l.secret, rsa), open(l.note, rsa))
    }

    /** What an import would bring, each login against the vault: new, already here, or another password. Throws [Locked]. */
    fun compare(items: List<Plain>): List<Pair<Plain, Fresh>> {
        val mine = all()
        return items.map { p0 ->
            val p = p0.copy(site = Sites.host(p0.site))
            val key = keyOf(p)
            val same = if (key != null) mine.firstOrNull { keyOf(it) == key }
            else mine.firstOrNull { it.site.equals(p.site, true) && it.app == p.app && it.password == p.password }
            p to when {
                same == null -> Fresh.NEW
                same.password == p.password -> Fresh.SAME
                else -> Fresh.CHANGED
            }
        }
    }

    /** Everything in clear, for the backup and the import's comparison. Throws [Locked]. */
    fun all(): List<Plain> = exclusive {
        val list = read()
        val rsa = openingCipher()
        list.map { Plain(it.title, it.site, it.app, it.username, open(it.secret, rsa), open(it.note, rsa)) }
    }

    companion object {
        private const val INDEX = "wuos-passwords-index"
        private const val SECRET = "wuos-passwords-secret"
        private const val RSA = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
        const val UNLOCK_SECONDS = 300
        private val LOCK = Any()
        private const val DAY = 24L * 3600 * 1000
    }
}
