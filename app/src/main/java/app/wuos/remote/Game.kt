package app.wuos.remote

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * « Mode jeu »: the phone as a gamepad over the PC's picture. The left
 * thumb walks (a joystick held as the W/A/S/D keys), the right thumb turns
 * the camera (the mouse moved, never a button), buttons fire, aim, jump…
 * Keys go as the keyboard's own places (scan codes), so the game reads
 * them whatever the PC's layout (AZERTY too).
 * Without Android: tested on its own (GameTest).
 */

/** What game mode sends the PC (turned into packets by [Kde.game]). */
sealed interface GameInput {
    /** A key, by its place on the keyboard (scan code), down or up. */
    data class Key(val scan: Int, val down: Boolean) : GameInput
    /** A mouse button (left, right or middle), down or up. */
    data class Button(val name: String, val down: Boolean) : GameInput
    /** « Let go of everything »: leaving game mode, the screen, or the app. */
    object Release : GameInput
}

/** The keyboard's places (scan codes, set 1) game mode uses. */
object Scan {
    const val ESCAPE = 0x01
    const val W = 0x11 // Z on an AZERTY keyboard: same place
    const val E = 0x12
    const val R = 0x13
    const val A = 0x1E // Q on AZERTY
    const val S = 0x1F
    const val D = 0x20
    const val SHIFT = 0x2A // the left one
    const val C = 0x2E
    const val SPACE = 0x39
}

/** The joystick: where the thumb is from where it landed → the keys to hold. */
object Stick {
    /** Below this share of the radius, nothing is held (a thumb resting). */
    const val DEAD = 0.25f
    /** From this share of the radius (pushed to the edge), Shift is held too: sprint. */
    const val SPRINT = 0.9f

    /**
     * The keys for a thumb [dx], [dy] away (screen pixels, y down) on a stick of
     * [radius]. Eight directions: the four keys alone, or two for a diagonal.
     */
    fun keys(dx: Float, dy: Float, radius: Float, sprint: Boolean): Set<Int> {
        if (radius <= 0f) return emptySet()
        val reach = hypot(dx, dy) / radius
        if (reach < DEAD) return emptySet()
        // 0 is right, then a quarter of a half-turn each, turning up (y is down on screen).
        val sector = Math.floorMod((atan2(-dy, dx) / (PI / 4)).roundToInt(), 8)
        val way = when (sector) {
            0 -> setOf(Scan.D)
            1 -> setOf(Scan.W, Scan.D)
            2 -> setOf(Scan.W)
            3 -> setOf(Scan.W, Scan.A)
            4 -> setOf(Scan.A)
            5 -> setOf(Scan.S, Scan.A)
            6 -> setOf(Scan.S)
            else -> setOf(Scan.S, Scan.D)
        }
        return if (sprint && reach >= SPRINT) way + Scan.SHIFT else way
    }
}

/**
 * What is held on the PC now, from the joystick and the buttons. Each change
 * says only what differs (a key held by both the stick and a button goes up
 * once neither holds it), so the PC never gets a stray « up ».
 */
class GamePad {
    private var stick = emptySet<Int>()
    private val pressed = mutableSetOf<Int>()
    var firing = false; private set
    var aiming = false; private set

    /** Anything held: then the PC is told « still here » every second. */
    val holding get() = stick.isNotEmpty() || pressed.isNotEmpty() || firing || aiming

    fun stick(keys: Set<Int>): List<GameInput> = change { stick = keys }

    /** A key button touched (down) and let go (up): a quick tap is a press. */
    fun press(scan: Int): List<GameInput> = change { pressed += scan }
    fun lift(scan: Int): List<GameInput> = change { pressed -= scan }

    /** « Tir »: the left button held as long as the finger is. */
    fun fire(down: Boolean): List<GameInput> {
        if (down == firing) return emptyList()
        firing = down
        return listOf(GameInput.Button("left", down))
    }

    /** « Viser »: each tap holds the right button, or lets it go. */
    fun aim(): List<GameInput> {
        aiming = !aiming
        return listOf(GameInput.Button("right", aiming))
    }

    /** Everything let go at once (the PC lets go of all it holds for us). */
    fun release(): List<GameInput> {
        stick = emptySet()
        pressed.clear()
        firing = false
        aiming = false
        return listOf(GameInput.Release)
    }

    private fun change(edit: () -> Unit): List<GameInput> {
        val before = stick + pressed
        edit()
        val after = stick + pressed
        return (before - after).map { GameInput.Key(it, false) } + (after - before).map { GameInput.Key(it, true) }
    }
}

/**
 * The camera: a finger's slide → the mouse moved on the PC (counts), never a
 * button. Gentle: slow slides are precise, fast swipes go further. What is
 * too small to send yet (part of a count) is kept, and the PC is sent at most
 * one move every [EVERY] ms (the moves between add up).
 * Places and slides are in dp (the same on every phone).
 */
class Camera(var sensitivity: Float = 1f) {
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
        val g = gain(sensitivity, hypot(dx, dy) / ms.coerceAtLeast(4L)) * COUNTS
        restX += dx * g
        restY += dy * g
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
        /** Mouse counts per dp slid, at 1× and slowly. */
        const val COUNTS = 1.5f
        /** How much faster swipes go further: × (1 + CURVE × dp per ms). */
        const val CURVE = 0.5f
        /** The most a fast swipe multiplies the sensitivity by. */
        const val MAX = 3f
        /** The dead-zone (dp) a finger must leave before the camera moves. */
        const val DEAD = 2f
        /** At most one move every this many ms. */
        const val EVERY = 8L
        const val SLOWEST = 0.2f
        const val FASTEST = 3f

        /** The gain at [speed] (dp per ms) for a [sensitivity] (0.2× to 3×). */
        fun gain(sensitivity: Float, speed: Float): Float =
            sensitivity.coerceIn(SLOWEST, FASTEST) * (1f + CURVE * speed).coerceAtMost(MAX)
    }
}
