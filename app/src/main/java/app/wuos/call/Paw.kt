package app.wuos.call

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.ui.Fonts
import app.wuos.ui.Wu

/** The call paws' colours, after the theme: green to answer, the theme's red to refuse or hang up. */
internal val pawAnswer: Color get() = if (Wu.palette.light) Color(0xFF4E9A78) else Color(0xFF7FE0C4)
internal val pawHangUp: Color get() = Wu.danger

/**
 * A call button as a paw of coloured glass (the « Niveau 2 » mockup): four toes
 * that knead now and then, the big pad holding the handset (turned down to hang
 * up), a soft glow that breathes when [pulse] (a call to answer).
 */
@Composable
internal fun Paw(
    label: String, color: Color, hangUp: Boolean, pulse: Boolean, size: Dp = 108.dp,
    enabled: Boolean = true, showLabel: Boolean = true,
    /** With two SIMs: the one this paw is for (« SIM 1 », « SIM 2 »), its number on the paw in its colour. */
    sim: String? = null,
    onClick: () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val squeeze by animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.45f), label = "paw")
    val loop = rememberInfiniteTransition(label = "paw")
    val time by loop.animateFloat(0f, KNEAD_MS, infiniteRepeatable(tween(KNEAD_MS.toInt(), easing = LinearEasing)), label = "knead")
    val glow by loop.animateFloat(0.35f, 0.75f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "glow")

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size).scale(squeeze).alpha(if (enabled) 1f else 0.4f)
                .clickable(press, indication = null, enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
            contentAlignment = Alignment.TopStart,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val u = this.size.width / 120f
                // The glow behind, steady to hang up, breathing to answer.
                val g = if (pulse) glow else 0.4f
                drawCircle(Brush.radialGradient(listOf(color.copy(alpha = g), Color.Transparent), Offset(60 * u, 66 * u), 70 * u), 70 * u, Offset(60 * u, 66 * u))
                scale(u, u, pivot = Offset.Zero) { pawShape(color, time) }
            }
            // The handset on the big pad (60, 82 of 120).
            val icon = size * 30 / 120
            Icon(
                Icons.Filled.Call, contentDescription = null,
                tint = if (hangUp) Color.White else Color(0xFF0B231C),
                modifier = Modifier.offset(size * 60 / 120 - icon / 2, size * 82 / 120 - icon / 2).size(icon).rotate(if (hangUp) 135f else 0f),
            )
            // The SIM's number, big on a round tag at the paw's bottom right: which paw is which SIM, at a glance.
            val digit = sim?.firstOrNull { it.isDigit() }
            if (digit != null) {
                val tag = size * 36 / 120
                Box(
                    Modifier.offset(size * 98 / 120 - tag / 2, size * 98 / 120 - tag / 2).size(tag)
                        .background(app.wuos.ui.simColor(sim), androidx.compose.foundation.shape.CircleShape)
                        .border(2.dp, Wu.bg, androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(digit.toString(), color = Color(0xFF14101A), fontFamily = Fonts.digits, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = (size.value * 20 / 120).sp)
                }
            }
        }
        if (showLabel) Text(label, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

private const val KNEAD_MS = 2400f

/** How high a toe is lifted (in 1/120 of the paw) at [time], each toe [delay] ms after the one before. */
private fun lift(time: Float, delay: Float): Float {
    val p = (((time - delay) % KNEAD_MS) + KNEAD_MS) % KNEAD_MS / KNEAD_MS
    return when {
        p < 0.7f -> 0f
        p < 0.8f -> -3f * (p - 0.7f) / 0.1f
        else -> -3f * (1f - p) / 0.2f
    }
}

/** The paw itself, drawn on 120 × 120. */
private fun DrawScope.pawShape(color: Color, time: Float) {
    val fill = Brush.verticalGradient(listOf(color.copy(alpha = 0.95f), color.copy(alpha = 0.55f)), 10f, 110f)
    val rim = Color.White.copy(alpha = 0.45f)
    val toes = listOf(Triple(Offset(24f, 46f), Size(22f, 28f), -22f), Triple(Offset(46f, 27f), Size(24f, 30f), 0f),
        Triple(Offset(74f, 27f), Size(24f, 30f), 0f), Triple(Offset(96f, 46f), Size(22f, 28f), 22f))
    toes.forEachIndexed { i, (c, s, angle) ->
        translate(0f, lift(time, i * 150f)) {
            rotate(angle, c) {
                val tl = Offset(c.x - s.width / 2, c.y - s.height / 2)
                drawOval(fill, tl, s)
                drawOval(rim, tl, s, style = Stroke(1f))
            }
        }
    }
    val pad = Path().apply {
        moveTo(60f, 50f)
        cubicTo(78f, 50f, 98f, 66f, 98f, 84f)
        cubicTo(98f, 98f, 86f, 106f, 74f, 104f)
        cubicTo(68f, 103f, 65f, 100f, 60f, 100f)
        cubicTo(55f, 100f, 52f, 103f, 46f, 104f)
        cubicTo(34f, 106f, 22f, 98f, 22f, 84f)
        cubicTo(22f, 66f, 42f, 50f, 60f, 50f)
        close()
    }
    drawPath(pad, fill)
    drawPath(pad, rim, style = Stroke(1f))
    // The glass's light, top left of the pad.
    drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent), Offset(43f, 63f), 14f), Offset(30f, 57f), Size(40f, 18f))
}
