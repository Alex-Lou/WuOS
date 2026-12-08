package app.wuos.remote

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * « Mode jeu »: the phone as a gamepad over the PC's picture. The left
 * thumb walks (a joystick held as keys), the right thumb turns the camera
 * (the mouse moved, never a button), buttons do what the owner chose
 * ([PadSetup]). Keys go as the keyboard's own places (scan codes), so the
 * game reads them whatever the PC's layout (AZERTY too).
 * Without Android: tested on its own (GameTest).
 */

/** What game mode sends the PC (turned into packets by [Kde.game]). */
sealed interface GameInput {
    /** A key, by its place on the keyboard (scan code), down or up; [extended]: an E0 key (arrows, right Ctrl…). */
    data class Key(val scan: Int, val down: Boolean, val extended: Boolean = false) : GameInput
    /** A mouse button (left, right or middle), down or up. */
    data class Button(val name: String, val down: Boolean) : GameInput
    /** One notch of the wheel, up or down. */
    data class Wheel(val up: Boolean) : GameInput
    /** « Let go of everything »: leaving game mode, the screen, or the app. */
    object Release : GameInput
}

/** The joystick: where the thumb is from where it landed → what to hold. */
object Stick {
    /** Below this share of the radius, nothing is held (a thumb resting). */
    const val DEAD = 0.25f
    /** From this share of the radius (pushed to the edge), the sprint key is held too. */
    const val SPRINT = 0.9f

    /**
     * What to hold for a thumb [dx], [dy] away (screen pixels, y down) on a
     * stick of [radius]. Eight directions: one way alone, or two for a diagonal.
     */
    fun keys(dx: Float, dy: Float, radius: Float, keys: StickKeys): Set<PadAction> {
        if (radius <= 0f) return emptySet()
        val reach = hypot(dx, dy) / radius
        if (reach < DEAD) return emptySet()
        // 0 is right, then an eighth of a turn each, turning up (y is down on screen).
        val sector = Math.floorMod((atan2(-dy, dx) / (PI / 4)).roundToInt(), 8)
        val way = when (sector) {
            0 -> setOf(keys.right)
            1 -> setOf(keys.up, keys.right)
            2 -> setOf(keys.up)
            3 -> setOf(keys.up, keys.left)
            4 -> setOf(keys.left)
            5 -> setOf(keys.down, keys.left)
            6 -> setOf(keys.down)
            else -> setOf(keys.down, keys.right)
        }
        return if (keys.sprintOn && reach >= SPRINT) way + keys.sprint else way
    }
}

/**
 * What is held on the PC now, from the joystick and the buttons. Each change
 * says only what differs (a key held by both the stick and a button goes up
 * once neither holds it), so the PC never gets a stray « up ».
 *
 * A button by its mode: « Maintenu » holds while the finger is on it;
 * « Appui » presses then lets go by itself ([tapEnd], called [TAP_MS] later,
 * long enough for a game to see it); « Bascule » holds at one touch, lets go
 * at the next. The wheel turns one notch at each touch, whatever the mode.
 */
class GamePad {
    private var stick = emptySet<PadAction>()
    /** What each button holds now, by its id. */
    private val held = mutableMapOf<String, PadAction>()

    /** Anything held: then the PC is told « still here » every second. */
    val holding get() = stick.isNotEmpty() || held.isNotEmpty()

    /** The buttons holding their action now, by id (lit on screen). */
    val on: Set<String> get() = held.keys.toSet()

    fun stick(actions: Set<PadAction>): List<GameInput> = change { stick = actions.filter { it.holdable }.toSet() }

    /** A finger lands on [b]. */
    fun touch(b: PadButton): List<GameInput> {
        if (!b.action.holdable) return b.action.inputs(true)
        return when (b.padMode) {
            PadMode.TOGGLE -> change { if (held.remove(b.id) == null) held[b.id] = b.action }
            PadMode.HOLD, PadMode.TAP -> change { held[b.id] = b.action }
        }
    }

