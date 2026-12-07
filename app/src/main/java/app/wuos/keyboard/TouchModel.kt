package app.wuos.keyboard

import java.io.File

/**
 * Where this person really touches the letters, learned as they type, on the
 * phone only: for each letter kept (not erased just after), how far the finger
 * landed from the key's centre (in key widths and heights). From it, an offset
 * for all the keys (a thumb that lands low, a little to the left…) and, once a
 * letter has enough touches of its own, one for that letter, and one for each
 * thumb on it (the left half of the keyboard, the right: t, g, v… are reached by
 * both, each from its side). How spread the touches are too (a steady thumb, a
 * wandering one). Each offset is
 * shrunk while it is unsure and never more than [MAX] of a key: it moves the
 * aim, never the keys. Nothing typed is kept, only these few numbers. No
 * Android: tested (TouchModelTest).
 */
class TouchModel {
    /** The mean of the last ~[WINDOW] touches, and their spread (variance) around it. */
    private class Mean(var dx: Float = 0f, var dy: Float = 0f, var n: Int = 0, var vx: Float = START_VAR, var vy: Float = START_VAR) {
        fun add(x: Float, y: Float) {
            val k = 1f / minOf(n + 1, WINDOW)
            if (n > 0) { vx += ((x - dx) * (x - dx) - vx) * k; vy += ((y - dy) * (y - dy) - vy) * k }
            dx += (x - dx) * k; dy += (y - dy) * k; n++
        }
    }

    private val all = Mean()
    /** By letter ("e"), and by letter and thumb ("e<" the left, "e>" the right). */
    private val letters = HashMap<String, Mean>()
    private class Pending(val c: Char, val dx: Float, val dy: Float, val left: Boolean?)
    /** The last touch, kept aside until the next key: ⌫ just after takes it back (a slip is not learned). */
    private var pending: Pending? = null
    @Volatile var dirty = false
        private set

    /** A letter [c] written from a touch [dx], [dy] off its key's centre (in key widths, heights), on the [left] half or not. */
    @Synchronized fun touched(c: Char, dx: Float, dy: Float, left: Boolean? = null) {
        settle()
        if (Math.abs(dx) > FAR || Math.abs(dy) > FAR) return // far from the centre: perhaps not the key meant
        pending = Pending(c.lowercaseChar(), dx, dy, left)
    }

    /** ⌫: the letter just written was a slip, its touch is not learned. */
    @Synchronized fun erased() { pending = null }

    /** The touch before, confirmed by the next key. */
    @Synchronized fun settle() {
        val p = pending ?: return
        pending = null
        all.add(p.dx, p.dy)
        letters.getOrPut(p.c.toString()) { Mean() }.add(p.dx, p.dy)
        if (p.left != null) letters.getOrPut(side(p.c, p.left)) { Mean() }.add(p.dx, p.dy)
        dirty = true
    }

    private fun side(c: Char, left: Boolean) = "${c.lowercaseChar()}${if (left) '<' else '>'}"

    /** What is known of [c] by the thumb on that side, else of [c], else null (too little). */
    private fun known(c: Char, left: Boolean?): Mean? {
        val bySide = left?.let { letters[side(c, it)] }
        if (bySide != null && bySide.n >= LETTER_FROM) return bySide
        return letters[c.lowercaseChar().toString()]?.takeIf { it.n >= LETTER_FROM }
    }

    /** How much to move the aim for letter [c] (key widths, heights), touched on the [left] half or not; (0, 0) while too little is known. */
    @Synchronized fun offset(c: Char, left: Boolean? = null): Pair<Float, Float> {
        // Nothing moves until enough is known of this person overall (a letter alone is not enough).
        if (all.n < GLOBAL_FROM) return Pair(0f, 0f)
        val (dx, dy) = known(c, left)?.let { shrink(it, LETTER_FROM) } ?: shrink(all, GLOBAL_FROM)
        return Pair(dx.coerceIn(-MAX, MAX), dy.coerceIn(-MAX, MAX))
    }

