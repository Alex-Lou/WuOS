package app.wuos.sms

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * The MMS's own binary form (OMA MMS encapsulation, WAP/WSP encoding), the
 * little WuOS needs of it: read the notice of an MMS waiting (m-notification-ind),
 * read the MMS downloaded (m-retrieve-conf), write the answer « received »
 * (m-notifyresp-ind) and an MMS to send (m-send-req). Plain Kotlin, tested.
 */
object Pdu {
    // Message types (X-Mms-Message-Type).
    const val SEND_REQ = 0x80
    const val NOTIFICATION_IND = 0x82
    const val NOTIFYRESP_IND = 0x83
    const val RETRIEVE_CONF = 0x84

    // Header fields (their short-integer code, without the high bit).
    private const val H_CONTENT_LOCATION = 0x03
    private const val H_CONTENT_TYPE = 0x04
    private const val H_DATE = 0x05
    private const val H_FROM = 0x09
    private const val H_MESSAGE_ID = 0x0B
    private const val H_MESSAGE_TYPE = 0x0C
    private const val H_MMS_VERSION = 0x0D
    private const val H_MESSAGE_SIZE = 0x0E
    private const val H_CC = 0x02
    private const val H_STATUS = 0x15
    private const val H_SUBJECT = 0x16
    private const val H_TO = 0x17
    private const val H_TRANSACTION_ID = 0x18

    /** The notice of an MMS waiting on the operator's server: where to download it. */
    data class Notice(val transactionId: String, val location: String, val from: String?, val size: Long?)

    /** One part of an MMS: a photo, a text, a SMIL layout… */
    data class Part(val type: String, val name: String?, val charset: Int?, val data: ByteArray) {
        val isText get() = type.startsWith("text/") && type != "text/x-vcard"
        fun text(): String = String(data, charsetOf(charset))
    }

    /** An MMS downloaded. */
    data class Retrieved(
        val from: String?, val to: List<String>, val cc: List<String>, val date: Long?, val subject: String?,
        val messageId: String?, val contentType: String, val parts: List<Part>,
    )

    // ---------------------------------------------------------------- reading

    fun type(pdu: ByteArray): Int? = runCatching { headers(Reader(pdu))[H_MESSAGE_TYPE]?.let { it as Int } }.getOrNull()

    fun notice(pdu: ByteArray): Notice? = runCatching {
        val h = headers(Reader(pdu))
        if (h[H_MESSAGE_TYPE] != NOTIFICATION_IND) return null
        Notice(
            transactionId = h[H_TRANSACTION_ID] as? String ?: return null,
            location = h[H_CONTENT_LOCATION] as? String ?: return null,
            from = (h[H_FROM] as? String)?.let(::address),
            size = h[H_MESSAGE_SIZE] as? Long,
        )
    }.getOrNull()

    fun retrieved(pdu: ByteArray): Retrieved? = runCatching {
        val r = Reader(pdu)
        val h = headers(r)
        if (h[H_MESSAGE_TYPE] != RETRIEVE_CONF) return null
        val ct = h[H_CONTENT_TYPE] as? ContentType ?: ContentType("application/octet-stream", null, null)
        val parts = if (ct.type.startsWith("application/vnd.wap.multipart")) multipart(r)
        else listOf(Part(ct.type, ct.name, ct.charset, r.rest()))
        @Suppress("UNCHECKED_CAST")
        Retrieved(
            from = (h[H_FROM] as? String)?.let(::address),
            to = (h[H_TO] as? List<String>).orEmpty().map(::address),
            cc = (h[H_CC] as? List<String>).orEmpty().map(::address),
            date = h[H_DATE] as? Long,
            subject = h[H_SUBJECT] as? String,
            messageId = h[H_MESSAGE_ID] as? String,
            contentType = ct.type,
            parts = parts,
        )
    }.getOrNull()

    /** « +33612345678/TYPE=PLMN » → « +33612345678 ». */
    fun address(raw: String): String = raw.substringBefore("/TYPE=").trim()

    private data class ContentType(val type: String, val charset: Int?, val name: String?)

    /** The headers up to Content-Type (included: the body follows it). To, Cc: lists. */
    private fun headers(r: Reader): Map<Int, Any?> {
        val h = HashMap<Int, Any?>()
        while (r.more()) {
            val b = r.byte()
            if (b < 0x80) { r.textAfter(b); r.skipValue(); continue } // an application header: skipped
            val field = b and 0x7F
            when (field) {
                H_MESSAGE_TYPE, H_MMS_VERSION, H_STATUS -> h[field] = r.byte() and 0x7F or (if (field == H_MESSAGE_TYPE) 0x80 else 0)
                H_TRANSACTION_ID, H_CONTENT_LOCATION, H_MESSAGE_ID -> h[field] = r.text()
                H_DATE, H_MESSAGE_SIZE -> h[field] = r.longInteger()
                H_SUBJECT -> h[field] = r.encodedString()
                H_TO, H_CC -> {
                    @Suppress("UNCHECKED_CAST")
                    val list = (h[field] as? MutableList<String>) ?: mutableListOf<String>().also { h[field] = it }
                    list += r.encodedString()
                }
                H_FROM -> {
                    val end = r.valueLength().let { r.at + it }
                    h[field] = if (r.byte() == 0x80) r.encodedString() else null // 0x81: « insert my address »
                    r.at = end
                }
                H_CONTENT_TYPE -> { h[field] = contentType(r); return h }
                else -> r.skipValue()
            }
        }
        return h
    }

