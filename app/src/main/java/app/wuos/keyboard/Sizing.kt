package app.wuos.keyboard

/**
 * How tall the keyboard is, in dp, for the screen it is on. Portrait keeps its usual size; in landscape
 * the keyboard must not eat the app (at most about 45 % of the screen's height): the band above the keys
 * shrinks first, then the keys, never below a finger's height ([MIN_ROW]).
 * Touches are read in key-relative units (see Keys.aim, TouchModel), so scaling the keys changes nothing there.
 */
object Sizing {
    const val ROW = 55.5f
    const val BAND = 40f
    const val REACH = 8f
    /** The keyboard's own padding above and below the keys (top 6 + bottom 4). */
    const val PAD = 10f
    /** Smallest key height that is still comfortable to hit. */
    const val MIN_ROW = 38f
    /** Share of the screen's height the keyboard may take in landscape. */
    const val LANDSCAPE_SHARE = 0.45f
    /** The band when there is something to show in it (words, copies) in landscape. */
    const val LANDSCAPE_BAND = 24f

    class Dims(val row: Float, val band: Float, val reach: Float, val pad: Float) {
        fun total(rows: Int) = pad + band + reach + row * rows
    }

    val PORTRAIT = Dims(ROW, BAND, REACH, PAD)

    /** The sizes for a screen [screenHeightDp] high; [showing]: the band holds something (it is empty and flat otherwise, in landscape). */
    fun of(landscape: Boolean, screenHeightDp: Float, rows: Int, showing: Boolean): Dims {
        if (!landscape || screenHeightDp <= 0f || rows <= 0) return PORTRAIT
        val budget = screenHeightDp * LANDSCAPE_SHARE
        val pad = 4f
        val reach = 4f
        val band = if (showing) LANDSCAPE_BAND else 0f
        // Keys take what is left (never taller than usual); if that is under a finger, the band goes first, then the keys stay at the minimum.
        var row = ((budget - pad - reach - band) / rows).coerceAtMost(ROW)
        if (row < MIN_ROW) row = ((budget - pad - reach) / rows).coerceIn(MIN_ROW, ROW)
        val bandLeft = (budget - pad - reach - row * rows).coerceIn(0f, band)
        return Dims(row, bandLeft, reach, pad)
    }
}
