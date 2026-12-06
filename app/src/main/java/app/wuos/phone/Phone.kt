package app.wuos.phone

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A person of the phone's contacts, with their numbers. */
data class Person(
    val id: Long,
    val name: String,
    val numbers: List<Number> = emptyList(),
    val photo: String? = null,
    val starred: Boolean = false,
)

data class Number(val number: String, val label: String = "")

/** One line of the call log. [type]: Android's CallLog.Calls types (1 in, 2 out, 3 missed, 5 rejected, 6 blocked…). */
data class Call(
    val id: Long,
    val number: String,
    val name: String?,
    val type: Int,
    val at: Long,
    val duration: Long = 0,
    val account: String? = null,
)

/** Calls one after another with the same number and the same direction: one line, « (3) ». */
data class CallGroup(val first: Call, val count: Int)

/** A SIM card (for calls: its phone account id; for SMS: its subscription id). */
data class Sim(
    val label: String, val subId: Int, val accountId: String?,
    /**
     * Every other name the phone gives this SIM in its call log: phones differ (the phone account's id,
     * the subscription id, the card's ICCID…), so a call is matched to its SIM whatever name it carries.
     */
    val aliases: Set<String> = emptySet(),
) {
    /** The call log's [account] is this SIM. An ICCID may be written with or without its last digit or an « F ». */
    fun owns(account: String?): Boolean {
        val a = account?.trim()?.ifEmpty { null } ?: return false
        if (a == accountId || a == subId.toString() || a in aliases) return true
        return aliases.any { it.length >= 10 && a.length >= 10 && (it.startsWith(a.trimEnd('F', 'f')) || a.startsWith(it.trimEnd('F', 'f'))) }
    }
}

/** A conversation of the phone's SMS/MMS. */
data class Conversation(
    val threadId: Long,
    val addresses: List<String>,
    val snippet: String,
    val at: Long,
    val unread: Boolean,
)

/** One message of a conversation: an SMS, or an MMS with its text and pictures. */
data class Message(
    val id: String,
    val at: Long,
    val mine: Boolean,
    val text: String,
    val address: String? = null,
    val images: List<String> = emptyList(),
    val failed: Boolean = false,
    val pending: Boolean = false,
    /** The SIM it came in on or went out from (Android's subscription id), null when unknown. */
    val subId: Int? = null,
)

/** What does not need Android: comparing numbers, grouping calls, words for the dates. Tested. */
object PhoneText {
    /** The same number written « 06 12 34 56 78 » or « +33 6 12 34 56 78 »: compared on its last 9 digits. */
    fun key(number: String): String = number.filter { it.isDigit() }.takeLast(9)

    fun sameNumber(a: String, b: String) = key(a).isNotEmpty() && key(a) == key(b)

    /** Numbers → names, for the call log and the conversations. */
    fun directory(people: List<Person>): Map<String, Person> = buildMap {
        for (p in people) for (n in p.numbers) { val k = key(n.number); if (k.isNotEmpty() && k !in this) put(k, p) }
    }

    fun groupCalls(calls: List<Call>): List<CallGroup> {
        val out = mutableListOf<CallGroup>()
        for (c in calls) {
            val last = out.lastOrNull()
            if (last != null && sameNumber(last.first.number, c.number) && kind(last.first.type) == kind(c.type)) {
                out[out.size - 1] = last.copy(count = last.count + 1)
            } else {
                out += CallGroup(c, 1)
            }
        }
        return out
    }

    /** Missed (and refused or blocked: nobody answered), incoming, outgoing. */
    enum class Kind { IN, OUT, MISSED }

    fun kind(type: Int) = when (type) {
        2 -> Kind.OUT
        3, 5, 6 -> Kind.MISSED
        else -> Kind.IN
    }

    /** « 14:05 », « hier », « lundi », « 3 déc. ». */
    fun day(at: Long, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val t = Instant.ofEpochMilli(at).atZone(zone)
        val today = now.atZone(zone).toLocalDate()
        val d = t.toLocalDate()
        return when {
            d == today -> t.format(DateTimeFormatter.ofPattern("H:mm"))
            d == today.minusDays(1) -> "hier"
            d.isAfter(today.minusDays(7)) -> t.format(DateTimeFormatter.ofPattern("EEEE", Locale.FRENCH))
            d.year == today.year -> t.format(DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH))
            else -> t.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.FRENCH))
        }
    }

    /** The heading above a day of messages: « Aujourd'hui », « Hier », « Lundi 1 décembre ». */
    fun dayTitle(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Aujourd'hui"
        today.minusDays(1) -> "Hier"
        else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "EEEE d MMMM" else "EEEE d MMMM yyyy", Locale.FRENCH))
            .replaceFirstChar { it.uppercase() }
    }

    /** « 2 min 05 », « 45 s ». */
    fun duration(seconds: Long): String = when {
        seconds <= 0 -> ""
        seconds < 60 -> "$seconds s"
        seconds < 3600 -> "${seconds / 60} min %02d".format(seconds % 60)
        else -> "${seconds / 3600} h %02d".format((seconds % 3600) / 60)
    }

    /** The name to show for some numbers: the contact, else the number itself. */
    fun title(addresses: List<String>, directory: Map<String, Person>): String =
        addresses.joinToString(", ") { a -> directory[key(a)]?.name ?: a }.ifBlank { "Sans numéro" }

    /** The first letters of a name, for a contact without a photo. */
    fun initials(name: String): String {
        val words = name.split(' ', '-').filter { it.isNotBlank() && it.first().isLetter() }
        return when {
            words.isEmpty() -> "#"
            words.size == 1 -> words[0].take(1).uppercase()
            else -> (words[0].take(1) + words[1].take(1)).uppercase()
        }
    }

    /** Contacts whose name or number matches what is typed (in the Contacts tab and the keypad). */
    fun search(people: List<Person>, query: String): List<Person> {
        val q = query.trim()
        if (q.isEmpty()) return people
        val digits = q.filter { it.isDigit() }
        val words = fold(q)
        return people.filter { p ->
            fold(p.name).contains(words) || (digits.length >= 2 && q.all { it.isDigit() || it in "+ " } && p.numbers.any { it.number.filter(Char::isDigit).contains(digits) })
        }
    }

    /** A call or a conversation found by what is typed: its name (accents and capitals ignored) or the digits of one of its numbers. */
    fun matches(name: String, numbers: List<String>, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        if (fold(name).contains(fold(q))) return true
        val digits = q.filter { it.isDigit() }
        return digits.length >= 2 && q.all { it.isDigit() || it in "+ ." } && numbers.any { it.filter(Char::isDigit).contains(digits) }
    }

    /** The last calls with someone (any of their numbers), newest first as the log is. */
    fun callsWith(calls: List<CallGroup>, numbers: List<String>, max: Int = 5): List<CallGroup> =
        calls.filter { g -> numbers.any { sameNumber(it, g.first.number) } }.take(max)

    /** Without accents nor capitals: « Élodie » is found by typing « elo ». */
    fun fold(s: String): String = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").lowercase()
}