    /** The finger leaves [b]: only « Maintenu » lets go then. */
    fun lift(b: PadButton): List<GameInput> =
        if (b.padMode == PadMode.HOLD) change { held.remove(b.id) } else emptyList()

    /** An « Appui »'s press is over: let go. */
    fun tapEnd(b: PadButton): List<GameInput> =
        if (b.padMode == PadMode.TAP) change { held.remove(b.id) } else emptyList()

    /** Everything let go at once (the PC lets go of all it holds for us). */
    fun release(): List<GameInput> {
        stick = emptySet()
        held.clear()
        return listOf(GameInput.Release)
    }

    private fun change(edit: () -> Unit): List<GameInput> {
        val before = stick + held.values
        edit()
        val after = stick + held.values
        return (before - after).flatMap { it.inputs(false) } + (after - before).flatMap { it.inputs(true) }
    }

    companion object {
        /** How long an « Appui » holds its key: a game reading once a frame sees it. */
        const val TAP_MS = 60L
    }
}

/**
 * The camera: a finger's slide → the mouse moved on the PC (counts), never a
 * button. Straight by default: counts = dp slid × [BASE] × sensitivity, the
 * same for a slow or a fast slide (what the hand learns, it keeps).
 * « Accélération » makes fast swipes go further. What is too small to send
 * yet (part of a count) is kept, and the PC is sent at most one move every
 * [EVERY] ms (the moves between add up).
 * Places and slides are in dp (the same on every phone).
 */
class Camera(var setup: CameraSetup = CameraSetup()) {
    private var lastX = 0f
    private var lastY = 0f
    private var startX = 0f
    private var startY = 0f
    private var free = false
    private var restX = 0f
    private var restY = 0f
    private var sentAt = Long.MIN_VALUE / 2

    /** A finger lands: nothing moves until it has slid past [DEAD] (a tap does nothing). */
    fun down(x: Float, y: Float) {
        startX = x; startY = y
        lastX = x; lastY = y
        free = false
    }

    /** The finger is at [x], [y], [ms] after its last place. */
    fun move(x: Float, y: Float, ms: Long) {
        if (!free) {
            if (hypot(x - startX, y - startY) < DEAD) return
            // Past the dead-zone: from here on, without a jump.
            free = true
            lastX = x; lastY = y
            return
        }
        val dx = x - lastX
        val dy = y - lastY
        lastX = x; lastY = y
        val g = gain(setup.sensitivity, hypot(dx, dy) / ms.coerceAtLeast(4L), setup.acceleration) * BASE
        restX += dx * g
        restY += dy * g * if (setup.invertY) -1f else 1f
    }

    /** The whole counts to send now ([now] in ms), or null: nothing, or too soon after the last. */
    fun take(now: Long): Pair<Int, Int>? {
        if (now - sentAt < EVERY) return null
        val ix = restX.toInt()
        val iy = restY.toInt()
        if (ix == 0 && iy == 0) return null
        restX -= ix
        restY -= iy
        sentAt = now
        return ix to iy
    }

    companion object {
        /** Mouse counts per dp slid, at 1×. */
        const val BASE = 0.8f
        /** With acceleration: × (1 + CURVE × dp per ms)… */
        const val CURVE = 0.5f
        /** …up to this many times. */
        const val MAX = 3f
        /** The dead-zone (dp) a finger must leave before the camera moves. */
        const val DEAD = 2f
        /** At most one move every this many ms. */
        const val EVERY = 8L
        const val SLOWEST = 0.1f
        const val FASTEST = 3f

        /** The gain at [speed] (dp per ms) for a [sensitivity] (0.1× to 3×), sped up only with [acceleration]. */
        fun gain(sensitivity: Float, speed: Float, acceleration: Boolean): Float {
            val s = sensitivity.coerceIn(SLOWEST, FASTEST)
            return if (acceleration) s * (1f + CURVE * speed).coerceAtMost(MAX) else s
        }
    }
}
