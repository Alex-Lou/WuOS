package app.wuos.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A curtain held by the thumb: the apps' drawers (raised from the bottom) or
 * WuOS's panel (pulled from the top). [progress] 0 is closed, 1 open; it
 * follows the thumb both ways without lifting it, from anywhere on the
 * screen. Let go, it ends open or closed ([endsOpen]) and [onLetGo] says
 * which, so the screen state stays the one truth.
 */
class Curtain(
    private val scope: CoroutineScope,
    /** The panel opens with the thumb going down; the drawers, going up. */
    private val opensDown: Boolean,
    open: Boolean,
    /** How briskly it glides open or shut once let go (the drawers: quicker than the panel). */
    private val stiffness: Float = Spring.StiffnessMediumLow,
    private val onLetGo: (open: Boolean) -> Unit,
) {
    var progress by mutableFloatStateOf(if (open) 1f else 0f); private set
    /** A thumb is on it (between the first move and letting go). */
    var held by mutableStateOf(false); private set
    /** This touch moved the curtain: its fling is the curtain's, not the list's. */
    internal var touched = false
    /** Where the thumb is across the screen (0 left, 1 right): the water's edge leads there. */
    var thumbX = 0.5f
    /** And down the screen (0 top, 1 bottom): where the silk sheet is taken from. */
    var thumbY = 0.5f
    /** The thumb's run from closed to open, in px (set from the layout). */
    var height = 1000f
    private var openAtStart = open
    /**
     * An effect to watch (Méduse, Origami, Trou noir): its whole length in ms,
     * or null (the silk sheet, a slide: it follows the thumb and its speed).
     * The thumb then only starts it: it moves it a little, and once let go
     * the effect plays to its end at this pace, however fast the thumb went.
     */
    var pace: Int? = null
    private var job: Job? = null
    private var target = progress

    /** The thumb moved by [dy] px (down is positive). */
    fun drag(dy: Float) {
        if (!held) { held = true; openAtStart = progress >= 1f }
        touched = true
        job?.cancel()
        val step = (if (opensDown) dy else -dy) / height.coerceAtLeast(1f) * if (pace != null) NUDGE else 1f
        progress = (progress + step).coerceIn(0f, 1f)
    }

    /** The thumb lifted at [velocity] px/s (down is positive). */
    fun letGo(velocity: Float) {
        if (!held) return
        held = false
        val v = if (opensDown) velocity else -velocity
        val open = endsOpen(progress, v, openAtStart, if (pace != null) PACED_PULL else PULL)
        settle(open, v / height.coerceAtLeast(1f))
        onLetGo(open)
    }

    /** Glides open or closed (the screen state changed, or the thumb let go). */
    fun settle(open: Boolean, speed: Float = 0f) {
        if (held) return
        val to = if (open) 1f else 0f
        if (progress == to) { job?.cancel(); target = to; return }
        if (job?.isActive == true && target == to) return
        job?.cancel()
        target = to
        val paced = pace
        job = scope.launch {
            val spec = if (paced != null) tween<Float>((paced * Math.abs(to - progress)).toInt().coerceAtLeast(250), easing = FastOutSlowInEasing)
            else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = stiffness)
            animate(progress, to, if (paced != null) 0f else speed, spec) { p, _ ->
                progress = p.coerceIn(0f, 1f)
            }
        }
    }

    /** Opened by a fling the list didn't use (the thumb never moved it): glides open, and says so. */
    fun flingOpen(velocity: Float) {
        if (held || progress >= 1f) return
        settle(true, Math.abs(velocity) / height.coerceAtLeast(1f))
        onLetGo(true)
    }

    /** At once, without gliding (an app carried to the home, another screen opened). */
    fun snap(open: Boolean) {
        job?.cancel()
        held = false
        progress = if (open) 1f else 0f
        target = progress
    }

    /**
     * Inside the open curtain (a list): what the list leaves over moves the
     * curtain toward closed; going back the other way, the curtain comes back
     * first, before the list scrolls again. The lift ends the gesture.
     */
    val nested: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || !held || progress >= 1f) return Offset.Zero
            drag(available.y)
            return Offset(0f, available.y)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
            val closing = if (opensDown) available.y < 0f else available.y > 0f
            if (!closing) return Offset.Zero
            drag(available.y)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!touched) return Velocity.Zero
            letGo(available.y)
            return available
        }
    }

    companion object {
        /** Below this speed (px/s), where the curtain is decides; above, the way the thumb went. */
        const val SLOW = 300f
        /** How far a short pull must go (part of the way) to open, or close, once let go at rest. */
        const val PULL = 0.15f
        /** The same with an effect to watch: the thumb moves it less ([NUDGE]), so less is needed. */
        const val PACED_PULL = 0.03f
        /** With an effect to watch, the thumb moves it this much of its own run. */
        const val NUDGE = 0.35f

        /**
         * Open or closed once let go: a thumb still moving decides by its way
         * ([velocity] > 0: toward open); a thumb at rest, by how far it went —
         * a short pull is enough from either side.
         */
        fun endsOpen(progress: Float, velocity: Float, wasOpen: Boolean, pull: Float = PULL): Boolean = when {
            velocity > SLOW -> true
            velocity < -SLOW -> false
            wasOpen -> progress > 1f - pull
            else -> progress > pull
        }
    }
}

