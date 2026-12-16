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
    /**
     * The more air between the second row of keys and the third (q above ⇧, k above n), in dp, on a page of four
     * rows; in landscape, less. And how far the third row's band reaches up over it, in rows (see [Keys.place]).
     */
    const val SPLIT = 6f
    const val LANDSCAPE_SPLIT = 3f
    const val BOTTOM_REACH = 0.16f

    /**
     * [split]: the more air between the second row and the third (only on a page of four rows, see [Keys.place]);
     * [flat]: sized for landscape (the screen's height is short).
     */
    class Dims(val row: Float, val band: Float, val reach: Float, val pad: Float, val split: Float = 0f, val flat: Boolean = false) {
        fun total(rows: Int) = pad + band + reach + row * rows + if (rows == 4) split else 0f
    }

    val PORTRAIT = Dims(ROW, BAND, REACH, PAD, SPLIT)

    /**
     * The sizes for a screen [screenHeightDp] high; [showing]: the band holds something (it is empty and flat otherwise,
     * in landscape); [scale]: « Taille des touches » (Réglages › Clavier, [app.wuos.home.Prefs.KeySize]): the keys' height
     * as a share of the usual (only the height: the width is the screen's), in landscape never more than the screen leaves.
     */
    fun of(landscape: Boolean, screenHeightDp: Float, rows: Int, showing: Boolean, scale: Float = 1f): Dims {
        val tall = ROW * scale.coerceIn(0.8f, 1.3f)
        if (!landscape || screenHeightDp <= 0f || rows <= 0) return if (scale == 1f) PORTRAIT else Dims(tall, BAND, REACH, PAD, SPLIT)
        val budget = screenHeightDp * LANDSCAPE_SHARE
        val pad = 4f
        val reach = 4f
        val split = if (rows == 4) LANDSCAPE_SPLIT else 0f
        val band = if (showing) LANDSCAPE_BAND else 0f
        // Keys take what is left (never taller than chosen); if that is under a finger, the band goes first, then the keys stay at the minimum.
        val top = maxOf(tall, MIN_ROW)
        var row = ((budget - pad - reach - split - band) / rows).coerceAtMost(top)
        if (row < MIN_ROW) row = ((budget - pad - reach - split) / rows).coerceIn(MIN_ROW, top)
        val bandLeft = (budget - pad - reach - split - row * rows).coerceIn(0f, band)
        return Dims(row, bandLeft, reach, pad, split, flat = true)
    }
}
