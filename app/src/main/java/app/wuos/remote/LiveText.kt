package app.wuos.remote

/**
 * Typing on the PC live, through the phone's own keyboard (any keyboard,
 * WuOS's included): a hidden text field always holds [SENTINEL] first, so
 * a backspace always has something to delete and is seen even when nothing
 * was typed. Each change of the field is turned into what to send: the
 * characters deleted as backspaces, the new ones as text, a new line as
 * Enter. A keyboard that corrects a word deletes it and writes it again:
 * the PC does the same.
 * Without Android: tested on its own (LiveTextTest).
 */
object LiveText {
    /** Always first in the field (two spaces: every keyboard knows what they are). */
    const val SENTINEL = "  "
    /** Past this length the field starts afresh (the PC keeps what was typed). */
    const val LIMIT = 200

    sealed interface Edit {
        data object Back : Edit
        data object Enter : Edit
        data class Type(val text: String) : Edit
    }

    /** What to send for the field going from [old] to [new]. */
    fun edits(old: String, new: String): List<Edit> {
        val same = old.commonPrefixWith(new).length
        val out = mutableListOf<Edit>()
        // One backspace per character (an emoji is one, though two chars long).
        repeat(old.codePointCount(same, old.length)) { out += Edit.Back }
        val text = StringBuilder()
        fun flush() { if (text.isNotEmpty()) { out += Edit.Type(text.toString()); text.clear() } }
        for (ch in new.substring(same)) {
            if (ch == '\n' || ch == '\r') { flush(); out += Edit.Enter } else text.append(ch)
        }
        flush()
        return out
    }

    /** Must the field start afresh (its sentinel touched, a new line in it, or too long)? */
    fun reset(text: String) = !text.startsWith(SENTINEL) || text.length > LIMIT || '\n' in text || '\r' in text
}
