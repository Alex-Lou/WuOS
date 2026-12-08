package app.wuos.remote

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * « Manette Xbox »: the phone as an Xbox controller on the PC (WuLink
 * plugs a virtual one in, through the ViGEmBus driver). The phone keeps the
 * controller's whole state ([XState]) and sends it as it changes, at most
 * every [SEND_MS] ms. Buttons are XUSB's bits; the triggers have codes of
 * their own (above 16 bits) so a layout can place them like the buttons.
 * Without Android: tested on its own (XboxTest).
 */
object Xbox {
    const val UP = 0x0001
    const val DOWN = 0x0002
    const val LEFT = 0x0004
    const val RIGHT = 0x0008
    const val START = 0x0010
    const val BACK = 0x0020
    const val LS = 0x0040
    const val RS = 0x0080
    const val LB = 0x0100
    const val RB = 0x0200
    const val A = 0x1000
    const val B = 0x2000
    const val X = 0x4000
    const val Y = 0x8000
    /** Not XUSB bits: the triggers, so that they can be laid out as buttons. */
    const val LT = 0x10000
    const val RT = 0x20000

    /** Every control a layout can show: its code, its id and its name. */
    val CONTROLS = listOf(
        Triple(A, "a", "A"), Triple(B, "b", "B"), Triple(X, "x", "X"), Triple(Y, "y", "Y"),
        Triple(LB, "lb", "LB"), Triple(RB, "rb", "RB"), Triple(LT, "lt", "LT"), Triple(RT, "rt", "RT"),
        Triple(UP, "up", "↑"), Triple(DOWN, "down", "↓"), Triple(LEFT, "left", "←"), Triple(RIGHT, "right", "→"),
        Triple(START, "start", "Start"), Triple(BACK, "back", "Back"), Triple(LS, "ls", "L3"), Triple(RS, "rs", "R3"),
    )

    fun known(code: Int) = CONTROLS.any { it.first == code }
    fun label(code: Int) = CONTROLS.firstOrNull { it.first == code }?.third ?: "?"
    fun isTrigger(code: Int) = code == LT || code == RT

    /** The control [code] as a button of the layout, at ([x], [y]) shares of the screen, [size] dp across. */
    fun control(code: Int, x: Float, y: Float, size: Float): PadButton {
        val (_, id, name) = CONTROLS.first { it.first == code }
        return PadButton(id, name, PadAction.xbox(code), PadMode.HOLD.id, x, y, size)
    }

    /** As on a controller, the left stick's 40 % left free: triggers and bumpers high, A B X Y right, the cross low in the middle. */
    val DEFAULT_BUTTONS = listOf(
        control(A, 0.86f, 0.80f, 64f), control(B, 0.94f, 0.62f, 60f), control(X, 0.78f, 0.62f, 60f), control(Y, 0.86f, 0.44f, 60f),
        control(RB, 0.92f, 0.28f, 54f), control(RT, 0.78f, 0.24f, 54f), control(LB, 0.08f, 0.28f, 54f), control(LT, 0.22f, 0.24f, 54f),
        control(UP, 0.50f, 0.66f, 44f), control(DOWN, 0.50f, 0.90f, 44f), control(LEFT, 0.44f, 0.78f, 44f), control(RIGHT, 0.56f, 0.78f, 44f),
        control(BACK, 0.42f, 0.10f, 44f), control(START, 0.58f, 0.10f, 44f),
    )

    /** At most one state to the PC this often (ms). */
    const val SEND_MS = 16L
    /** « Still here » this often while plugged (ms). */
    const val HELD_MS = 1000L
    /** Below this share of the stick's reach, it is at rest (a thumb resting). */
    const val DEAD = 0.15f
    /** Camera drag: the right stick's push for a slide of 1 dp per ms, at 1×. */
    const val CAMERA_GAIN = 0.6f
    const val SENS_MIN = 0.1f
    const val SENS_MAX = 3f
    /** Trigger as a slider: touched, it is half pressed; up [TRIGGER_TRAVEL] dp is full, down as far is let go. */
    const val TRIGGER_START = 0.5f
    const val TRIGGER_TRAVEL = 60f

    /**
     * A thumb [dx], [dy] pixels (y down) from where it landed on a stick of
     * [radius]: the axes (-1 to 1, y up). Nothing in the dead zone; past it,
     * from 0 again so the smallest push is gentle; never past the edge.
     */
    fun axes(dx: Float, dy: Float, radius: Float): Pair<Float, Float> {
        if (radius <= 0f || !dx.isFinite() || !dy.isFinite()) return 0f to 0f
        val reach = hypot(dx, dy) / radius
        if (reach <= DEAD) return 0f to 0f
        val k = ((reach.coerceAtMost(1f) - DEAD) / (1f - DEAD)) / reach
        return (dx / radius * k) to (-dy / radius * k)
    }

