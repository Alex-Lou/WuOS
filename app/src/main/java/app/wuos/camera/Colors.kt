package app.wuos.camera

/**
 * Colour matrices as Android's [android.graphics.ColorMatrix] reads them: 4 rows
 * of 5 (R, G, B, A, then an offset in 0…255), 20 floats. Pure math (tested on
 * the PC), so the viewfinder's live filter, the saved photo and the Studio all
 * share the very same numbers.
 */
object Colors {
    /** Rec. 709 luminance weights: how bright each channel looks. */
    const val LR = 0.2126f
    const val LG = 0.7152f
    const val LB = 0.0722f

    val IDENTITY: FloatArray get() = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    fun isIdentity(m: FloatArray, eps: Float = 1e-4f): Boolean {
        val id = IDENTITY
        return m.indices.all { kotlin.math.abs(m[it] - id[it]) <= eps }
    }

    /** [first] then [then]: one matrix doing both (5×5 product, the last row being 0 0 0 0 1). */
    fun concat(then: FloatArray, first: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (r in 0 until 4) {
            for (c in 0 until 5) {
                var v = 0f
                for (k in 0 until 4) v += then[r * 5 + k] * first[k * 5 + c]
                if (c == 4) v += then[r * 5 + 4]
                out[r * 5 + c] = v
            }
        }
        return out
    }

    /** Several in a row, the first applied first. */
    fun chain(vararg steps: FloatArray): FloatArray = steps.fold(IDENTITY) { acc, m -> concat(m, acc) }

    /** [t] of the way from nothing to [m] (0: untouched, 1: [m] in full): a filter's intensity. */
    fun lerp(m: FloatArray, t: Float): FloatArray {
        val id = IDENTITY
        val k = t.coerceIn(0f, 1f)
        return FloatArray(20) { id[it] + (m[it] - id[it]) * k }
    }

    /** Each channel times [scale], plus [offset] (0…255). */
    fun scaleOffset(scale: Float, offset: Float = 0f) = floatArrayOf(
        scale, 0f, 0f, 0f, offset,
        0f, scale, 0f, 0f, offset,
        0f, 0f, scale, 0f, offset,
        0f, 0f, 0f, 1f, 0f,
    )

    /** Contrast around mid-grey: 1 is unchanged, above more, below less. */
    fun contrast(c: Float) = scaleOffset(c, (1f - c) * 127.5f)

    /** Saturation: 1 unchanged, 0 grey, above more vivid. */
    fun saturation(s: Float): FloatArray {
        val i = 1f - s
        return floatArrayOf(
            LR * i + s, LG * i, LB * i, 0f, 0f,
            LR * i, LG * i + s, LB * i, 0f, 0f,
            LR * i, LG * i, LB * i + s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** Each channel on its own: red, green, blue scales and offsets. */
    fun channels(r: Float, g: Float, b: Float, ro: Float = 0f, go: Float = 0f, bo: Float = 0f) = floatArrayOf(
        r, 0f, 0f, 0f, ro,
        0f, g, 0f, 0f, go,
        0f, 0f, b, 0f, bo,
        0f, 0f, 0f, 1f, 0f,
    )

    /** Warmer (above 0, towards amber) or cooler (below, towards blue); [w] in −1…1. */
    fun warmth(w: Float): FloatArray {
        val k = w.coerceIn(-1f, 1f)
        return channels(1f + 0.10f * k, 1f + 0.02f * k, 1f - 0.12f * k, 10f * k, 2f * k, -12f * k)
    }

    /** Black raised and white lowered by [f] (0…1): the soft « faded print » look. */
    fun fade(f: Float): FloatArray {
        val k = f.coerceIn(0f, 1f)
        return scaleOffset(1f - 0.22f * k, 34f * k)
    }

    /** Levels: [lo] becomes black and [hi] white (0…255), a straight line between. */
    fun levels(lo: Float, hi: Float): FloatArray {
        val span = (hi - lo).coerceAtLeast(1f)
        val s = 255f / span
        return scaleOffset(s, -lo * s)
    }

    /** A sepia tone (the classic weights). */
    fun sepia(): FloatArray = floatArrayOf(
        0.393f, 0.769f, 0.189f, 0f, 0f,
        0.349f, 0.686f, 0.168f, 0f, 0f,
        0.272f, 0.534f, 0.131f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    /** Where a colour (0…255 each) lands through [m]: for tests and the histogram. */
    fun apply(m: FloatArray, r: Float, g: Float, b: Float): FloatArray = floatArrayOf(
        (m[0] * r + m[1] * g + m[2] * b + m[4]).coerceIn(0f, 255f),
        (m[5] * r + m[6] * g + m[7] * b + m[9]).coerceIn(0f, 255f),
        (m[10] * r + m[11] * g + m[12] * b + m[14]).coerceIn(0f, 255f),
    )
}
