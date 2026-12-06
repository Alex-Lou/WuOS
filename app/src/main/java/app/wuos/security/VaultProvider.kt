package app.wuos.security

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import java.security.MessageDigest

/**
 * MemoCat's name and password, kept by WuOS for MemoCat, MemoChat and Mojilab only
 * (docs/famille.md §3), and only when « Retenir mon mot de passe MemoCat » is on.
 *   query content://app.wuos.vault/memocat   no row, or one: version (1), username, password
 *   call("save", extras username + password)  keeps them, replacing the old ones → ok
 *   call("forget")                             forgets them → ok
 * Anyone else (another app, or one of ours signed by another key) gets a SecurityException.
 */
class VaultProvider : ContentProvider() {
    override fun onCreate() = true

    private fun vault() = Vault(context!!.applicationContext)

    /** The calling app: only our MemoCat apps, signed with our key. */
    private fun check() {
        val pm = context!!.packageManager
        val uid = Binder.getCallingUid()
        val packages = pm.getPackagesForUid(uid)?.toList().orEmpty()
        val signed = when {
            !VaultCallers.ours(packages) -> false
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ->
                pm.hasSigningCertificate(uid, VaultCallers.certBytes(), PackageManager.CERT_INPUT_SHA256)
            else -> packages.all { pkg ->
                @Suppress("DEPRECATION")
                val signatures = runCatching { pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures }.getOrNull()
                VaultCallers.signedByUs(signatures?.map { VaultCallers.sha256(it.toByteArray()) }.orEmpty())
            }
        }
        if (!signed) throw SecurityException("Not allowed")
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? {
        check()
        if (uri.path != "/memocat") return null
        val cursor = MatrixCursor(arrayOf("version", "username", "password"), 1)
        vault().savedLogin()?.let { (user, password) -> cursor.addRow(arrayOf<Any>(1, user, password)) }
        return cursor
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        check()
        val vault = vault()
        val ok = when (method) {
            "save" -> vault.saveLogin(extras?.getString("username").orEmpty(), extras?.getString("password").orEmpty())
            "forget" -> { vault.forgetLogin(); true }
            else -> return null
        }
        return Bundle().apply { putBoolean("ok", ok) }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}

/** Who may use the vault: MemoCat, MemoChat and Mojilab, signed with MemoCat's key. */
internal object VaultCallers {
    val PACKAGES = setOf("com.memocat.mobile", "com.memocat.messenger", "com.memocat.mojilab")
    const val CERT = "799f8c511f7636e530a5bd21dc4a59d2694dab05de5fb2453ccaa744783684dc"

    /** Every package of the calling app is one of ours (and there is at least one). */
    fun ours(packages: List<String>) = packages.isNotEmpty() && packages.all { it in PACKAGES }

    /** Signed, and by our key only. */
    fun signedByUs(sha256s: List<String>) = sha256s.isNotEmpty() && sha256s.all { it.equals(CERT, ignoreCase = true) }

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun certBytes(): ByteArray = CERT.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
