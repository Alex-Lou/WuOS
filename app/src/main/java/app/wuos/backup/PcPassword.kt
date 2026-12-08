package app.wuos.backup

import android.app.KeyguardManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The backup password kept for the nightly backups, so it is not asked each
 * night: encrypted with an AES-256-GCM key of Android's Keystore (made inside
 * it, never leaves it), the result in WuOS's private settings. Only when the
 * phone has a lock screen: removed, the key and the password are deleted and
 * the person is asked again. Never logged, never shown.
 *
 * The key can't ask for the fingerprint (the backup runs while the phone
 * sleeps), so it guards against the file being copied off the phone, not
 * against the phone unlocked in someone's hands: the restore always asks.
 */
object PcPassword {
    private const val VAULT = "AndroidKeyStore"
    private const val ALIAS = "wuos_pc_backup"
    private const val PREFS = "pcbackup"
    private const val BLOB = "pw"

    /** Where the kept password stands. */
    enum class State { None, Ready, Lost }

    /** Pure: [stored] a password is kept, [keyThere] the Keystore still has its key, [secure] a lock screen. */
    fun state(stored: Boolean, keyThere: Boolean, secure: Boolean): State = when {
        !stored -> State.None
        !secure || !keyThere -> State.Lost
        else -> State.Ready
    }

    // ---- the stored form (pure): version 1 · IV (12) · ciphertext with its tag

    fun pack(iv: ByteArray, sealed: ByteArray): ByteArray {
        require(iv.size == 12)
        return byteArrayOf(1) + iv + sealed
    }

    /** (IV, ciphertext), or null when it isn't ours. */
    fun unpack(blob: ByteArray): Pair<ByteArray, ByteArray>? {
        if (blob.size < 1 + 12 + 16 || blob[0].toInt() != 1) return null
        return blob.copyOfRange(1, 13) to blob.copyOfRange(13, blob.size)
    }

    /** UTF-8 bytes of [chars], without a String left behind (the caller wipes both). */
    fun bytesOf(chars: CharArray): ByteArray {
        val buf = Charsets.UTF_8.encode(CharBuffer.wrap(chars))
        val out = ByteArray(buf.remaining()).also { buf.get(it) }
        if (buf.hasArray()) buf.array().fill(0)
        return out
    }

    fun charsOf(bytes: ByteArray): CharArray {
        val buf = Charsets.UTF_8.decode(ByteBuffer.wrap(bytes))
        val out = CharArray(buf.remaining()).also { buf.get(it) }
        if (buf.hasArray()) buf.array().fill(' ')
        return out
    }

    // ---- on the phone

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun secure(context: Context) = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    private fun store() = KeyStore.getInstance(VAULT).apply { load(null) }

    private fun key(): SecretKey? = runCatching { store().getKey(ALIAS, null) as? SecretKey }.getOrNull()

    /** The state now; a password left without its lock screen (or its key) is deleted here. */
    fun state(context: Context): State {
        val s = state(prefs(context).contains(BLOB), key() != null, secure(context))
        if (s == State.Lost) forget(context, keepLost = true)
        return s
    }

    /** Was a kept password deleted because the lock screen went? (said once in Réglages) */
    fun wasLost(context: Context) = prefs(context).getBoolean("lost", false)

    /**
     * Keeps [password] (wiped after). False: no lock screen, or the Keystore refused;
     * nothing is kept then.
     */
    fun save(context: Context, password: CharArray): Boolean {
        val plain = bytesOf(password)
        password.fill(' ')
        try {
            if (!secure(context)) return false
            return runCatching {
                runCatching { store().deleteEntry(ALIAS) }
                val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, VAULT).apply {
                    init(
                        KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setKeySize(256)
                            .build(),
                    )
                }.generateKey()
                val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
                val blob = pack(cipher.iv, cipher.doFinal(plain))
                prefs(context).edit().putString(BLOB, Base64.getEncoder().encodeToString(blob)).putBoolean("lost", false).commit()
            }.getOrDefault(false)
        } finally {
            plain.fill(0)
        }
    }

    /** The kept password (the caller wipes it), or null: none, or lost (then deleted). */
    fun load(context: Context): CharArray? {
        if (state(context) != State.Ready) return null
        val blob = runCatching { Base64.getDecoder().decode(prefs(context).getString(BLOB, null)) }.getOrNull() ?: return null
        val (iv, sealed) = unpack(blob) ?: return null
        val key = key() ?: return null
        return runCatching {
            val plain = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }.doFinal(sealed)
            try { charsOf(plain) } finally { plain.fill(0) }
        }.getOrNull()
    }

    /** Deletes the kept password and its key. [keepLost]: remember it went by itself (to say so). */
    fun forget(context: Context, keepLost: Boolean = false) {
        prefs(context).edit().remove(BLOB).putBoolean("lost", keepLost).commit()
        runCatching { store().deleteEntry(ALIAS) }
    }
}
