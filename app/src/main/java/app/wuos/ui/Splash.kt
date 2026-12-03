package app.wuos.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val DURATION_MS = 1100

/**
 * The boot screen: the wolf in its halo, the wordmark, a bar and three
 * terminal lines. About a second; a tap skips it. [ourApps]: how many of
 * our apps are installed, for the second line.
 */
@Composable
fun Splash(ourApps: Int, onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(DURATION_MS, easing = LinearEasing))
        onDone()
    }
    val blink by rememberInfiniteTransition(label = "cursor").animateFloat(
        1f, 0.15f, infiniteRepeatable(tween(420), RepeatMode.Reverse), label = "cursor",
    )
    val lines = listOf(
        "réveil de la meute…",
        "$ourApps apps maison prêtes",
        "bonjour_",
    )
    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Passer", onClick = onDone),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(180.dp).drawBehind {
                    drawCircle(Brush.radialGradient(listOf(Wu.teal.copy(alpha = 0.24f), Color.Transparent)))
                },
                contentAlignment = Alignment.Center,
            ) { WolfMark(Modifier.size(116.dp), eyeAlpha = blink) }
            WordMark(42)
            Text("by CybWu", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
            Box(Modifier.padding(top = 18.dp).width(130.dp).height(3.dp).clip(CircleShape).background(Wu.elev3)) {
                Box(Modifier.fillMaxWidth(progress.value).height(3.dp).background(Wu.tealGlow))
            }
            Column(Modifier.padding(top = 26.dp).width(200.dp)) {
                lines.forEachIndexed { i, line ->
                    // Each line appears in turn as the bar fills.
                    val shown = progress.value >= (i + 0.5f) / (lines.size + 0.5f)
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Wu.teal)) { append("›  ") }
                            append(line)
                        },
                        color = Wu.muted,
                        fontFamily = Fonts.mono,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 2.dp).alpha(if (shown) 1f else 0f),
                    )
                }
            }
        }
    }
}
