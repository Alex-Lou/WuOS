package app.wuos.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * What WuOS keeps of the MemoCat account, on the phone only: the token
 * (24 h) and this phone's device key, both encrypted with a key that never
 * leaves Android's Keystore. The password only if asked (« Retenir mon mot
 * de passe MemoCat »), with a key of its own that opens only while the phone
 * is unlocked (Android 9+). See [VaultProvider] and docs/famille.md §3.
 */
class Vault(context: Context) {
    private val prefs = context.getSharedPreferences("security", Context.MODE_PRIVATE)

    /** A Keystore key; [unlockedOnly]: usable only while the phone is unlocked (Android 9+). */
    private fun key(alias: String = ALIAS, unlockedOnly: Boolean = false): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .apply { if (unlockedOnly && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setUnlockedDeviceRequired(true) }
                .build(),
        )
        return gen.generateKey()
    }

    private fun seal(plain: String, key: SecretKey = key()): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val b64 = { b: ByteArray -> Base64.encodeToString(b, Base64.NO_WRAP) }
        return b64(cipher.iv) + ":" + b64(cipher.doFinal(plain.toByteArray()))
    }

    private fun open(sealed: String?, keyOf: () -> SecretKey = { key() }): String? = runCatching {
        val (iv, data) = sealed!!.split(":")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyOf(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)))
    }.getOrNull()

    /** The token, while it is still valid. */
    var token: String?
        get() {
            val until = Feed.instant(prefs.getString("expiresAt", null))
            if (until != null && until.isBefore(java.time.Instant.now())) return null
            return open(prefs.getString("token", null))
        }
        set(value) {
            prefs.edit().apply { if (value == null) remove("token").remove("expiresAt") else putString("token", seal(value)) }.apply()
        }

    var expiresAt: String?
        get() = prefs.getString("expiresAt", null)
        set(value) = prefs.edit().putString("expiresAt", value).apply()

    var username: String?
        get() = prefs.getString("username", null)
        set(value) = prefs.edit().putString("username", value).apply()

    /**
     * This phone's key for MemoCat's trusted devices: 32 random bytes, made
     * once and never again. If the one kept can't be read (the Keystore not
     * answering a moment), null: never a new one in its place, which MemoCat
     * would take for a new device.
     */
    val deviceKey: String?
        @Synchronized get() {
            val kept = prefs.getString("deviceKey", null)
            if (kept != null) return open(kept) ?: open(kept)
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val key = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            // Written at once (commit, not apply): two sign-ins can't make two keys.
            prefs.edit().putString("deviceKey", seal(key)).commit()
            return key
        }

    val deviceName get() = "WuOS · " + Build.MODEL

    // ---- « Retenir mon mot de passe MemoCat » (off unless switched on)

    private fun passwordKey() = key(PASSWORD_ALIAS, unlockedOnly = true)

    /** Switched off: the name and password kept are forgotten too. */
    var remember: Boolean
        get() = prefs.getBoolean("remember", false)
        set(value) {
            prefs.edit().putBoolean("remember", value).apply()
            if (!value) forgetLogin()
        }

    /** The name kept (shown in Réglages), or null. */
    val savedUsername: String? get() = prefs.getString("savedUsername", null)?.takeIf { remember }

    /** Name and password kept, or null (off, none, or the phone locked). */
    fun savedLogin(): Pair<String, String>? {
        if (!remember) return null
        val user = prefs.getString("savedUsername", null) ?: return null
        val password = open(prefs.getString("savedPassword", null)) { passwordKey() } ?: return null
        return user to password
    }

    /** Keeps them (replacing the old ones), only when switched on and neither is empty. */
    fun saveLogin(user: String, password: String): Boolean {
        if (!remember || user.isBlank() || password.isEmpty()) return false
        val sealed = runCatching { seal(password, passwordKey()) }.getOrNull() ?: return false
        prefs.edit().putString("savedUsername", user.trim()).putString("savedPassword", sealed).apply()
        return true
    }

    fun forgetLogin() {
        prefs.edit().remove("savedUsername").remove("savedPassword").apply()
    }

    private companion object {
        const val ALIAS = "wuos-memocat"
        const val PASSWORD_ALIAS = "wuos-memocat-password"
    }
}
