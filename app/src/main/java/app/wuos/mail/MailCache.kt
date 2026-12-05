package app.wuos.mail

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What WuMail last read from the server, kept on the phone (the app's own
 * private files) so the list shows at once when it opens, then is refreshed.
 * The folders, and the lines last seen in each (by folder id). Never the
 * mails' bodies, never the password.
 */
@Serializable
data class MailCache(
    val email: String,
    val mailboxes: List<Mailbox> = emptyList(),
    val current: String? = null,
    val lines: Map<String, List<MailLine>> = emptyMap(),
) {
    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** The cache read back; null when it is not there, damaged, or another account's. */
        fun decode(text: String?, email: String?): MailCache? {
            if (text.isNullOrBlank() || email.isNullOrBlank()) return null
            val c = runCatching { json.decodeFromString(serializer(), text) }.getOrNull() ?: return null
            return c.takeIf { it.email.equals(email, ignoreCase = true) }
        }
    }
}
