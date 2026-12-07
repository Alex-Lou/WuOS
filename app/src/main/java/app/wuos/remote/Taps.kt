package app.wuos.remote

/**
 * Taps on the PC's picture: how many in a row, and what each count does.
 * One tap clicks, two double-click, three right-click. A tap joins the
 * one before it if it comes soon enough and near enough.
 * Without Android: tested on its own (TapsTest).
 */
object Taps {
    /** How long after a finger lifts we wait for the next tap (ms). */
    const val WINDOW = 250L
    /** How far (in touch slops) a next tap may land from the one before. */
    private const val NEAR = 4f

    /** Does a tap come on [count] taps already made (1 or 2)? [gap]: ms since the finger lifted; [dist] and [slop]: pixels. */
    fun joins(count: Int, gap: Long, dist: Float, slop: Float): Boolean =
        count in 1..2 && gap in 0..WINDOW && dist <= slop * NEAR

    /** Three taps are final (nothing more to wait for). */
    fun final(count: Int) = count >= 3

    /** What the PC's pointer packet says for this many taps. */
    fun action(count: Int): String = when {
        count <= 1 -> "click"
        count == 2 -> "doubleclick"
        else -> "rightclick"
    }
}
