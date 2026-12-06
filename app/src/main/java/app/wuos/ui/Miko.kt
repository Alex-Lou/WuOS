package app.wuos.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.PI
import kotlin.math.sin

/**
 * Miko, MemoChat's Cybwuji cat (the same lines as in MemoChat, its neon pink),
 * who walks her through WuOS's guide: it floats softly, waves hello, and gives
 * a kiss at the end. Drawn on a 120×120 grid, as in MemoChat.
 */
enum class MikoMood { HELLO, CALM, KISS }

private fun path(d: String): Path = PathParser().parsePathString(d).toPath()

private object MikoShape {
    val tail = path("M78 100 C96 102 102 86 94 78 C91 74 86 76 88 80")
    val lower = path("M44 80 C38 90 38 100 42 106 H78 C82 100 82 90 76 80")
    val feet = path("M46 106 q4 -5 8 0 M66 106 q4 -5 8 0")
    val earL = path("M38 44 L34 19 L54 33")
    val earR = path("M82 44 L86 19 L66 33")
    val head = path("M32 56 C32 38 44 30 60 30 C76 30 88 38 88 56 C88 74 76 82 60 82 C44 82 32 74 32 56 Z")
    val nose = path("M58.3 62.2 h3.4 l-1.7 2.1 z")
    val mouth = path("M56 66.5 q2 2.5 4 0 q2 2.5 4 0")
    val whiskers = path("M40 62 h-10 M40 66 l-9 2.5 M80 62 h10 M80 66 l9 2.5")
    val armL = path("M45 86 q-7 6 -3 13")
    val armR = path("M75 86 q7 6 3 13")
    val closedEyes = path("M46 56 q4 -4 8 0 M66 56 q4 -4 8 0")
    val heart = path("M60 18 C56 12 48 14 48 20 C48 26 56 30 60 34 C64 30 72 26 72 20 C72 14 64 12 60 18 Z")
}

private val LINE = Color(0xFFFB60AD)
private val FILL = Color(0x21FB60AD)
private val GLOW = Color(0x26FB60AD)
private val EYE = Color(0xFFFFDBED)
private val CHEEK = Color(0x73FF8CC8)

@Composable
fun Miko(mood: MikoMood, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "miko")
    val time by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "mikoTime")
    val label = when (mood) { MikoMood.HELLO -> "Miko fait coucou"; MikoMood.KISS -> "Miko fait un bisou"; MikoMood.CALM -> "Miko" }
    Canvas(modifier.semantics { contentDescription = label }) {
        val k = size.minDimension / 120f
        val bob = sin(time * 2 * PI).toFloat() * 3f
        translate(left = (size.width - 120f * k) / 2, top = (size.height - 120f * k) / 2 + bob * k) {
            scale(k, k, pivot = Offset.Zero) { drawMiko(mood, time) }
        }
    }
}

private fun DrawScope.drawMiko(mood: MikoMood, time: Float) {
    fun line(p: Path, w: Float = 2.6f) {
        drawPath(p, GLOW, style = Stroke(w + 4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(p, LINE, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    fun filled(p: Path) { drawPath(p, FILL); line(p) }
    with(MikoShape) {
        line(tail)
        filled(lower)
        line(feet)
        filled(earL); filled(earR)
        filled(head)
        if (mood == MikoMood.KISS) line(closedEyes, 2f)
        else {
            drawOval(EYE, topLeft = Offset(50f - 3.6f, 56f - 4.6f), size = androidx.compose.ui.geometry.Size(7.2f, 9.2f))
            drawOval(EYE, topLeft = Offset(70f - 3.6f, 56f - 4.6f), size = androidx.compose.ui.geometry.Size(7.2f, 9.2f))
        }
        drawOval(CHEEK, topLeft = Offset(43f - 4.5f, 66f - 2.6f), size = androidx.compose.ui.geometry.Size(9f, 5.2f))
        drawOval(CHEEK, topLeft = Offset(77f - 4.5f, 66f - 2.6f), size = androidx.compose.ui.geometry.Size(9f, 5.2f))
        drawPath(nose, LINE)
        if (mood == MikoMood.KISS) drawCircle(LINE, radius = 2.6f, center = Offset(60f, 69f), style = Stroke(2f))
        else line(mouth, 1.8f)
        line(whiskers, 1.4f)
        line(armL)
        // Hello: the right paw waves (a little back and forth, twice a cycle).
        val wave = if (mood == MikoMood.HELLO) sin(time * 4 * PI).toFloat() * 30f - 15f else 0f
        rotate(wave, pivot = Offset(75f, 85f)) { line(armR) }
        // The kiss: a heart rises from it, fading.
        if (mood == MikoMood.KISS) {
            val up = time * 26f
            val alpha = (1f - time).coerceIn(0f, 1f)
            translate(left = 18f, top = -up) { drawPath(heart, Color(0xFFFF7DB8).copy(alpha = alpha)) }
        }
    }
}
