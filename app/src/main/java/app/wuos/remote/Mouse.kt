package app.wuos.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/**
 * « ⚙ Souris »: how the trackpad feels, as the owner set it. Kept as JSON
 * in the remote's prefs; anything odd is put back inside its bounds.
 * Without Android: tested on its own (MouseTest).
 */
@Serializable
data class MouseSetup(
    /** How far the cursor goes for a finger's slide (×). */
    val speed: Float = Trackpad.GAIN,
    /** Fast slides go further than slow ones. */
    val acceleration: Boolean = true,
    /** How much further (× the usual speed-up). */
    val accelStrength: Float = 1f,
    /** Two fingers: how fast the page scrolls (×). */
    val scrollSpeed: Float = 1f,
    /** Two fingers down: the page goes down (as a mouse wheel), instead of up (as a touchscreen). */
    val invertScroll: Boolean = false,
    /** A tap clicks (off: only the hold-then-slide drag presses the button). */
    val tapToClick: Boolean = true,
    /** How long a next tap may wait to make a double-click (ms). */
    val tapWindow: Long = Taps.WINDOW,
)

object Mouse {
    const val STRENGTH_MIN = 0.25f
    const val STRENGTH_MAX = 3f
    const val SCROLL_MIN = 0.25f
    const val SCROLL_MAX = 4f
    /** The sliders move by this much (fine steps). */
    const val STEP = 0.05f
    /** Two fingers slide this far (pixels) for one scroll step at 1×. */
    const val SCROLL_PX = 24f

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** [v] on the slider's steps (0.05). */
    fun step(v: Float): Float = (v / STEP).roundToInt() * STEP

    /** Every value inside its bounds. */
    fun sane(m: MouseSetup) = m.copy(
        speed = Trackpad.clampGain(m.speed),
        accelStrength = fin(m.accelStrength, 1f).coerceIn(STRENGTH_MIN, STRENGTH_MAX),
        scrollSpeed = fin(m.scrollSpeed, 1f).coerceIn(SCROLL_MIN, SCROLL_MAX),
        tapWindow = Taps.clampWindow(m.tapWindow),
    )

    /** How much a fast slide adds (0: none), for [Trackpad.move]. */
    fun boost(m: MouseSetup): Float = if (m.acceleration) Trackpad.BOOST * m.accelStrength.coerceIn(STRENGTH_MIN, STRENGTH_MAX) else 0f

    /**
     * Two fingers slid [dy] pixels (down positive), [rest] left over from
     * before: the scroll steps to send the PC now (KDE Connect's dy, negative
     * = the page goes up) and what is left for next time.
     */
    fun scroll(rest: Float, dy: Float, m: MouseSetup): Pair<Int, Float> {
        val px = SCROLL_PX / fin(m.scrollSpeed, 1f).coerceIn(SCROLL_MIN, SCROLL_MAX)
        val total = rest + dy
        val steps = (total / px).toInt()
        // Fingers down: the page goes up (as on a touchscreen), unless inverted.
        val send = if (m.invertScroll) steps else -steps
        return send to (total - steps * px)
    }

    fun encode(m: MouseSetup): String = json.encodeToString(MouseSetup.serializer(), m)

    /** The setup kept, or the defaults with the old « Vitesse » ([legacyGain]) if there is one. */
    fun decode(text: String?, legacyGain: Float? = null): MouseSetup {
        val fallback = MouseSetup(speed = legacyGain?.let(Trackpad::clampGain) ?: Trackpad.GAIN)
        if (text.isNullOrBlank()) return fallback
        return runCatching { sane(json.decodeFromString(MouseSetup.serializer(), text)) }.getOrNull() ?: fallback
    }

    private fun fin(v: Float, or: Float) = if (v.isFinite()) v else or
}
