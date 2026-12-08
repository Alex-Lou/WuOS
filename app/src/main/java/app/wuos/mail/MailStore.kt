package app.wuos.mail

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * What WuMail shows, and what it does (each on Dispatchers.IO): log in, the
 * folders, the mails of one, a mail opened, send, delete, flag. One source
 * of truth: the server; this only keeps what was last read from it.
 * Several accounts: one shown at a time, the others a touch away ([switchTo]).
 */
class MailStore(context: Context) {
    private val app = context.applicationContext
    private val account = MailAccount(app)
    private var client: MailClient? = account.login?.let { runCatching { MailClient(it) }.getOrNull() }

    val loggedIn get() = client != null
    val lastEmail get() = account.lastEmail
    var email by mutableStateOf(account.login?.email)
        private set
    /** Every account kept, in the order added. */
    var accounts by mutableStateOf(account.emails)
        private set
    /** The other accounts' unread mails in their inbox (address → count), looked at with each refresh. */
    var others by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    private val otherClients = java.util.concurrent.ConcurrentHashMap<String, MailClient>()
    /** Work runs side by side; a switch of account waits for it all, so nothing of one account lands in the other. */
    private val gate = Semaphore(GATE)
    /** How much work runs now ([busy] while any does). */
    private val running = java.util.concurrent.atomic.AtomicInteger(0)

    var mailboxes by mutableStateOf<List<Mailbox>>(emptyList())
        private set
    var current by mutableStateOf<Mailbox?>(null)
        private set
    var lines by mutableStateOf<List<MailLine>>(emptyList())
        private set
    var opened by mutableStateOf<Mail?>(null)
    /** The conversation of the mail opened: what was written with the same person, oldest first (empty until read). */
    var thread by mutableStateOf<List<Mail>>(emptyList())
        private set
    var search by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set
    /** What went wrong last, in words; null when all is well. */
    var problem by mutableStateOf<String?>(null)
    private var identity: Identity? = null
    /** WuMail's own settings (look, self-emptying folders, swipes). */
    val look = MailLook(app)
    /** The bin and junk: when WuMail first saw each mail there (id → ms), to empty them by themselves. */
    private var binNotes = app.getSharedPreferences(binName(email), Context.MODE_PRIVATE)
    private var lastSweep = 0L
    /** The last move, to undo it: each mail with the folders it was in. */
    private var undoable: Map<String, Set<String>> = emptyMap()
    /** What was last read, kept on the phone: shown at once on opening, before the server answers. */
    private var cacheFile = cacheOf(email)
    private var cache: MailCache? = null

    init {
        // Before several accounts: one cache for the one account (its address is checked on reading).
        val legacy = java.io.File(app.filesDir, "mail_cache.json")
        if (legacy.exists()) { if (!cacheFile.exists()) legacy.renameTo(cacheFile) else legacy.delete() }
        readCache()
    }

    private fun cacheOf(address: String?) = java.io.File(app.filesDir, "mail_cache_" + tag(address) + ".json")
    private fun binName(address: String?) = "mail_bin_" + tag(address)
    private fun tag(address: String?) = Integer.toHexString(address.orEmpty().lowercase().hashCode())

    private fun readCache() {
        cache = MailCache.decode(runCatching { cacheFile.takeIf { it.exists() }?.readText() }.getOrNull(), email)
        cache?.let { c ->
            mailboxes = c.mailboxes
            current = mailboxes.firstOrNull { it.id == c.current } ?: mailboxes.firstOrNull { it.role == "inbox" }
            lines = current?.let { c.lines[it.id] }.orEmpty()
        }
    }

    /** Shows [login]'s account: what was shown of the other one goes, its own last list shows at once. */
    private fun bind(login: MailAccount.Login?, c: MailClient?) {
        client = c
        email = login?.email
        accounts = account.emails
        others = others.filterKeys { k -> !k.equals(email, ignoreCase = true) && accounts.any { it.equals(k, ignoreCase = true) } }
        otherClients.keys.retainAll(accounts.map { it.lowercase() }.toSet())
        mailboxes = emptyList(); lines = emptyList(); current = null; opened = null; thread = emptyList(); identity = null
        search = ""; problem = null; undoable = emptyMap(); lastSweep = 0L
        cacheFile = cacheOf(email)
        binNotes = app.getSharedPreferences(binName(email), Context.MODE_PRIVATE)
        readCache()
    }

    /** Shows the account [to] (one kept), once the work under way is done. */
    suspend fun switchTo(to: String) {
        if (to.equals(email, ignoreCase = true)) return
        val login = account.login(to) ?: return
        all {
            account.show(login.email)
            bind(login, runCatching { MailClient(login) }.getOrNull())
        }
        refresh()
    }

