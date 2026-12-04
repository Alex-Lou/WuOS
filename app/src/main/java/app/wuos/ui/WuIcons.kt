package app.wuos.ui

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * WuOS's own icons, in place of emojis: soft rounded lines on a 24 grid,
 * with a light fill under them (two tones), always in the theme's colours.
 */
class WuIcon(lines: List<String>, soft: List<String> = emptyList(), dots: List<Pair<Float, Float>> = emptyList()) {
    internal val lines: List<Path> = lines.map { PathParser().parsePathString(it).toPath() }
    internal val soft: List<Path> = soft.map { PathParser().parsePathString(it).toPath() }
    internal val dots = dots
}

object WuIcons {
    val palette = WuIcon(
        listOf("M12 3a9 9 0 1 0 0 18c1.1 0 1.8-.8 1.8-1.7 0-.5-.2-.9-.5-1.2-.3-.3-.5-.7-.5-1.2 0-1 .8-1.7 1.8-1.7H17a4 4 0 0 0 4-4C21 6.7 17 3 12 3z"),
        soft = listOf("M12 3a9 9 0 1 0 0 18c1.1 0 1.8-.8 1.8-1.7 0-.5-.2-.9-.5-1.2-.3-.3-.5-.7-.5-1.2 0-1 .8-1.7 1.8-1.7H17a4 4 0 0 0 4-4C21 6.7 17 3 12 3z"),
        dots = listOf(7.5f to 11.5f, 9.5f to 7.5f, 14.5f to 7.5f, 17f to 11f),
    )
    val text = WuIcon(
        listOf("M3 19 8 5l5 14", "M5 14.5h6", "M20 19v-5.5", "M20 16.5a2.6 2.6 0 1 1-5.2 0 2.6 2.6 0 0 1 5.2 0z"),
        soft = listOf("M20 16.5a2.6 2.6 0 1 1-5.2 0 2.6 2.6 0 0 1 5.2 0z"),
    )
    val clock = WuIcon(
        listOf("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M12 7.5V12l3 2"),
        soft = listOf("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z"),
    )
    val paw = WuIcon(
        listOf(
            "M8 17.2c0-2.6 1.8-4.6 4-4.6s4 2 4 4.6c0 1.6-1.2 2.6-2.6 2.6-.6 0-1-.3-1.4-.3s-.8.3-1.4.3C9.2 19.8 8 18.8 8 17.2z",
            "M6 12.6a1.6 1.9 0 1 0 0-3.8 1.6 1.9 0 0 0 0 3.8z", "M9.6 8.4a1.7 2 0 1 0 0-4 1.7 2 0 0 0 0 4z",
            "M14.4 8.4a1.7 2 0 1 0 0-4 1.7 2 0 0 0 0 4z", "M18 12.6a1.6 1.9 0 1 0 0-3.8 1.6 1.9 0 0 0 0 3.8z",
        ),
        soft = listOf("M8 17.2c0-2.6 1.8-4.6 4-4.6s4 2 4 4.6c0 1.6-1.2 2.6-2.6 2.6-.6 0-1-.3-1.4-.3s-.8.3-1.4.3C9.2 19.8 8 18.8 8 17.2z"),
    )
    val widgets = WuIcon(
        listOf("M5 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z", "M17 3.2l3.8 3.8-3.8 3.8-3.8-3.8z",
            "M5 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z", "M15 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z"),
        soft = listOf("M17 3.2l3.8 3.8-3.8 3.8-3.8-3.8z"),
    )
    val keyboard = WuIcon(
        listOf("M5 6.5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2z", "M8.5 15h7"),
        soft = listOf("M5 6.5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2z"),
        dots = listOf(7f to 10.5f, 10.3f to 10.5f, 13.7f to 10.5f, 17f to 10.5f),
    )
    val phone = WuIcon(
        listOf("M6 3.5h2.6l1.8 4.6-2.3 1.4a11 11 0 0 0 6.4 6.4l1.4-2.3 4.6 1.8V18a2 2 0 0 1-2 2A15.5 15.5 0 0 1 4 6a2 2 0 0 1 2-2.5z"),
        soft = listOf("M6 3.5h2.6l1.8 4.6-2.3 1.4a11 11 0 0 0 6.4 6.4l1.4-2.3 4.6 1.8V18a2 2 0 0 1-2 2A15.5 15.5 0 0 1 4 6a2 2 0 0 1 2-2.5z"),
    )
    val cat = WuIcon(
        listOf("M5 11.5 4.6 4.6 9 7.2h6l4.4-2.6-.4 6.9c0 4.8-3.1 8.2-7 8.2s-7-3.4-7-8.2z", "M10.8 15.6 12 16.4l1.2-.8"),
        soft = listOf("M5 11.5 4.6 4.6 9 7.2h6l4.4-2.6-.4 6.9c0 4.8-3.1 8.2-7 8.2s-7-3.4-7-8.2z"),
        dots = listOf(9.3f to 12.4f, 14.7f to 12.4f),
    )
    val update = WuIcon(
        listOf("M12 16V6.5", "M7.8 10.5 12 6.3l4.2 4.2", "M5.5 19.5h13"),
        soft = listOf("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z"),
    )
    val home = WuIcon(
        listOf("M4 11 12 4.2l8 6.8V19a1 1 0 0 1-1 1h-4.2v-5.5H9.2V20H5a1 1 0 0 1-1-1z"),
        soft = listOf("M4 11 12 4.2l8 6.8V19a1 1 0 0 1-1 1h-4.2v-5.5H9.2V20H5a1 1 0 0 1-1-1z"),
    )
    val sparkle = WuIcon(
        listOf("M11 3.5l1.8 4.7 4.7 1.8-4.7 1.8L11 16.5l-1.8-4.7L4.5 10l4.7-1.8z", "M18 14.5l.8 1.9 1.9.8-1.9.8L18 20l-.8-1.9-1.9-.8 1.9-.8z"),
        soft = listOf("M11 3.5l1.8 4.7 4.7 1.8-4.7 1.8L11 16.5l-1.8-4.7L4.5 10l4.7-1.8z"),
    )
    val hidden = WuIcon(
        listOf("M3 12s3.4-6 9-6 9 6 9 6-3.4 6-9 6-9-6-9-6z", "M12 14.6a2.6 2.6 0 1 0 0-5.2 2.6 2.6 0 0 0 0 5.2z", "M4.5 4.5l15 15"),
        soft = listOf("M3 12s3.4-6 9-6 9 6 9 6-3.4 6-9 6-9-6-9-6z"),
    )
    val bubble = WuIcon(
        listOf("M6 4.5h12a2.5 2.5 0 0 1 2.5 2.5v7a2.5 2.5 0 0 1-2.5 2.5h-7.5L5.5 20v-3.5h.5A2.5 2.5 0 0 1 3.5 14V7A2.5 2.5 0 0 1 6 4.5z"),
        soft = listOf("M6 4.5h12a2.5 2.5 0 0 1 2.5 2.5v7a2.5 2.5 0 0 1-2.5 2.5h-7.5L5.5 20v-3.5h.5A2.5 2.5 0 0 1 3.5 14V7A2.5 2.5 0 0 1 6 4.5z"),
        dots = listOf(8.5f to 10.5f, 12f to 10.5f, 15.5f to 10.5f),
    )
    val alarm = WuIcon(
        listOf("M12 20.5a7.5 7.5 0 1 0 0-15 7.5 7.5 0 0 0 0 15z", "M12 9.5V13l2.3 1.4", "M4.5 5.5 7 3.5", "M19.5 5.5 17 3.5"),
        soft = listOf("M12 20.5a7.5 7.5 0 1 0 0-15 7.5 7.5 0 0 0 0 15z"),
    )
    val heart = WuIcon(
        listOf("M12 20s-7.5-4.6-7.5-10.4A4.1 4.1 0 0 1 12 7.2a4.1 4.1 0 0 1 7.5 2.4C19.5 15.4 12 20 12 20z"),
        soft = listOf("M12 20s-7.5-4.6-7.5-10.4A4.1 4.1 0 0 1 12 7.2a4.1 4.1 0 0 1 7.5 2.4C19.5 15.4 12 20 12 20z"),
    )
    val box = WuIcon(
        listOf("M4 8 12 4l8 4v8.5L12 20.5 4 16.5z", "M4 8l8 4 8-4", "M12 12v8.5"),
        soft = listOf("M4 8 12 4l8 4-8 4z"),
    )
    val shield = WuIcon(
        listOf("M12 3.2 19 6v5.2c0 4.4-3 8-7 9.6-4-1.6-7-5.2-7-9.6V6z", "M9 12l2 2 4-4.2"),
        soft = listOf("M12 3.2 19 6v5.2c0 4.4-3 8-7 9.6-4-1.6-7-5.2-7-9.6V6z"),
    )
    // Téléphone et Messages.
    val mail = WuIcon(
        listOf("M4 6.5h16a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-9a1 1 0 0 1 1-1z", "M3.5 7.5 12 13l8.5-5.5"),
        soft = listOf("M4 6.5h16a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-9a1 1 0 0 1 1-1z"),
    )
    val camera = WuIcon(
        listOf("M4 8.5h3l1.3-2h7.4l1.3 2H20a1 1 0 0 1 1 1V18a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9.5a1 1 0 0 1 1-1z", "M12 16.5a3 3 0 1 0 0-6 3 3 0 0 0 0 6z"),
        soft = listOf("M4 8.5h3l1.3-2h7.4l1.3 2H20a1 1 0 0 1 1 1V18a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9.5a1 1 0 0 1 1-1z"),
    )