    /**
     * The camera as a drag: a slide of [dx], [dy] dp in [ms] → the right
     * stick pushed as fast as the finger goes (still finger: at rest).
     */
    fun cameraAxes(dx: Float, dy: Float, ms: Long, sensitivity: Float, invertY: Boolean): Pair<Float, Float> {
        if (ms <= 0L || !dx.isFinite() || !dy.isFinite()) return 0f to 0f
        val g = CAMERA_GAIN * clampSens(sensitivity) / ms
        val y = -dy * g * if (invertY) -1f else 1f
        return (dx * g).coerceIn(-1f, 1f) to y.coerceIn(-1f, 1f)
    }

    /** A trigger held as a slider, the finger [up] dp above where it landed: how far it is pressed (0 to 1). */
    fun trigger(up: Float): Float = if (up.isFinite()) (TRIGGER_START + up / TRIGGER_TRAVEL).coerceIn(0f, 1f) else TRIGGER_START

    fun clampSens(s: Float) = if (s.isFinite()) s.coerceIn(SENS_MIN, SENS_MAX) else 1f
}

/** The controller's state as the PC gets it: sticks -1 to 1 (y up), triggers 0 to 1, [b] the XUSB buttons. */
data class XState(
    val lx: Float = 0f, val ly: Float = 0f, val rx: Float = 0f, val ry: Float = 0f,
    val lt: Float = 0f, val rt: Float = 0f, val b: Int = 0,
) {
    /** Each value inside its bounds and to 3 decimals (smaller packets; tiny changes are not changes). */
    fun rounded() = XState(r(lx, -1f), r(ly, -1f), r(rx, -1f), r(ry, -1f), r(lt, 0f), r(rt, 0f), b and 0xFFFF)

    private fun r(v: Float, min: Float) = if (v.isFinite()) (v.coerceIn(min, 1f) * 1000f).roundToInt() / 1000f else 0f

    companion object {
        val NEUTRAL = XState()
    }
}

/**
 * What the on-screen controller holds now: the two sticks, and each
 * finger's button by the finger's own id (two fingers on two buttons, or
 * one lifting while the other stays, all hold right).
 */
class XboxPad {
    private var left = 0f to 0f
    private var right = 0f to 0f
    /** Held buttons by who holds them (a button's id, or « ls » / « rs » for a stick clicked). */
    private val held = mutableMapOf<String, Int>()
    /** How far each trigger held is pressed, by who holds it. */
    private val pull = mutableMapOf<String, Float>()

    fun left(x: Float, y: Float) { left = x to y }
    fun right(x: Float, y: Float) { right = x to y }

    /** [who] holds [code] ([value]: how far, for a trigger). */
    fun press(who: String, code: Int, value: Float = 1f) {
        held[who] = code
        if (Xbox.isTrigger(code)) pull[who] = value.coerceIn(0f, 1f)
    }

    /** A trigger held by [who] pressed further or less. */
    fun pull(who: String, value: Float) { if (who in pull) pull[who] = value.coerceIn(0f, 1f) }

    fun release(who: String) { held.remove(who); pull.remove(who) }

    /** All let go, sticks at rest. */
    fun neutral() { left = 0f to 0f; right = 0f to 0f; held.clear(); pull.clear() }

    fun state(): XState {
        var bits = 0
        var lt = 0f
        var rt = 0f
        for ((who, code) in held) when (code) {
            Xbox.LT -> lt = maxOf(lt, pull[who] ?: 1f)
            Xbox.RT -> rt = maxOf(rt, pull[who] ?: 1f)
            else -> bits = bits or code
        }
        return XState(left.first, left.second, right.first, right.second, lt, rt, bits).rounded()
    }

    /** Who holds something now (lit on screen). */
    val on: Set<String> get() = held.keys.toSet()
}

/** At most one state every [Xbox.SEND_MS], and only when it changed; [next] gives what to send now, or null. */
class XSender(private val every: Long = Xbox.SEND_MS) {
    private var last: XState? = null
    private var at = Long.MIN_VALUE / 2

    fun next(now: Long, s: XState): XState? {
        val r = s.rounded()
        if (r == last || now - at < every) return null
        last = r
        at = now
        return r
    }

    /** Plugged again: the next state goes whatever it is. */
    fun reset() { last = null; at = Long.MIN_VALUE / 2 }
}

/**
 * A stick clicked (L3 / R3): a quick tap on its zone, then a touch again
 * soon after; held as long as that second touch.
 */
class StickClick(private val window: Long = 300L, private val tapMs: Long = 200L) {
    private var downAt = Long.MIN_VALUE / 2
    private var tapUpAt = Long.MIN_VALUE / 2

    /** A finger lands at [now]: true if it is the click's second touch. */
    fun down(now: Long): Boolean {
        val click = now - tapUpAt in 0..window
        downAt = now
        if (click) tapUpAt = Long.MIN_VALUE / 2
        return click
    }

    /** The finger lifts at [now] having slid [moved] (in touch slops; under 1 is a tap). */
    fun up(now: Long, moved: Float) {
        tapUpAt = if (now - downAt <= tapMs && abs(moved) < 1f) now else Long.MIN_VALUE / 2
    }
}
