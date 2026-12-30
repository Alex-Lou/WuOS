package app.wuos.phone

import app.wuos.home.JsonStore
import app.wuos.sms.Mms
import app.wuos.sms.Sms
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Téléphone and Messages' state: contacts, calls, SIMs, conversations, and the
 * conversation open. Read again when a screen opens ([watch]) and each time
 * Android says something changed (a call, an SMS, a contact), only while a
 * screen looks. Everything changes on the main thread.
 */
class PhoneStore(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext

    var people by mutableStateOf<List<Person>>(emptyList()); private set
    var directory by mutableStateOf<Map<String, Person>>(emptyMap()); private set
    var calls by mutableStateOf<List<CallGroup>>(emptyList()); private set
    /** A text another app asked to send (« send an SMS to… »): put in the message field. */
    var draft by mutableStateOf<String?>(null)
    /** A number another app asked to compose (DialActivity): the keypad opens with it. */
    var dialing by mutableStateOf<String?>(null)
    var sims by mutableStateOf<List<Sim>>(emptyList()); private set
    var conversations by mutableStateOf<List<Conversation>>(emptyList()); private set
    /** Read once at least (to tell « loading » from « nothing »). */
    var loaded by mutableStateOf(false); private set

    /** The conversation open: its id (null: not created yet), its numbers, its messages. */
    var thread by mutableStateOf<Long?>(null); private set
    var threadWith by mutableStateOf<List<String>>(emptyList()); private set
    var messages by mutableStateOf<List<Message>>(emptyList()); private set

    /** Per conversation: its SIM, and the archived ones (kept on the phone). */
    private val choicesFile = JsonStore(app, "threads.json", ThreadChoices.serializer())
    var choices by mutableStateOf(choicesFile.load() ?: ThreadChoices()); private set

    private fun change(new: ThreadChoices) { choices = new; scope.launch(Dispatchers.IO) { choicesFile.save(new) } }

    /** The SIM chosen for the conversation open (null: asked each time). */
    val threadSim: Sim? get() = choices.sims[ThreadChoices.who(threadWith)]?.let { id -> sims.firstOrNull { it.subId == id } }

    fun setThreadSim(sim: Sim?) {
        val who = ThreadChoices.who(threadWith)
        change(choices.copy(sims = if (sim == null) choices.sims - who else choices.sims + (who to sim.subId)))
    }

    fun archive(threadId: Long, on: Boolean) =
        change(choices.copy(archived = if (on) choices.archived + (threadId to System.currentTimeMillis()) else choices.archived - threadId))

    /** Erases a conversation (SMS and MMS; the one open unless told): WuOS must be the SMS app. False if Android refused. */
    suspend fun deleteThread(which: Long? = thread): Boolean {
        val id = which ?: return false
        val ok = withContext(Dispatchers.IO) {
            runCatching { app.contentResolver.delete(android.net.Uri.parse("content://mms-sms/conversations/$id"), null, null) > 0 }.getOrDefault(false)
        }
        if (ok) { archive(id, false); if (thread == id) close(); soon() }
        return ok
    }

    /** Erases one message: WuOS must be the SMS app. False if Android refused. */
    suspend fun delete(m: Message): Boolean = withContext(Dispatchers.IO) { Sms.delete(app, m.id) }.also { soon() }

    /** An SMS « Non envoyé », sent again on its SIM; the failed one goes only once Android took the new one. */
    suspend fun sendAgain(m: Message): Boolean {
        val to = m.address ?: threadWith.singleOrNull() ?: return false
        val ok = withContext(Dispatchers.IO) {
            PhoneData.send(app, to, m.text, sims.firstOrNull { it.subId == m.subId } ?: threadSim).also { if (it) Sms.delete(app, m.id) }
        }
        soon()
        return ok
    }

    fun markRead(threadId: Long) { scope.launch { withContext(Dispatchers.IO) { Sms.markRead(app, threadId) }; soon() } }

    private var watchers = 0
    private var again: Job? = null
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = soon()
    }

    fun watch(): () -> Unit {
        if (watchers++ == 0) {
            listOf(CallLog.Calls.CONTENT_URI, ContactsContract.Contacts.CONTENT_URI, Uri.parse("content://mms-sms/"), Uri.parse("content://sms/"))
                .forEach { runCatching { app.contentResolver.registerContentObserver(it, true, observer) } }
            reload()
        }
        var done = false
        return {
            if (!done) {
                done = true
                if (--watchers == 0) runCatching { app.contentResolver.unregisterContentObserver(observer) }
            }
        }
    }

    /** Read everything again (after a permission was given, for example). */
    fun reload() {
        scope.launch {
            val read = withContext(Dispatchers.IO) {
                Sms.keepWaiting(app)
                // A message arrived in the conversation being looked at: read, too.
                thread?.takeIf { watchers > 0 && messages.isNotEmpty() }?.let { Sms.markRead(app, it) }
                val p = PhoneData.people(app)
                Snapshot(p, PhoneText.directory(p), PhoneText.groupCalls(PhoneData.calls(app)), PhoneData.sims(app), PhoneData.conversations(app),
                    thread?.let { PhoneData.messages(app, it) })
            }
            people = read.people
            directory = read.directory
            calls = read.calls
            sims = read.sims
            conversations = read.conversations
            read.messages?.let { messages = it }
            loaded = true
        }
    }

    private class Snapshot(val people: List<Person>, val directory: Map<String, Person>, val calls: List<CallGroup>, val sims: List<Sim>, val conversations: List<Conversation>, val messages: List<Message>?)

    /** Several changes at once (an SMS writes several rows): read once, a moment later. */
    private fun soon() {
        again?.cancel()
        again = scope.launch { delay(300); reload() }
    }

    fun open(c: Conversation) {
        thread = c.threadId
        threadWith = c.addresses
        messages = emptyList()
        loadThread()
    }

    /** A conversation with this number (from a contact or the keypad): Android's own, or a new one. */
    fun openWith(number: String) {
        threadWith = listOf(number)
        messages = emptyList()
        thread = conversations.firstOrNull { it.addresses.size == 1 && PhoneText.sameNumber(it.addresses[0], number) }?.threadId
        scope.launch {
            if (thread == null) thread = withContext(Dispatchers.IO) { PhoneData.threadOf(app, number) }
            loadThread()
        }
    }

    fun close() {
        thread = null
        threadWith = emptyList()
        messages = emptyList()
    }

    private fun loadThread() {
        val id = thread ?: return
        scope.launch {
            messages = withContext(Dispatchers.IO) {
                // Shown: read (when WuOS is the SMS app; else Android's app keeps that).
                Sms.markRead(app, id)
                PhoneData.messages(app, id)
            }
        }
    }

    /** Sends to everyone in the conversation (one SMS each, as Android does without MMS). */
    suspend fun send(text: String, sim: Sim?): Boolean {
        val to = threadWith
        if (to.isEmpty() || text.isBlank()) return false
        val ok = withContext(Dispatchers.IO) { to.all { PhoneData.send(app, it, text.trim(), sim) } }
        if (ok && thread == null) thread = withContext(Dispatchers.IO) { PhoneData.threadOf(app, to[0]) }
        soon()
        return ok
    }

    /** A photo (and [text]) as an MMS to everyone in the conversation (WuOS being the SMS app). */
    suspend fun sendPhoto(photo: android.net.Uri, text: String, sim: Sim?): Boolean {
        val to = threadWith
        if (to.isEmpty()) return false
        val ok = withContext(Dispatchers.IO) { Mms.send(app, to, photo, text, sim?.subId ?: -1) }
        if (ok && thread == null) thread = withContext(Dispatchers.IO) { PhoneData.threadOf(app, to[0]) }
        soon()
        return ok
    }

    fun call(number: String, sim: Sim?) = PhoneData.call(app, number, sim)
}