    private fun contentType(r: Reader): ContentType {
        val b = r.peek()
        if (b >= 0x80) { r.byte(); return ContentType(wellKnown(b and 0x7F), null, null) }
        if (b in 0x20..0x7F) return ContentType(r.text(), null, null)
        val end = r.valueLength().let { r.at + it }
        val type = if (r.peek() >= 0x80) wellKnown(r.byte() and 0x7F) else if (r.peek() < 0x20) wellKnown(r.longInteger().toInt()) else r.text()
        var charset: Int? = null
        var name: String? = null
        while (r.at < end) {
            val p = r.peek()
            if (p >= 0x80) {
                r.byte()
                when (p and 0x7F) {
                    0x01 -> charset = r.integer().toInt()
                    0x05, 0x06, 0x17, 0x18 -> name = r.text() // name, filename (WSP 1.2 and 1.4)
                    else -> r.skipValue()
                }
            } else { r.text(); r.skipValue() } // a parameter by name
        }
        r.at = end
        return ContentType(type, charset, name)
    }

    private fun multipart(r: Reader): List<Part> {
        val n = r.uintvar().toInt()
        val parts = ArrayList<Part>(n)
        repeat(n) {
            val headersLen = r.uintvar().toInt()
            val dataLen = r.uintvar().toInt()
            val end = r.at + headersLen
            val ct = contentType(r)
            var name = ct.name
            // The part's own headers: its Content-Location is its name when it has none.
            while (r.at < end) {
                val b = r.byte()
                if (b == 0x8E) r.text().let { if (name == null) name = it }
                else if (b >= 0x80) r.skipValue() else { r.textAfter(b); r.skipValue() }
            }
            r.at = end
            parts += Part(ct.type, name, ct.charset, r.bytes(dataLen))
        }
        return parts
    }

    /** The well-known content types MMS use (WSP's table); others as given in text. */
    private val TYPES = mapOf(
        0x00 to "*/*", 0x01 to "text/*", 0x02 to "text/html", 0x03 to "text/plain", 0x06 to "text/x-vcalendar",
        0x07 to "text/x-vcard", 0x1C to "image/*", 0x1D to "image/gif", 0x1E to "image/jpeg", 0x1F to "image/tiff",
        0x20 to "image/png", 0x21 to "image/vnd.wap.wbmp", 0x22 to "application/vnd.wap.multipart.*",
        0x23 to "application/vnd.wap.multipart.mixed", 0x26 to "application/vnd.wap.multipart.alternative",
        0x33 to "application/vnd.wap.multipart.related",
    )

    private fun wellKnown(code: Int) = TYPES[code] ?: "application/octet-stream"

    fun charsetOf(mib: Int?): Charset = when (mib) {
        null, 106 -> Charsets.UTF_8
        3 -> Charsets.US_ASCII
        4 -> Charsets.ISO_8859_1
        1000, 1015 -> Charsets.UTF_16
        1013 -> Charsets.UTF_16BE
        1014 -> Charsets.UTF_16LE
        else -> runCatching { Charset.forName(MIB[mib] ?: "UTF-8") }.getOrDefault(Charsets.UTF_8)
    }

    private val MIB = mapOf(5 to "ISO-8859-2", 6 to "ISO-8859-3", 12 to "ISO-8859-9", 2252 to "windows-1252", 17 to "Shift_JIS", 2026 to "Big5", 113 to "GBK")

    private class Reader(val b: ByteArray) {
        var at = 0
        fun more() = at < b.size
        fun peek() = b[at].toInt() and 0xFF
        fun byte() = b[at++].toInt() and 0xFF
        fun bytes(n: Int) = b.copyOfRange(at, at + n).also { at += n }
        fun rest() = b.copyOfRange(at, b.size).also { at = b.size }

        fun uintvar(): Long {
            var v = 0L
            while (true) {
                val x = byte()
                v = (v shl 7) or (x and 0x7F).toLong()
                if (x and 0x80 == 0) return v
            }
        }

        /** Text up to its NUL (a leading quote 0x7F or 0x22 is not part of it). */
        fun text(): String {
            if (peek() == 0x7F) at++
            val start = at
            while (b[at].toInt() != 0) at++
            return String(b, start, at++ - start, Charsets.UTF_8).removePrefix("\"")
        }

        /** The rest of a text whose first byte [first] was already read. */
        fun textAfter(first: Int) { if (first != 0) while (byte() != 0) Unit }

        fun valueLength(): Int {
            val x = byte()
            return if (x < 31) x else if (x == 31) uintvar().toInt() else error("not a length")
        }