/**
 * Where nothing scrolls (a title, the clock, around the lists): the thumb
 * moves the curtain ([move], px, down positive). Taps and long presses stay
 * with what is under the thumb; letting go is [curtainTouch]'s.
 */
fun Modifier.verticalThumb(key: Any?, move: (Float) -> Unit): Modifier = pointerInput(key) {
    detectVerticalDragGestures { change, dy ->
        change.consume()
        move(dy)
    }
}

/**
 * On the screen's root, which never moves: watches every touch without
 * taking it. A new touch starts afresh; when the last finger lifts (or the
 * touch is cancelled), the curtains a thumb held are let go — never left
 * half-way, whatever took the gesture.
 */
fun Modifier.curtainTouch(vararg curtains: Curtain): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val across = { x: Float -> if (size.width > 0) (x / size.width).coerceIn(0f, 1f) else 0.5f }
        val downward = { y: Float -> if (size.height > 0) (y / size.height).coerceIn(0f, 1f) else 0.5f }
        curtains.forEach { it.touched = false; it.thumbX = across(down.position.x); it.thumbY = downward(down.position.y) }
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            e.changes.firstOrNull { it.id == down.id }?.let { c ->
                tracker.addPosition(c.uptimeMillis, c.position)
                curtains.forEach { it.thumbX = across(c.position.x); it.thumbY = downward(c.position.y) }
            }
            if (e.changes.none { it.pressed }) break
        }
        val v = runCatching { tracker.calculateVelocity().y }.getOrDefault(0f)
        curtains.forEach { it.letGo(v) }
    }
}

/**
 * The home holds both curtains: the thumb going up raises the drawers, going
 * down pulls the panel; once one moves, it takes every move of that thumb
 * (both ways), and past closed the other one can take over.
 */
class HomeCurtains(private val drawers: Curtain, private val panel: Curtain) {
    /** Whatever the home's list leaves over, and the thumb where nothing scrolls. */
    fun move(dy: Float): Float {
        when {
            drawers.held && drawers.progress > 0f -> drawers.drag(dy)
            panel.held && panel.progress > 0f -> panel.drag(dy)
            dy < 0f -> drawers.drag(dy)
            dy > 0f -> panel.drag(dy)
            else -> return 0f
        }
        return dy
    }

    private fun lift(velocity: Float) {
        drawers.letGo(velocity)
        panel.letGo(velocity)
    }

    private val holding get() = (drawers.held && drawers.progress > 0f) || (panel.held && panel.progress > 0f)

    val nested: NestedScrollConnection = object : NestedScrollConnection {
        // A curtain already moving takes the thumb before the home scrolls. Otherwise the home
        // scrolls first (its free zone, its categories), and the curtains come after.
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            if (source == NestedScrollSource.UserInput && holding) Offset(0f, move(available.y)) else Offset.Zero

        // The home at its top (thumb down) or at its bottom, or not scrolling at all (thumb up): a curtain
        // starts. Where nothing scrolls (the dock, the top), the thumb raises the drawers at once ([verticalThumb]).
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (source == NestedScrollSource.UserInput && available.y != 0f) Offset(0f, move(available.y)) else Offset.Zero

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!drawers.touched && !panel.touched) return Velocity.Zero
            lift(available.y)
            return available
        }

        // A brisk flick up that the home's list couldn't use up (it reached its end): the drawers open with
        // what is left of it, without having to push again once at the bottom.
        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            if (available.y < -FLING_OPEN && !drawers.touched && !panel.touched) {
                drawers.flingOpen(available.y)
                return available
            }
            return Velocity.Zero
        }
    }

    private companion object {
        /** Speed (px/s) left over at the list's end that still opens the drawers. */
        const val FLING_OPEN = 1200f
    }
}
