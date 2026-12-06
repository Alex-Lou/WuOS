package app.wuos.passwords

import android.content.Context
import app.wuos.dash.Journal
import app.wuos.mail.Jmap
import app.wuos.mail.MailAccount
import app.wuos.mail.MailClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The rescue copy off the phone: kept as a mail in a folder of its own of the
 * memocat.fr mailbox (our server), so a lost or reset phone loses nothing.
 * Only the sealed copy goes there: without the code de secours it is useless.
 * Sent only when it changed; the three newest are kept, older ones go.
 * Blocking: from Dispatchers.IO or a background thread.
 */
object MailCopy {
    const val FOLDER = "WuOS · Coffre"
    private const val KEEP = 3

    private fun prefs(context: Context) = context.getSharedPreferences("passwords", Context.MODE_PRIVATE)

    /** The account it goes to: a memocat.fr one first, else the one shown in WuMail. */
    fun login(context: Context): MailAccount.Login? {
        val accounts = MailAccount(context)
        return accounts.all().firstOrNull { it.email.endsWith("@memocat.fr", ignoreCase = true) } ?: accounts.login
    }

    /** When the copy last reached the mailbox (null: never). */
    fun sentAt(context: Context): Long? = prefs(context).getLong("mailCopyAt", 0L).takeIf { it > 0 }

    /** The copy of this phone sent if newer than the one in the mailbox. True: the mailbox is up to date. */
    fun push(context: Context): Boolean = try {
        val keychain = Keychain(context)
        val local = keychain.copies().firstOrNull()
        val keys = local?.let { Rescue.keysOf(it.first) }
        when {
            local == null || keys == null -> false
            local.second <= (sentAt(context) ?: 0L) -> true
            else -> {
                val login = login(context) ?: return false
                val text = local.first
                val mark = Rescue.mark(keys.public)
                val c = MailClient(login)
                val account = c.session().accountId
                val box = folder(c, account)
                val day = SimpleDateFormat("d MMMM yyyy 'à' HH:mm", Locale.FRANCE).format(Date(local.second))
                val body = "Copie de secours de vos mots de passe WuOS, du $day.\n" +
                    "Elle est chiffrée : elle ne s'ouvre qu'avec votre code de secours, dans WuOS (Mots de passe › Restaurer).\n" +
                    "Ne la supprimez pas : WuOS garde lui-même les trois plus récentes.\n\n" + text
                val made = c.call(Triple("Email/set", buildJsonObject {
                    put("accountId", account)
                    putJsonObject("create") {
                        putJsonObject("copy") {
                            putJsonObject("mailboxIds") { put(box, true) }
                            putJsonObject("keywords") { put("\$seen", true) }
                            putJsonArray("from") { add(buildJsonObject { put("name", "WuOS"); put("email", login.email) }) }
                            putJsonArray("to") { add(buildJsonObject { put("email", login.email) }) }
                            put("subject", "Copie de secours WuOS · $day · clé $mark")
                            putJsonObject("bodyValues") { putJsonObject("b") { put("value", body) } }
                            putJsonArray("textBody") { add(buildJsonObject { put("partId", "b"); put("type", "text/plain") }) }
                        }
                    }
                }, "c"))
                if (Jmap.createdId(made["c"], "copy") == null) error("not created: " + Jmap.setErrors(made["c"]))
                // Older copies of this same key beyond the three newest: gone. Those of another code: never.
                val mine = subjects(c, account, box, 50).filter { (_, subject) -> subject.endsWith("clé $mark") }.map { it.first }
                if (mine.size > KEEP) c.call(Jmap.destroy(account, mine.drop(KEEP)))
                prefs(context).edit().putLong("mailCopyAt", local.second).apply()
                true
            }
        }
    } catch (e: Exception) {
        runCatching { Journal.error(context, "Mots de passe", "Copie dans la boîte mail : " + e.javaClass.simpleName) }
        false
    }

    /** The copies in the mailbox, newest first (a new phone, or this one reset; old codes' too): up to [limit]. */
    fun fetchAll(context: Context, limit: Int = 9): List<String> {
        val login = login(context) ?: return emptyList()
        val c = MailClient(login)
        val account = c.session().accountId
        val box = Jmap.readMailboxes(c.call(Jmap.mailboxes(account))["mb"] ?: return emptyList()).firstOrNull { it.name == FOLDER }?.id ?: return emptyList()
        val ids = c.call(newestIds(account, box, limit))["q"]?.let(Jmap::readIds).orEmpty()
        val found = mutableListOf<String>()
        for (id in ids) {
            val got = c.call(Triple("Email/get", buildJsonObject {
                put("accountId", account)
                putJsonArray("ids") { add(JsonPrimitive(id)) }
                putJsonArray("properties") { add(JsonPrimitive("bodyValues")); add(JsonPrimitive("textBody")) }
                put("fetchTextBodyValues", true)
                put("maxBodyValueBytes", 5_000_000)
            }, "g"))["g"]
            bodyOf(got)?.let { extract(it) }?.let { found.add(it) }
        }
        return found
    }

    /** Each mail of [box] with its subject, newest first. */
    private fun subjects(c: MailClient, account: String, box: String, limit: Int): List<Pair<String, String>> {
        val got = c.call(newestIds(account, box, limit), Triple("Email/get", buildJsonObject {
            put("accountId", account)
            putJsonObject("#ids") { put("resultOf", "q"); put("name", "Email/query"); put("path", "/ids") }
            putJsonArray("properties") { add(JsonPrimitive("id")); add(JsonPrimitive("subject")) }
        }, "s"))
        val order = got["q"]?.let(Jmap::readIds).orEmpty()
        val subject = (got["s"]?.get("list") as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            id to (o["subject"]?.jsonPrimitive?.contentOrNull ?: "")
        }.toMap()
        return order.map { it to subject[it].orEmpty() }
    }

    /** The sealed copy inside a mail's text (« WURS1:… »), line breaks the server may add removed. */
    fun extract(text: String): String? =
        Regex("""WURS1:[A-Za-z0-9+/=\s]+""").find(text)?.value?.filterNot { it.isWhitespace() }?.takeIf { Rescue.isFile(it) }

    private fun bodyOf(a: JsonObject?): String? {
        val mail = (a?.get("list") as? JsonArray)?.firstOrNull()?.jsonObject ?: return null
        val values = mail["bodyValues"] as? JsonObject ?: return null
        return values.values.joinToString("\n") { (it as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull.orEmpty() }
    }

    private fun folder(c: MailClient, account: String): String {
        Jmap.readMailboxes(c.call(Jmap.mailboxes(account))["mb"] ?: error("no mailboxes")).firstOrNull { it.name == FOLDER }?.let { return it.id }
        return Jmap.createdId(c.call(Jmap.newMailbox(account, FOLDER))["mbs"], "box") ?: error("no folder")
    }

    private fun newestIds(account: String, box: String, limit: Int) = Triple("Email/query", buildJsonObject {
        put("accountId", account)
        putJsonObject("filter") { put("inMailbox", box) }
        putJsonArray("sort") { add(buildJsonObject { put("property", "receivedAt"); put("isAscending", false) }) }
        put("limit", limit)
    }, "q")
}