    /** Runs [block] once no other work runs (and none starts meanwhile). */
    private suspend fun all(block: () -> Unit) {
        // Counted: stopped while waiting (another account asked), only what was taken is given back.
        var taken = 0
        try {
            repeat(GATE) { gate.acquire(); taken++ }
            block()
        } finally { repeat(taken) { gate.release() } }
    }

    fun role(role: String) = mailboxes.firstOrNull { it.role == role }
    /** Whether [who] is this account (one's own mails, in Envoyés or a conversation). */
    fun isMe(who: Address?) = who != null && who.email.equals(email, ignoreCase = true)
    /** The folders made by hand (no role), by name. */
    val ownFolders get() = mailboxes.filter { it.role == null }.sortedBy { it.name.lowercase() }

    /**
     * Logs in: kept on the phone only if the server said yes. Once it has, the
     * login counts even if the first look at the folders fails: that is said
     * on the list (and tried again each minute), not as a failed log in.
     */
    suspend fun logIn(server: String, email: String, password: String): Boolean {
        val login = MailAccount.Login(server.trim().trimEnd('/'), email.trim(), password)
        val c = work { MailClient(login).also { it.session() } } ?: return false
        all {
            account.save(login)
            bind(login, c)
        }
        withContext(Dispatchers.IO) { MailWatch.schedule(app) }
        MailPush.accountsChanged(app)
        refresh()
        return true
    }

    /** Logs the account shown out (its password and what was kept of it go); the next one kept is shown, if any. */
    suspend fun logOut() {
        val gone = email ?: return
        all {
            val next = account.remove(gone)
            cacheFile.delete()
            app.deleteSharedPreferences(binName(gone))
            MailWatch.stop(app, gone)
            MailPush.accountsChanged(app)
            val login = next?.let { account.login(it) }
            bind(login, login?.let { runCatching { MailClient(it) }.getOrNull() })
        }
        if (loggedIn) refresh()
    }

    /** The folders and the mails of the one shown (the inbox at first); the bin and junk emptied of what is due (once an hour). True: it worked. */
    suspend fun refresh(): Boolean {
        val ok = work {
            loadFolders()
            if (System.currentTimeMillis() - lastSweep > Bin.DAY / 24) { sweep(); lastSweep = System.currentTimeMillis() }
            if (current == null || mailboxes.none { it.id == current?.id }) current = role("inbox") ?: mailboxes.firstOrNull()
            loadLines()
        } != null
        countOthers()
        return ok
    }

    suspend fun show(mailbox: Mailbox): Boolean {
        current = mailbox; search = ""
        cache?.lines?.get(mailbox.id)?.let { lines = it }
        return work { loadLines() } != null
    }

    suspend fun find(text: String) { search = text; work { loadLines() } }

    /**
     * Opens a mail; an unread one becomes read. Shown only once read, and only
     * if still wanted: a load stopped meanwhile (another mail touched) throws
     * before, so a slow old answer never replaces the mail asked last.
     */
    suspend fun open(line: MailLine): Boolean {
        val mail = work {
            val c = client!!
            val s = c.session()
            val answers = if (line.unread) c.call(Jmap.open(s.accountId, line.id), Jmap.update(s.accountId, mapOf(line.id to Jmap.seen(true))))
            else c.call(Jmap.open(s.accountId, line.id))
            Jmap.readMail(answers.getValue("o")) ?: throw MailError("gone", "Ce mail n'existe plus")
        } ?: return false
        opened = mail
        if (line.unread) {
            MailWatch.cancel(app, email.orEmpty(), line.id)
            lines = lines.map { if (it.id == line.id) it.copy(unread = false) else it }
            mailboxes = mailboxes.map { if (it.id in line.mailboxIds) it.copy(unread = maxOf(0, it.unread - 1)) else it }
        }
        return true
    }

    /** Who a mail's conversation is with: its sender, or for one's own, the first it went to. */
    fun personOf(m: Mail): Address? = if (isMe(m.from)) m.to.firstOrNull() else m.from

