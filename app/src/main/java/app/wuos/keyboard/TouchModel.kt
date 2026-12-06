package app.wuos.keyboard

import java.io.File

/**
 * Where this person really touches the letters, learned as they type, on the
 * phone only: for each letter kept (not erased just after), how far the finger
 * landed from the key's centre (in key widths and heights). From it, an offset
 * for all the keys (a thumb that lands low, a little to the left…) and, once a
 * letter has enough touches of its own, one for that letter. Each offset is
 * shrunk while it is unsure and never more than [MAX] of a key: it moves the
 * aim, never the keys. Nothing typed is kept, only these few numbers. No
 * Android: tested (TouchModelTest).
 */
class TouchModel {
    private class Mean(var dx: Float = 0f, var dy: Float = 0f, var n: Int = 0) {
        fun add(x: Float, y: Float) {
            val k = 1f / minOf(n + 1, WINDOW)
            dx += (x - dx) * k; dy += (y - dy) * k; n++
        }
    }

    private val all = Mean()
    private val letters = HashMap<Char, Mean>()
    /** The last touch, kept aside until the next key: ⌫ just after takes it back (a slip is not learned). */
    private var pending: Triple<Char, Float, Float>? = null
    @Volatile var dirty = false
        private set

    /** A letter [c] written from a touch [dx], [dy] off its key's centre (in key widths, heights). */
    @Synchronized fun touched(c: Char, dx: Float, dy: Float) {
        settle()
        if (Math.abs(dx) > FAR || Math.abs(dy) > FAR) return // far from the centre: perhaps not the key meant
        pending = Triple(c.lowercaseChar(), dx, dy)
    }

    /** ⌫: the letter just written was a slip, its touch is not learned. */
    @Synchronized fun erased() { pending = null }

    /** The touch before, confirmed by the next key. */
    @Synchronized fun settle() {
        val p = pending ?: return
        pending = null
        all.add(p.second, p.third)
        letters.getOrPut(p.first) { Mean() }.add(p.second, p.third)
        dirty = true
    }

    /** How much to move the aim for letter [c] (key widths, heights); (0, 0) while too little is known. */
    @Synchronized fun offset(c: Char): Pair<Float, Float> {
        // Nothing moves until enough is known of this person overall (a letter alone is not enough).
        if (all.n < GLOBAL_FROM) return Pair(0f, 0f)
        val g = shrink(all, GLOBAL_FROM)
        val own = letters[c.lowercaseChar()]
        val l = if (own != null && own.n >= LETTER_FROM) shrink(own, LETTER_FROM) else null
        val (dx, dy) = if (l == null) g else Pair(l.first, l.second)
        return Pair(dx.coerceIn(-MAX, MAX), dy.coerceIn(-MAX, MAX))
    }

    /** The offset for all the keys (for the key drawn under the finger). */
    @Synchronized fun overall(): Pair<Float, Float> = shrink(all, GLOBAL_FROM).let { (x, y) -> Pair(x.coerceIn(-MAX, MAX), y.coerceIn(-MAX, MAX)) }

    private fun shrink(m: Mean, from: Int): Pair<Float, Float> {
        if (m.n < from) return Pair(0f, 0f)
        val trust = m.n.toFloat() / (m.n + from)
        return Pair(m.dx * trust, m.dy * trust)
    }

    /** « *<TAB>dx<TAB>dy<TAB>n » for all, then a line per letter. */
    @Synchronized fun write(): String = buildString {
        append("*\t").append(all.dx).append('\t').append(all.dy).append('\t').append(all.n).append('\n')
        letters.forEach { (c, m) -> append(c).append('\t').append(m.dx).append('\t').append(m.dy).append('\t').append(m.n).append('\n') }
    }

    @Synchronized fun save(file: File) { runCatching { file.writeText(write()); dirty = false } }

    @Synchronized fun replaceWith(other: TouchModel) {
        all.dx = other.all.dx; all.dy = other.all.dy; all.n = other.all.n
        letters.clear(); other.letters.forEach { (c, m) -> letters[c] = Mean(m.dx, m.dy, m.n) }
        pending = null; dirty = false
    }

    /** Forgets everything (a fresh start). */
    @Synchronized fun clear() { all.dx = 0f; all.dy = 0f; all.n = 0; letters.clear(); pending = null; dirty = true }

    companion object {
        const val FILE = "keyboard_touch.txt"
        /** At most a third of a key: it helps the aim, never jumps to the next letter. */
        const val MAX = 0.33f
        /** A touch further than this from the centre is not learned (perhaps not the key meant). */
        const val FAR = 0.55f
        /** Touches before the offset for all the keys counts, and before a letter's own does. */
        const val GLOBAL_FROM = 30
        const val LETTER_FROM = 15
        /** The mean follows the last ~200 touches: a new phone, a new grip, it follows. */
        private const val WINDOW = 200

        fun read(text: String): TouchModel {
            val t = TouchModel()
            text.lineSequence().forEach { line ->
                val p = line.split('\t')
                if (p.size != 4) return@forEach
                val dx = p[1].toFloatOrNull() ?: return@forEach
                val dy = p[2].toFloatOrNull() ?: return@forEach
                val n = p[3].toIntOrNull()?.coerceAtLeast(0) ?: return@forEach
                if (!dx.isFinite() || !dy.isFinite()) return@forEach
                when {
                    p[0] == "*" -> { t.all.dx = dx; t.all.dy = dy; t.all.n = n }
                    p[0].length == 1 -> t.letters[p[0][0]] = Mean(dx, dy, n)
                }
            }
            return t
        }

        fun load(file: File): TouchModel = runCatching { read(file.readText()) }.getOrElse { TouchModel() }
    }
}
