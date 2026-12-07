package app.wuos.panel

import app.wuos.panel.ShieldPackets.put16
import app.wuos.panel.ShieldPackets.u16

/**
 * The few DNS messages the Bouclier reads and writes, pure Kotlin: the
 * question of a query, the « no such name » (NXDOMAIN) of a blocked one, the
 * SERVFAIL when Quad9 does not answer (the app then simply asks again), and
 * the TTL of an answer for [DnsCache].
 */
object ShieldDns {
    const val NXDOMAIN = 3
    const val SERVFAIL = 2

    /** A query's first question: [name] in lower case without the final dot; [end]: where it ends in the message. */
    class Question(val name: String, val type: Int, val cls: Int, val end: Int) {
        val key get() = "$name/$type/$cls"
    }

    /** The question of query [dns], or null if it is not a plain query (an answer, no question, a broken name). */
    fun question(dns: ByteArray): Question? {
        if (dns.size < 12 || dns[2].toInt() and 0x80 != 0 || u16(dns, 4) < 1) return null
        val name = StringBuilder()
        var p = 12
        while (true) {
            if (p >= dns.size) return null
            val len = dns[p].toInt() and 0xff
            p++
            if (len == 0) break
            // A pointer (compression) never starts a query's name; a label is at most 63.
            if (len > 63 || p + len > dns.size) return null
            if (name.isNotEmpty()) name.append('.')
            for (i in p until p + len) name.append((dns[i].toInt() and 0xff).toChar().lowercaseChar())
            if (name.length > 253) return null
            p += len
        }
        if (p + 4 > dns.size) return null
        return Question(name.toString(), u16(dns, p), u16(dns, p + 2), p + 4)
    }

    /** The answer to [query] with no records and [rcode]: same ID, its question echoed, RD copied, RA set. */
    fun refuse(query: ByteArray, q: Question, rcode: Int): ByteArray {
        val out = ByteArray(q.end)
        query.copyInto(out, 0, 0, q.end)
        // QR=1, the opcode and RD as asked; RA=1, the rcode; one question, nothing else.
        out[2] = (0x80 or (query[2].toInt() and 0x79)).toByte()
        out[3] = (0x80 or rcode).toByte()
        put16(out, 4, 1)
        put16(out, 6, 0)
        put16(out, 8, 0)
        put16(out, 10, 0)
        return out
    }

    /** [answer] with the ID of [query] (a cached answer handed to a new query). */
    fun withId(answer: ByteArray, query: ByteArray): ByteArray = answer.copyOf().also {
        it[0] = query[0]
        it[1] = query[1]
    }

    fun id(dns: ByteArray) = u16(dns, 0)

    /**
     * How long [answer] may be kept, in seconds: the smallest TTL of its
     * answer and authority records; null when it must not be kept (an error,
     * a truncated answer, an unreadable one). No record (« no such name »): 0,
     * the floor of the cache then applies.
     */
    fun ttl(answer: ByteArray): Int? {
        if (answer.size < 12) return null
        val rcode = answer[3].toInt() and 0x0f
        if (rcode != 0 && rcode != NXDOMAIN) return null
        if (answer[2].toInt() and 0x02 != 0) return null // truncated
        var p = 12
        repeat(u16(answer, 4)) { p = skipName(answer, p) + 4 }
        var min: Long? = null
        repeat(u16(answer, 6) + u16(answer, 8)) {
            p = skipName(answer, p)
            if (p + 10 > answer.size) return null
            val ttl = (u16(answer, p + 4).toLong() shl 16) or u16(answer, p + 6).toLong()
            min = minOf(min ?: ttl, ttl)
            p += 10 + u16(answer, p + 8)
        }
        if (p > answer.size) return null
        return min?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0
    }

    private fun skipName(b: ByteArray, from: Int): Int {
        var p = from
        while (p < b.size) {
            val len = b[p].toInt() and 0xff
            if (len == 0) return p + 1
            if (len and 0xc0 == 0xc0) return p + 2
            p += len + 1
        }
        return b.size + 1
    }
}

/**
 * The last answers, in memory only, so a name asked again soon needs no trip
 * to Quad9 (fewer radio wake-ups: battery). An answer is kept its TTL, at
 * least [FLOOR_S] and at most [CAP_S]; [MAX] answers at most, the least
 * recently used going first. Emptied when the Bouclier stops.
 */
class DnsCache(private val now: () -> Long = System::currentTimeMillis) {
    private class Entry(val answer: ByteArray, val until: Long)

    private val map = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > MAX
    }

    /** The answer kept for [q], given the ID of [query]; null if none or too old. */
    @Synchronized fun get(q: ShieldDns.Question, query: ByteArray): ByteArray? {
        val e = map[q.key] ?: return null
        if (now() >= e.until) {
            map.remove(q.key)
            return null
        }
        return ShieldDns.withId(e.answer, query)
    }

    @Synchronized fun put(q: ShieldDns.Question, answer: ByteArray) {
        val ttl = ShieldDns.ttl(answer) ?: return
        map[q.key] = Entry(answer, now() + ttl.coerceIn(FLOOR_S, CAP_S) * 1000L)
    }

    @Synchronized fun clear() = map.clear()

    @get:Synchronized val size get() = map.size

    companion object {
        const val MAX = 500
        const val FLOOR_S = 30
        const val CAP_S = 600
    }
}
