package app.wuos.mail

/**
 * Finds the sensitive bits of a mail's text (a one-time code, a password, an
 * IBAN, a card number, a key…) so the screen can hide them until the reader
 * agrees. Conservative on purpose: a wrongly hidden word is noise, so each
 * kind wants a clear sign (a label, a checksum, a well-known prefix).
 * Pure, tested. Never keeps or logs any value: it only returns positions.
 */
object Sensitive {
    const val CODE = "Code"
    const val PASSWORD = "Mot de passe"
    const val IBAN = "IBAN"
    const val CARD = "Carte"
    const val KEY = "Clé"

    /** The characters [start, end) of the text, and what kind of secret they are. */
    data class Hit(val start: Int, val end: Int, val kind: String)

    /** A slice of the text: plain, or (when [hit] is set) a sensitive part. */
    data class Seg(val text: String, val hit: Hit?)

    /** Texts longer than this are only looked at up to here (a safety net, a piece is far shorter). */
    private const val MAX = 200_000

    /** The sensitive parts of [text], sorted, never overlapping. Never throws. */
    fun find(text: String): List<Hit> = runCatching {
        val t = if (text.length > MAX) text.substring(0, MAX) else text
        if (t.length < 4) return emptyList()
        val all = mutableListOf<Hit>()
        codes(t, all); passwords(t, all); ibans(t, all); cards(t, all); keys(t, all); recovery(t, all)
        merge(all)
    }.getOrDefault(emptyList())

    /** Overlapping or touching-by-overlap hits become one (the first kind wins). */
    fun merge(hits: List<Hit>): List<Hit> {
        val out = mutableListOf<Hit>()
        for (h in hits.filter { it.end > it.start }.sortedWith(compareBy({ it.start }, { -it.end }))) {
            val last = out.lastOrNull()
            if (last != null && h.start < last.end) {
                if (h.end > last.end) out[out.lastIndex] = last.copy(end = h.end)
            } else out += h
        }
        return out
    }

    /** [text] cut in slices following [hits] (sorted, as [find] gives them): plain parts and sensitive parts. */
    fun segments(text: String, hits: List<Hit>): List<Seg> {
        val out = mutableListOf<Seg>()
        var at = 0
        for (h in hits) {
            val s = h.start.coerceIn(at, text.length)
            val e = h.end.coerceIn(s, text.length)
            if (e <= s) continue
            if (s > at) out += Seg(text.substring(at, s), null)
            out += Seg(text.substring(s, e), h)
            at = e
        }
        if (at < text.length) out += Seg(text.substring(at), null)
        return out
    }

    /** What stands in for a hidden value on an old Android: bullets of about the same length (never longer than 24). */
    fun mask(length: Int): String = "•".repeat(length.coerceIn(4, 24))

    // ---------------------------------------------------------------- codes

    private val codeAfter = Regex(
        """(?i)\b(?:code(?!\s+(?:postal|promo|client|produit|article))|otp|pin|v[ée]rification|verification|passcode)\b[^\n\d.!?]{0,40}?(?<![\d.,])(\d{3}[ -]?\d{3,5}|\d{4,8})(?![\d]|[.,]\d)""")
    private val codeBefore = Regex(
        """(?i)(?<![\d.,])(\d{4,8})(?!\d)\s+(?:is|est)\s+(?:your|votre|le|the|ton)\b[^\n\d.!?]{0,30}?(?:code|otp|pin)\b""")

    private fun codes(t: String, out: MutableList<Hit>) {
        for (re in listOf(codeAfter, codeBefore)) for (m in re.findAll(t)) {
            val g = m.groups[1] ?: continue
            val digits = g.value.filter { it.isDigit() }
            if (digits.length !in 4..8) continue
            // A bare year is not a code.
            if (digits.length == 4 && (digits.startsWith("19") || digits.startsWith("20"))) continue
            out += Hit(g.range.first, g.range.last + 1, CODE)
        }
    }

    // ---------------------------------------------------------------- passwords

    private val passLabel = Regex(
        """(?i)(?<![\p{L}\d])(?:mot\s+de\s+passe|password|passwd|mdp|pass)(?:\s+(?:temporaire|provisoire|initial|temporary|actuel|current))?\s*(?:([:=])|\b(?:est|is))\s*["'«]?([^\s"'»]{4,64})""")
    private val notPassword = setOf(
        "suivant", "suivante", "ci-dessous", "ci-dessus", "oublié", "oublie", "expiré", "modifié", "changé", "réinitialisé", "forgotten",
        "expired", "changed", "reset", "below", "above", "following", "required", "incorrect", "invalid", "inconnu", "none", "null", "secret")

    private fun passwords(t: String, out: MutableList<Hit>) {
        for (m in passLabel.findAll(t)) {
            val g = m.groups[2] ?: continue
            val v = g.value.trimEnd('.', ',', ';', ')', '!', '?')
            if (v.length < 4 || v.lowercase() in notPassword) continue
            // After « est / is », only a value that really looks like a password (a digit or a symbol).
            val strong = v.any { it.isDigit() } || v.any { !it.isLetterOrDigit() } || (v.any { it.isLowerCase() } && v.drop(1).any { it.isUpperCase() })
            if (!strong) continue
            out += Hit(g.range.first, g.range.first + v.length, PASSWORD)
        }
    }

    // ---------------------------------------------------------------- IBAN

