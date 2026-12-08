package app.wuos.remote

import kotlin.math.hypot

/**
 * Taps on the PC's picture: how many in a row, and what each count does.
 * One tap clicks, two double-click, three right-click. A tap joins the
 * one before it if it comes soon enough and near enough.
 * Without Android: tested on its own (TapsTest).
 */
object Taps {
    /** How long after a finger lifts we wait for the next tap (ms), unless the owner chose otherwise. */
    const val WINDOW = 250L
    const val WINDOW_MIN = 150L
    const val WINDOW_MAX = 400L
    /** Tap, then touch again and stay down this long (ms): the button is held (a drag), not a double-click. */
    const val DRAG_MS = 180L
    /** How far (in touch slops) a next tap may land from the one before. */
    private const val NEAR = 4f

    fun clampWindow(ms: Long) = ms.coerceIn(WINDOW_MIN, WINDOW_MAX)

    /** Does a tap come on [count] taps already made (1 or 2)? [gap]: ms since the finger lifted; [dist] and [slop]: pixels. */
    fun joins(count: Int, gap: Long, dist: Float, slop: Float, window: Long = WINDOW): Boolean =
        count in 1..2 && gap in 0..window && dist <= slop * NEAR

    /** Three taps are final (nothing more to wait for). */
    fun final(count: Int) = count >= 3

    /** What the PC's pointer packet says for this many taps. */
    fun action(count: Int): String = when {
        count <= 1 -> "click"
        count == 2 -> "doubleclick"
        else -> "rightclick"
    }
}

/**
 * One finger's touches in a row on the trackpad, as on a laptop:
 * tap → click; tap, tap → double-click; tap, then touch again and keep the
 * finger down → the left button goes down (no click for the first tap),
 * the finger drags, lifting lets go. Held still a long while, then slid:
 * a drag too. The gesture code tells what each touch turned out to be;
 * this says what goes to the PC. With [tapToClick] off, taps do nothing.
 * [window]: how long (ms) a next tap may wait.
 */
class TapRow(private val window: Long = Taps.WINDOW, private val tapToClick: Boolean = true) {
    sealed interface Out {
        /** [count] taps in a row (see [Taps.action]). */
        data class Click(val count: Int) : Out
        /** The left button down where the cursor is. */
        data object Down : Out
        /** The left button let go. */
        data object Up : Out
    }

    /** Taps made and not sent yet. */
    var count = 0
        private set
    /** The button is held by this row (until [lift]). */
    var dragging = false
        private set
    /** The touch now down came right after a single tap: staying down or sliding drags. */
    var canDrag = false
        private set
    private var upAt = 0L
    private var atX = 0f
    private var atY = 0f

    /** A finger lands at ([x], [y]) at [t] ms: the taps before go first if it is too late or too far to join them. */
    fun land(t: Long, x: Float, y: Float, slop: Float): List<Out> {
        val out = if (count > 0 && !Taps.joins(count, t - upAt, hypot(x - atX, y - atY), slop, window)) flush() else emptyList()
        if (count == 0) { atX = x; atY = y }
        canDrag = tapToClick && count == 1
        return out
    }

    /** The finger lifted at [t] quickly, without sliding: one more tap (the third right-clicks at once). */
    fun tap(t: Long): List<Out> {
        canDrag = false
        if (!tapToClick) return emptyList()
        count++
        upAt = t
        return if (Taps.final(count)) flush() else emptyList()
    }

    /** The finger slid: right after one tap it drags (button down); otherwise the cursor just moves. */
    fun slide(): List<Out> = if (canDrag) drag() else { canDrag = false; flush() }

    /** The finger stayed down without sliding: the button goes down (a drag), after any taps waiting. */
    fun hold(): List<Out> = if (canDrag) drag() else { val before = flush(); dragging = true; before + Out.Down }

    /** The finger lifted after sliding or holding: a drag ends. */
    fun lift(): List<Out> {
        canDrag = false
        if (!dragging) return emptyList()
        dragging = false
        return listOf(Out.Up)
    }

    /** Nothing more came in time (or two fingers came): the taps waiting go now. */
    fun flush(): List<Out> {
        val n = count
        count = 0
        return if (n > 0) listOf(Out.Click(n)) else emptyList()
    }

    /** Tap-and-drag: the tap before is swallowed (no click), the button goes down. */
    private fun drag(): List<Out> {
        count = 0
        canDrag = false
        dragging = true
        return listOf(Out.Down)
    }
}
