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
        val local = Keychain(context).copies().firstOrNull()
        when {
            local == null -> false
            local.lastModified() <= (sentAt(context) ?: 0L) -> true
            else -> {
                val login = login(context) ?: return false
                val text = local.readText()
                val c = MailClient(login)
                val account = c.session().accountId
                val box = folder(c, account)
                val day = SimpleDateFormat("d MMMM yyyy 'à' HH:mm", Locale.FRANCE).format(Date(local.lastModified()))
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
                            put("subject", "Copie de secours WuOS · $day")
                            putJsonObject("bodyValues") { putJsonObject("b") { put("value", body) } }
                            putJsonArray("textBody") { add(buildJsonObject { put("partId", "b"); put("type", "text/plain") }) }
                        }
                    }
                }, "c"))
                if (Jmap.createdId(made["c"], "copy") == null) error("not created: " + Jmap.setErrors(made["c"]))
                // Older copies beyond the three newest: gone.
                val newest = c.call(newestIds(account, box, 50))["q"]?.let(Jmap::readIds).orEmpty()
                if (newest.size > KEEP) c.call(Jmap.destroy(account, newest.drop(KEEP)))
                prefs(context).edit().putLong("mailCopyAt", local.lastModified()).apply()
                true
            }
        }
    } catch (e: Exception) {
        runCatching { Journal.error(context, "Mots de passe", "Copie dans la boîte mail : " + e.javaClass.simpleName) }
        false
    }

    /** The newest copy in the mailbox (a new phone, or this one reset), or null. */
    fun fetch(context: Context): String? {
        val login = login(context) ?: return null
        val c = MailClient(login)
        val account = c.session().accountId
        val box = Jmap.readMailboxes(c.call(Jmap.mailboxes(account))["mb"] ?: return null).firstOrNull { it.name == FOLDER }?.id ?: return null
        val ids = c.call(newestIds(account, box, KEEP))["q"]?.let(Jmap::readIds).orEmpty()
        for (id in ids) {
            val got = c.call(Triple("Email/get", buildJsonObject {
                put("accountId", account)
                putJsonArray("ids") { add(JsonPrimitive(id)) }
                putJsonArray("properties") { add(JsonPrimitive("bodyValues")); add(JsonPrimitive("textBody")) }
                put("fetchTextBodyValues", true)
                put("maxBodyValueBytes", 5_000_000)
            }, "g"))["g"]
            bodyOf(got)?.let { extract(it) }?.let { return it }
        }
        return null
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
