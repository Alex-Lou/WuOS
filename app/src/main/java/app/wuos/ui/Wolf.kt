package app.wuos.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * The CybWu wolf, drawn as on cybwu.com (100×100 grid): the muzzle is a pair
 * of code chevrons < >, the jaw the accent, the eye a terminal cursor.
 * [eyeAlpha] lets the splash blink the cursor.
 */
@Composable
fun WolfMark(modifier: Modifier, color: Color = Wu.text, accent: Color = Wu.teal, eyeAlpha: Float = 1f) {
    Canvas(modifier) {
        val k = size.minDimension / 100f
        fun line(width: Float, c: Color, vararg pts: Pair<Float, Float>) {
            val p = Path()
            pts.forEachIndexed { i, (x, y) -> if (i == 0) p.moveTo(x * k, y * k) else p.lineTo(x * k, y * k) }
            drawPath(p, c, style = Stroke(width * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        line(7f, color, 30f to 36f, 52f to 48f, 30f to 60f)
        line(7f, color, 70f to 36f, 48f to 48f, 70f to 60f)
        line(7f, accent, 38f to 70f, 50f to 82f, 62f to 70f)
        line(5f, color, 24f to 30f, 19f to 15f, 40f to 28f)
        line(5f, color, 76f to 30f, 81f to 15f, 60f to 28f)
        drawRoundRect(accent.copy(alpha = accent.alpha * eyeAlpha), Offset(46f * k, 40f * k), Size(8f * k, 18f * k), CornerRadius(1.5f * k))
    }
}
