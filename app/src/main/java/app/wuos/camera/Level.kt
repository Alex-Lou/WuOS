package app.wuos.camera

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * The viewfinder's level, from the accelerometer (x right, y up, z out of the
 * screen, in the phone's own frame). Pure (tested).
 */
object Level {
    /** Within this many degrees of straight, the level says « droit ». */
    const val STRAIGHT = 1f

    /**
     * How far the phone is turned from the screen's own upright (degrees, clockwise,
     * −180…180: the horizon shows turned as much the other way), with the screen
     * turned by [screenDegrees] (0, 90, 180, 270: the display's rotation); null when
     * the phone lies nearly flat (no horizon to show).
     */
    fun angle(x: Float, y: Float, z: Float, screenDegrees: Int): Float? {
        val g = sqrt(x * x + y * y + z * z)
        if (g < 1f || abs(z) > 0.8f * g) return null
        // Turned clockwise by θ, the phone reads (−g·sin θ, g·cos θ).
        val phone = Math.toDegrees(atan2(-x, y).toDouble()).toFloat()
        return normal(phone + screenDegrees)
    }

    /** How far [angle] is from the nearest quarter turn (the phone held up or on its side). */
    fun offStraight(angle: Float): Float = angle - 90f * Math.round(angle / 90f)

    fun straight(angle: Float) = abs(offStraight(angle)) < STRAIGHT

    private fun normal(a: Float): Float {
        var v = a % 360f
        if (v > 180f) v -= 360f
        if (v <= -180f) v += 360f
        return v
    }
}