    // The emoji families' tabs (the keyboard).
    val smile = WuIcon(
        listOf("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M8.5 14.2c.9 1.2 2.1 1.8 3.5 1.8s2.6-.6 3.5-1.8"),
        soft = listOf("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z"),
        dots = listOf(9f to 10f, 15f to 10f),
    )
    val hand = WuIcon(
        listOf(
            "M8 13.5V7a1.3 1.3 0 0 1 2.6 0v4.5", "M10.6 11V5.3a1.3 1.3 0 0 1 2.6 0V11", "M13.2 11V6.3a1.3 1.3 0 0 1 2.6 0V12",
            "M15.8 12V9.3a1.3 1.3 0 0 1 2.6 0v5.2c0 3.6-2.6 6.5-6.2 6.5-2.3 0-3.7-1-4.9-2.7L4.6 15a1.4 1.4 0 0 1 2.2-1.7L8 14.6",
        ),
    )
    val apple = WuIcon(
        listOf("M12 8c-1.5-1-5.5-1.2-6.5 2.5-.8 3.2 1.2 7.6 3.6 9.6 1 .8 2 .4 2.9 0 .9.4 1.9.8 2.9 0 2.4-2 4.4-6.4 3.6-9.6-1-3.7-5-3.5-6.5-2.5z", "M12 8c0-1.8.8-3.3 2.4-4.2"),
        soft = listOf("M12 8c-1.5-1-5.5-1.2-6.5 2.5-.8 3.2 1.2 7.6 3.6 9.6 1 .8 2 .4 2.9 0 .9.4 1.9.8 2.9 0 2.4-2 4.4-6.4 3.6-9.6-1-3.7-5-3.5-6.5-2.5z"),
    )
    val car = WuIcon(
        listOf("M4 16.5v-3.2l1.8-4.6A2 2 0 0 1 7.7 7.5h8.6a2 2 0 0 1 1.9 1.2l1.8 4.6v3.2a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1z", "M4.5 13h15", "M7 17.5v1.8", "M17 17.5v1.8"),
        soft = listOf("M4 16.5v-3.2l1.8-4.6A2 2 0 0 1 7.7 7.5h8.6a2 2 0 0 1 1.9 1.2l1.8 4.6v3.2a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1z"),
        dots = listOf(7.5f to 15.2f, 16.5f to 15.2f),
    )
    val ball = WuIcon(
        listOf("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M3 12h18", "M12 3v18", "M5.8 5.5a9 9 0 0 1 0 13", "M18.2 5.5a9 9 0 0 0 0 13"),
        soft = listOf("M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z"),
    )
    val bulb = WuIcon(
        listOf("M12 3.5a6 6 0 0 0-3.6 10.8c.4.3.6.8.6 1.3V17h6v-1.4c0-.5.2-1 .6-1.3A6 6 0 0 0 12 3.5z", "M10 20h4"),
        soft = listOf("M12 3.5a6 6 0 0 0-3.6 10.8c.4.3.6.8.6 1.3V17h6v-1.4c0-.5.2-1 .6-1.3A6 6 0 0 0 12 3.5z"),
    )
    val hash = WuIcon(listOf("M10 4 8.5 20", "M15.5 4 14 20", "M5 9h15", "M4 15h15"))
    val flag = WuIcon(
        listOf("M5.5 21V4", "M5.5 4.8c2-1.2 4-1.2 6 0s4 1.2 6 0v8.4c-2 1.2-4 1.2-6 0s-4-1.2-6 0"),
        soft = listOf("M5.5 4.8c2-1.2 4-1.2 6 0s4 1.2 6 0v8.4c-2 1.2-4 1.2-6 0s-4-1.2-6 0z"),
    )
    val calendar = WuIcon(
        listOf("M6 5h12a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z", "M4 10h16", "M8.5 3v4", "M15.5 3v4"),
        soft = listOf("M6 5h12a2 2 0 0 1 2 2v3H4V7a2 2 0 0 1 2-2z"),
        dots = listOf(8.5f to 14f, 12f to 14f, 15.5f to 14f),
    )
}

