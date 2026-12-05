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
 * The mail accounts WuMail logs in with, on the phone only: for each, the
 * server, the address, and the password encrypted with a key that never
 * leaves Android's Keystore (its own key, not MemoCat's). One is shown at a
 * time ([active]); the others are a touch away, like Gmail's.
 */
class MailAccount(context: Context) {
    private val prefs = context.getSharedPreferences("mail", Context.MODE_PRIVATE)

    data class Login(val server: String, val email: String, val password: String)

    init { migrate() }

    /** The addresses kept, in the order they were added. */
    val emails: List<String> get() = prefs.getString(LIST, null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    /** The address shown; null when there is no account. */
    val active: String? get() = prefs.getString(ACTIVE, null)?.takeIf { a -> emails.any { it.equals(a, ignoreCase = true) } } ?: emails.firstOrNull()

    /** The account shown, ready to log in with; null when there is none (or its password cannot be read). */
    val login: Login? get() = active?.let { login(it) }

    /** One account's login; null when it is not kept. */
    fun login(email: String): Login? {
        val k = key(email)
        val shown = emails.firstOrNull { it.equals(email, ignoreCase = true) } ?: return null
        val server = prefs.getString("server:$k", null) ?: return null
        val password = open(prefs.getString("password:$k", null)) ?: return null
        return Login(server, shown, password)
    }

    /** Every account kept (the background looks for new mail in each). */
    fun all(): List<Login> = emails.mapNotNull { login(it) }

    /** Keeps [login] (a new account, or a new password for one kept) and shows it. */
    fun save(login: Login) {
        val k = key(login.email)
        prefs.edit()
            .putString(LIST, MailAccounts.added(emails, login.email).joinToString("\n"))
            .putString("server:$k", login.server).putString("password:$k", seal(login.password))
            .putString(ACTIVE, login.email).putString(LAST, login.email)
            .apply()
    }

    /** Shows [email] (one kept). */
    fun show(email: String) { prefs.edit().putString(ACTIVE, email).apply() }

    /** Forgets [email] and its password; the next account kept is shown, if any. Gives back that one. */
    fun remove(email: String): String? {
        val k = key(email)
        val left = MailAccounts.removed(emails, email)
        val next = MailAccounts.next(emails, email, active)
        prefs.edit().putString(LIST, left.joinToString("\n")).remove("server:$k").remove("password:$k")
            .apply { if (next == null) remove(ACTIVE) else putString(ACTIVE, next) }.apply()
        return next
    }

    /** The address last used, even logged out (to fill the form). */
    val lastEmail: String? get() = prefs.getString(LAST, null)

    /** Before several accounts: one, under « server », « email », « password ». Moved once, kept as it was. */
    private fun migrate() {
        if (prefs.contains(LIST)) return
        val server = prefs.getString("server", null)
        val email = prefs.getString("email", null)
        val password = prefs.getString("password", null)
        val e = prefs.edit()
        if (server != null && email != null && password != null) {
            val k = key(email)
            e.putString(LIST, email).putString("server:$k", server).putString("password:$k", password).putString(ACTIVE, email)
        } else e.putString(LIST, "")
        email?.let { e.putString(LAST, it) }
        e.remove("server").remove("email").remove("password").apply()
    }

    private fun key(email: String) = email.trim().lowercase()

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
        private const val LIST = "accounts"
        private const val ACTIVE = "active"
        private const val LAST = "last"

        /** Our own server, by default. */
        const val SERVER = "https://mail.memocat.fr"
    }
}

/** The list of accounts, without Android (MailAccountsTest). */
object MailAccounts {
    /** The admin's own address: ready in the list on the admin's phone, only its password to type. */
    const val ADMIN = "admin@memocat.fr"

    fun isAdmin(email: String?) = email.equals(ADMIN, ignoreCase = true)

    /** [list] with [email] at its end, once (case does not count). */
    fun added(list: List<String>, email: String) =
        if (list.any { it.equals(email, ignoreCase = true) }) list.map { if (it.equals(email, ignoreCase = true)) email else it } else list + email

    fun removed(list: List<String>, email: String) = list.filterNot { it.equals(email, ignoreCase = true) }

    /** Which account is shown once [email] is removed: the one shown if it stays, else the first left. */
    fun next(list: List<String>, email: String, active: String?): String? {
        val left = removed(list, email)
        return left.firstOrNull { it.equals(active, ignoreCase = true) } ?: left.firstOrNull()
    }

    /** What an account is called in the list: « Admin », « Perso » when it is the only other, else its name before the @. */
    fun name(email: String?, all: List<String>): String {
        if (email == null) return ""
        if (isAdmin(email)) return "Admin"
        if (all.count { !isAdmin(it) } <= 1) return "Perso"
        return email.substringBefore('@').replaceFirstChar { it.uppercaseChar() }
    }

    /** The letter in the account's bubble. */
    fun initial(email: String?) = email?.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
}
