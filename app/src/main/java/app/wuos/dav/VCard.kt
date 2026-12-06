package app.wuos.dav

/**
 * One contact as the server keeps it (vCard 3.0), without Android
 * (VCardTest). WuOS reads and writes the name, phones, mails, company,
 * note and birthday; every other line (photo, address, …) is kept as it
 * came ([extra]) and written back untouched, so nothing is lost.
 */
data class Card(
    val uid: String,
    val name: String,
    val given: String = "",
    val family: String = "",
    val phones: List<Typed> = emptyList(),
    val emails: List<Typed> = emptyList(),
    val org: String = "",
    val note: String = "",
    /** « 1990-03-14 », or « --03-14 » without the year. */
    val birthday: String = "",
    val extra: List<String> = emptyList(),
) {
    /** A phone or mail and its kind: « cell », « home », « work » or « other ». */
    data class Typed(val type: String, val value: String)
}

object VCard {
    private val KNOWN = setOf("BEGIN", "END", "VERSION", "UID", "FN", "N", "TEL", "EMAIL", "ORG", "NOTE", "BDAY", "PRODID", "REV")

    fun parse(text: String): Card? {
        val lines = unfold(text)
        if (lines.none { it.equals("BEGIN:VCARD", ignoreCase = true) }) return null
        var uid = ""; var fn = ""; var given = ""; var family = ""; var org = ""; var note = ""; var bday = ""
        val phones = mutableListOf<Card.Typed>(); val emails = mutableListOf<Card.Typed>(); val extra = mutableListOf<String>()
        var depth = 0
        for (line in lines) {
            val colon = colonOf(line).takeIf { it > 0 } ?: continue
            val head = line.substring(0, colon)
            val value = line.substring(colon + 1)
            val parts = head.split(';')
            val prop = parts[0].substringAfter('.').uppercase() // « item1.TEL » is a TEL
            if (prop == "BEGIN") { depth++; if (depth > 1) extra += line; continue }
            if (prop == "END") { if (depth > 1) extra += line; depth--; continue }
            if (depth > 1) { extra += line; continue }
            when (prop) {
                "UID" -> uid = unescape(value)
                "FN" -> fn = unescape(value)
                "N" -> { val n = splitEscaped(value, ';'); family = n.getOrElse(0) { "" }; given = n.getOrElse(1) { "" } }
                "TEL" -> unescape(value).trim().takeIf { it.isNotEmpty() }?.let { phones += Card.Typed(typeOf(parts, phone = true), it) }
                "EMAIL" -> unescape(value).trim().takeIf { it.isNotEmpty() }?.let { emails += Card.Typed(typeOf(parts, phone = false), it) }
                "ORG" -> org = splitEscaped(value, ';').firstOrNull().orEmpty()
                "NOTE" -> note = unescape(value)
                "BDAY" -> bday = value.trim()
                "VERSION", "PRODID", "REV" -> {}
                else -> extra += line
            }
        }
        if (fn.isBlank()) fn = listOf(given, family).filter { it.isNotBlank() }.joinToString(" ")
        if (fn.isBlank()) fn = phones.firstOrNull()?.value ?: emails.firstOrNull()?.value ?: org
        return Card(uid, fn, given, family, phones, emails, org, note, bday, extra)
    }

    fun write(card: Card): String = buildString {
        fun line(s: String) { append(fold(s)).append("\r\n") }
        line("BEGIN:VCARD"); line("VERSION:3.0"); line("PRODID:-//WuOS//Contacts//FR")
        line("UID:" + escape(card.uid))
        line("FN:" + escape(card.name.ifBlank { " " }))
        line("N:" + escape(card.family) + ";" + escape(card.given) + ";;;")
        card.phones.forEach { line("TEL;TYPE=" + telType(it.type) + ":" + escape(it.value)) }
        card.emails.forEach { line("EMAIL;TYPE=INTERNET" + (if (it.type == "other") "" else "," + it.type.uppercase()) + ":" + escape(it.value)) }
        if (card.org.isNotBlank()) line("ORG:" + escape(card.org))
        if (card.note.isNotBlank()) line("NOTE:" + escape(card.note))
        if (card.birthday.isNotBlank()) line("BDAY:" + card.birthday)
        card.extra.forEach { append(it).append("\r\n") }
        line("END:VCARD")
    }

    // ── The pieces ──

    /** Lines joined back where the server folded them (a line starting with a space or tab continues the one before). */
    fun unfold(text: String): List<String> {
        val out = mutableListOf<String>()
        text.replace("\r\n", "\n").replace('\r', '\n').split('\n').forEach { l ->
            if ((l.startsWith(" ") || l.startsWith("\t")) && out.isNotEmpty()) out[out.lastIndex] = out.last() + l.substring(1)
            else if (l.isNotEmpty()) out += l
        }
        return out
    }

    /** Lines longer than 75 bytes folded, as vCard asks (never in the middle of a letter). */
    private fun fold(s: String): String {
        if (s.toByteArray().size <= 75) return s
        val sb = StringBuilder(); var bytes = 0
        for (ch in s) {
            val n = ch.toString().toByteArray().size
            if (bytes + n > 74) { sb.append("\r\n "); bytes = 1 }
            sb.append(ch); bytes += n
        }
        return sb.toString()
    }

    /** Where the value starts: the first colon outside quotes (« TEL;X="a:b":… »). */
    private fun colonOf(line: String): Int {
        var quoted = false
        line.forEachIndexed { i, c -> if (c == '"') quoted = !quoted else if (c == ':' && !quoted) return i }
        return -1
    }

    private fun typeOf(params: List<String>, phone: Boolean): String {
        val types = params.drop(1).flatMap { p ->
            val v = if (p.contains('=')) p.substringAfter('=') else p // vCard 2.1: « TEL;CELL: »
            if (p.contains('=') && !p.substringBefore('=').equals("TYPE", ignoreCase = true)) emptyList()
            else v.trim('"').split(',').map { it.lowercase() }
        }
        return when {
            phone && ("cell" in types || "mobile" in types) -> "cell"
            "work" in types -> "work"
            "home" in types -> "home"
            else -> if (phone && types.isEmpty()) "cell" else "other"
        }
    }

    private fun telType(type: String) = when (type) { "cell" -> "CELL"; "home" -> "HOME,VOICE"; "work" -> "WORK,VOICE"; else -> "VOICE" }

    fun escape(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

    fun unescape(s: String): String {
        val sb = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                val n = s[i + 1]
                sb.append(if (n == 'n' || n == 'N') '\n' else n); i += 2
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    /** [s] cut at [sep] where it is not escaped, each piece unescaped. */
    private fun splitEscaped(s: String, sep: Char): List<String> {
        val out = mutableListOf<String>(); val cur = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < s.length -> { cur.append(c).append(s[i + 1]); i += 2; continue }
                c == sep -> { out += unescape(cur.toString()); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        out += unescape(cur.toString())
        return out
    }
}
