package app.wuos.mail

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Someone in a mail: a name (may be empty) and an address. */
@Serializable
data class Address(val name: String, val email: String) {
    val shown: String get() = name.ifBlank { email }
}

/** A folder of the account; [role] « inbox », « sent », « drafts », « trash », « archive », « junk », or null for one made by hand. */
@Serializable
data class Mailbox(val id: String, val name: String, val role: String?, val unread: Int, val total: Int)

/** A mail in a list: enough to show its line. [at]: when it arrived (ISO, UTC). */
@Serializable
data class MailLine(
    val id: String, val subject: String, val from: Address?, val at: String, val preview: String,
    val unread: Boolean, val flagged: Boolean, val mailboxIds: Set<String>,
)

/** A mail opened: who, to whom, its text (an HTML one comes as HTML, made readable by the screen). */
data class Mail(
    val id: String, val subject: String, val from: Address?, val to: List<Address>, val cc: List<Address>, val at: String,
    val text: String, val html: Boolean, val messageId: String?, val references: List<String>, val mailboxIds: Set<String>,
    val unread: Boolean = false, val flagged: Boolean = false,
    /** Its HTML as written (bold, highlights…), when it has one; empty otherwise. */
    val htmlText: String = "",
)

/** Who sends: the account's identity (its address and name). */
data class Identity(val id: String, val name: String, val email: String)

/** Where the account's mail lives, once logged in (the JMAP session); [eventSourceUrl]: where the server tells of changes (may be empty). */
data class Session(val apiUrl: String, val accountId: String, val eventSourceUrl: String = "")

/**
 * The words WuMail says to the mail server (JMAP, RFC 8620 and 8621, what
 * Stalwart speaks), and how it reads the answers. Without Android or the
 * network: tested on its own (JmapTest).
 */
object Jmap {
    val json = Json { ignoreUnknownKeys = true }

    private const val MAIL = "urn:ietf:params:jmap:mail"
    private val USING = listOf("urn:ietf:params:jmap:core", MAIL, "urn:ietf:params:jmap:submission")

    /** The session: its API address and the mail account (null when the server has no mail account for us). */
    fun session(body: String, base: String): Session? {
        val o = json.parseToJsonElement(body).jsonObject
        val api = o.str("apiUrl") ?: return null
        val account = o["primaryAccounts"]?.jsonObject?.str(MAIL) ?: return null
        // Always on the server logged in to (the password goes nowhere else): a path is put on it, and so is
        // an address naming another host (a server knowing itself by an inside name, « https://vm/jmap/ »).
        fun here(url: String) = base.trimEnd('/') + "/" + Regex("""^https?://[^/]+""").replace(url, "").trimStart('/')
        return Session(here(api), account, o.str("eventSourceUrl")?.let(::here).orEmpty())
    }

    /** The push address from the session's template: every change, kept open, a ping each minute (RFC 8620 §7.3). */
    fun pushUrl(template: String): String =
        template.replace("{types}", "*").replace("{closeafter}", "no").replace("{ping}", "60")

    /** A line of the push stream that tells of a change (not a ping). */
    fun isChange(line: String): Boolean = line.startsWith("data:") && "\"changed\"" in line

    /** One request with several method calls: each `[name, arguments, tag]`. */
    fun request(vararg calls: Triple<String, JsonObject, String>): String = buildJsonObject {
        putJsonArray("using") { USING.forEach { add(JsonPrimitive(it)) } }
        putJsonArray("methodCalls") {
            calls.forEach { (name, args, tag) -> add(buildJsonArray { add(JsonPrimitive(name)); add(args); add(JsonPrimitive(tag)) }) }
        }
    }.toString()

    /** The answers, by tag. An « error » answer is thrown with its type. */
    fun answers(body: String): Map<String, JsonObject> {
        val out = mutableMapOf<String, JsonObject>()
        json.parseToJsonElement(body).jsonObject["methodResponses"]!!.jsonArray.forEach { r ->
            val (name, args, tag) = r.jsonArray.let { Triple(it[0].str()!!, it[1].jsonObject, it[2].str()!!) }
            if (name == "error") throw MailError(args.str("type") ?: "error", args.str("description"))
            out[tag] = args
        }
        return out
    }

    // ------------------------------------------------------------ what is asked

    fun mailboxes(account: String) = Triple("Mailbox/get", buildJsonObject {
        put("accountId", account)
        put("ids", JsonNull)
        putJsonArray("properties") { listOf("id", "name", "role", "unreadEmails", "totalEmails").forEach { add(JsonPrimitive(it)) } }
    }, "mb")

    fun identities(account: String) = Triple("Identity/get", buildJsonObject { put("accountId", account); put("ids", JsonNull) }, "id")

