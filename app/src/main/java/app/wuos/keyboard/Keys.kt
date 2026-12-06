package app.wuos.keyboard

import app.wuos.home.Prefs.KeyboardLayout as Layout

/**
 * What the WuOS keyboard is made of, without Android: its pages of keys,
 * the accents under each key, where each key can be touched, and when a
 * sentence starts. Tested on its own (KeysTest).
 */
object Keys {
    enum class Kind { CHAR, SHIFT, DELETE, ENTER, SPACE, LETTERS, NUMBERS, SYMBOLS, EMOJI, GLOBE }

    /** One key: what it writes ([text], for [Kind.CHAR]), its label, and its width in key units. */
    data class Key(val kind: Kind, val text: String = "", val label: String = text, val width: Float = 1f)

    enum class Page { LETTERS, NUMBERS, SYMBOLS }

    private fun chars(s: String) = s.split(" ").map { Key(Kind.CHAR, it) }

    // As on an iPhone in French: AZERTY, the apostrophe next to N, delete on the right.
    private val azerty = listOf(
        chars("a z e r t y u i o p"),
        chars("q s d f g h j k l m"),
        listOf(Key(Kind.SHIFT, label = "⇧", width = 1.5f)) + chars("w x c v b n '") + Key(Kind.DELETE, label = "⌫", width = 1.5f),
    )

    // As on an iPhone in Spanish: QWERTY, Ñ at the end of the second row.
    private val qwertyEs = listOf(
        chars("q w e r t y u i o p"),
        chars("a s d f g h j k l ñ"),
        listOf(Key(Kind.SHIFT, label = "⇧", width = 1.5f)) + chars("z x c v b n m") + Key(Kind.DELETE, label = "⌫", width = 1.5f),
    )

    // As on Android (Gboard, French): the same places in both languages; ¿ and ¡ held down on ? and !.
    @Suppress("UNUSED_PARAMETER")
    private fun numbers(layout: Layout) = listOf(
        chars("1 2 3 4 5 6 7 8 9 0"),
        chars("@ # € _ & - + ( ) /"),
        listOf(Key(Kind.SYMBOLS, label = "=\\<", width = 1.5f)) + chars("* \" ' : ; ! ?") + Key(Kind.DELETE, label = "⌫", width = 1.5f),
    )

    private val symbols = listOf(
        chars("~ ` | • √ π ÷ × < >"),
        chars("£ « » $ ^ ° = { } \\"),
        listOf(Key(Kind.NUMBERS, label = "?123", width = 1.5f)) + chars("% © ® ™ ✓ [ ]") + Key(Kind.DELETE, label = "⌫", width = 1.5f),
    )

    /**
     * The bottom row of every page: other page, emojis, [globe] (the other
     * language, when both are on), comma, space, full stop, enter.
     */
    private fun bottom(page: Page, layout: Layout, globe: Boolean) = listOfNotNull(
        if (page == Page.LETTERS) Key(Kind.NUMBERS, label = "?123", width = 1.25f) else Key(Kind.LETTERS, label = "ABC", width = 1.25f),
        Key(Kind.EMOJI, label = "☺", width = if (globe) 1f else 1.25f),
        if (globe) Key(Kind.GLOBE, label = "🌐", width = 1f) else null,
        Key(Kind.CHAR, ","),
        Key(Kind.SPACE, " ", label = spaceLabel(layout), width = if (globe) 3.25f else 4f),
        Key(Kind.CHAR, "."),
        Key(Kind.ENTER, label = "↵", width = 1.5f),
    )

    /** The space bar's word, in the keyboard's language. */
    fun spaceLabel(layout: Layout) = if (layout == Layout.QWERTY_ES) "espacio" else "espace"

    fun rows(page: Page, layout: Layout = Layout.AZERTY, globe: Boolean = false): List<List<Key>> = when (page) {
        Page.LETTERS -> if (layout == Layout.AZERTY) azerty else qwertyEs
        Page.NUMBERS -> numbers(layout)
        Page.SYMBOLS -> symbols
    } + listOf(bottom(page, layout, globe))

    /** Held down, a key offers these (the key's own first). Capitals follow the shift. */
    private val accents = mapOf(
        "e" to "e é è ê ë", "a" to "a à â æ ä á", "c" to "c ç", "i" to "i î ï í ì",
        "o" to "o ô œ ö ó ò", "u" to "u ù û ü ú", "y" to "y ÿ", "n" to "n ñ",
        "'" to "' ’ « » \" “ ”", "." to ". … ·", "," to ", ; :", "-" to "- – — _", "€" to "€ $ £ ¥", "$" to "$ ¢ ¥", "•" to "• ¶ ∆", "<" to "< ≤ ‹", ">" to "> ≥ ›",
        "?" to "? ¿", "!" to "! ¡", "ñ" to "ñ n", "0" to "0 °", "%" to "% ‰", "&" to "& §",
    ).mapValues { it.value.split(" ") }

    /** In Spanish, its own accents first. */
    private val spanishAccents = mapOf(
        "a" to "a á à â ä æ", "e" to "e é è ê ë", "i" to "i í ï î ì",
        "o" to "o ó ò ô ö œ", "u" to "u ú ü ù û", "n" to "n ñ", "c" to "c ç",
    ).mapValues { it.value.split(" ") }

    fun accentsOf(text: String, upper: Boolean, layout: Layout = Layout.AZERTY): List<String> {
        val key = text.lowercase()
        val list = (if (layout == Layout.QWERTY_ES) spanishAccents[key] else null) ?: accents[key] ?: return emptyList()
        return if (upper) list.map { it.uppercase() } else list
    }

