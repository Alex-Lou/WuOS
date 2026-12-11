package app.wuos.camera

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * A crop, as fractions (0…1) of the turned picture's width and height: its
 * left, top, right and bottom edges. Fractions, not pixels, so the same crop
 * fits the Studio's small preview and the full photo.
 */
data class Crop(val l: Float = 0f, val t: Float = 0f, val r: Float = 1f, val b: Float = 1f) {
    val w get() = r - l
    val h get() = b - t

    /** The same crop after the picture turned a quarter clockwise. */
    fun turned(): Crop = Crop(1f - b, l, 1f - t, r)

    companion object {
        val FULL = Crop()
    }
}

/** The crop's shape: free, or a fixed ratio (long side : short side), turned to match the picture. */
enum class Ratio(val label: String, val long: Float, val short: Float) {
    FREE("Libre", 0f, 0f), SQUARE("1:1", 1f, 1f), R4_3("4:3", 4f, 3f), R16_9("16:9", 16f, 9f);

    /** Width ÷ height for a picture of [frameW] × [frameH] (a tall picture gets a tall crop), or null when free. */
    fun aspect(frameW: Float, frameH: Float): Float? = when (this) {
        FREE -> null
        else -> if (frameW >= frameH) long / short else short / long
    }
}

/**
 * Where an edit's geometry puts each pixel: x' = a·x + b·y + c, y' = d·x + e·y + f
 * (the order of [android.graphics.Matrix.setValues]'s first six), and the size
 * of what comes out.
 */
data class Geometry(val width: Int, val height: Int, val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float) {
    fun map(x: Float, y: Float): Pair<Float, Float> = (a * x + b * y + c) to (d * x + e * y + f)

    /** Android's Matrix.setValues order (3×3, row by row). */
    fun values() = floatArrayOf(a, b, c, d, e, f, 0f, 0f, 1f)
}

/**
 * The crop frame's math (pure, tested): ratios, corner drags, the zoom that
 * keeps a straightened picture covering its frame, and the whole geometry
 * (quarter turns → straighten → crop) as one affine map.
 */
object CropMath {
    /** The smallest a crop gets, as a fraction of each side. */
    const val MIN = 0.08f

    /**
     * How much a [w] × [h] picture turned by [degrees] around its centre must grow so
     * that it still covers its whole frame (no empty corners): 1 when straight.
     */
    fun coverScale(w: Float, h: Float, degrees: Float): Float {
        if (w <= 0f || h <= 0f) return 1f
        val r = Math.toRadians(degrees.toDouble())
        val c = abs(cos(r)).toFloat(); val s = abs(sin(r)).toFloat()
        return maxOf((w * c + h * s) / w, (w * s + h * c) / h)
    }

    /** The largest crop of [aspect] (width ÷ height, in pixels) centred in a [frameW] × [frameH] picture. */
    fun centred(frameW: Float, frameH: Float, aspect: Float?): Crop {
        if (aspect == null || frameW <= 0f || frameH <= 0f) return Crop.FULL
        var w = frameW; var h = w / aspect
        if (h > frameH) { h = frameH; w = h * aspect }
        val fw = w / frameW; val fh = h / frameH
        return Crop((1f - fw) / 2f, (1f - fh) / 2f, (1f + fw) / 2f, (1f + fh) / 2f)
    }

    /** The centre square of a [w] × [h] picture: left, top, side (the 1:1 format, taken in 4:3). */
    fun centreSquare(w: Int, h: Int): Triple<Int, Int, Int> {
        val side = minOf(w, h)
        return Triple((w - side) / 2, (h - side) / 2, side)
    }

