package app.wuos.keyboard

/**
 * Where the finger landed for each letter of the word being typed: the key it wrote (its plain letter, no
 * accent) and how far from that key's centre the touch was (in key widths across, key heights down). Kept
 * only while the word is typed, in memory, never saved. The Speller uses it at the word's end: a letter
 * typed on the border of its neighbour is a cheap slip to that neighbour, one typed dead in the middle of
 * its key an expensive one ([Taps.cost]).
 *
 * Fixed arrays, no allocation per letter: [add] runs at every key down. Anything that breaks the link
 * between the letters on screen and these touches (the cursor moved, a paste, a letter slid to another key,
 * a letter without a touch) calls [clear]; letters typed after that only cover the end of a word, so the
 * word as a whole has no touches ([forWord] null) and is corrected exactly as before.
 * Without Android: tested (TouchCorrectionTest).
 */
class TouchTrail(private val capacity: Int = 48) {
    private val keys = CharArray(capacity)
    private val xs = FloatArray(capacity)
    private val ys = FloatArray(capacity)
    var size = 0
        private set

    /** A letter written from the key [key], touched [dx], [dy] off its centre. A word too long to keep: forgotten. */
    fun add(key: Char, dx: Float, dy: Float) {
        if (size >= capacity) { clear(); return }
        keys[size] = plainOf(key); xs[size] = dx; ys[size] = dy; size++
    }

    /** ⌫ took the last letter. */
    fun pop() { if (size > 0) size-- }

    fun clear() { size = 0 }

    /**
     * The touches of [word], the letters just before the cursor: a copy of the last ones kept, only when
     * they are exactly that word's letters (accents aside) and all of them were touched. Else null.
     */
    fun forWord(word: String): Taps? {
        val n = word.length
        if (n == 0 || n > size) return null
        val from = size - n
        for (i in 0 until n) if (plainOf(word[i]) != keys[from + i]) return null
        return Taps(keys.copyOfRange(from, size), xs.copyOfRange(from, size), ys.copyOfRange(from, size))
    }

    /**
     * The touches of a whole word (one per letter, in order): [keys] the plain letters touched, [dx] and [dy]
     * how far from their keys' centres. Read-only once made (shared with the background search).
     */
    class Taps(private val keys: CharArray, private val dx: FloatArray, private val dy: FloatArray) {
        val size get() = keys.size

        /** How far below its key's middle the [i]-th touch landed (key heights; up is negative), or null. */
        fun dy(i: Int): Float? = if (i in dy.indices) dy[i] else null

        /** These touches are those of [w] (lower case): one per letter, the same plain letters. */
        fun matches(w: String): Boolean {
            if (w.length != keys.size) return false
            for (i in w.indices) if (plainOf(w[i]) != keys[i]) return false
            return true
        }

        /**
         * What it costs to read the [i]-th touch as the letter [meant] instead of the key touched: from [MIN_COST]
         * (the touch was right on the border, as near one centre as the other) up to [MAX_COST], growing with how
         * much farther the touch was from [meant]'s key centre than from its own (squared distances, in key
         * sizes: a Gaussian's log). A touch dead in the middle of « z » costs [CENTRE_COST] to read as « e », one
         * on the z/e border almost nothing. Null when either key is not a letter of AZERTY (the old cost then).
         */
        fun cost(i: Int, meant: Char): Double? {
            if (i !in keys.indices) return null
            val own = PLACE[keys[i]] ?: return null
            val plain = plainOf(meant)
            // The same key with an accent (e → é): not a slip of the finger, the old cost stands.
            if (plain == keys[i]) return null
            val other = PLACE[plain] ?: return null
            // Where the finger landed, in key units on the keyboard.
            val x = own.first + dx[i]
            val y = own.second + dy[i]
            val dOwn = dx[i] * dx[i] + dy[i] * dy[i]
            val ox = x - other.first
            val oy = y - other.second
            val dOther = ox * ox + oy * oy
            return (MIN_COST + SCALE * (dOther - dOwn)).coerceIn(MIN_COST, MAX_COST)
        }
    }

    companion object {
        /**
         * The cheapest slip (a touch right on the border), how fast it grows per squared key of extra distance,
         * and the dearest (a key far away, as the old cost of a letter far from the one typed). A neighbour read
         * from a touch dead in its key's middle costs MIN_COST + SCALE = 3.0 (the old flat neighbour cost: 2.0).
         */
        const val MIN_COST = 0.5
        const val SCALE = 2.5
        const val MAX_COST = 4.0
        const val CENTRE_COST = MIN_COST + SCALE

        /** The plain letter for [c]: lower case, accents off (é → e); anything else as it is. */
        fun plainOf(c: Char): Char {
            val l = c.lowercaseChar()
            if (l.code < 128) return l
            if (l == '’') return '\''
            return Speller.fold(l.toString()).firstOrNull() ?: l
        }

        /** The centre of each AZERTY letter, in key widths across and key heights down (the third row starts 1.5 keys in). */
        private val PLACE: Map<Char, Pair<Float, Float>> = buildMap {
            listOf("azertyuiop" to 0f, "qsdfghjklm" to 0f, "wxcvbn'" to 1.5f).forEachIndexed { r, (row, shift) ->
                row.forEachIndexed { i, c -> put(c, Pair(shift + i + 0.5f, r + 0.5f)) }
            }
        }
    }
}
