package app.wuos.mail

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * What WuMail shows, and what it does (each on Dispatchers.IO): log in, the
 * folders, the mails of one, a mail opened, send, delete, flag. One source
 * of truth: the server; this only keeps what was last read from it.
 */
class MailStore(context: Context) {
    private val app = context.applicationContext
    private val account = MailAccount(app)
    private var client: MailClient? = account.login?.let { runCatching { MailClient(it) }.getOrNull() }

    val loggedIn get() = client != null
    val lastEmail get() = account.lastEmail
    var email by mutableStateOf(account.login?.email)
        private set

    var mailboxes by mutableStateOf<List<Mailbox>>(emptyList())
        private set
    var current by mutableStateOf<Mailbox?>(null)
        private set
    var lines by mutableStateOf<List<MailLine>>(emptyList())
        private set
    var opened by mutableStateOf<Mail?>(null)
    var search by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set
    /** What went wrong last, in words; null when all is well. */
    var problem by mutableStateOf<String?>(null)
    private var identity: Identity? = null

    fun role(role: String) = mailboxes.firstOrNull { it.role == role }

    /**
     * Logs in: kept on the phone only if the server said yes. Once it has, the
     * login counts even if the first look at the folders fails: that is said
     * on the list (and tried again each minute), not as a failed log in.
     */
    suspend fun logIn(server: String, email: String, password: String): Boolean {
        val ok = work {
            val login = MailAccount.Login(server.trim().trimEnd('/'), email.trim(), password)
            val c = MailClient(login)
            c.session()
            client = c
            account.login = login
            this.email = login.email
            MailWatch.schedule(app)
        } != null
        if (ok) refresh()
        return ok
    }

    fun logOut() {
        MailWatch.stop(app)
        account.login = null
        client = null
        email = null
        mailboxes = emptyList(); lines = emptyList(); current = null; opened = null; identity = null
    }

    /** The folders and the mails of the one shown (the inbox at first). */
    suspend fun refresh() = work {
        loadFolders()
        if (current == null || mailboxes.none { it.id == current?.id }) current = role("inbox") ?: mailboxes.firstOrNull()
        loadLines()
    }

    suspend fun show(mailbox: Mailbox) { current = mailbox; search = ""; work { loadLines() } }

    suspend fun find(text: String) { search = text; work { loadLines() } }

    /** Opens a mail; an unread one becomes read. */
    suspend fun open(line: MailLine) = work {
        val c = client!!
        val s = c.session()
        val answers = if (line.unread) c.call(Jmap.open(s.accountId, line.id), Jmap.update(s.accountId, mapOf(line.id to Jmap.seen(true))))
        else c.call(Jmap.open(s.accountId, line.id))
        opened = Jmap.readMail(answers.getValue("o"))
        if (line.unread) {
            lines = lines.map { if (it.id == line.id) it.copy(unread = false) else it }
            mailboxes = mailboxes.map { if (it.id in line.mailboxIds) it.copy(unread = maxOf(0, it.unread - 1)) else it }
        }
    }

    /** A mail by its id (from its notification); it becomes read. */
    suspend fun openById(id: String) = work {
        val c = client!!
        val s = c.session()
        opened = Jmap.readMail(c.call(Jmap.open(s.accountId, id), Jmap.update(s.accountId, mapOf(id to Jmap.seen(true)))).getValue("o"))
        lines = lines.map { if (it.id == id) it.copy(unread = false) else it }
        MailWatch.cancel(app, id)
    }

    /** To the bin; from the bin, gone for good. */
    suspend fun delete(id: String) = work {
        val c = client!!
        val s = c.session()
        val trash = role("trash")
        val answers = if (trash == null || current?.id == trash.id) c.call(Jmap.destroy(s.accountId, listOf(id)))
        else c.call(Jmap.update(s.accountId, mapOf(id to Jmap.moveTo(trash.id))))
        Jmap.setErrors(answers.values.firstOrNull())?.let { throw MailError("set", it) }
        lines = lines.filter { it.id != id }
        if (opened?.id == id) opened = null
        loadFolders()
    }