        fun longInteger(): Long {
            val n = byte()
            var v = 0L
            repeat(n) { v = (v shl 8) or byte().toLong() }
            return v
        }

        /** A short integer (one byte, high bit set) or a long one. */
        fun integer(): Long = if (peek() >= 0x80) (byte() and 0x7F).toLong() else longInteger()

        /** A text, or (length, charset, text). */
        fun encodedString(): String {
            if (peek() >= 0x20) return text()
            val end = valueLength().let { at + it }
            val mib = integer().toInt()
            if (peek() == 0x7F) at++
            var stop = at
            while (stop < end && b[stop].toInt() != 0) stop++
            val s = String(b, at, stop - at, charsetOf(mib))
            at = end
            return s
        }

        /** Any value (WSP's general rule): a length and that many bytes, a text, or one byte. */
        fun skipValue() {
            val x = peek()
            when {
                x < 31 -> { at++; at += x }
                x == 31 -> { at++; at += uintvar().toInt() }
                x < 128 -> text()
                else -> at++
            }
        }
    }

    // ---------------------------------------------------------------- writing

    /** « Received » (or « deferred »), for the notice [transactionId]: the operator then stops resending it. */
    fun notifyResp(transactionId: String, retrieved: Boolean = true): ByteArray = Writer().apply {
        short(H_MESSAGE_TYPE, NOTIFYRESP_IND)
        field(H_TRANSACTION_ID); text(transactionId)
        short(H_MMS_VERSION, 0x92) // 1.2
        short(H_STATUS, if (retrieved) 0x81 else 0x83)
    }.bytes()

    /**
     * An MMS to [to]: its [parts] (a photo, a text) in a multipart/mixed, which
     * every phone shows (no SMIL layout). « From »: the operator puts our number.
     */
    fun sendReq(transactionId: String, to: List<String>, parts: List<Part>, subject: String? = null): ByteArray = Writer().apply {
        short(H_MESSAGE_TYPE, SEND_REQ)
        field(H_TRANSACTION_ID); text(transactionId)
        short(H_MMS_VERSION, 0x92)
        field(H_DATE); long(System.currentTimeMillis() / 1000)
        field(H_FROM); raw(0x01); raw(0x81) // length 1, « insert-address-token »
        to.forEach { field(H_TO); text(toAddress(it)) }
        if (!subject.isNullOrBlank()) { field(H_SUBJECT); utf8String(subject) }
        field(H_CONTENT_TYPE); raw(0x80 or 0x23) // application/vnd.wap.multipart.mixed
        uintvar(parts.size.toLong())
        parts.forEachIndexed { i, p ->
            val head = Writer().apply {
                partType(p)
                raw(0x8E); text(p.name ?: "part$i") // Content-Location
            }.bytes()
            uintvar(head.size.toLong())
            uintvar(p.data.size.toLong())
            raw(head)
            raw(p.data)
        }
    }.bytes()

    /** A phone number for the operator: « +33612345678/TYPE=PLMN » (an e-mail address as it is). */
    fun toAddress(a: String): String = if ('@' in a) a else a.filter { it.isDigit() || it == '+' } + "/TYPE=PLMN"

    private class Writer {
        private val out = ByteArrayOutputStream()
        fun bytes(): ByteArray = out.toByteArray()
        fun raw(b: Int) = out.write(b)
        fun raw(b: ByteArray) = out.write(b)
        fun field(code: Int) = raw(0x80 or code)
        fun short(code: Int, value: Int) { field(code); raw(value) }
        fun text(s: String) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            if (bytes.isNotEmpty() && (bytes[0].toInt() and 0xFF) >= 0x80) raw(0x7F)
            raw(bytes); raw(0)
        }

        /** (length, UTF-8, text). */
        fun utf8String(s: String) {
            val body = Writer().apply { raw(0xEA); text(s) }.bytes() // 106 | 0x80: UTF-8
            length(body.size); raw(body)
        }

        fun long(v: Long) {
            var n = 0; var x = v
            while (x != 0L) { n++; x = x ushr 8 }
            n = maxOf(1, n)
            raw(n)
            for (i in n - 1 downTo 0) raw(((v ushr (8 * i)) and 0xFF).toInt())
        }

        fun uintvar(v: Long) {
            val groups = ArrayList<Int>()
            var x = v
            do { groups += (x and 0x7F).toInt(); x = x ushr 7 } while (x != 0L)
            for (i in groups.indices.reversed()) raw(groups[i] or if (i > 0) 0x80 else 0)
        }

        fun length(n: Int) { if (n < 31) raw(n) else { raw(31); uintvar(n.toLong()) } }

        /** The part's content type: (length, type, charset or name). */
        fun partType(p: Part) {
            val body = Writer().apply {
                val code = TYPES.entries.firstOrNull { it.value == p.type }?.key
                if (code != null) raw(0x80 or code) else text(p.type)
                if (p.isText) { raw(0x81); raw(0xEA) } // charset UTF-8
                p.name?.let { raw(0x85); text(it) }
            }.bytes()
            length(body.size); raw(body)
        }
    }
}
