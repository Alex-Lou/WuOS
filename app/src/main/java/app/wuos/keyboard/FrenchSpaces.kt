package app.wuos.keyboard

/**
 * French puts a space before ? ! : ; (a no-break one, so the mark never starts a line alone). Typed right
 * after a word (« quoi? »), the keyboard adds it: « quoi ? ». Réglages → Clavier, « Espace avant ? ! : ; »,
 * on by default. And no space before . or , (« donne . » → donne.: [dropsSpace]). Never after a number (« 12:30 »), in a link or an address, and a face (« ok:) », « ;-) »)
 * or a link going on (« http:// ») takes it back. The fields where it is never done (passwords, addresses,
 * numbers) are left out by the keyboard ([WuKeyboard]). Without Android: tested on its own (FrenchSpacesTest).
 */
object FrenchSpaces {
    /** The space put before the mark: a no-break one. */
    const val SPACE = ' '

    /** The marks French puts a space before. */
    private const val MARKS = "?!:;"

    /** What follows « : » or « ; » in a face or a link (« :) », « ;-) », « :/ », « http:// »): the space goes. */
    private const val FACE = ")(/-|*[]'"

    /**
     * [mark] typed right after [before] (the text before the cursor): true when a no-break space goes
     * before it. Only right after a letter, not in something that looks like a link or an address.
     */
    fun before(before: CharSequence, mark: String): Boolean {
        if (mark.length != 1 || mark[0] !in MARKS) return false
        val last = before.lastOrNull() ?: return false
        if (!last.isLetter()) return false
        // The last run of text without a space: a link (www., ://, a slash), an address (@), a name with dots.
        val run = before.takeLastWhile { !it.isWhitespace() }
        if (run.any { it in "/@\\=&#_~%+" }) return false
        if (run.contains("www", ignoreCase = true)) return false
        for (i in 1 until run.length - 1) if (run[i] == '.' && run[i - 1].isLetterOrDigit() && run[i + 1].isLetterOrDigit()) return false
        return true
    }

    /**
     * [mark] (« . » or « , ») typed right after a word and one space (« ça donne . »): true when that space goes, the
     * mark put back against the word (« ça donne. »). French puts no space before these two. Only one plain space after
     * a letter: never after a number or another mark (« 3 . », « ! . »), a no-break space, or several spaces.
     */
    fun dropsSpace(before: CharSequence, mark: String): Boolean {
        if (mark != "." && mark != ",") return false
        if (before.length < 2 || before[before.length - 1] != ' ') return false
        return before[before.length - 2].isLetter()
    }

    /**
     * [next] typed right after [before], which ends with the space this added and « : » or « ; »: when [next] makes a
     * face or a link of it (« ok :) », « http :/ »), the text that should stand before [next] instead (the mark back
     * against the word). Null otherwise.
     */
    fun undone(before: CharSequence, next: String): String? {
        if (next.length != 1 || next[0] !in FACE) return null
        if (before.length < 3) return null
        val mark = before[before.length - 1]
        if (mark != ':' && mark != ';') return null
        if (before[before.length - 2] != SPACE || !before[before.length - 3].isLetter()) return null
        return before.substring(0, before.length - 2) + mark
    }
}
