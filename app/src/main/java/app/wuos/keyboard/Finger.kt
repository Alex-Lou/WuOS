package app.wuos.keyboard

import java.io.File

/**
 * Where this person's finger really lands on each letter, learned as on an
 * iPhone: each letter of a word that ends as typed (no ⌫ in it, not
 * corrected, no proposal chosen) tells how far from the key's centre the
 * finger was, as a part of the key's width and height. Each key's aim
 * moves toward it a little at a time ([RATE]), never more than [MAX] of the
 * key (it never leaves its key). Only these averages are kept, on the
 * phone: never the letters typed.
 */
class Finger {
    private val aims = HashMap<Char, FloatArray>()
    /** The letters of the word being typed, with where the finger was. */
    private val pending = ArrayList<Triple<Char, Float, Float>>()
    var dirty = false
        private set

    /** How far this letter's aim is moved (part of its key's width, of its height), or null. */
    fun aim(letter: String): FloatArray? = letter.singleOrNull()?.lowercaseChar()?.let(aims::get)

    /** A letter typed by a tap [fx], [fy] from its key's centre. Far from it (a slide, an edge choice): not used. */
    fun touched(letter: String, fx: Float, fy: Float) {
        val c = letter.singleOrNull()?.lowercaseChar() ?: return
        if (!c.isLetter() || Math.abs(fx) > SURE || Math.abs(fy) > SURE || pending.size >= 40) return
        pending += Triple(c, fx, fy)
    }

    /** The word ended as typed: its letters are learned. */
    fun kept() {
        for ((c, fx, fy) in pending) {
            val a = aims.getOrPut(c) { FloatArray(2) }
            a[0] = (a[0] + RATE * (fx - a[0])).coerceIn(-MAX, MAX)
            a[1] = (a[1] + RATE * (fy - a[1])).coerceIn(-MAX, MAX)
            dirty = true
        }
        pending.clear()
    }

    /** A ⌫, a correction, a proposal chosen, the cursor moved: that word's letters are not sure, none is learned. */
    fun dropped() = pending.clear()

    /** What is written to [FILE] (read on the keyboard's thread; written elsewhere). */
    fun text(): String { dirty = false; return aims.entries.joinToString("\n") { (c, a) -> "$c ${a[0]} ${a[1]}" } }

    companion object {
        const val FILE = "finger.txt"
        /** How much one letter moves its key's aim (about 30 taps of a letter to settle). */
        const val RATE = 0.06f
        /** The furthest an aim moves: 30 % of the key (always inside it). */
        const val MAX = 0.3f
        /** A tap further than this from the centre is not learned from. */
        const val SURE = 0.55f

        fun load(file: File): Finger = Finger().also { f ->
            runCatching {
                if (!file.exists()) return@runCatching
                file.readLines().forEach { line ->
                    val p = line.split(' ')
                    val c = p.getOrNull(0)?.singleOrNull() ?: return@forEach
                    val x = p.getOrNull(1)?.toFloatOrNull() ?: return@forEach
                    val y = p.getOrNull(2)?.toFloatOrNull() ?: return@forEach
                    f.aims[c] = floatArrayOf(x.coerceIn(-MAX, MAX), y.coerceIn(-MAX, MAX))
                }
            }
        }
    }
}