    /** An identity to send with, for an account that has none yet. */
    fun newIdentity(account: String, name: String, email: String) = Triple("Identity/set", buildJsonObject {
        put("accountId", account)
        putJsonObject("create") { putJsonObject("me") { put("name", name); put("email", email) } }
    }, "ni")

    /** The id the server gave to what was created under [key] (« draft », « me »…). */
    fun createdId(a: JsonObject?, key: String): String? = a?.get("created")?.jsonObjectOrNull()?.get(key)?.jsonObjectOrNull()?.str("id")

    /** The newest mails of [mailbox] (or matching [search] in all of them), then their lines; [unreadOnly]: those not read yet. */
    fun list(account: String, mailbox: String?, search: String?, limit: Int = 60, unreadOnly: Boolean = false, flagged: Boolean = false): Array<Triple<String, JsonObject, String>> = arrayOf(
        Triple("Email/query", buildJsonObject {
            put("accountId", account)
            putJsonObject("filter") {
                if (mailbox != null) put("inMailbox", mailbox)
                if (!search.isNullOrBlank()) put("text", search)
                if (unreadOnly) put("notKeyword", "\$seen")
                if (flagged) put("hasKeyword", "\$flagged")
            }
            putJsonArray("sort") { add(buildJsonObject { put("property", "receivedAt"); put("isAscending", false) }) }
            put("limit", limit)
            put("collapseThreads", false)
        }, "q"),
        Triple("Email/get", buildJsonObject {
            put("accountId", account)
            putJsonObject("#ids") { put("resultOf", "q"); put("name", "Email/query"); put("path", "/ids") }
            putJsonArray("properties") {
                listOf("id", "subject", "from", "receivedAt", "preview", "keywords", "mailboxIds").forEach { add(JsonPrimitive(it)) }
            }
        }, "l"),
    )

    /** The ids of every mail of [mailbox] (up to [limit]): to empty it, or to see what is in it. */
    fun ids(account: String, mailbox: String, limit: Int = 1000) = Triple("Email/query", buildJsonObject {
        put("accountId", account)
        putJsonObject("filter") { put("inMailbox", mailbox) }
        put("limit", limit)
    }, "ids")

    fun readIds(a: JsonObject): List<String> = (a["ids"] as? JsonArray)?.mapNotNull { it.str() }.orEmpty()

    /** A folder made by hand, renamed, or gone (its mails must be moved out first: the server keeps a folder that holds some). */
    fun newMailbox(account: String, name: String) = Triple("Mailbox/set", buildJsonObject {
        put("accountId", account)
        putJsonObject("create") { putJsonObject("box") { put("name", name); put("parentId", JsonNull) } }
    }, "mbs")

    fun renameMailbox(account: String, id: String, name: String) = Triple("Mailbox/set", buildJsonObject {
        put("accountId", account)
        putJsonObject("update") { putJsonObject(id) { put("name", name) } }
    }, "mbs")

    fun destroyMailbox(account: String, id: String) = Triple("Mailbox/set", buildJsonObject {
        put("accountId", account)
        putJsonArray("destroy") { add(JsonPrimitive(id)) }
        put("onDestroyRemoveEmails", false)
    }, "mbs")

    fun open(account: String, id: String) = Triple("Email/get", buildJsonObject {
        put("accountId", account)
        putJsonArray("ids") { add(JsonPrimitive(id)) }
        whole()
    }, "o")

    /**
     * Everything written between this account and [email] (sent by them, or
     * to them), the newest [limit], whole: a conversation shown as letters.
     */
    fun conversation(account: String, email: String, limit: Int = 30): Array<Triple<String, JsonObject, String>> = arrayOf(
        Triple("Email/query", buildJsonObject {
            put("accountId", account)
            putJsonObject("filter") {
                put("operator", "OR")
                putJsonArray("conditions") {
                    add(buildJsonObject { put("from", email) })
                    add(buildJsonObject { put("to", email) })
                }
            }
            putJsonArray("sort") { add(buildJsonObject { put("property", "receivedAt"); put("isAscending", false) }) }
            put("limit", limit)
        }, "cq"),
        Triple("Email/get", buildJsonObject {
            put("accountId", account)
            putJsonObject("#ids") { put("resultOf", "cq"); put("name", "Email/query"); put("path", "/ids") }
            whole()
        }, "cg"),
    )

    /** What a mail opened needs: who, to whom, its text (plain and HTML), its thread, its folders, read or not. */
    private fun kotlinx.serialization.json.JsonObjectBuilder.whole() {
        putJsonArray("properties") {
            listOf("id", "subject", "from", "to", "cc", "receivedAt", "messageId", "references", "textBody", "htmlBody", "bodyValues", "mailboxIds", "keywords")
                .forEach { add(JsonPrimitive(it)) }
        }
        put("fetchTextBodyValues", true)
        put("fetchHTMLBodyValues", true)
        put("maxBodyValueBytes", 512_000)
    }

