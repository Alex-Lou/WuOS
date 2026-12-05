package app.wuos.mail

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The mail account WuMail logs in with, on the phone only: the server, the
 * address, and the password encrypted with a key that never leaves
 * Android's Keystore (its own key, not MemoCat's).
 */
class MailAccount(context: Context) {
    private val prefs = context.getSharedPreferences("mail", Context.MODE_PRIVATE)

    data class Login(val server: String, val email: String, val password: String)

    var login: Login?
        get() {
            val server = prefs.getString("server", null) ?: return null
            val email = prefs.getString("email", null) ?: return null
            val password = open(prefs.getString("password", null)) ?: return null
            return Login(server, email, password)
        }
        set(value) {
            prefs.edit().apply {
                if (value == null) remove("server").remove("email").remove("password")
                else putString("server", value.server).putString("email", value.email).putString("password", seal(value.password))
            }.apply()
        }

    /** The address last used, even logged out (to fill the form). */
    val lastEmail: String? get() = prefs.getString("email", null)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    private fun seal(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val b64 = { b: ByteArray -> Base64.encodeToString(b, Base64.NO_WRAP) }
        return b64(cipher.iv) + ":" + b64(cipher.doFinal(plain.toByteArray()))
    }

    private fun open(sealed: String?): String? = runCatching {
        val (iv, data) = sealed!!.split(":")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)))
    }.getOrNull()

    companion object {
        private const val ALIAS = "wuos-mail"

        /** Our own server, by default. */
        const val SERVER = "https://mail.memocat.fr"
    }
}
