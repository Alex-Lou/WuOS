package app.wuos.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import app.wuos.remote.Taps
import kotlin.math.abs

/** What the fingers on the PC's picture mean (see [trackpad]); whoever moves the cursor does it. */
interface TouchPad {
    /** Is the picture zoomed (two fingers then move it instead of scrolling)? */
    val zoomed: Boolean
    /** One finger slid by [dx], [dy] pixels in [ms]. */
    fun move(dx: Float, dy: Float, ms: Long)
    /** Taps in a row: 1 clicks, 2 double-click, 3 right-click (see [Taps]). */
    fun taps(count: Int)
    /** Held still, then slid: the left button down (true) or let go (false). */
    fun hold(down: Boolean)
    /** Two fingers touched and lifted together. */
    fun rightClick()
    /** Two fingers touched twice: back to the whole picture. */
    fun resetZoom()
    /** Two fingers pinch by [zoom] around [centre] and slide by [pan] (pixels). */
    fun pinch(zoom: Float, centre: Offset, pan: Offset)
    /** Two fingers slide up or down, not zoomed: the page scrolls. */
    fun scroll(dy: Float)
}

/** Held this long without sliding: the left button goes down (a drag). */
private const val HOLD_MS = 450L
/** Two fingers lifted within this: a tap of two fingers. */
private const val TWO_TAP_MS = 300L
/** A pinch counts once the fingers spread or close by this much. */
private const val PINCH = 0.06f

/** How a touch began. */
private sealed interface Start {
    class Tap(val upAt: Long) : Start
    class Slide(val id: PointerId, val by: Offset, val ms: Long) : Start
    data object Held : Start
    data object Two : Start
}

/**
 * The PC's picture as a laptop's trackpad, the cursor never jumping to the
 * finger: slide to move it (at once, no waiting), tap to click where it is,
 * two quick taps double-click, hold still then slide to drag. Two fingers:
 * a tap right-clicks, two taps put the zoom back, a pinch zooms, a slide
 * moves the zoomed picture (or scrolls the page when not zoomed).
 * [pad] is read anew at each use (its state changes while a finger is down).
 */
fun Modifier.trackpad(pad: State<TouchPad>): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        fun p() = pad.value
        var taps = 0
        var tapAt = Offset.Zero
        var upAt = 0L
        var twoTap = false // a two-finger tap waiting: a second one puts the zoom back instead
        fun flush() {
            if (taps > 0) { p().taps(taps); taps = 0 }
            if (twoTap) { p().rightClick(); twoTap = false }
        }
        var down = awaitFirstDown(requireUnconsumed = false)
        while (true) {
            // A touch too late or too far from the last tap starts a new count: the old one goes now.
            if (taps > 0 && !Taps.joins(taps, down.uptimeMillis - upAt, (down.position - tapAt).getDistance(), viewConfiguration.touchSlop)) flush()
            if (twoTap && down.uptimeMillis - upAt > Taps.WINDOW) flush()
            when (val start = begin(down)) {
                is Start.Tap -> {
                    if (twoTap) flush()
                    if (taps == 0) tapAt = down.position
                    taps++
                    upAt = start.upAt
                    if (Taps.final(taps)) { flush(); return@awaitEachGesture }
                }
                is Start.Slide -> {
                    flush()
                    p().move(start.by.x, start.by.y, start.ms)
                    if (slide(start.id, ::p)) twoFingers(startAt = 0L, pad = ::p, decided = ::flush) // never a tap
                    return@awaitEachGesture
                }
                Start.Held -> {
                    flush()
                    p().hold(true)
                    try { slide(down.id, ::p, alone = true) } finally { p().hold(false) }
                    return@awaitEachGesture
                }
                Start.Two -> {
                    if (taps > 0) { p().taps(taps); taps = 0 }
                    val tapped = twoFingers(down.uptimeMillis, ::p) { flush() }
                    if (tapped == null) return@awaitEachGesture
                    if (twoTap) { twoTap = false; p().resetZoom(); return@awaitEachGesture }
                    twoTap = true
                    upAt = tapped
                }
            }
            // Wait a moment for the next tap; none: what was tapped goes.
            down = withTimeoutOrNull(Taps.WINDOW) { awaitFirstDown(requireUnconsumed = false) } ?: run { flush(); return@awaitEachGesture }
        }
    }
}

