package app.wuos.camera

/**
 * « ✨ Améliorer »: one touch. From the photo's brightness histogram (256 counts,
 * read on a small copy), its darkest and lightest few pixels become black and
 * white (auto-levels), then a touch more contrast and colour. Pure (tested).
 */
object Enhance {
    /** The share of pixels let go at each end (noise, a lamp, a speck of black). */
    const val CLIP = 0.005f

    /** Levels closer than this are left alone: a flat picture (fog, a white wall) is not blown up. */
    const val MIN_SPAN = 48

    /** At most this much is cut at each end, so a dark night stays a night. */
    const val MAX_LO = 70
    const val MIN_HI = 175

    /** The levels (black point, white point) for [histogram], or null when it is already full range. */
    fun levels(histogram: IntArray): Pair<Int, Int>? {
        if (histogram.size != 256) return null
        val total = histogram.sumOf { it.toLong() }
        if (total <= 0L) return null
        val cut = (total * CLIP).toLong()
        var lo = 0; var acc = 0L
        while (lo < 255) { acc += histogram[lo]; if (acc > cut) break; lo++ }
        var hi = 255; acc = 0L
        while (hi > 0) { acc += histogram[hi]; if (acc > cut) break; hi-- }
        if (hi - lo < MIN_SPAN) return null
        lo = lo.coerceAtMost(MAX_LO)
        hi = hi.coerceAtLeast(MIN_HI)
        if (lo <= 1 && hi >= 254) return null
        return lo to hi
    }

    /** [base] enhanced from [histogram]: its levels, then mild contrast and saturation (never stacked twice). */
    fun auto(base: EditState, histogram: IntArray): EditState {
        val lv = levels(histogram)
        return base.copy(
            levelsLo = lv?.first?.toFloat() ?: 0f,
            levelsHi = lv?.second?.toFloat() ?: 255f,
            contrast = maxOf(base.contrast, 10f),
            saturation = maxOf(base.saturation, 15f),
        )
    }

    /** One pixel's brightness bucket (0…255) for the histogram, from its ARGB. */
    fun luma(argb: Int): Int {
        val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
        return ((Colors.LR * r + Colors.LG * g + Colors.LB * b) + 0.5f).toInt().coerceIn(0, 255)
    }

    /** The histogram of [pixels] (ARGB). */
    fun histogram(pixels: IntArray): IntArray {
        val h = IntArray(256)
        for (p in pixels) h[luma(p)]++
        return h
    }
}
