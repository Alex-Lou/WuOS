package app.wuos.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The camera's and the Studio's line icons (the approved mockup's), on a 24
 * grid, drawn in one colour. [filled] parts are painted, the rest stroked.
 */
class CamIcon(lines: List<String>, filled: List<String> = emptyList()) {
    internal val lines: List<Path> = lines.map { PathParser().parsePathString(it).toPath() }
    internal val filled: List<Path> = filled.map { PathParser().parsePathString(it).toPath() }
}

private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

private fun rect(x: Float, y: Float, w: Float, h: Float, rx: Float) =
    "M${x + rx} ${y}h${w - 2 * rx}a$rx $rx 0 0 1 $rx ${rx}v${h - 2 * rx}a$rx $rx 0 0 1 ${-rx} ${rx}h${-(w - 2 * rx)}a$rx $rx 0 0 1 ${-rx} ${-rx}v${-(h - 2 * rx)}a$rx $rx 0 0 1 $rx ${-rx}z"

object CamIcons {
    val back = CamIcon(listOf("M19 12H5M11 6l-6 6 6 6"))
    val flash = CamIcon(listOf("M13 2 4.5 13.5H11L10 22l8.5-11.5H12z"))
    val flashOff = CamIcon(listOf("M13 2 4.5 13.5H11L10 22l8.5-11.5H12z", "M3 3l18 18"))
    val timer = CamIcon(listOf(circle(12f, 13.5f, 7.5f), "M12 9.5v4l2.6 1.8M9.5 2.5h5M18.5 6.5l1.2-1.2"))
    val grid = CamIcon(listOf(rect(3.5f, 3.5f, 17f, 17f, 3f), "M9.2 3.5v17M14.8 3.5v17M3.5 9.2h17M3.5 14.8h17"))
    val gear = CamIcon(listOf(circle(12f, 12f, 3f),
        "M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33H9a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82V9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"))
    val flip = CamIcon(listOf("M4 12a8 8 0 0 1 13.7-5.6L20 8.5M20 4v4.5h-4.5M20 12a8 8 0 0 1-13.7 5.6L4 15.5M4 20v-4.5h4.5"))
    val filters = CamIcon(listOf(circle(12f, 8.5f, 5f), circle(8.3f, 15f, 5f), circle(15.7f, 15f, 5f)))
    val sun = CamIcon(listOf(circle(12f, 12f, 4f), "M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4"))
    val close = CamIcon(listOf("M6 6l12 12M18 6 6 18"))
    val undo = CamIcon(listOf("M9 14 4 9l5-5", "M4 9h10.5a5.5 5.5 0 0 1 0 11H11"))
    val ab = CamIcon(listOf(rect(3.5f, 4.5f, 17f, 15f, 3f), "M12 2.5v19"), filled = listOf("M3.5 7.5a3 3 0 0 1 3-3H12v15H6.5a3 3 0 0 1-3-3z"))
    val contrast = CamIcon(listOf(circle(12f, 12f, 8.5f)), filled = listOf("M12 3.5a8.5 8.5 0 0 1 0 17z"))
    val drop = CamIcon(listOf("M12 3s-6.2 6.6-6.2 11.2a6.2 6.2 0 0 0 12.4 0C18.2 9.6 12 3 12 3z", "M9 14.5a3 3 0 0 0 3 3"))
    val thermo = CamIcon(listOf("M14 14.8V4.5a2 2 0 0 0-4 0v10.3a4.2 4.2 0 1 0 4 0z", "M12 11v6"))
    val sharp = CamIcon(listOf("M12 3.5 20.5 19h-17z", "M12 9.5 16.2 17"))
    val vignette = CamIcon(listOf(rect(3.5f, 3.5f, 17f, 17f, 4f), circle(12f, 12f, 4.5f)))
    val rotate = CamIcon(listOf("M3 4v5h5", "M4.4 14.5a8 8 0 1 0 1.9-8.3L3 9"))
    val crop = CamIcon(listOf("M6.5 2.5V15a2.5 2.5 0 0 0 2.5 2.5h12.5", "M2.5 6.5H15a2.5 2.5 0 0 1 2.5 2.5v12.5"))
    val sliders = CamIcon(listOf("M4 7h9M17 7h3M4 17h3M11 17h9", circle(15f, 7f, 2.2f), circle(9f, 17f, 2.2f)))
    val touch = CamIcon(listOf(circle(12f, 12f, 7.5f)), filled = listOf(circle(12f, 12f, 3.2f)))
}

/** [icon] drawn [size] large in [tint] (decorative: the button around it carries the words). */
@Composable
fun CamGlyph(icon: CamIcon, tint: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val k = this.size.minDimension / 24f
        scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            icon.filled.forEach { drawPath(it, tint.copy(alpha = tint.alpha * 0.9f)) }
            val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            icon.lines.forEach { drawPath(it, tint, style = stroke) }
        }
    }
}
