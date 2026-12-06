package app.wuos.dav

import android.accounts.Account
import android.app.Service
import android.content.AbstractThreadedSyncAdapter
import android.content.ContentProviderClient
import android.content.Context
import android.content.Intent
import android.content.SyncResult
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import app.wuos.mail.MailAccount
import java.io.IOException
import java.util.UUID

/**
 * The contacts sync, both ways, run by Android in its own process
 * (« :sync »: whatever happens here, the launcher stays up). One card that
 * fails is skipped and counted, never the whole sync; the next sync tries again.
 */
object ContactsSync {
    private const val TAG = "WuContacts"
    private const val BATCH = 50

    class NoLogin : IOException("Le mot de passe de WuMail n'est plus lisible : reconnecte-toi dans WuMail.")

    fun run(context: Context, account: Account): DavStatus.Last {
        val login = MailAccount(context).login(account.name) ?: throw NoLogin()
        val dav = Dav(login.server, login.email, login.password)
        val prefs = context.getSharedPreferences("dav_sync", Context.MODE_PRIVATE)
        var book = prefs.getString("book:" + account.name, null) ?: dav.addressBook().also { prefs.edit().putString("book:" + account.name, it).apply() }
        val remote = try { dav.list(book) } catch (e: Dav.Refused) {
            if (e.code != 404) throw e
            book = dav.addressBook().also { prefs.edit().putString("book:" + account.name, it).apply() }
            dav.list(book)
        }
        val local = LocalContacts(context.contentResolver, account)
        val rows = local.rows().associateBy { it.id }
        val plan = Match.plan(rows.values.map { Match.Local(it.id, it.href, it.etag, it.dirty, it.deleted) }, remote)
        val byPath = remote.keys.associateBy(Match::path)
        var failed = 0
        fun each(what: String, block: () -> Unit) = try { block() } catch (e: Exception) { failed++; Log.w(TAG, "$what : ${e.message}") }

        plan.deleteOnServer.forEach { l -> each("supprimer") { dav.delete(byPath[Match.path(l.href!!)]!!, l.etag); local.purge(l.id) } }
        plan.purge.forEach { id -> each("oublier") { local.purge(id) } }
        plan.send.forEach { id ->
            val row = rows.getValue(id)
            each("envoyer") {
                val uid = row.card.uid.ifBlank { UUID.randomUUID().toString() }
                val href = row.href ?: dav.hrefFor(book, uid)
                val vcard = VCard.write(row.card.copy(uid = uid))
                val etag = try { dav.put(href, vcard, if (row.href != null) row.etag else null) } catch (e: Dav.Changed) {
                    // Changed on the server too: the phone's change goes up, over the server's current version.
                    dav.put(href, vcard, byPath[Match.path(href)]?.let { remote[it] })
                }
                local.sent(id, row.version, href, etag, uid)
            }
        }
        plan.fetch.chunked(BATCH).forEach { hrefs ->
            each("recevoir") {
                dav.fetch(book, hrefs).forEach { (href, got) ->
                    each("lire") { VCard.parse(got.second)?.let { local.insert(it, href, got.first) } }
                }
            }
        }
        plan.refresh.entries.chunked(BATCH).forEach { part ->
            each("mettre à jour") {
                val got = dav.fetch(book, part.map { it.value }).mapKeys { Match.path(it.key) }
                part.forEach { (id, href) ->
                    val g = got[Match.path(href)] ?: return@forEach
                    each("lire") { VCard.parse(g.second)?.let { local.replace(id, it, href, g.first) } }
                }
            }
        }
        plan.goneFromServer.forEach { id -> each("retirer") { local.purge(id) } }

        val count = local.rows().count { !it.deleted }
        return DavStatus.Last(failed == 0, System.currentTimeMillis(), count, if (failed == 0) "" else "$failed fiche(s) pas passée(s), nouvel essai à la prochaine synchro")
    }
}

class ContactsSyncService : Service() {
    private val adapter by lazy { Adapter(applicationContext) }
    override fun onBind(intent: Intent?): IBinder = adapter.syncAdapterBinder

    private class Adapter(context: Context) : AbstractThreadedSyncAdapter(context, true, false) {
        override fun onPerformSync(account: Account, extras: Bundle?, authority: String?, provider: ContentProviderClient?, result: SyncResult) {
            val last = try {
                ContactsSync.run(context, account)
            } catch (e: ContactsSync.NoLogin) {
                result.stats.numAuthExceptions++
                DavStatus.Last(false, System.currentTimeMillis(), DavStatus.read(context)?.contacts ?: 0, e.message ?: "")
            } catch (e: Dav.Refused) {
                if (e.code == 401) result.stats.numAuthExceptions++ else result.stats.numIoExceptions++
                DavStatus.Last(false, System.currentTimeMillis(), DavStatus.read(context)?.contacts ?: 0,
                    if (e.code == 401) "Le serveur refuse le mot de passe de WuMail." else "Le serveur a répondu ${e.code}.")
            } catch (e: Exception) {
                result.stats.numIoExceptions++
                DavStatus.Last(false, System.currentTimeMillis(), DavStatus.read(context)?.contacts ?: 0, "Serveur injoignable pour l'instant.")
            }
            DavStatus.write(context, last)
        }
    }
}