    suspend fun archive(id: String) = work {
        val archive = role("archive") ?: throw MailError("noArchive", "Pas de dossier Archives sur ce compte")
        val c = client!!
        Jmap.setErrors(c.call(Jmap.update(c.session().accountId, mapOf(id to Jmap.moveTo(archive.id)))).values.firstOrNull())?.let { throw MailError("set", it) }
        lines = lines.filter { it.id != id }
        if (opened?.id == id) opened = null
        loadFolders()
    }

    suspend fun flag(line: MailLine) = work {
        val c = client!!
        c.call(Jmap.update(c.session().accountId, mapOf(line.id to Jmap.flagged(!line.flagged))))
        lines = lines.map { if (it.id == line.id) it.copy(flagged = !line.flagged) else it }
    }

    suspend fun markUnread(id: String) = work {
        val c = client!!
        c.call(Jmap.update(c.session().accountId, mapOf(id to Jmap.seen(false))))
        lines = lines.map { if (it.id == id) it.copy(unread = true) else it }
        opened = null
        loadFolders()
    }

    /** Sends; null when it went, else what went wrong. */
    suspend fun send(to: List<Address>, cc: List<Address>, subject: String, text: String, replyTo: Mail?): String? {
        var error: String? = null
        work {
            val c = client!!
            val s = c.session()
            val address = email.orEmpty()
            val me = identity ?: Jmap.readIdentities(c.call(Jmap.identities(s.accountId)).getValue("id"))
                .let { list -> list.firstOrNull { it.email.equals(address, true) } ?: list.firstOrNull() }
                // None yet (a new account): one is made with the address, its name the part before @.
                ?: Jmap.createdId(c.call(Jmap.newIdentity(s.accountId, address.substringBefore('@'), address))["ni"], "me")
                    ?.let { Identity(it, address.substringBefore('@'), address) }
                ?: throw MailError("noIdentity", "Ce compte n'a pas d'identité d'envoi")
            identity = me
            val drafts = role("drafts") ?: throw MailError("noDrafts", "Pas de dossier Brouillons sur ce compte")
            val answers = c.call(*Jmap.send(s.accountId, me, to, cc, subject, text, drafts.id, role("sent")?.id, replyTo))
            (Jmap.setErrors(answers["c"]) ?: Jmap.setErrors(answers["s"]))?.let { error ->
                // Not sent: the draft made for it does not stay behind.
                Jmap.createdId(answers["c"], "draft")?.let { runCatching { c.call(Jmap.destroy(s.accountId, listOf(it))) } }
                throw MailError("send", error)
            }
        } ?: run { error = problem ?: "Non envoyé" }
        return error
    }

    private fun loadFolders() {
        val c = client!!
        mailboxes = Jmap.readMailboxes(c.call(Jmap.mailboxes(c.session().accountId)).getValue("mb")).sortedWith(compareBy({ order(it.role) }, { it.name.lowercase() }))
        current = current?.let { cur -> mailboxes.firstOrNull { it.id == cur.id } }
    }

    private fun loadLines() {
        val c = client!!
        val box = if (search.isBlank()) current?.id else null
        lines = Jmap.readLines(c.call(*Jmap.list(c.session().accountId, box, search)).getValue("l"))
        // Seen in the list: no notification for them afterwards.
        MailWatch.saw(app, lines.filter { it.unread }.map { it.id })
    }

    /** Runs [block] off the main thread; its result, or null with [problem] said in words. */
    private suspend fun <T> work(block: () -> T): T? {
        busy = true
        problem = null
        return try {
            withContext(Dispatchers.IO) { block() }
        } catch (e: MailError) {
            problem = e.message; null
        } catch (e: IOException) {
            problem = "Pas de réponse du serveur mail"; null
        } catch (e: Exception) {
            android.util.Log.w("WuMail", "Unexpected answer", e)
            problem = "Réponse inattendue du serveur mail"; null
        } finally {
            busy = false
        }
    }

    companion object {
        /** The folders' order: the inbox first, the bin last. */
        fun order(role: String?) = listOf("inbox", "flagged", "drafts", "sent", "archive", null, "junk", "trash").indexOf(role).let { if (it < 0) 5 else it }

        /** A folder's name in French, from its role (else its own name). */
        fun title(m: Mailbox) = when (m.role) {
            "inbox" -> "Réception"; "sent" -> "Envoyés"; "drafts" -> "Brouillons"; "trash" -> "Corbeille"
            "archive" -> "Archives"; "junk" -> "Indésirables"; else -> m.name
        }
    }
}
