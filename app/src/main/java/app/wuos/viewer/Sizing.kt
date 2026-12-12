package app.wuos.viewer

import kotlin.math.sqrt

/**
 * How big an image is read for the screen: never more than the screen needs (more
 * while zoomed in), never more than the image itself, never more than [MAX_SIDE] on
 * its long side nor [MAX_PIXELS] in all (a 200-megapixel photo or a huge panorama
 * stays a few tens of MB in memory).
 */
object Sizing {
    /** The long side at most this (beyond, some phones can't draw it). */
    const val MAX_SIDE = 4096

    /** At most this many pixels (×4 bytes: 48 MB). */
    const val MAX_PIXELS = 12_000_000

    /** How much more is read while zoomed in. */
    const val ZOOMED = 2.5f

    data class Px(val width: Int, val height: Int)

    /**
     * The size to read a [srcW] × [srcH] image at (both upright) to fill a [boxW] × [boxH]
     * box ([zoom] times larger while zoomed in), its proportions kept. A size unknown
     * (0 or less) gives the box's.
     */
    fun target(srcW: Int, srcH: Int, boxW: Int, boxH: Int, zoom: Float = 1f, maxSide: Int = MAX_SIDE, maxPixels: Int = MAX_PIXELS): Px {
        if (srcW <= 0 || srcH <= 0) return Px(boxW.coerceAtLeast(1), boxH.coerceAtLeast(1))
        val bw = (boxW.coerceAtLeast(1) * zoom.coerceAtLeast(1f)).toDouble()
        val bh = (boxH.coerceAtLeast(1) * zoom.coerceAtLeast(1f)).toDouble()
        var k = minOf(bw / srcW, bh / srcH, 1.0)
        k = minOf(k, maxSide.toDouble() / maxOf(srcW, srcH))
        val pixels = srcW.toDouble() * srcH * k * k
        if (pixels > maxPixels) k *= sqrt(maxPixels / pixels)
        return Px((srcW * k).toInt().coerceIn(1, srcW), (srcH * k).toInt().coerceIn(1, srcH))
    }

    /** Half of [px] (memory short: read again smaller), never below 1. */
    fun half(px: Px): Px = Px((px.width / 2).coerceAtLeast(1), (px.height / 2).coerceAtLeast(1))
}