    /** Changes to mails: each id with the patch for it (« keywords/$seen »: true, « mailboxIds »: {…}). */
    fun update(account: String, patches: Map<String, JsonObject>) = Triple("Email/set", buildJsonObject {
        put("accountId", account)
        putJsonObject("update") { patches.forEach { (id, p) -> put(id, p) } }
    }, "u")

    fun destroy(account: String, ids: List<String>) = Triple("Email/set", buildJsonObject {
        put("accountId", account)
        putJsonArray("destroy") { ids.forEach { add(JsonPrimitive(it)) } }
    }, "d")

    fun seen(on: Boolean) = buildJsonObject { put("keywords/\$seen", if (on) JsonPrimitive(true) else JsonNull) }
    fun flagged(on: Boolean) = buildJsonObject { put("keywords/\$flagged", if (on) JsonPrimitive(true) else JsonNull) }
    fun moveTo(mailbox: String) = inMailboxes(setOf(mailbox))
    /** Back where a mail was (undo): all its folders. */
    fun inMailboxes(ids: Set<String>) = buildJsonObject { putJsonObject("mailboxIds") { ids.forEach { put(it, true) } } }

    /**
     * Sending: the mail written into Drafts, then handed to the server to send;
     * once sent, it leaves Drafts for Sent. [replyTo]: the mail answered (its
     * thread is kept); [html]: the same text with its look, when it has one.
     */
    fun send(
        account: String, identity: Identity, to: List<Address>, cc: List<Address>, subject: String, text: String,
        drafts: String, sent: String?, replyTo: Mail?, html: String = "",
    ): Array<Triple<String, JsonObject, String>> {
        val mail = draftMail(identity, to, cc, subject, text, drafts, replyTo, html)
        return arrayOf(
            Triple("Email/set", buildJsonObject { put("accountId", account); putJsonObject("create") { put("draft", mail) } }, "c"),
            Triple("EmailSubmission/set", buildJsonObject {
                put("accountId", account)
                putJsonObject("create") { putJsonObject("s") { put("emailId", "#draft"); put("identityId", identity.id) } }
                putJsonObject("onSuccessUpdateEmail") {
                    putJsonObject("#s") {
                        put("mailboxIds/$drafts", JsonNull)
                        if (sent != null) put("mailboxIds/$sent", true)
                        put("keywords/\$draft", JsonNull)
                    }
                }
            }, "s"),
        )
    }

    /**
     * A mail kept in Drafts, not sent; [replaces]: the draft it was before
     * (a mail cannot be changed once written: the old one goes, the new one stays).
     */
    fun saveDraft(
        account: String, identity: Identity, to: List<Address>, cc: List<Address>, subject: String, text: String,
        drafts: String, replyTo: Mail?, html: String, replaces: String?,
    ) = Triple("Email/set", buildJsonObject {
        put("accountId", account)
        putJsonObject("create") { put("draft", draftMail(identity, to, cc, subject, text, drafts, replyTo, html)) }
        if (replaces != null) putJsonArray("destroy") { add(JsonPrimitive(replaces)) }
    }, "c")

    /** The mail as written, in Drafts: what [send] sends and [saveDraft] keeps. */
    private fun draftMail(
        identity: Identity, to: List<Address>, cc: List<Address>, subject: String, text: String, drafts: String, replyTo: Mail?, html: String,
    ): JsonObject {
        fun addresses(list: List<Address>) = buildJsonArray {
            list.forEach { a -> add(buildJsonObject { if (a.name.isNotBlank()) put("name", a.name); put("email", a.email) }) }
        }
        val mail = buildJsonObject {
            putJsonObject("mailboxIds") { put(drafts, true) }
            putJsonObject("keywords") { put("\$draft", true); put("\$seen", true) }
            put("from", addresses(listOf(Address(identity.name, identity.email))))
            put("to", addresses(to))
            if (cc.isNotEmpty()) put("cc", addresses(cc))
            put("subject", subject)
            replyTo?.messageId?.let { id ->
                putJsonArray("inReplyTo") { add(JsonPrimitive(id)) }
                putJsonArray("references") { (replyTo.references + id).forEach { add(JsonPrimitive(it)) } }
            }
            putJsonObject("bodyValues") {
                putJsonObject("b") { put("value", text) }
                if (html.isNotBlank()) putJsonObject("h") { put("value", html) }
            }
            putJsonArray("textBody") { add(buildJsonObject { put("partId", "b"); put("type", "text/plain") }) }
            // With its look (bold, highlights…): the same mail in HTML too; mail apps show that one.
            if (html.isNotBlank()) putJsonArray("htmlBody") { add(buildJsonObject { put("partId", "h"); put("type", "text/html") }) }
        }
        return mail
    }

    // ------------------------------------------------------------ what comes back