    /**
     * How spread this person's touches on [c] are (standard deviations, in key widths, heights),
     * or null while too little is known: a steady thumb is read more strictly, a wandering one less.
     */
    @Synchronized fun spread(c: Char, left: Boolean? = null): Pair<Float, Float>? {
        if (all.n < GLOBAL_FROM) return null
        val m = known(c, left) ?: return null
        return Pair(Math.sqrt(m.vx.toDouble()).toFloat().coerceIn(MIN_SPREAD, MAX_SPREAD), Math.sqrt(m.vy.toDouble()).toFloat().coerceIn(MIN_SPREAD, MAX_SPREAD))
    }

    /** The offset for all the keys (for the key drawn under the finger). */
    @Synchronized fun overall(): Pair<Float, Float> = shrink(all, GLOBAL_FROM).let { (x, y) -> Pair(x.coerceIn(-MAX, MAX), y.coerceIn(-MAX, MAX)) }

    private fun shrink(m: Mean, from: Int): Pair<Float, Float> {
        if (m.n < from) return Pair(0f, 0f)
        val trust = m.n.toFloat() / (m.n + from)
        return Pair(m.dx * trust, m.dy * trust)
    }

    /** « *<TAB>dx<TAB>dy<TAB>n<TAB>vx<TAB>vy » for all, then a line per letter (« e ») and per letter and thumb (« e< », « e> »). */
    @Synchronized fun write(): String = buildString {
        fun line(k: String, m: Mean) = append(k).append('\t').append(m.dx).append('\t').append(m.dy).append('\t').append(m.n)
            .append('\t').append(m.vx).append('\t').append(m.vy).append('\n')
        line("*", all)
        letters.forEach { (k, m) -> line(k, m) }
    }

    @Synchronized fun save(file: File) { runCatching { file.writeText(write()); dirty = false } }

    @Synchronized fun replaceWith(other: TouchModel) {
        all.dx = other.all.dx; all.dy = other.all.dy; all.n = other.all.n; all.vx = other.all.vx; all.vy = other.all.vy
        letters.clear(); other.letters.forEach { (c, m) -> letters[c] = Mean(m.dx, m.dy, m.n, m.vx, m.vy) }
        pending = null; dirty = false
    }

    /** Forgets everything (a fresh start). */
    @Synchronized fun clear() { all.dx = 0f; all.dy = 0f; all.n = 0; all.vx = START_VAR; all.vy = START_VAR; letters.clear(); pending = null; dirty = true }

    companion object {
        const val FILE = "keyboard_touch.txt"
        /** At most a third of a key: it helps the aim, never jumps to the next letter. */
        const val MAX = 0.33f
        /** A touch further than this from the centre is not learned (perhaps not the key meant). */
        const val FAR = 0.55f
        /** Touches before the offset for all the keys counts, and before a letter's own does. */
        const val GLOBAL_FROM = 30
        const val LETTER_FROM = 15
        /** The mean follows the last ~200 touches: a new phone, a new grip, it follows (the old ones fade). */
        private const val WINDOW = 200
        /** The spread assumed before any touch (half a key, as for anyone), and its bounds once learned. */
        private const val START_VAR = 0.25f
        const val MIN_SPREAD = 0.3f
        const val MAX_SPREAD = 0.7f

        fun read(text: String): TouchModel {
            val t = TouchModel()
            text.lineSequence().forEach { line ->
                val p = line.split('\t')
                // 4 values (before the spread was kept) or 6.
                if (p.size != 4 && p.size != 6) return@forEach
                val dx = p[1].toFloatOrNull() ?: return@forEach
                val dy = p[2].toFloatOrNull() ?: return@forEach
                val n = p[3].toIntOrNull()?.coerceAtLeast(0) ?: return@forEach
                val vx = p.getOrNull(4)?.toFloatOrNull() ?: START_VAR
                val vy = p.getOrNull(5)?.toFloatOrNull() ?: START_VAR
                if (!dx.isFinite() || !dy.isFinite() || !vx.isFinite() || !vy.isFinite() || vx < 0f || vy < 0f) return@forEach
                val m = Mean(dx, dy, n, vx, vy)
                when {
                    p[0] == "*" -> { t.all.dx = dx; t.all.dy = dy; t.all.n = n; t.all.vx = vx; t.all.vy = vy }
                    p[0].length == 1 || (p[0].length == 2 && p[0][1] in "<>") -> t.letters[p[0]] = m
                }
            }
            return t
        }

        fun load(file: File): TouchModel = runCatching { read(file.readText()) }.getOrElse { TouchModel() }
    }
}
