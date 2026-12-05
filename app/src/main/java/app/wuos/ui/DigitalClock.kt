package app.wuos.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.home.Prefs.ClockStyle

/**
 * The clock in digits, in one of five looks. Every look but Sobre: the
 * digits roll when they change, the colon breathes with the seconds, a thin
 * line of light counts the seconds below. Light on the battery: nothing
 * moves between two seconds but the colon's fade and the line's step.
 * [animate] false: a still picture (the previews in Personnaliser).
 */
@Composable
fun DigitalClock(style: ClockStyle, hours: String, minutes: String, second: Int, animate: Boolean, scale: Float = 1f) {
    val fx = style != ClockStyle.PLAIN
    val size = (if (style == ClockStyle.STACKED) 78f else 64f) * scale
    var width by remember { mutableIntStateOf(0) }
    val glass = style == ClockStyle.GLASS

    Column(
        Modifier
            .then(
                if (glass) Modifier
                    .clip(RoundedCornerShape((22 * scale).dp))
                    .background(Brush.verticalGradient(listOf(Wu.text.copy(alpha = 0.12f), Wu.surface.copy(alpha = 0.35f))))
                    .border(1.dp, Wu.text.copy(alpha = 0.16f), RoundedCornerShape((22 * scale).dp))
                    .padding(horizontal = (18 * scale).dp, vertical = (8 * scale).dp)
                else Modifier,
            ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            val shine = gradientOf(style, second, size)
            val digits = @Composable { text: String -> Digits(text, style, size.sp, animate, shine) }
            val halo = style == ClockStyle.GLOW || style == ClockStyle.STACKED
            Box(
                Modifier
                    .onSizeChanged { width = it.width }
                    // Lumineux and Empilé: a soft halo of the main colour behind the digits, fading to nothing.
                    .then(
                        if (halo) Modifier.drawBehind {
                            // An oval that fades out right at the edges (nothing cut off).
                            val r = this.size.height / 2
                            scale(scaleX = this.size.width / this.size.height, scaleY = 1f, pivot = center) {
                                drawCircle(Brush.radialGradient(listOf(Wu.teal.copy(alpha = 0.3f), Color.Transparent), center, r), r, center)
                            }
                        } else Modifier,
                    ),
            ) {
                if (style == ClockStyle.STACKED) {
                    Column(horizontalAlignment = Alignment.Start) {
                        digits(hours)
                        // Hours and minutes close together, as one block.
                        Box(
                            Modifier.layout { m, c ->
                                val p = m.measure(c)
                                val cut = (size * 0.36f).dp.roundToPx()
                                layout(p.width, p.height - cut) { p.place(0, -cut) }
                            },
                        ) { digits(minutes) }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        digits(hours)
                        Colon(style, size.sp, second, animate && fx, shine)
                        digits(minutes)
                    }
                }
            }
        }
        if (fx && style != ClockStyle.STACKED) SecondsLine(style, second, width, animate, scale)
    }
}

/**
 * The gradient of Lumineux and Empilé (white into the main colours), top to
 * bottom inside each digit, so all digits match; it slides a little each second.
 */
@Composable
private fun gradientOf(style: ClockStyle, second: Int, size: Float): Brush? {
    if (style != ClockStyle.GLOW && style != ClockStyle.STACKED) return null
    val h = with(LocalDensity.current) { size.sp.toPx() } * 1.05f
    val shift = (second % 20) / 20f * h
    return Brush.verticalGradient(listOf(Wu.text, Wu.teal, Wu.cyan), startY = -h * 0.2f + shift, endY = h * 0.9f + shift, tileMode = TileMode.Mirror)
}

private fun styleOf(style: ClockStyle, size: TextUnit, shine: Brush? = null): TextStyle {
    val base = TextStyle(fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size * 1.05f, letterSpacing = (-1.5).sp)
    return when (style) {
        ClockStyle.NEON -> base.copy(
            color = Wu.teal,
            drawStyle = Stroke(width = 5f),
            shadow = Shadow(Wu.teal.copy(alpha = 0.9f), Offset.Zero, 28f),
        )
        ClockStyle.GLASS -> base.copy(color = Wu.text, shadow = Shadow(Color.Black.copy(alpha = 0.25f), Offset(0f, 4f), 12f))
        else -> if (shine != null) base.copy(brush = shine) else base.copy(color = Wu.text)
    }
}

/** The digits of [text], each rolling up when it changes (or still). */
@Composable
private fun Digits(text: String, style: ClockStyle, size: TextUnit, animate: Boolean, shine: Brush?) {
    val textStyle = styleOf(style, size, shine)
    Row {
        text.forEachIndexed { i, ch ->
            if (!animate) {
                Text(ch.toString(), style = textStyle)
            } else {
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        (slideInVertically(tween(420)) { it / 2 } + fadeIn(tween(420))) togetherWith
                            (slideOutVertically(tween(420)) { -it / 2 } + fadeOut(tween(300)))
                    },
                    label = "digit$i",
                ) { c -> Text(c.toString(), style = textStyle) }
            }
        }
    }
}

/** The colon: it breathes once a second (bright, then softer). */
@Composable
private fun Colon(style: ClockStyle, size: TextUnit, second: Int, breathe: Boolean, shine: Brush?) {
    val alpha = remember { Animatable(1f) }
    if (breathe) LaunchedEffect(second) {
        alpha.snapTo(1f)
        alpha.animateTo(0.3f, tween(700))
    }
    val textStyle = styleOf(style, size, shine).let { if (style == ClockStyle.NEON) it.copy(drawStyle = null, color = Wu.teal) else it }
    Text(":", style = textStyle, modifier = Modifier.padding(horizontal = 2.dp).graphicsLayer { this.alpha = alpha.value })
}

/** A thin line under the time that fills with the seconds, a bright drop at its head. */
@Composable
private fun SecondsLine(style: ClockStyle, second: Int, widthPx: Int, animate: Boolean, scale: Float) {
    val target = (second + 1) / 60f
    val progress by animateFloatAsState(if (animate) target else 0.6f, tween(if (animate && second != 59) 450 else 0), label = "seconds")
    val d = LocalDensity.current
    val color = if (style == ClockStyle.GLASS) Wu.text else Wu.teal
    Canvas(Modifier.padding(top = (4 * scale).dp).width(with(d) { widthPx.toDp() }).height((10 * scale).dp).graphicsLayer()) {
        val y = this.size.height / 2
        val w = this.size.width
        val stroke = 2.5.dp.toPx() * scale
        drawLine(color.copy(alpha = 0.16f), Offset(0f, y), Offset(w, y), stroke, StrokeCap.Round)
        val x = w * progress
        drawLine(
            Brush.horizontalGradient(listOf(color.copy(alpha = 0.2f), color), startX = 0f, endX = maxOf(x, 1f)),
            Offset(0f, y), Offset(x, y), stroke, StrokeCap.Round,
        )
        // The head: a small glowing drop.
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.55f), Color.Transparent), Offset(x, y), 9.dp.toPx() * scale), 9.dp.toPx() * scale, Offset(x, y))
        drawCircle(Color.White.copy(alpha = 0.9f), 2.2.dp.toPx() * scale, Offset(x, y))
    }
}