    private val ibanRe = Regex("""(?<![A-Za-z0-9])[A-Z]{2}\d{2}(?: ?[A-Z0-9]{4}){2,7}(?: ?[A-Z0-9]{1,3})?(?![A-Za-z0-9])""")

    /** True when [s] (spaces allowed) is an IBAN: 15 to 34 characters and the mod-97 check is 1. */
    fun validIban(s: String): Boolean {
        val c = s.replace(" ", "").uppercase()
        if (c.length !in 15..34 || !c.all { it in 'A'..'Z' || it in '0'..'9' } || !c[0].isLetter() || !c[1].isLetter()) return false
        var rem = 0
        for (ch in c.substring(4) + c.substring(0, 4)) {
            val v = if (ch.isDigit()) ch - '0' else ch - 'A' + 10
            rem = if (v < 10) (rem * 10 + v) % 97 else (rem * 100 + v) % 97
        }
        return rem == 1
    }

    private fun ibans(t: String, out: MutableList<Hit>) {
        for (m in ibanRe.findAll(t)) {
            var s = m.value
            // A trailing word swallowed by the pattern: drop the last group until the check passes.
            repeat(3) {
                if (validIban(s)) { out += Hit(m.range.first, m.range.first + s.length, IBAN); return@repeat }
                val cut = s.lastIndexOf(' ')
                if (cut < 0) return@repeat
                s = s.substring(0, cut)
            }
        }
    }

    // ---------------------------------------------------------------- cards

    private val cardRe = Regex("""(?<![\d-])\d(?:[ -]?\d){12,18}(?![\d])""")

    /** True when the digits of [s] pass the Luhn check. */
    fun luhn(s: String): Boolean {
        val d = s.filter { it.isDigit() }
        if (d.length !in 13..19) return false
        var sum = 0
        for ((i, ch) in d.reversed().withIndex()) {
            var v = ch - '0'
            if (i % 2 == 1) { v *= 2; if (v > 9) v -= 9 }
            sum += v
        }
        return sum % 10 == 0
    }

    private fun cards(t: String, out: MutableList<Hit>) {
        for (m in cardRe.findAll(t)) {
            val v = m.value
            val d = v.filter { it.isDigit() }
            if (!luhn(d) || d[0] !in "23456") continue
            // Without spaces or dashes it could be any long number: ask for a real card length.
            if (v.all { it.isDigit() } && d.length !in 15..16) continue
            // All the same digit is not a card.
            if (d.toSet().size < 2) continue
            out += Hit(m.range.first, m.range.last + 1, CARD)
        }
    }

    // ---------------------------------------------------------------- keys

    private val prefixed = Regex(
        """(?<![A-Za-z0-9_-])(?:sk-[A-Za-z0-9_-]{20,}|(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{30,}|AKIA[0-9A-Z]{16}|xox[abprs]-[A-Za-z0-9-]{10,}|AIza[0-9A-Za-z_-]{35}|glpat-[A-Za-z0-9_-]{20,}|[sr]k_live_[A-Za-z0-9]{16,})(?![A-Za-z0-9])""")
    private val keyLabel = Regex(
        """(?i)(?<![\p{L}])(?:api[ _-]?key|apikey|access[ _-]?key|secret(?:[ _-]?key)?|token|cl[ée](?:\s+(?:api|secr[èe]te|d'api))?)\s*(?:[:=]|\b(?:est|is))\s*["'«]?([A-Za-z0-9_\-+/=.]{20,})""")

    private fun keys(t: String, out: MutableList<Hit>) {
        for (m in prefixed.findAll(t)) out += Hit(m.range.first, m.range.last + 1, KEY)
        for (m in keyLabel.findAll(t)) {
            val g = m.groups[1] ?: continue
            // A long plain word or a web address is not a key: a key mixes in digits.
            if (g.value.none { it.isDigit() } || "://" in g.value) continue
            out += Hit(g.range.first, g.range.last + 1, KEY)
        }
    }

    // ---------------------------------------------------------------- recovery codes

    private val recoveryHead = Regex(
        """(?i)(?:(?:recovery|backup|secours|r[ée]cup[ée]ration|sauvegarde)\s+codes?|codes?\s+(?:de\s+)?(?:recovery|backup|secours|r[ée]cup[ée]ration|sauvegarde))""")
    private val codeLine = Regex("""^[ \t]*(?:[-*•]\s*|\d{1,2}[.)]\s+)?([A-Za-z0-9]{4,10}(?:[- ][A-Za-z0-9]{4,10}){0,2})[ \t]*$""")

    private fun recovery(t: String, out: MutableList<Hit>) {
        for (h in recoveryHead.findAll(t)) {
            var pos = t.indexOf('\n', h.range.last)
            var found = 0
            var skipped = 0
            while (pos in 0 until t.length && found < 40) {
                val from = pos + 1
                var to = t.indexOf('\n', from)
                if (to < 0) to = t.length
                val line = t.substring(from, to).trimEnd('\r')
                val m = codeLine.find(line)
                if (m != null && line.any { it.isDigit() }) {
                    val g = m.groups[1]!!
                    out += Hit(from + g.range.first, from + g.range.last + 1, CODE)
                    found++
                } else if (line.isBlank()) {
                    // A blank line may sit between the heading and the list, but ends the list once it began.
                    if (found > 0 || ++skipped > 1) break
                } else break
                pos = if (to >= t.length) -1 else to
            }
        }
    }
}