/** Watches a new touch until it is a tap, a slide, a hold or two fingers. */
private suspend fun AwaitPointerEventScope.begin(down: PointerInputChange): Start {
    val slop = viewConfiguration.touchSlop
    var start: Start = Start.Held
    withTimeoutOrNull(HOLD_MS) {
        while (true) {
            val e = awaitPointerEvent()
            if (e.changes.count { it.pressed } >= 2) { start = Start.Two; break }
            val c = e.changes.firstOrNull { it.id == down.id }
            if (c == null || !c.pressed) { start = Start.Tap(c?.uptimeMillis ?: down.uptimeMillis); break }
            if ((c.position - down.position).getDistance() > slop) {
                // All the way from where it touched: nothing of the slide is lost.
                start = Start.Slide(c.id, c.position - down.position, c.uptimeMillis - down.uptimeMillis)
                c.consume()
                break
            }
        }
    }
    return start
}

/**
 * One finger moves the cursor until it lifts. Returns true when a second
 * finger came (two fingers take over), unless [alone] (a drag ignores it).
 */
private suspend fun AwaitPointerEventScope.slide(id: PointerId, pad: () -> TouchPad, alone: Boolean = false): Boolean {
    while (true) {
        val e = awaitPointerEvent()
        if (!alone && e.changes.count { it.pressed } >= 2) return true
        val c = e.changes.firstOrNull { it.id == id } ?: return false
        if (c.positionChanged()) {
            val d = c.position - c.previousPosition
            pad().move(d.x, d.y, c.uptimeMillis - c.previousUptimeMillis)
            c.consume()
        }
        if (!c.pressed) return false
    }
}

/**
 * Two fingers until all lift: a pinch (or a slide when zoomed) moves the
 * picture, a slide when not zoomed scrolls. [decided] is called once it is
 * one of these. Returns when they lifted if it was a tap of two fingers, else null.
 */
private suspend fun AwaitPointerEventScope.twoFingers(startAt: Long, pad: () -> TouchPad, decided: () -> Unit): Long? {
    val slop = viewConfiguration.touchSlop
    var mode = 0 // 0: not yet known, 1: zoom and move the picture, 2: scroll
    var moved = 0f
    var spread = 1f
    var scroll = 0f
    while (true) {
        val e = awaitPointerEvent()
        if (e.changes.none { it.pressed }) {
            val end = e.changes.maxOfOrNull { it.uptimeMillis } ?: startAt
            return if (mode == 0 && end - startAt <= TWO_TAP_MS) end else null
        }
        val zoom = e.calculateZoom()
        val pan = e.calculatePan()
        moved += pan.getDistance()
        spread *= zoom
        val was = mode
        if (mode == 0 && abs(spread - 1f) > PINCH) mode = 1
        if (mode == 0 && moved > slop) mode = if (pad().zoomed) 1 else 2
        // Scrolling, then the fingers spread after all: a pinch.
        if (mode == 2 && abs(spread - 1f) > PINCH * 2) mode = 1
        if (was == 0 && mode != 0) decided()
        when (mode) {
            1 -> {
                val centre = e.calculateCentroid(useCurrent = true)
                if (centre != Offset.Unspecified) pad().pinch(zoom, centre, pan)
            }
            2 -> scroll += pan.y
        }
        if (mode == 2) {
            // Fingers down: the page goes up (as on a touchscreen); one notch every 24 pixels.
            val steps = (scroll / 24f).toInt()
            if (steps != 0) { pad().scroll(-steps.toFloat()); scroll -= steps * 24f }
        }
        e.changes.forEach { it.consume() }
    }
}
