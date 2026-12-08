package app.wuos.mail

/**
 * Reading a conversation as a numbered thread: which mail answers which,
 * and what a mail says once the mail it quotes is taken out. Pure, tested.
 */
object MailThread {
    private val prefixes = Regex("""^\s*((re|tr|fwd?|aw)\s*(\[\d+])?\s*:\s*)+""", RegexOption.IGNORE_CASE)

    /** « Re: Tr: Test » → « Test »: the subject once, without what replies add to it. */
    fun topic(subject: String): String = subject.replace(prefixes, "").trim()

    /**
     * For each of [letters] (oldest first), the index of the earlier mail it
     * answers, or null. Found by its References (the last one is the mail
     * answered); without one that matches, a « Re: » mail answers the
     * nearest earlier mail from someone else.
     */
    fun answered(letters: List<Mail>): List<Int?> = letters.mapIndexed { i, m ->
        val byRef = m.references.asReversed().firstNotNullOfOrNull { ref ->
            (0 until i).lastOrNull { letters[it].messageId == ref }
        }
        byRef ?: if (i > 0 && topic(m.subject) != m.subject.trim()) {
            (i - 1 downTo 0).firstOrNull { letters[it].from?.email != m.from?.email } ?: (i - 1)
        } else null
    }

    private val attribution = Regex("""^\s*(le|on)\b.*(a écrit|wrote)\s*:\s*$""", RegexOption.IGNORE_CASE)

    /**
     * [text] without the mail it quotes: the « > » lines and the line that
     * introduces them (« Le …, Ilya a écrit : », even cut over two lines).
     * All of [text] if nothing else would be left.
     */
    fun ownText(text: String): String {
        val lines = text.lines()
        val quoted = lines.map { it.trimStart().startsWith(">") }
        val drop = BooleanArray(lines.size) { quoted[it] }
        for (i in lines.indices) {
            if (!quoted[i]) continue
            // The introduction: the last written line(s) above a quote.
            var j = i - 1
            while (j >= 0 && lines[j].isBlank() && !drop[j]) j--
            if (j < 0 || drop[j]) continue
            if (attribution.matches(lines[j])) drop[j] = true
            else if (j > 0 && attribution.matches(lines[j - 1].trimEnd() + " " + lines[j].trim())) { drop[j] = true; drop[j - 1] = true }
        }
        val own = lines.filterIndexed { i, _ -> !drop[i] }.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
        return own.ifBlank { text.trim() }
    }
}
