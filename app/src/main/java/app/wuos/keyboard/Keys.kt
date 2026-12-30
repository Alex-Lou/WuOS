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

    /** [PAD]: a field that takes numbers only (a code, a phone number, an amount, a date): the pad alone, no letters. */
    enum class Page { LETTERS, NUMBERS, SYMBOLS, PAD }

    private fun chars(s: String) = s.split(" ").map { Key(Kind.CHAR, it) }

    // As on an iPhone in French: AZERTY, the apostrophe next to N, delete on the right. The shift a little wider
    // (a thumb going for it and landing on « q » above), the apostrophe too (a slip from it lost an elision).
    private val azerty = listOf(
        chars("a z e r t y u i o p"),
        chars("q s d f g h j k l m"),
        listOf(Key(Kind.SHIFT, label = "⇧", width = SHIFT_WIDTH)) + chars("w x c v b n") + Key(Kind.CHAR, "'", width = APOSTROPHE_WIDTH) +
            Key(Kind.DELETE, label = "⌫", width = 10f - SHIFT_WIDTH - 6f - APOSTROPHE_WIDTH),
    )

    /** AZERTY's shift and apostrophe, in key units (⌫ takes what is left of the row's ten). */
    const val SHIFT_WIDTH = 1.6f
    const val APOSTROPHE_WIDTH = 1.2f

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

    // Numbers only: the digits as on a phone, the symbols on the left (more held down), delete, space and enter on the right.
    private val pad = listOf(
        listOf(Key(Kind.CHAR, "+", width = 1.5f)) + digits("1 2 3") + Key(Kind.DELETE, label = "⌫", width = 1.9f),
        listOf(Key(Kind.CHAR, "-", width = 1.5f)) + digits("4 5 6") + Key(Kind.SPACE, " ", label = "␣", width = 1.9f),
        listOf(Key(Kind.CHAR, "/", width = 1.5f)) + digits("7 8 9") + Key(Kind.CHAR, "*", width = 1.9f),
        listOf(Key(Kind.CHAR, "#", width = 1.5f)) + digits(", 0 .") + Key(Kind.ENTER, label = "↵", width = 1.9f),
    )

    private fun digits(s: String) = s.split(" ").map { Key(Kind.CHAR, it, width = 2.2f) }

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
        Page.LETTERS -> (if (layout == Layout.AZERTY) azerty else qwertyEs) + listOf(bottom(page, layout, globe))
        Page.NUMBERS -> numbers(layout) + listOf(bottom(page, layout, globe))
        Page.SYMBOLS -> symbols + listOf(bottom(page, layout, globe))
        Page.PAD -> pad
    }

    /** Held down, a key offers these (the key's own first). Capitals follow the shift. */
    private val accents = mapOf(
        "e" to "e é è ê ë", "a" to "a à â æ ä á", "c" to "c ç", "i" to "i î ï í ì",
        "o" to "o ô œ ö ó ò", "u" to "u ù û ü ú", "y" to "y ÿ", "n" to "n ñ",
        "'" to "' ’ « » \" “ ”", "." to ". … ·", "," to ", ; :", "-" to "- – — _", "€" to "€ $ £ ¥", "$" to "$ ¢ ¥", "•" to "• ¶ ∆", "<" to "< ≤ ‹", ">" to "> ≥ ›",
        "?" to "? ¿", "!" to "! ¡", "ñ" to "ñ n", "0" to "0 °", "%" to "% ‰", "&" to "& §",
        "+" to "+ ( )", "/" to "/ :", "#" to "# *",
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

    /**
     * Where the accents bubble sits: [count] cells of [cell] px, the second one (the first accent)
     * right above the key's centre, the whole bubble kept inside the screen. Returns its left edge.
     */
    fun popupLeft(keyCenterX: Float, cell: Float, count: Int, screenWidth: Float): Float =
        (keyCenterX - cell * 1.5f).coerceIn(0f, maxOf(0f, screenWidth - cell * count))

    /**
     * The accent under the finger: the cell of the bubble ([left], [cell] px wide) that [x] falls in
     * (same screen coordinates the bubble is drawn in). A finger sliding past either end keeps the
     * end cell; one not over the bubble when it opens ([slide] false) gets the first accent, right above the key.
     */
    fun popupIndexAt(x: Float, left: Float, cell: Float, count: Int, slide: Boolean): Int {
        if (count <= 0) return 0
        val first = minOf(1, count - 1)
        if (cell <= 0f || x.isNaN()) return first
        val over = x >= left && x < left + cell * count
        if (!over && !slide) return first
        return Math.floor(((x - left) / cell).toDouble()).toInt().coerceIn(0, count - 1)
    }

    /**
     * A key placed on the keyboard: the band of the keyboard it answers to ([top] to [bottom], gaps included),
     * and the band it is drawn in ([drawTop] to [drawBottom], the same unless the row reaches over the gap above
     * it, see [place]). Its middle and height are the drawn key's: where the eye aims.
     */
    data class Placed(
        val key: Key, val left: Float, val top: Float, val right: Float, val bottom: Float,
        val drawTop: Float = top, val drawBottom: Float = bottom,
    ) {
        val centerX get() = (left + right) / 2
        val centerY get() = (drawTop + drawBottom) / 2
        val width get() = right - left
        val height get() = drawBottom - drawTop
    }

    /**
     * Each row across the whole [width], [rowHeight] high. A row narrower
     * than 10 units (the second row of an iPhone, here never) is centred.
     * The bands touch each other: a finger between two keys always hits one,
     * never nothing.
     * On a page of four rows, [split] more air between the second row and the third (q above ⇧, k above n), and
     * the third row's band reaching [reach] above the middle of that gap: a thumb going for n, c, v or ⇧ lands a
     * little high, and there it still is n, c, v or ⇧ (the keys are drawn where they always were, only the border
     * between the two bands moves up, never past the middle of the row above).
     */
    fun place(rows: List<List<Key>>, width: Float, rowHeight: Float, split: Float = 0f, reach: Float = 0f): List<Placed> {
        val placed = mutableListOf<Placed>()
        val apart = rows.size == 4
        val gap = if (apart) split.coerceAtLeast(0f) else 0f
        // Where the second row's band ends and the third's starts.
        val border = 2 * rowHeight + gap / 2 - (if (apart) reach.coerceIn(0f, rowHeight * MAX_REACH) else 0f)
        rows.forEachIndexed { r, row ->
            val units = row.sumOf { it.width.toDouble() }.toFloat()
            val unit = width / maxOf(units, 10f)
            var x = (width - units * unit) / 2
            val drawTop = r * rowHeight + if (r >= 2) gap else 0f
            val drawBottom = drawTop + rowHeight
            val top = if (apart && r == 2) border else drawTop
            val bottom = if (apart && r == 1) border else drawBottom
            row.forEachIndexed { i, key ->
                // The first and last keys stretch to the edges (touchable right to the border).
                val left = if (i == 0) 0f else x
                val right = if (i == row.lastIndex) width else x + key.width * unit
                placed += Placed(key, left, top, right, bottom, drawTop, drawBottom)
                x += key.width * unit
            }
        }
        return placed
    }

    /** The third row's band reaches at most this share of a row over the gap above it (never into the row's middle). */
    const val MAX_REACH = 0.3f

    /**
     * [ay] (a touch's height) read for the word pull of [aim]: between the middles of two rows whose bands meet
     * higher or lower than halfway (the third row reaching up, see [place]), stretched so that the border of the
     * bands reads as halfway. A touch the bands give to the lower key is then nearer that key for the pull too,
     * which only takes it to the key above when the words really ask for it. Elsewhere [ay] as it is.
     */
    fun warped(placed: List<Placed>, ay: Float): Float {
        var up: Placed? = null
        var down: Placed? = null
        for (p in placed) {
            if (p.key.kind != Kind.CHAR) continue
            if (p.centerY <= ay && (up == null || p.centerY > up.centerY)) up = p
            if (p.centerY > ay && (down == null || p.centerY < down.centerY)) down = p
        }
        val u = up ?: return ay
        val d = down ?: return ay
        if (Math.abs(u.bottom - d.top) > 0.5f) return ay
        val b = d.top
        val m = (u.centerY + d.centerY) / 2
        if (b <= u.centerY || b >= d.centerY || Math.abs(b - m) < 0.01f) return ay
        return if (ay < b) u.centerY + (ay - u.centerY) * (m - u.centerY) / (b - u.centerY)
        else d.centerY - (d.centerY - ay) * (d.centerY - m) / (d.centerY - b)
    }

    /**
     * The key drawn where the finger is, read [lift] higher (fingers land a
     * little below where the eye aims), never out of the top row:
     * every letter answers on its own key, exactly as wide as it is drawn,
     * never on a part of its neighbour's.
     */
    fun under(placed: List<Placed>, x: Float, y: Float, lift: Float = 0f): Placed? {
        if (placed.isEmpty()) return null
        val ay = (y - lift).coerceIn(placed.minOf { it.top }, placed.maxOf { it.bottom } - 0.01f)
        val row = placed.filter { ay >= it.top && ay < it.bottom }
        val hit = row.firstOrNull { x >= it.left && x < it.right } ?: row.minByOrNull { minOf(Math.abs(x - it.left), Math.abs(x - it.right)) }
        // ⌫ never reaches over the gap above it, unlike the letters beside it (see [place]): it sits right under « m »,
        // and a letter missed is worse erased. Above where it is drawn, the key over it.
        if (hit != null && hit.key.kind == Kind.DELETE && ay < hit.drawTop) {
            return placed.filter { it.bottom <= hit.top + 0.5f && x >= it.left && x < it.right }.maxByOrNull { it.bottom } ?: hit
        }
        return hit
    }

    /**
     * The letter meant, not only the one drawn under the finger: when the finger lands near the border
     * between letters (beside, above or below), the nearest that also goes on with a real word wins, as on
     * Gboard or an iPhone. Well inside a key ([SURE] of its size from its middle), always that key; the
     * first letter of a word, or no dictionary ([likely] null for all): always the key drawn there.
     * [likely]: for a letter, how much a word goes on with it (null: unknown; -1: no word does; 0 to 20).
     */
    fun aim(
        placed: List<Placed>, x: Float, y: Float, lift: Float, likely: (Char) -> Int?,
        offset: (Char) -> Pair<Float, Float> = { NO_OFFSET },
        spread: (Char) -> Pair<Float, Float>? = { null },
    ): Placed? {
        val drawn = under(placed, x, y, lift) ?: return null
        if (drawn.key.kind != Kind.CHAR) return drawn
        val ay = y - lift
        val letters = placed.filter { it.key.kind == Kind.CHAR }
        // A letter's usual width (the first and last of a row stretch to the edges: not their real size).
        val unit = unitOf(letters)
        // Where this person really touches each letter (TouchModel): its centre moved by their habit.
        fun cx(k: Placed) = k.centerX + (k.key.text.firstOrNull()?.let(offset)?.first ?: 0f) * unit
        fun cy(k: Placed) = k.centerY + (k.key.text.firstOrNull()?.let(offset)?.second ?: 0f) * k.height
        if (Math.abs(x - cx(drawn)) < drawn.width * SURE && Math.abs(ay - cy(drawn)) < drawn.height * SURE) return drawn
        val near = letters.filter { Math.abs(x - cx(it)) < unit * 1.5f && Math.abs(ay - cy(it)) < it.height * 1.5f }
        val weights = near.associateWith { k -> k.key.text.firstOrNull()?.let(likely) }
        val habit = near.any { k -> k.key.text.firstOrNull()?.let(offset)?.let { it != NO_OFFSET } == true }
        if (weights.values.distinct().size <= 1 && !habit) return drawn // nothing tells them apart: the key drawn
        // Between two rows whose bands do not meet halfway (the third row reaching up): read as the bands say.
        val wy = warped(placed, ay)
        fun score(k: Placed): Double {
            // How spread this person's touches on it are (half a key while unknown).
            val (sx, sy) = k.key.text.firstOrNull()?.let(spread) ?: Pair(0.5f, 0.5f)
            val dx = (Math.abs(x - cx(k)) - (k.width - unit) / 2).coerceAtLeast(0f) / (unit * sx)
            val dy = Math.abs(wy - cy(k)) / (k.height * sy)
            val near1 = Math.exp(-0.5 * (dx * dx + dy * dy))
            val word = when (val w = weights[k]) { null -> 1.0; -1 -> 0.3; else -> 1.0 + w / 10.0 }
            return near1 * word
        }
        return near.maxByOrNull(::score) ?: drawn
    }

    /**
     * A thumb aiming at the space bar and landing a little high, on the row just above it (w x c v b n '):
     * the space bar, not that letter, when the words say so ([spaceRather]). [placed]: the letters page;
     * [word]: the word typed so far ("" at a word's start, or without the dictionary: never a space then);
     * [complete]: how common a finished word is (-1: not one; null: not known); [goesOn]: how much some
     * word starts so, accents not needed (-1: none); [offset]: where this person really touches each
     * letter (TouchModel), so « low on the key » means lower than they usually touch it.
     * The space bar's key when the space is meant, else null (the letter is read as always, by [aim]).
     */
    fun spaceInstead(
        placed: List<Placed>, x: Float, y: Float, lift: Float, word: String,
        complete: (String) -> Int?, goesOn: (String) -> Int?,
        offset: (Char) -> Pair<Float, Float> = { NO_OFFSET },
    ): Placed? {
        if (word.isEmpty()) return null
        val space = placed.firstOrNull { it.key.kind == Kind.SPACE } ?: return null
        val drawn = under(placed, x, y, lift) ?: return null
        val c = drawn.key.text.singleOrNull()
        if (drawn.key.kind != Kind.CHAR || c == null) return null
        // Never the apostrophe: low on it is an apostrophe all the same (« t' », « l' », « m' » were lost as spaces).
        if (c == '\'' || c == '’') return null
        // Only the row that touches the space bar's row from above.
        if (Math.abs(drawn.bottom - space.top) > 0.5f) return null
        val depth = spaceDepth(drawn, y - lift, offset(c).second)
        return space.takeIf { spaceRather(depth, complete(word), goesOn(word + c.lowercaseChar())) }
    }

    /** How far below where this person touches [key] (its centre moved by their habit [offsetY]) [ay] is, in key heights. */
    fun spaceDepth(key: Placed, ay: Float, offsetY: Float = 0f): Float =
        (ay - (key.centerY + offsetY * key.height)) / key.height

    /**
     * Letter or space, for a finger landing [depth] key heights below the middle of a letter just above the space bar:
     * - only in that letter's lower part ([SPACE_BAND] below its middle: its lower 45 %); higher, always the letter;
     * - the word so far is finished ([word]: its frequency, -1 if not a word) and that letter would start no word at
     *   all after it ([goesOn] -1): « vite » + n, « on » + ', « rentrer » + n: the space;
     * - or, lower still ([SPACE_DEEP]: the key's lowest quarter), a common word that the letter makes only a rare
     *   start of ([SPACE_ODDS] apart: « bien » 18, « bienn… » 3): the space;
     * - anything else (not a word yet, « bie » + n: bien; a word that often goes on, « bon » + n: bonne): the letter.
     * Nothing known (null): the letter.
     */
    fun spaceRather(depth: Float, word: Int?, goesOn: Int?): Boolean {
        if (word == null || goesOn == null || word < 0 || depth < SPACE_BAND) return false
        if (goesOn < 0) return true
        return depth >= SPACE_DEEP && word - goesOn >= SPACE_ODDS
    }

    /** See [spaceRather]: from this far below a letter's middle (in key heights), the space may be meant; from [SPACE_DEEP] on, more readily. */
    const val SPACE_BAND = 0.05f
    const val SPACE_DEEP = 0.25f
    const val SPACE_ODDS = 10

    /** Within this share of a key's size from its middle, the key touched is never second-guessed. */
    const val SURE = 0.3f

    val NO_OFFSET = Pair(0f, 0f)

    /** A letter's usual width (the first and last of a row stretch to the edges: not their real size). */
    fun unitOf(letters: List<Placed>): Float = letters.map { it.width }.sorted().let { if (it.isEmpty()) 1f else it[it.size / 2] }

    /**
     * A finger held on a letter moved ([dx], [dy]) from where it landed: a
     * real slide to another key (more than 60 % of a key's [keyWidth]), not
     * the finger rolling a little as it lands, which keeps the key touched.
     */
    fun slidOff(dx: Float, dy: Float, keyWidth: Float): Boolean = Math.hypot(dx.toDouble(), dy.toDouble()) > keyWidth * 0.6

    /**
     * A new finger down [ms] after the last one, [distance] px from it: the same finger seen twice
     * by the screen (one letter, not two)? Only while that first finger is still on its letter
     * ([firstStillDown]): a ghost touch overlaps the real one. Once it has lifted, a second touch on
     * the same spot is a real double letter (« ll », « ss »), however quick. And only almost at once
     * (under [TWIN_MS]) and almost on the same spot (under half a key).
     */
    fun twin(ms: Long, distance: Double, keyWidth: Float, firstStillDown: Boolean): Boolean =
        firstStillDown && ms in 0 until TWIN_MS && distance < keyWidth * 0.5

    const val TWIN_MS = 40L

    /**
     * A letter written as its finger came down ([written]) and the one finally meant ([meant]: the
     * accent chosen, or the key slid to): the text to put in its place, or null when nothing changes,
     * or when the text no longer ends with that letter ([before], the text before the cursor: the
     * cursor was moved, a correction came meanwhile), never then touching anything else.
     */
    fun retype(before: CharSequence?, written: String, meant: String): String? {
        if (written.isEmpty() || meant == written || before == null) return null
        return meant.takeIf { before.endsWith(written) }
    }

    /**
     * Written as the finger comes down (the feel of an instant keyboard), not as it lifts: the letters
     * and signs only. Their later changes (an accent held for, a slide to the next key) are a plain
     * swap of that one letter ([retype]). The space stays on lifting: sliding on it moves the cursor
     * and holding it opens the settings, and a space already written there would have to be taken
     * back. Entrée too (held: a new line instead of sending), and the keys that only change the page.
     * ⌫ and ⇧ already act as they come down. Typing fast, a key still held is finished the moment
     * the next one comes down, so the order of what is written is always the order of the fingers.
     */
    fun writesAtDown(kind: Kind, text: String = "") = kind == Kind.CHAR && text.none { it in Corrector.ENDS }
    // Not the signs that end a word (, . and their popups : ; …): written at down, they would start the
    // word's correction while the finger still chooses its accent, and the accent chosen would be lost.

    /**
     * ⌫ after [before] (the text before the cursor) takes exactly one character: the last one is a
     * plain letter, digit, sign or space, not half of an emoji, an emoji's joiner or variation, or an
     * accent added on its own (those can go several at once, as the app decides).
     */
    fun erasesOne(before: CharSequence): Boolean {
        val c = before.lastOrNull() ?: return false
        if (Character.isSurrogate(c) || c == '\u200D' || c in '\uFE00'..'\uFE0F') return false
        if (Character.getType(c) == Character.NON_SPACING_MARK.toInt() || Character.getType(c) == Character.ENCLOSING_MARK.toInt()) return false
        // A sign right after a joiner (the end of a family emoji) goes with it.
        return before.length < 2 || before[before.length - 2] != '\u200D'
    }

    /** [text] in capitals when the letter was typed with the shift on ([upper]). */
    fun cased(text: String, upper: Boolean) = if (upper) text.uppercase() else text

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