    /** A key placed on the keyboard: the band of the keyboard it answers to (gaps included). */
    data class Placed(val key: Key, val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val centerX get() = (left + right) / 2
        val centerY get() = (top + bottom) / 2
        val width get() = right - left
        val height get() = bottom - top
    }

    /**
     * Each row across the whole [width], [rowHeight] high. A row narrower
     * than 10 units (the second row of an iPhone, here never) is centred.
     * The bands touch each other: a finger between two keys always hits one,
     * never nothing.
     */
    fun place(rows: List<List<Key>>, width: Float, rowHeight: Float): List<Placed> {
        val placed = mutableListOf<Placed>()
        rows.forEachIndexed { r, row ->
            val units = row.sumOf { it.width.toDouble() }.toFloat()
            val unit = width / maxOf(units, 10f)
            var x = (width - units * unit) / 2
            row.forEachIndexed { i, key ->
                // The first and last keys stretch to the edges (touchable right to the border).
                val left = if (i == 0) 0f else x
                val right = if (i == row.lastIndex) width else x + key.width * unit
                placed += Placed(key, left, r * rowHeight, right, (r + 1) * rowHeight)
                x += key.width * unit
            }
        }
        return placed
    }

    /**
     * The key drawn where the finger is (read [lift] higher, as [hit]):
     * every letter answers on its own key, exactly as wide as it is drawn,
     * never on a part of its neighbour's.
     */
    fun under(placed: List<Placed>, x: Float, y: Float, lift: Float = 0f): Placed? {
        if (placed.isEmpty()) return null
        val ay = (y - lift).coerceIn(placed.minOf { it.top }, placed.maxOf { it.bottom } - 0.01f)
        val row = placed.filter { ay >= it.top && ay < it.bottom }
        return row.firstOrNull { x >= it.left && x < it.right } ?: row.minByOrNull { minOf(Math.abs(x - it.left), Math.abs(x - it.right)) }
    }

    /**
     * The key at ([x], [y]). Fingers land a little below where the eye
     * aims: the touch is read [lift] higher (as phones do), never out of
     * the top row.
     */
    fun hit(placed: List<Placed>, x: Float, y: Float, lift: Float = 0f, aim: (Key) -> FloatArray? = { null }, fits: (Key) -> Boolean = { true }): Placed? {
        if (placed.isEmpty()) return null
        val top = placed.minOf { it.top }
        val bottom = placed.maxOf { it.bottom }
        val ay = (y - lift).coerceIn(top, bottom - 0.01f)
        val row = placed.filter { ay >= it.top && ay < it.bottom }
        val under = row.firstOrNull { x >= it.left && x < it.right } ?: row.minByOrNull { minOf(Math.abs(x - it.left), Math.abs(x - it.right)) }
        if (under == null || !under.isLetter) return under
        // As on an iPhone: the letters around the finger, each likelier the nearer its centre (keys are
        // taller than wide), and one that goes on into a word wins near an edge, never from a key's middle.
        // Each centre moved to where this person's finger lands on it ([Finger]).
        fun score(k: Placed): Double {
            val a = aim(k.key)
            val dx = (x - k.centerX - (a?.get(0) ?: 0f) * k.width) / (under.width * SPREAD_X)
            val dy = (ay - k.centerY - (a?.get(1) ?: 0f) * k.height) / (under.height * SPREAD_Y)
            return Math.exp(-(dx * dx + dy * dy) / 2) * if (fits(k.key)) 1.0 else ODD
        }
        return placed
            .filter { it.isLetter && Math.abs(it.centerX - x) < under.width * 1.2f && Math.abs(it.centerY - ay) < under.height * 1.2f }
            .maxByOrNull(::score) ?: under
    }

    private val Placed.isLetter get() = key.kind == Kind.CHAR && key.text.firstOrNull()?.isLetter() == true

    /** How far a touch spreads around a key's centre (part of a key's width, of a row's height). */
    private const val SPREAD_X = 0.35
    private const val SPREAD_Y = 0.4
    /** A letter that would make no word: this much less likely (only enough to win right by an edge). */
    private const val ODD = 0.4

    /**
     * A finger held on a letter moved ([dx], [dy]) from where it landed: a
     * real slide to another key (more than 60 % of a key's [keyWidth]), not
     * the finger rolling a little as it lands, which keeps the key touched.
     */
    fun slidOff(dx: Float, dy: Float, keyWidth: Float): Boolean = Math.hypot(dx.toDouble(), dy.toDouble()) > keyWidth * 0.6

    /** A new sentence starts after [before] (the text before the cursor): at the start, after . ! ? … then a space, or a new line. */
    fun sentenceStarts(before: CharSequence): Boolean {
        val t = before.toString()
        if (t.isBlank()) return true
        if (t.endsWith("\n")) return true
        if (!t.endsWith(" ")) return false
        val last = t.trimEnd().lastOrNull() ?: return true
        return last in ".!?…"
    }

    /**
     * Two spaces in a row after a word: a full stop and a space instead (as
     * on an iPhone). True when [before] (before the second space) ends with
     * a letter or digit then one space.
     */
    fun doubleSpaceMakesStop(before: CharSequence): Boolean {
        if (before.length < 2 || before.last() != ' ') return false
        return before[before.length - 2].isLetterOrDigit()
    }
}
