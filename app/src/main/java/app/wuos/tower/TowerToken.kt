package app.wuos.tower

import android.app.KeyguardManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.wuos.backup.PcPassword
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The GitHub token of « Tour de contrôle », pasted once: encrypted with an
 * AES-256-GCM key of Android's Keystore (made inside it, never leaves it), the
 * result in WuOS's private settings, as [PcPassword] keeps the backup password
 * (same stored form). Only with a lock screen; never logged, never shown again.
 * The screen itself opens behind the fingerprint or the phone's code.
 */
object TowerToken {
    private const val VAULT = "AndroidKeyStore"
    private const val ALIAS = "wuos_tower_token"
    private const val PREFS = "tower"
    private const val BLOB = "token"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun store() = KeyStore.getInstance(VAULT).apply { load(null) }

    private fun key(): SecretKey? = runCatching { store().getKey(ALIAS, null) as? SecretKey }.getOrNull()

    fun secure(context: Context) = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /** A token is kept (it may still fail to open, e.g. the lock screen was removed: then [load] forgets it). */
    fun kept(context: Context) = prefs(context).contains(BLOB)

    /** Keeps [token]. False: no lock screen, or the Keystore refused; nothing is kept then. */
    fun save(context: Context, token: String): Boolean {
        if (!secure(context)) return false
        val plain = token.toByteArray(Charsets.UTF_8)
        try {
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
                val blob = PcPassword.pack(cipher.iv, cipher.doFinal(plain))
                prefs(context).edit().putString(BLOB, Base64.getEncoder().encodeToString(blob)).commit()
            }.getOrDefault(false)
        } finally {
            plain.fill(0)
        }
    }

    /** The token, or null: none kept, or it no longer opens (then forgotten, to be pasted again). */
    fun load(context: Context): String? {
        val stored = prefs(context).getString(BLOB, null) ?: return null
        val token = runCatching {
            val (iv, sealed) = PcPassword.unpack(Base64.getDecoder().decode(stored)) ?: return@runCatching null
            val key = key() ?: return@runCatching null
            if (!secure(context)) return@runCatching null
            val plain = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }.doFinal(sealed)
            try { String(plain, Charsets.UTF_8) } finally { plain.fill(0) }
        }.getOrNull()
        if (token == null) forget(context)
        return token
    }

    /** « Oublier le jeton »: the token and its key deleted. */
    fun forget(context: Context) {
        prefs(context).edit().remove(BLOB).commit()
        runCatching { store().deleteEntry(ALIAS) }
    }
}