    /**
     * [c] with its corner [corner] (0 top-left, 1 top-right, 2 bottom-right, 3 bottom-left)
     * moved by ([dx], [dy]) (fractions); the opposite corner stays. Kept inside the picture,
     * no smaller than [MIN], and of [aspect] (pixels, width ÷ height) when given.
     */
    fun dragCorner(c: Crop, corner: Int, dx: Float, dy: Float, frameW: Float, frameH: Float, aspect: Float?): Crop {
        val dirX = if (corner == 1 || corner == 2) 1f else -1f
        val dirY = if (corner == 2 || corner == 3) 1f else -1f
        val fx = if (dirX > 0) c.l else c.r
        val fy = if (dirY > 0) c.t else c.b
        val mx = (if (dirX > 0) c.r else c.l) + dx
        val my = (if (dirY > 0) c.b else c.t) + dy
        // Room from the fixed corner to the picture's edge, on the side being dragged.
        val roomW = if (dirX > 0) 1f - fx else fx
        val roomH = if (dirY > 0) 1f - fy else fy
        var w = (dirX * (mx - fx)).coerceIn(MIN, roomW)
        var h = (dirY * (my - fy)).coerceIn(MIN, roomH)
        if (aspect != null && frameW > 0f && frameH > 0f) {
            // In pixels, the longer pull wins, then the ratio decides the other side (shrunk to fit).
            var wp = w * frameW; var hp = h * frameH
            if (wp / hp > aspect) hp = wp / aspect else wp = hp * aspect
            if (wp > roomW * frameW) { wp = roomW * frameW; hp = wp / aspect }
            if (hp > roomH * frameH) { hp = roomH * frameH; wp = hp * aspect }
            w = wp / frameW; h = hp / frameH
        }
        val l = if (dirX > 0) fx else fx - w
        val t = if (dirY > 0) fy else fy - h
        return Crop(l, t, l + w, t + h)
    }

    /** [c] moved by ([dx], [dy]) (fractions), its size kept, never past the picture's edges. */
    fun move(c: Crop, dx: Float, dy: Float): Crop {
        val x = (c.l + dx).coerceIn(0f, 1f - c.w)
        val y = (c.t + dy).coerceIn(0f, 1f - c.h)
        return Crop(x, y, x + c.w, y + c.h)
    }

    /**
     * The geometry of a [srcW] × [srcH] picture: [quarter] quarter turns clockwise,
     * then turned by [degrees] (clockwise, around its centre, grown by [coverScale]),
     * then cut to [crop] (fractions of the turned picture).
     */
    fun geometry(srcW: Int, srcH: Int, quarter: Int, degrees: Float, crop: Crop): Geometry {
        val q = Math.floorMod(quarter, 4)
        val tw = (if (q % 2 == 0) srcW else srcH).toFloat()
        val th = (if (q % 2 == 0) srcH else srcW).toFloat()
        // 1. Quarter turns: (x, y) → (a x + b y + c, d x + e y + f).
        var a: Float; var b: Float; var cc: Float; var d: Float; var e: Float; var f: Float
        when (q) {
            1 -> { a = 0f; b = -1f; cc = srcH.toFloat(); d = 1f; e = 0f; f = 0f }
            2 -> { a = -1f; b = 0f; cc = srcW.toFloat(); d = 0f; e = -1f; f = srcH.toFloat() }
            3 -> { a = 0f; b = 1f; cc = 0f; d = -1f; e = 0f; f = srcW.toFloat() }
            else -> { a = 1f; b = 0f; cc = 0f; d = 0f; e = 1f; f = 0f }
        }
        // 2. Straighten around the centre, grown to cover: p' = S·R·(p − centre) + centre.
        if (degrees != 0f) {
            val s = coverScale(tw, th, degrees)
            val r = Math.toRadians(degrees.toDouble())
            val co = (cos(r) * s).toFloat(); val si = (sin(r) * s).toFloat()
            val cx = tw / 2f; val cy = th / 2f
            val ra = co; val rb = -si; val rd = si; val re = co
            val rc = cx - ra * cx - rb * cy
            val rf = cy - rd * cx - re * cy
            val na = ra * a + rb * d; val nb = ra * b + rb * e; val nc = ra * cc + rb * f + rc
            val nd = rd * a + re * d; val ne = rd * b + re * e; val nf = rd * cc + re * f + rf
            a = na; b = nb; cc = nc; d = nd; e = ne; f = nf
        }
        // 3. The crop: its top-left corner becomes the origin.
        val ox = crop.l * tw; val oy = crop.t * th
        val outW = maxOf(1, Math.round(crop.w * tw))
        val outH = maxOf(1, Math.round(crop.h * th))
        return Geometry(outW, outH, a, b, cc - ox, d, e, f - oy)
    }
}