    /** The conversation of [mail] (not what is in the bin or junk); what was unread in it becomes read. */
    suspend fun loadThread(mail: Mail): Boolean {
        val who = personOf(mail) ?: return true
        val out = setOfNotNull(role("trash")?.id, role("junk")?.id)
        val mails = work {
            val c = client!!
            Jmap.readMails(c.call(*Jmap.conversation(c.session().accountId, who.email)).getValue("cg"))
                .filter { m -> m.id == mail.id || m.mailboxIds.none { it in out } }
        } ?: return false
        if (opened?.id != mail.id) return true // Left meanwhile.
        thread = mails
        val unread = mails.filter { it.unread && it.id != mail.id }.map { it.id }
        if (unread.isNotEmpty()) work {
            val c = client!!
            c.call(Jmap.update(c.session().accountId, unread.associateWith { Jmap.seen(true) }))
            unread.forEach { MailWatch.cancel(app, email.orEmpty(), it) }
            lines = lines.map { if (it.id in unread) it.copy(unread = false) else it }
            loadFolders()
        }
        return true
    }

    /** A mail by its id (from its notification); it becomes read. */
    suspend fun openById(id: String): Boolean {
        val mail = work {
            val c = client!!
            val s = c.session()
            Jmap.readMail(c.call(Jmap.open(s.accountId, id), Jmap.update(s.accountId, mapOf(id to Jmap.seen(true)))).getValue("o"))
                ?: throw MailError("gone", "Ce mail n'existe plus")
        } ?: return false
        opened = mail
        lines = lines.map { if (it.id == id) it.copy(unread = false) else it }
        MailWatch.cancel(app, email.orEmpty(), id)
        return true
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

    /** Who sends from this account: its identity, found once (made when the account has none). */
    private fun me(): Identity {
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
        return me
    }

    /**
     * Keeps a mail being written in Drafts, to take up later; [replaces]: the
     * draft it was opened from. Addresses not finished yet are left out.
     * Null when kept, else what went wrong.
     */
    suspend fun saveDraft(to: String, cc: String, subject: String, text: String, html: String, replyTo: Mail?, replaces: String?): String? {
        fun loose(list: String) = list.split(',', ';').mapNotNull { Jmap.parseAddresses(it)?.firstOrNull() }
        var error: String? = null
        work {
            val c = client!!
            val s = c.session()
            val drafts = role("drafts") ?: throw MailError("noDrafts", "Pas de dossier Brouillons sur ce compte")
            val answer = c.call(Jmap.saveDraft(s.accountId, me(), loose(to), loose(cc), subject, text, drafts.id, replyTo, html, replaces))
            Jmap.setErrors(answer["c"])?.let { throw MailError("draft", it) }
            loadFolders()
            if (current?.id == drafts.id) loadLines()
            true
        } ?: run { error = problem ?: "Brouillon non gardé" }
        return error
    }

    /** Sends; null when it went, else what went wrong. [draft]: the draft it was written from, which goes once sent. */
    suspend fun send(to: List<Address>, cc: List<Address>, subject: String, text: String, html: String, replyTo: Mail?, draft: String? = null): String? {
        var error: String? = null
        work {
            val c = client!!
            val s = c.session()
            val me = me()
            val drafts = role("drafts") ?: throw MailError("noDrafts", "Pas de dossier Brouillons sur ce compte")
            val answers = c.call(*Jmap.send(s.accountId, me, to, cc, subject, text, drafts.id, role("sent")?.id, replyTo, html))
            (Jmap.setErrors(answers["c"]) ?: Jmap.setErrors(answers["s"]))?.let { error ->
                // Not sent: the draft made for it does not stay behind.
                Jmap.createdId(answers["c"], "draft")?.let { runCatching { c.call(Jmap.destroy(s.accountId, listOf(it))) } }
                throw MailError("send", error)
            }
            draft?.let { runCatching { c.call(Jmap.destroy(s.accountId, listOf(it))) } }
            true // Sent: work{} must not end on null, or a mail sent is reported as not sent.
        } ?: run { error = problem ?: "Non envoyé" }
        return error
    }

    // ------------------------------------------------------------ several mails at once

    /** Moves [ids] to [to] (undoable with [undo]); out of the list shown. */
    suspend fun move(ids: Collection<String>, to: Mailbox) = work {
        val c = client!!
        // Where they were, to undo: from the list, else from the conversation or the mail opened.
        val before = (thread + listOfNotNull(opened)).filter { it.id in ids }.associate { it.id to it.mailboxIds } +
            lines.filter { it.id in ids }.associate { it.id to it.mailboxIds }
        Jmap.setErrors(c.call(Jmap.update(c.session().accountId, ids.associateWith { Jmap.moveTo(to.id) })).values.firstOrNull())?.let { throw MailError("set", it) }
        undoable = before
        if (current?.id != to.id) lines = lines.filter { it.id !in ids }
        if (to.role == "trash" || to.role == "junk") thread = thread.filter { it.id !in ids }
        if (opened?.id in ids) opened = null
        loadFolders()
    } != null

    /** Puts back the mails of the last move. */
    suspend fun undo() = work {
        val c = client!!
        val back = undoable.takeIf { it.isNotEmpty() } ?: return@work
        c.call(Jmap.update(c.session().accountId, back.mapValues { (_, boxes) -> Jmap.inMailboxes(boxes) }))
        undoable = emptyMap()
        loadFolders(); loadLines()
    }

    suspend fun flagMany(ids: Collection<String>, on: Boolean) = work {
        val c = client!!
        c.call(Jmap.update(c.session().accountId, ids.associateWith { Jmap.flagged(on) }))
        lines = lines.map { if (it.id in ids) it.copy(flagged = on) else it }
        thread = thread.map { if (it.id in ids) it.copy(flagged = on) else it }
        if (current?.id == FAV && !on) lines = lines.filter { it.id !in ids }
    }

    suspend fun seenMany(ids: Collection<String>, on: Boolean) = work {
        val c = client!!
        c.call(Jmap.update(c.session().accountId, ids.associateWith { Jmap.seen(on) }))
        lines = lines.map { if (it.id in ids) it.copy(unread = !on) else it }
        loadFolders()
    }

    /** Gone for good (from the bin or junk): no undo, the screen asks first. */
    suspend fun destroyMany(ids: Collection<String>) = work {
        val c = client!!
        Jmap.setErrors(c.call(Jmap.destroy(c.session().accountId, ids.toList())).values.firstOrNull())?.let { throw MailError("set", it) }
        lines = lines.filter { it.id !in ids }
        thread = thread.filter { it.id !in ids }
        if (opened?.id in ids) opened = null
        loadFolders()
    } != null

    /** Every mail of [box], gone for good (« Vider »). */
    suspend fun empty(box: Mailbox) = work {
        val c = client!!
        val a = c.session().accountId
        val ids = Jmap.readIds(c.call(Jmap.ids(a, box.id)).getValue("ids"))
        if (ids.isNotEmpty()) c.call(Jmap.destroy(a, ids))
        if (current?.id == box.id) lines = emptyList()
        loadFolders()
    } != null

    /** Days left before a mail of the bin or junk goes by itself; null when that folder does not empty itself. */
    fun daysLeft(line: MailLine): Int? {
        val inTrash = role("trash")?.id in line.mailboxIds
        val inJunk = role("junk")?.id in line.mailboxIds
        if (!(inTrash && look.cleanTrash) && !(inJunk && look.cleanJunk)) return null
        val at = binNotes.getLong(line.id, -1L).takeIf { it > 0 }
        return Bin.left(at, System.currentTimeMillis(), look.days)
    }

    /** Notes what is in the bin and junk, and lets go what has been there [MailLook.days] days. */
    private fun sweep() {
        val c = client!!
        val a = c.session().accountId
        val boxes = listOfNotNull(role("trash")?.takeIf { look.cleanTrash }, role("junk")?.takeIf { look.cleanJunk })
        val seen = binNotes.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
        val ids = boxes.flatMap { Jmap.readIds(c.call(Jmap.ids(a, it.id)).getValue("ids")) }
        val (notes, due) = Bin.sweep(seen, ids, System.currentTimeMillis(), look.days)
        if (due.isNotEmpty()) c.call(Jmap.destroy(a, due))
        binNotes.edit().clear().apply { notes.forEach { (k, v) -> putLong(k, v) } }.apply()
    }

    // ------------------------------------------------------------ folders made by hand

    suspend fun newFolder(name: String) = work {
        val c = client!!
        Jmap.setErrors(c.call(Jmap.newMailbox(c.session().accountId, name.trim())).values.firstOrNull())?.let { throw MailError("set", it) }
        loadFolders()
    } != null

    suspend fun renameFolder(box: Mailbox, name: String) = work {
        val c = client!!
        Jmap.setErrors(c.call(Jmap.renameMailbox(c.session().accountId, box.id, name.trim())).values.firstOrNull())?.let { throw MailError("set", it) }
        loadFolders()
    } != null

    /** The folder goes; its mails go back to the inbox first (nothing is lost). */
    suspend fun deleteFolder(box: Mailbox) = work {
        val c = client!!
        val a = c.session().accountId
        val inbox = role("inbox") ?: throw MailError("noInbox", "Pas de boîte de réception")
        val ids = Jmap.readIds(c.call(Jmap.ids(a, box.id)).getValue("ids"))
        if (ids.isNotEmpty()) c.call(Jmap.update(a, ids.associateWith { Jmap.moveTo(inbox.id) }))
        Jmap.setErrors(c.call(Jmap.destroyMailbox(a, box.id)).values.firstOrNull())?.let { throw MailError("set", it) }
        if (current?.id == box.id) current = inbox
        loadFolders(); loadLines()
    } != null

    private fun loadFolders() {
        val c = client!!
        val read = Jmap.readMailboxes(c.call(Jmap.mailboxes(c.session().accountId)).getValue("mb"))
        // Favoris: not a folder on the server, the mails with a star (seen across folders).
        mailboxes = (read + Mailbox(FAV, "Favoris", "flagged", 0, 0)).sortedWith(compareBy({ order(it.role) }, { it.name.lowercase() }))
        current = current?.let { cur -> mailboxes.firstOrNull { it.id == cur.id } }
        keep()
    }

    private fun loadLines() {
        val c = client!!
        val asked = current?.id
        val words = search
        val fav = asked == FAV && words.isBlank()
        val box = if (words.isBlank() && !fav) asked else null
        val out = setOfNotNull(role("trash")?.id, role("junk")?.id)
        val read = Jmap.readLines(c.call(*Jmap.list(c.session().accountId, box, words, flagged = fav)).getValue("l"))
            .let { l -> if (fav) l.filter { it.mailboxIds.none { b -> b in out } } else l }
        // Another folder or search asked meanwhile: this late answer is not shown over it.
        if (current?.id != asked || search != words) return
        lines = read
        // Seen in the list: no notification for them afterwards.
        email?.let { MailWatch.saw(app, it, lines.filter { l -> l.unread }.map { l -> l.id }) }
        keep()
    }

    /** Writes what is shown to the phone (not a search: that is not a folder's list). Called off the main thread. */
    private fun keep() {
        val address = email ?: return
        val box = current?.id
        val old = cache?.takeIf { it.email.equals(address, ignoreCase = true) } ?: MailCache(address)
        val kept = if (box != null && search.isBlank()) old.lines + (box to lines) else old.lines
        val c = MailCache(address, mailboxes, box, kept.filterKeys { id -> mailboxes.any { it.id == id } })
        cache = c
        runCatching { cacheFile.writeText(c.encode()) }
    }

    /** The other accounts' unread mails in their inbox; one that does not answer keeps its last count. Off the main thread. */
    private suspend fun countOthers() {
        val mine = email
        val logins = account.all().filterNot { it.email.equals(mine, ignoreCase = true) }
        if (logins.isEmpty()) { others = emptyMap(); return }
        val counts = withContext(Dispatchers.IO) {
            logins.associate { login ->
                login.email to runCatching {
                    val c = otherClients.getOrPut(login.email.lowercase()) { MailClient(login) }
                    Jmap.readMailboxes(c.call(Jmap.mailboxes(c.session().accountId)).getValue("mb")).firstOrNull { it.role == "inbox" }?.unread
                }.getOrNull()
            }
        }
        if (email != mine) return // Switched meanwhile.
        others = logins.associate { it.email to (counts[it.email] ?: others[it.email] ?: 0) }
    }

    /** Runs [block] off the main thread; its result, or null with [problem] said in words. */
    private suspend fun <T> work(block: () -> T): T? {
        gate.acquire()
        busy = running.incrementAndGet() > 0
        problem = null
        return try {
            withContext(Dispatchers.IO) { block() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Stopped (another mail touched, another account…): not a problem to say, and it goes on stopping.
            throw e
        } catch (e: MailError) {
            problem = e.message; null
        } catch (e: IOException) {
            problem = "Pas de réponse du serveur mail"; null
        } catch (e: Exception) {
            android.util.Log.w("WuMail", "Unexpected answer", e)
            problem = "Réponse inattendue du serveur mail"; null
        } finally {
            busy = running.decrementAndGet() > 0
            gate.release()
        }
    }

    companion object {
        /** How much work may run side by side (a switch of account takes it all). */
        private const val GATE = 16

        /** Favoris' id: a view of the mails with a star, not a folder of the server. */
        const val FAV = "wumail:favoris"

        /** The folders' order: the inbox first, the bin last. */
        fun order(role: String?) = listOf("inbox", "flagged", "drafts", "sent", "archive", null, "junk", "trash").indexOf(role).let { if (it < 0) 5 else it }

        /** A folder's name in French, from its role (else its own name). */
        fun title(m: Mailbox) = when (m.role) {
            "inbox" -> "Réception"; "sent" -> "Envoyés"; "drafts" -> "Brouillons"; "trash" -> "Corbeille"
            "archive" -> "Archives"; "junk" -> "Indésirables"; else -> m.name
        }
    }
}