/** The icon alone, [size] wide, in [line] with a soft [fill] under it, [grow] times its size. */
@Composable
fun WuIconImage(icon: WuIcon, size: Dp, line: Color, fill: Color, grow: () -> Float = { 1f }) {
    Canvas(Modifier.size(size)) {
        val k = this.size.minDimension / 24f
        val g = grow()
        scale(g, g, pivot = center) {
            scale(k, k, pivot = Offset.Zero) {
                for (p in icon.soft) drawPath(p, fill, style = Fill)
                for (p in icon.lines) drawPath(p, line, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                for ((x, y) in icon.dots) drawCircle(line, radius = 1.15f, center = Offset(x, y))
            }
        }
    }
}

/**
 * The icon in its rounded tile (soft lines on a lightly tinted tile), as in the menus (40 dp).
 * Every 20 s it breathes once (a little bigger, a little more colour, 1.4 s), the tiles of the
 * screen one after the other from top to bottom. Not in battery saving, nor with animations off.
 */
@Composable
fun IconTile(icon: WuIcon, tile: Dp = 40.dp) {
    val context = LocalContext.current
    val screen = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val breath = remember { Animatable(0f) }
    var top by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        if (!mayBreathe(context)) return@LaunchedEffect
        while (true) {
            // The same 20 s beat for every tile; the lower on screen, the later (up to 0.6 s).
            val after = (top / screen).coerceIn(0f, 1f) * WAVE_SPREAD_MS
            delay(BREATH_EVERY_MS - SystemClock.uptimeMillis() % BREATH_EVERY_MS + after.toLong())
            breath.snapTo(0f)
            breath.animateTo(1f, tween(BREATH_MS, easing = LinearEasing))
            breath.snapTo(0f)
        }
    }
    val bump = sin(PI * breath.value).toFloat() // 0 → 1 → 0
    val bg = Brush.linearGradient(listOf(Wu.teal.copy(alpha = 0.16f), Wu.cyan.copy(alpha = 0.10f)))
    Box(
        Modifier.size(tile).onGloballyPositioned { top = it.positionInWindow().y }.clip(RoundedCornerShape(tile * 0.3f)).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        WuIconImage(icon, tile * 0.6f, Wu.teal, Wu.cyan.copy(alpha = 0.22f + 0.28f * bump)) {
            1f + 0.10f * (1 - cos(PI * sin(PI * breath.value)).toFloat()) / 2
        }
    }
}

private const val BREATH_EVERY_MS = 20_000L
private const val BREATH_MS = 1400
private const val WAVE_SPREAD_MS = 600f

/** Animations on in Android, and no battery saving. */
private fun mayBreathe(context: Context): Boolean {
    val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    val saving = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    return scale > 0f && !saving
}
