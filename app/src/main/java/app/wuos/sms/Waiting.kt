package app.wuos.sms

import org.json.JSONObject
import java.io.File

/**
 * The received SMS Android refused to keep (its messages busy, the SMS app being changed…): put aside in a file of
 * WuOS, one a line, and kept in the phone's messages as soon as it accepts. Android gives an SMS once only: without
 * this it would be lost. Without Android but its JSON: tested (WaitingTest).
 */
class Waiting(private val file: File) {
    data class One(val address: String, val body: String, val at: Long, val sentAt: Long, val subId: Int)

    fun add(one: One) = synchronized(LOCK) { file.appendText(line(one) + "\n") }

    /** Tries each again with [keep] (true once kept): the refused ones stay for the next time. How many were kept. */
    fun retry(keep: (One) -> Boolean): Int = synchronized(LOCK) {
        if (!file.exists()) return 0
        val all = file.readLines().filter { it.isNotBlank() }
        // A line cut short (the phone stopped while writing) is dropped: nothing could be read of it.
        val left = all.mapNotNull(::read).filterNot(keep)
        if (left.isEmpty()) file.delete()
        else {
            val next = File(file.path + ".new")
            next.writeText(left.joinToString("") { line(it) + "\n" })
            if (!next.renameTo(file)) { file.writeText(next.readText()); next.delete() }
        }
        all.size - left.size
    }

    private fun line(o: One) = JSONObject().put("a", o.address).put("b", o.body).put("t", o.at).put("s", o.sentAt).put("i", o.subId).toString()

    private fun read(line: String): One? = runCatching {
        JSONObject(line).let { One(it.getString("a"), it.getString("b"), it.getLong("t"), it.getLong("s"), it.getInt("i")) }
    }.getOrNull()

    private companion object { val LOCK = Any() }
}
