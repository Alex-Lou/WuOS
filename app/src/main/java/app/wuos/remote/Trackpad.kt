package app.wuos.remote

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * The PC's picture used like a laptop's trackpad: the math only.
 *
 * The cursor is kept on the phone as a place on the PC's screen, from 0 to 1
 * each way. A finger that slides moves it by how far it slid (never to where
 * the finger is), turned into the PC's units at the zoom shown, so it follows
 * the finger on the picture; a gain and a gentle speed-up on fast moves.
 *
 * The picture can be zoomed (1× to 5×) around a point and moved (pan).
 * Screen place = centre + (place in the picture laid out − centre) × zoom + pan,
 * which is how Compose's graphicsLayer draws it.
 * Without Android: tested on its own (TrackpadTest).
 */
object Trackpad {
    data class Pt(val x: Float, val y: Float) {
        operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
        operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
        operator fun times(k: Float) = Pt(x * k, y * k)
    }

    /** Where the picture lies when not zoomed, in pixels of the place it is shown in. */
    data class Box(val x: Float, val y: Float, val w: Float, val h: Float)

    /** The zoom and the pan of the picture. */
    data class View(val zoom: Float = 1f, val pan: Pt = ZERO)

    val ZERO = Pt(0f, 0f)
    /** Where the cursor starts: the middle of the PC's screen. */
    val CENTRE = Pt(0.5f, 0.5f)

    const val ZOOM_MIN = 1f
    const val ZOOM_MAX = 5f
    const val GAIN_MIN = 0.2f
    const val GAIN_MAX = 4f
    const val GAIN = 1.2f
    /** Near the edge of what is seen (share of its width / height): the zoomed view follows the cursor. */
    const val EDGE = 0.12f
    /** At most one « move » to the PC this often (ms): the newest place only. */
    const val SEND_MS = 8L

    /** Finger speeds (pixels per ms) where the speed-up starts and where it is full; how much it adds. */
    private const val SLOW = 0.25f
    private const val FAST = 2.5f
    const val BOOST = 0.5f

    fun clampGain(g: Float) = if (!g.isFinite()) GAIN else g.coerceIn(GAIN_MIN, GAIN_MAX)

    fun clampZoom(z: Float) = if (z.isNaN()) ZOOM_MIN else z.coerceIn(ZOOM_MIN, ZOOM_MAX)

    /** The speed-up: 1 for slow moves, up to 1 + [boost] for fast ones, smoothly in between (0: none). */
    fun accel(speed: Float, boost: Float = BOOST): Float {
        val t = ((speed - SLOW) / (FAST - SLOW)).coerceIn(0f, 1f)
        return 1f + boost.coerceAtLeast(0f) * t * t * (3 - 2 * t)
    }

    /** A finger's slide ([dx], [dy] pixels) in the PC's units (0 to 1), the picture being [w] × [h] pixels at [zoom]. */
    fun toPc(dx: Float, dy: Float, w: Float, h: Float, zoom: Float): Pt {
        if (w <= 0f || h <= 0f) return ZERO
        val z = clampZoom(zoom)
        return Pt(dx / (w * z), dy / (h * z))
    }

    /** The cursor after a slide of [dx], [dy] pixels in [ms]: kept on the PC's screen. */
    fun move(cursor: Pt, dx: Float, dy: Float, ms: Long, w: Float, h: Float, zoom: Float, gain: Float, boost: Float = BOOST): Pt {
        val speed = hypot(dx, dy) / max(ms, 1L)
        return clamp01(cursor + toPc(dx, dy, w, h, zoom) * (clampGain(gain) * accel(speed, boost)))
    }

    fun clamp01(p: Pt) = Pt(p.x.coerceIn(0f, 1f), p.y.coerceIn(0f, 1f))

    /** The pan kept so that the zoomed picture still covers what is seen ([w] × [h]). */
    fun clampPan(pan: Pt, zoom: Float, w: Float, h: Float): Pt {
        val lx = max(0f, w * (clampZoom(zoom) - 1) / 2)
        val ly = max(0f, h * (clampZoom(zoom) - 1) / 2)
        return Pt(pan.x.coerceIn(-lx, lx), pan.y.coerceIn(-ly, ly))
    }

