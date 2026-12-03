package app.wuos.apps

import android.graphics.Path
import android.graphics.RectF
import app.wuos.home.Prefs.Shape

/**
 * The bubbles' shapes, drawn in a square of [size] pixels, and where the
 * app's drawing sits in each (its centre and its width, as fractions of
 * the square): low in the paw's pad, a little high in the heart.
 */
object BubbleShapes {
    data class Spot(val x: Float, val y: Float, val size: Float)

    fun spot(shape: Shape): Spot = when (shape) {
        Shape.PAW -> Spot(0.5f, 0.67f, 0.44f)
        Shape.HEART -> Spot(0.5f, 0.44f, 0.5f)
        Shape.STAR -> Spot(0.5f, 0.55f, 0.42f)
        Shape.FLOWER -> Spot(0.5f, 0.5f, 0.5f)
        Shape.CLOUD -> Spot(0.5f, 0.6f, 0.46f)
        Shape.DUCK -> Spot(0.56f, 0.68f, 0.4f)
        Shape.HEN -> Spot(0.54f, 0.66f, 0.42f)
        else -> Spot(0.5f, 0.5f, 0.62f)
    }

    fun path(shape: Shape, size: Float): Path {
        val s = size
        val p = Path()
        fun circle(x: Float, y: Float, r: Float) = p.addCircle(x * s, y * s, r * s, Path.Direction.CW)
        when (shape) {
            Shape.NATURAL, Shape.SQUARE -> p.addRoundRect(RectF(0f, 0f, s, s), 0.24f * s, 0.24f * s, Path.Direction.CW)
            Shape.ROUND -> circle(0.5f, 0.5f, 0.5f)
            Shape.DROP -> {
                val r = 0.5f * s
                // Round everywhere but the top-left corner.
                p.addRoundRect(RectF(0f, 0f, s, s), floatArrayOf(0.1f * s, 0.1f * s, r, r, r, r, r, r), Path.Direction.CW)
            }
            Shape.PAW -> {
                p.addOval(RectF(0.17f * s, 0.42f * s, 0.83f * s, 0.96f * s), Path.Direction.CW)
                circle(0.15f, 0.32f, 0.115f)
                circle(0.37f, 0.15f, 0.125f)
                circle(0.63f, 0.15f, 0.125f)
                circle(0.85f, 0.32f, 0.115f)
            }
            Shape.HEART -> {
                p.moveTo(0.5f * s, 0.96f * s)
                p.cubicTo(0.15f * s, 0.73f * s, 0f, 0.52f * s, 0f, 0.32f * s)
                p.cubicTo(0f, 0.14f * s, 0.13f * s, 0.04f * s, 0.28f * s, 0.04f * s)
                p.cubicTo(0.38f * s, 0.04f * s, 0.46f * s, 0.1f * s, 0.5f * s, 0.2f * s)
                p.cubicTo(0.54f * s, 0.1f * s, 0.62f * s, 0.04f * s, 0.72f * s, 0.04f * s)
                p.cubicTo(0.87f * s, 0.04f * s, s, 0.14f * s, s, 0.32f * s)
                p.cubicTo(s, 0.52f * s, 0.85f * s, 0.73f * s, 0.5f * s, 0.96f * s)
                p.close()
            }
            Shape.STAR -> {
                // Five plump points: rounded by curving through the inner corners.
                val cx = 0.5f * s
                val cy = 0.54f * s
                val outer = 0.5f * s
                val inner = 0.3f * s
                for (i in 0 until 5) {
                    val a = Math.toRadians(-90.0 + i * 72.0)
                    val b = Math.toRadians(-90.0 + i * 72.0 + 36.0)
                    val ox = cx + outer * Math.cos(a).toFloat()
                    val oy = cy + outer * Math.sin(a).toFloat()
                    val ix = cx + inner * Math.cos(b).toFloat()
                    val iy = cy + inner * Math.sin(b).toFloat()
                    if (i == 0) p.moveTo(ox, oy) else p.lineTo(ox, oy)
                    val a2 = Math.toRadians(-90.0 + (i + 1) * 72.0)
                    val nx = cx + outer * Math.cos(a2).toFloat()
                    val ny = cy + outer * Math.sin(a2).toFloat()
                    // From this point to the next one, pulled towards the inner corner.
                    p.quadTo(ix, iy, nx, ny)
                }
                p.close()
            }
            Shape.FLOWER -> {
                for (i in 0 until 6) {
                    val a = Math.toRadians(-90.0 + i * 60.0)
                    circle(0.5f + 0.31f * Math.cos(a).toFloat(), 0.5f + 0.31f * Math.sin(a).toFloat(), 0.19f)
                }
                circle(0.5f, 0.5f, 0.3f)
            }
            Shape.CLOUD -> {
                circle(0.28f, 0.6f, 0.22f)
                circle(0.52f, 0.42f, 0.28f)
                circle(0.76f, 0.6f, 0.21f)
                p.addRoundRect(RectF(0.08f * s, 0.55f * s, 0.94f * s, 0.84f * s), 0.14f * s, 0.14f * s, Path.Direction.CW)
            }
            // Facing left: head, beak, round body, tail up.
            Shape.DUCK -> {
                p.addOval(RectF(0.1f * s, 0.44f * s, 0.96f * s, 0.92f * s), Path.Direction.CW)
                circle(0.3f, 0.3f, 0.19f)
                p.addOval(RectF(0f, 0.29f * s, 0.2f * s, 0.41f * s), Path.Direction.CW)
                p.op(triangle(s, 0.8f, 0.5f, 1f, 0.36f, 0.94f, 0.68f), Path.Op.UNION)
            }
            // Facing left: comb, head, beak, plump body, tail feathers.
            Shape.HEN -> {
                p.addOval(RectF(0.16f * s, 0.36f * s, 0.9f * s, 0.96f * s), Path.Direction.CW)
                circle(0.32f, 0.3f, 0.16f)
                circle(0.24f, 0.13f, 0.06f)
                circle(0.32f, 0.1f, 0.065f)
                circle(0.4f, 0.13f, 0.06f)
                circle(0.84f, 0.3f, 0.1f)
                circle(0.9f, 0.45f, 0.09f)
                circle(0.74f, 0.22f, 0.09f)
                p.op(triangle(s, 0.18f, 0.25f, 0.03f, 0.32f, 0.18f, 0.37f), Path.Op.UNION)
            }
        }
        return p
    }

    private fun triangle(s: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) = Path().apply {
        moveTo(x1 * s, y1 * s)
        lineTo(x2 * s, y2 * s)
        lineTo(x3 * s, y3 * s)
        close()
    }
}
