package app.wuos.panel

import kotlin.random.Random

/**
 * The torch's modes as a list of steps, no Android here (tested): each step is
 * a strength (0: off) held for some milliseconds. [ToolsState] plays them.
 */
class TorchSteps(private val mode: TorchMode, private val strength: Int, private val random: Random = Random.Default) {
    data class Step(val level: Int, val ms: Long)

    private var i = 0
    private var lit = false

    fun next(): Step = when (mode) {
        TorchMode.CONTINUOUS -> Step(strength, 60_000)
        TorchMode.SOS -> SOS[i % SOS.size].let { (on, units) -> i++; Step(if (on) strength else 0, units * UNIT_MS) }
        // Photosensitivity: never faster than 2 Hz, whatever is asked.
        TorchMode.STROBE -> { lit = !lit; Step(if (lit) strength else 0, STROBE_HALF_MS) }
        TorchMode.CANDLE -> candle()
    }

    /** A flame: the strength wavering gently where the phone allows it, else slow soft on/off (each ≥ 300 ms). */
    private fun candle(): Step {
        if (strength > 1) {
            val low = (strength * 0.45f).toInt().coerceAtLeast(1)
            return Step(random.nextInt(low, strength + 1), random.nextLong(120, 260))
        }
        lit = !lit
        return if (lit) Step(strength, random.nextLong(700, 1600)) else Step(0, random.nextLong(MIN_CANDLE_MS, 500))
    }

    companion object {
        /** Morse's unit: a dot is one, a dash three, between signs one, between letters three, between words seven. */
        const val UNIT_MS = 200L
        const val STROBE_HALF_MS = 250L
        const val MIN_CANDLE_MS = 300L

        /** ··· ––– ··· then the pause between words: (lit, units). */
        val SOS: List<Pair<Boolean, Int>> = buildList {
            fun letter(signs: List<Int>, last: Boolean) {
                signs.forEachIndexed { k, u ->
                    add(true to u)
                    add(false to if (k < signs.lastIndex) 1 else if (last) 7 else 3)
                }
            }
            letter(listOf(1, 1, 1), false)
            letter(listOf(3, 3, 3), false)
            letter(listOf(1, 1, 1), true)
        }
    }
}
