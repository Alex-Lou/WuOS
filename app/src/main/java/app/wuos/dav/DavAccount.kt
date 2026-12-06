package app.wuos.dav

import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.accounts.AccountManager
import android.app.Service
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.provider.ContactsContract
import app.wuos.mail.MailAccount
import app.wuos.mail.MailAccounts
import java.io.File

/**
 * The phone's account « WuOS · memocat.fr »: Android shows it in its
 * accounts, every app sees its contacts, and Android runs its sync by
 * itself (on each change, and every 15 minutes). Its password is WuMail's
 * (kept in WuMail's Keystore), never copied into Android's accounts.
 */
object DavAccount {
    const val TYPE = "app.wuos.dav"
    private const val EVERY_S = 15 * 60L

    /** The address the contacts go with: the first memocat.fr one that is not the admin's, else the admin's. */
    fun email(context: Context): String? {
        val all = runCatching { MailAccount(context).emails }.getOrDefault(emptyList()).filter { it.endsWith("@memocat.fr", ignoreCase = true) }
        return all.firstOrNull { !MailAccounts.isAdmin(it) } ?: all.firstOrNull()
    }

    /** The account on the phone, if made. */
    fun account(context: Context): Account? =
        runCatching { AccountManager.get(context).getAccountsByType(TYPE).firstOrNull() }.getOrNull()

    /** Makes the account for [email] (once) and turns its sync on. Gives it back; null when Android refused. */
    fun turnOn(context: Context, email: String): Account? = runCatching {
        val am = AccountManager.get(context)
        val account = am.getAccountsByType(TYPE).firstOrNull { it.name.equals(email, ignoreCase = true) }
            ?: Account(email, TYPE).also { if (!am.addAccountExplicitly(it, null, null)) return null }
        val a = ContactsContract.AUTHORITY
        ContentResolver.setIsSyncable(account, a, 1)
        ContentResolver.setSyncAutomatically(account, a, true)
        ContentResolver.addPeriodicSync(account, a, Bundle.EMPTY, EVERY_S)
        LocalContacts(context.contentResolver, account).showAll()
        account
    }.getOrNull()

    /** Asks Android to sync now (the « Synchroniser maintenant » button, and after a copy). */
    fun syncNow(context: Context) {
        val account = account(context) ?: return
        val extras = Bundle().apply {
            putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
            putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
        }
        ContentResolver.requestSync(account, ContactsContract.AUTHORITY, extras)
    }

    fun syncing(context: Context): Boolean = account(context)?.let { ContentResolver.isSyncActive(it, ContactsContract.AUTHORITY) } ?: false
}

/**
 * How the last sync went, written by the sync (its own process) and read by
 * Réglages: a small file, not preferences (each process keeps its own copy of those).
 */
object DavStatus {
    data class Last(val ok: Boolean, val at: Long, val contacts: Int, val message: String)

    private fun file(context: Context) = File(context.filesDir, "dav/contacts.status")

    fun write(context: Context, last: Last) = runCatching {
        val f = file(context); f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeText(listOf(if (last.ok) "ok" else "error", last.at, last.contacts, last.message.replace('\n', ' ')).joinToString("\n"))
        tmp.renameTo(f)
    }

    fun read(context: Context): Last? = runCatching {
        val l = file(context).readLines()
        Last(l[0] == "ok", l[1].toLong(), l[2].toInt(), l.getOrElse(3) { "" })
    }.getOrNull()
}

/** The authenticator Android asks for, for an account type of our own: nothing to sign in with (WuMail does). */
class DavAuthenticatorService : Service() {
    private val authenticator by lazy { Authenticator(this) }
    override fun onBind(intent: Intent?): IBinder? = authenticator.iBinder

    private class Authenticator(context: Context) : AbstractAccountAuthenticator(context) {
        private fun no() = Bundle().apply {
            putInt(AccountManager.KEY_ERROR_CODE, AccountManager.ERROR_CODE_UNSUPPORTED_OPERATION)
            putString(AccountManager.KEY_ERROR_MESSAGE, "Se fait dans WuOS › Réglages › Contacts et agenda")
        }
        override fun editProperties(r: AccountAuthenticatorResponse?, t: String?) = no()
        override fun addAccount(r: AccountAuthenticatorResponse?, t: String?, a: String?, f: Array<out String>?, o: Bundle?) = no()
        override fun confirmCredentials(r: AccountAuthenticatorResponse?, a: Account?, o: Bundle?) = no()
        override fun getAuthToken(r: AccountAuthenticatorResponse?, a: Account?, t: String?, o: Bundle?) = no()
        override fun getAuthTokenLabel(t: String?): String? = null
        override fun updateCredentials(r: AccountAuthenticatorResponse?, a: Account?, t: String?, o: Bundle?) = no()
        override fun hasFeatures(r: AccountAuthenticatorResponse?, a: Account?, f: Array<out String>?) =
            Bundle().apply { putBoolean(AccountManager.KEY_BOOLEAN_RESULT, false) }
    }
}