    /** Zoomed by [factor] around [focus] (screen pixels): what is under the fingers stays under them. */
    fun zoomAround(view: View, factor: Float, focus: Pt, w: Float, h: Float): View {
        val z = clampZoom(view.zoom * factor)
        val c = Pt(w / 2, h / 2)
        val pan = (focus - c) - (focus - c - view.pan) * (z / view.zoom)
        return View(z, clampPan(pan, z, w, h))
    }

    /** Moved by [d] screen pixels (two fingers sliding on a zoomed picture). */
    fun panBy(view: View, d: Pt, w: Float, h: Float) = view.copy(pan = clampPan(view.pan + d, view.zoom, w, h))

    /** Where a place of the PC's screen ([p], 0 to 1) is seen, in screen pixels. */
    fun toScreen(p: Pt, box: Box, view: View, w: Float, h: Float): Pt {
        val c = Pt(w / 2, h / 2)
        val laid = Pt(box.x + p.x * box.w, box.y + p.y * box.h)
        return c + (laid - c) * view.zoom + view.pan
    }

    /**
     * The pan that keeps [seen] (the cursor, screen pixels) at least [edge] of
     * the width / height away from the edges of what is seen; the same pan
     * if it already is. Never beyond the picture's own edges.
     */
    fun followPan(seen: Pt, view: View, w: Float, h: Float, edge: Float = EDGE): Pt {
        if (view.zoom <= ZOOM_MIN) return clampPan(view.pan, view.zoom, w, h)
        val mx = w * edge
        val my = h * edge
        fun shift(at: Float, size: Float, margin: Float) = when {
            at < margin -> margin - at
            at > size - margin -> (size - margin) - at
            else -> 0f
        }
        return clampPan(view.pan + Pt(shift(seen.x, w, mx), shift(seen.y, h, my)), view.zoom, w, h)
    }

    /** While typing: this share of the PC's width around the cursor fills what is seen. */
    const val TYPING_SHARE = 0.4f
    /** While typing, never zoomed more than this. */
    const val TYPING_ZOOM_MAX = 4f

    /**
     * The view while the phone's keyboard is up (only [w] × [h] pixels left
     * above it, the picture laid out in [box]): zoomed so that about
     * [share] of the PC's width around the cursor [p] fills the width (1× to
     * [TYPING_ZOOM_MAX]), the cursor in the middle (as far as the picture's
     * edges allow): the text field typed in is readable.
     */
    fun typingView(p: Pt, box: Box, w: Float, h: Float, share: Float = TYPING_SHARE): View {
        if (w <= 0f || h <= 0f || box.w <= 0f || share <= 0f) return View()
        val z = (w / (box.w * share)).let { if (it.isFinite()) it.coerceIn(ZOOM_MIN, TYPING_ZOOM_MAX) else ZOOM_MIN }
        val c = Pt(w / 2, h / 2)
        val laid = Pt(box.x + p.x.coerceIn(0f, 1f) * box.w, box.y + p.y.coerceIn(0f, 1f) * box.h)
        // Screen place = c + (laid − c) × z + pan; the cursor at c means pan = −(laid − c) × z.
        return View(z, clampPan((c - laid) * z, z, w, h))
    }

    /** [t] (0 to 1) of the way from [a] to [b]: for a smooth zoom from one view to another. */
    fun blend(a: View, b: View, t: Float): View {
        val k = t.coerceIn(0f, 1f)
        return View(a.zoom + (b.zoom - a.zoom) * k, a.pan + (b.pan - a.pan) * k)
    }

    /** One step (a frame) of the way from [from] to [to]: smooth; there when less than half a pixel is left. */
    fun ease(from: Pt, to: Pt, k: Float = 0.3f): Pt {
        val d = to - from
        return if (abs(d.x) < 0.5f && abs(d.y) < 0.5f) to else from + d * k
    }
}