    fun readMailboxes(a: JsonObject): List<Mailbox> = a.list().map { m ->
        Mailbox(m.str("id")!!, m.str("name").orEmpty(), m.str("role"), m.int("unreadEmails"), m.int("totalEmails"))
    }

    fun readIdentities(a: JsonObject): List<Identity> = a.list().map { Identity(it.str("id")!!, it.str("name").orEmpty(), it.str("email").orEmpty()) }

    fun readLines(a: JsonObject): List<MailLine> = a.list().map { m ->
        val keywords = m["keywords"]?.jsonObjectOrNull()?.keys.orEmpty()
        MailLine(
            m.str("id")!!, m.str("subject").orEmpty(), addresses(m["from"]).firstOrNull(), m.str("receivedAt").orEmpty(),
            m.str("preview").orEmpty(), unread = "\$seen" !in keywords, flagged = "\$flagged" in keywords,
            mailboxIds = m["mailboxIds"]?.jsonObjectOrNull()?.keys.orEmpty(),
        )
    }

    fun readMail(a: JsonObject): Mail? = readMails(a).firstOrNull()

    /** The mails of an Email/get, oldest first. */
    fun readMails(a: JsonObject): List<Mail> = a.list().map(::mailOf).sortedBy { it.at }

    private fun mailOf(m: JsonObject): Mail {
        val values = m["bodyValues"]?.jsonObjectOrNull()
        fun bodyOf(key: String): Pair<String, Boolean>? {
            val parts = (m[key] as? JsonArray)?.map { it.jsonObject } ?: return null
            if (parts.isEmpty()) return null
            val text = parts.joinToString("\n") { p -> values?.get(p.str("partId"))?.jsonObjectOrNull()?.str("value").orEmpty() }
            return text to parts.any { it.str("type") == "text/html" }
        }
        // The plain text when the mail has one, else its HTML.
        val (text, html) = bodyOf("textBody")?.takeIf { it.first.isNotBlank() } ?: bodyOf("htmlBody") ?: ("" to false)
        val htmlText = bodyOf("htmlBody")?.takeIf { it.second }?.first.orEmpty()
        return Mail(
            m.str("id")!!, m.str("subject").orEmpty(), addresses(m["from"]).firstOrNull(), addresses(m["to"]), addresses(m["cc"]),
            m.str("receivedAt").orEmpty(), text, html,
            (m["messageId"] as? JsonArray)?.firstOrNull()?.str(), (m["references"] as? JsonArray)?.mapNotNull { it.str() }.orEmpty(),
            m["mailboxIds"]?.jsonObjectOrNull()?.keys.orEmpty(),
            unread = m["keywords"]?.jsonObjectOrNull()?.let { "\$seen" !in it.keys } ?: false,
            flagged = m["keywords"]?.jsonObjectOrNull()?.let { "\$flagged" in it.keys } ?: false,
            htmlText = htmlText,
        )
    }

    /** The errors of an Email/set or EmailSubmission/set answer (« notCreated », « notUpdated »…), as one sentence; null when none. */
    fun setErrors(a: JsonObject?): String? {
        a ?: return null
        val errors = listOf("notCreated", "notUpdated", "notDestroyed").flatMap { k ->
            a[k]?.jsonObjectOrNull()?.values?.map { e -> e.jsonObjectOrNull()?.let { it.str("description") ?: it.str("type") } ?: "erreur" }.orEmpty()
        }
        return errors.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** « Paul <paul@x.fr>, anne@y.fr » → the addresses; null when one of them is not an address. */
    fun parseAddresses(text: String): List<Address>? {
        val out = text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.map { part ->
            val m = Regex("""^(.*?)\s*<([^<>\s]+@[^<>\s]+\.[^<>\s]+)>$""").find(part)
            when {
                m != null -> Address(m.groupValues[1].trim().trim('"'), m.groupValues[2])
                Regex("""^[^@\s<>]+@[^@\s<>]+\.[^@\s<>]+$""").matches(part) -> Address("", part)
                else -> return null
            }
        }
        return out
    }

    private fun addresses(e: JsonElement?): List<Address> = (e as? JsonArray)?.mapNotNull { x ->
        x.jsonObjectOrNull()?.let { Address(it.str("name").orEmpty(), it.str("email") ?: return@mapNotNull null) }
    }.orEmpty()

    private fun JsonObject.list(): List<JsonObject> = (this["list"] as? JsonArray)?.map { it.jsonObject }.orEmpty()
    private fun JsonObject.str(key: String): String? = this[key]?.str()
    private fun JsonObject.int(key: String): Int = (this[key] as? JsonPrimitive)?.intOrNull ?: 0
    private fun JsonElement.str(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject
}

/** The server said no: [type] as JMAP names it (« unknownMethod », « forbidden »…). */
class MailError(val type: String, description: String?) : Exception(description ?: type)
