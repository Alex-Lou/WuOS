package app.wuos.mail

/**
 * A mail's text cut into small pieces for the screen, each one a row of the
 * mail's list: blocks of a few lines, never more than [WORDS] characters or
 * [LINES] lines. One giant text in one piece made a screen taller than
 * Compose can hold, and the launcher crashed; small pieces never do, and the
 * whole mail can still be read.
 *
 * A long run with no space (an encrypted copy, a file pasted as base64…) is
 * not text to read: it becomes one tidy [Data] block, shown folded.
 * Pure, tested.
 */
object MailBody {
    sealed interface Piece { val key: String }

    /** A few lines of the mail. */
    data class Words(override val key: String, val text: String) : Piece

    /** A block of data with no spaces, as written (to copy whole). [vault]: WuOS's own sealed copy of the passwords. */
    data class Data(override val key: String, val text: String, val vault: Boolean) : Piece

    /** The mail goes on, but [left] more characters are not shown here (only « Ouvrir en entier » shows them). */
    data class Rest(override val key: String, val left: Int) : Piece

    /** At most this many characters in one piece of text. */
    const val WORDS = 2_000
    /** At most this many lines in one piece of text. */
    const val LINES = 40
    /** A run with no space at least this long is data, not words. */
    const val DATA = 2_000
    /** Beyond this many characters a mail is not shown (only kept whole, to open elsewhere). A last safety net. */
    const val CAP = 5_000_000
    /** How WuOS's sealed copy of the passwords starts (see passwords/MailCopy). */
    const val VAULT = "WURS1:"
    /** A line of data, wrapped by a server: at least this long, and no space. */
    private const val DENSE = 32

    /** [text] cut in pieces (see above). */
    fun pieces(text: String, words: Int = WORDS, lines: Int = LINES, data: Int = DATA, cap: Int = CAP): List<Piece> {
        val out = mutableListOf<Piece>()
        val shown = if (text.length > cap) text.substring(0, cutAt(text, cap)) else text
        val buf = StringBuilder()
        var count = 0

        fun flush() {
            if (count > 0) out += Words("p${out.size}", buf.toString())
            buf.setLength(0); count = 0
        }
        // One line of text into the piece being filled; a new piece when this one is full.
        fun push(line: String) {
            // At a blank line (a new paragraph), a piece well filled already stops: pieces end between paragraphs.
            val paragraph = line.isBlank() && (buf.length >= words / 2 || count >= lines / 2)
            if (paragraph || count >= lines || (count > 0 && buf.length + 1 + line.length > words)) flush()
            if (count > 0) buf.append('\n')
            buf.append(line); count++
        }
        // A line longer than a piece: cut at a space near the limit (else right at it). By index: a
        // line of megabytes is never copied again and again.
        fun pushLong(line: String) {
            var at = 0
            while (line.length - at > words) {
                var cut = line.lastIndexOf(' ', at + words).takeIf { it > at + words / 2 } ?: (at + words)
                if (Character.isHighSurrogate(line[cut - 1])) cut-- // Never half an emoji.
                push(line.substring(at, cut))
                at = cut
                while (at < line.length && line[at] == ' ') at++
            }
            push(line.substring(at))
        }
        val long = Regex("""\S{$data,}""")
        // A line of text; a word of [data] characters or more in it becomes data of its own.
        fun pushLine(line: String) {
            if (line.length < data) { push(line); return }
            var from = 0
            for (m in long.findAll(line)) {
                line.substring(from, m.range.first).takeIf { it.isNotBlank() }?.let { pushLong(it.trimEnd()) }
                flush()
                out += Data("p${out.size}", m.value, m.value.startsWith(VAULT))
                from = m.range.last + 1
            }
            if (from == 0) pushLong(line)
            else line.substring(from).takeIf { it.isNotBlank() }?.let { pushLong(it.trimStart()) }
        }

        val all = shown.split('\n')
        var i = 0
        while (i < all.size) {
            if (dense(all[i])) {
                // Lines of data one under the other (a server wraps them): one block, when long enough together.
                var j = i
                var size = 0
                while (j < all.size && dense(all[j])) { size += all[j].trim().length; j++ }
                if (size >= data) {
                    flush()
                    val block = all.subList(i, j).joinToString("\n") { it.trim() }
                    out += Data("p${out.size}", block, block.startsWith(VAULT))
                } else for (k in i until j) pushLine(all[k])
                i = j
                continue
            }
            pushLine(all[i])
            i++
        }
        flush()
        if (shown.length < text.length) out += Rest("p${out.size}", text.length - shown.length)
        return out
    }

    /** A line that looks like data: long, no space, not a web link. */
    private fun dense(line: String): Boolean {
        val t = line.trim()
        return t.length >= DENSE && t.none { it.isWhitespace() } && "://" !in t
    }

    /** Where to stop a text at [cap]: the last line end before it (if not too far back), else right at it. */
    private fun cutAt(text: String, cap: Int): Int {
        val nl = text.lastIndexOf('\n', cap - 1)
        var cut = if (nl > cap / 2) nl else cap
        if (cut in 1 until text.length && Character.isHighSurrogate(text[cut - 1])) cut--
        return cut
    }

    /** [text] in slices of at most [size] characters (a data block shown open, a row each). */
    fun slices(text: String, size: Int = WORDS): List<String> = text.chunked(size.coerceAtLeast(1))

    /** « 12 Ko », « 1,4 Mo »: about how big [chars] characters are. */
    fun size(chars: Int): String {
        val ko = (chars + 1023) / 1024
        return if (ko < 1024) "$ko Ko" else String.format(java.util.Locale.FRENCH, "%.1f Mo", chars / 1_048_576.0)
    }
}
