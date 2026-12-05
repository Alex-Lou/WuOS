package app.wuos.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/**
 * WuMail's icon (« A · Enveloppe »), drawn in the theme's colours: a tile of
 * the theme, an envelope in its two lit colours, a dot when a new mail waits. On a 108 grid, as
 * the mock-up; it redraws when the theme changes.
 */
@Composable
fun MailIcon(size: Dp, fresh: Boolean = false) {
    val tile = listOf(Wu.elev3, Wu.elev1)
    val lit = listOf(Wu.teal, Wu.cyan)
    val ink = Wu.onTeal
    val dot = Wu.text
    val ring = Wu.elev2
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 108f
        drawRect(Brush.linearGradient(tile, Offset.Zero, Offset(this.size.width, this.size.height)))
        drawRoundRect(
            Brush.linearGradient(lit, Offset(18 * u, 32 * u), Offset(90 * u, 82 * u)),
            topLeft = Offset(18 * u, 32 * u), size = Size(72 * u, 50 * u), cornerRadius = CornerRadius(12 * u),
        )
        val flap = Path().apply { moveTo(22 * u, 39 * u); lineTo(54 * u, 63 * u); lineTo(86 * u, 39 * u) }
        drawPath(flap, ink.copy(alpha = 0.85f), style = Stroke(5.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        // The dot: only when a new mail waits.
        if (fresh) {
            drawCircle(ring, 13 * u, Offset(85 * u, 31 * u))
            drawCircle(dot, 11 * u, Offset(85 * u, 31 * u))
        }
    }
}
