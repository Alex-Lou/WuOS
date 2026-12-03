package app.wuos.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.wuos.home.Prefs.ClockScene
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Paint
import kotlin.math.sqrt

/**
 * The living clocks: new ways of seeing the time, neither digits alone nor
 * a dial. Spirale du jour, Planète, Sablier, Verre 3D, Nuée, Horizon, Tubes.
 * Each draws from the time ([millis], about 30 times a second while the
 * home is on screen) and from the phone's tilt (a small depth, as through
 * a window). Every one keeps the exact time readable.
 */
@Composable
fun ClockScene(scene: ClockScene, millis: State<Long>, tilt: State<Offset>, h24: Boolean, modifier: Modifier, still: Boolean = false) {
    val measurer = rememberTextMeasurer()
    val family = Fonts.digits
    val colors = SceneColors(Wu.teal, Wu.cyan, Wu.text, Wu.text2, Wu.bg)
    // Only what changes once a minute recomposes; the rest is redrawn.
    val label by remember(h24) { derivedStateOf { timeOf(millis.value, h24) } }
    when (scene) {
        ClockScene.TUBES -> Tubes(label, millis, tilt, colors, measurer, modifier)
        ClockScene.SWARM -> Swarm(label, millis, colors, measurer, modifier, still)
        else -> Canvas(modifier) {
            val time = SceneTime.of(millis.value, label)
            val t = tilt.value
            when (scene) {
                ClockScene.SPIRAL -> spiral(time, t, colors, measurer, family)
                ClockScene.PLANET -> planet(time, t, colors, measurer, family)
                ClockScene.HOURGLASS -> hourglass(time, t, colors, measurer, family)
                ClockScene.GLASS3D -> glass3d(time, t, colors, measurer, family)
                else -> horizon(time, t, colors, measurer, family)
            }
        }
    }
}

/**
 * Fades what is drawn to nothing over [edge] at each side, so a scene melts
 * into the home's background instead of ending on a hard frame.
 */
fun Modifier.meltEdges(edge: Dp = 28.dp): Modifier = drawWithContent {
    fun fade(length: Float): Array<Pair<Float, Color>> {
        val e = (edge.toPx() / length).coerceIn(0f, 0.5f)
        return arrayOf(0f to Color.Transparent, e to Color.Black, 1f - e to Color.Black, 1f to Color.Transparent)
    }
    // A layer of its own: the masks below take away only the scene, not the home behind it.
    val canvas = drawContext.canvas
    canvas.saveLayer(Rect(Offset.Zero, size), Paint())
    drawContent()
    drawRect(Brush.horizontalGradient(*fade(size.width)), blendMode = BlendMode.DstIn)
    drawRect(Brush.verticalGradient(*fade(size.height)), blendMode = BlendMode.DstIn)
    canvas.restore()
}

/** The tilt of the phone, about −1…1 on each side, from where it rests (zero when off or away). */
@Composable
fun rememberTilt(enabled: Boolean): State<Offset> {
    val tilt = remember { mutableStateOf(Offset.Zero) }
    val context = LocalContext.current
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val on = enabled && state.isAtLeast(Lifecycle.State.RESUMED)
    DisposableEffect(on) {
        val sensors = context.getSystemService(SensorManager::class.java)
        val sensor = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (!on || sensors == null || sensor == null) {
            tilt.value = Offset.Zero
            return@DisposableEffect onDispose { }
        }
        var rest: FloatArray? = null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val gx = e.values[0] / SensorManager.GRAVITY_EARTH
                val gy = e.values[1] / SensorManager.GRAVITY_EARTH
                // The resting position follows slowly: only a change of tilt moves the scene.
                val r = rest ?: floatArrayOf(gx, gy).also { rest = it }
                r[0] += (gx - r[0]) * 0.01f
                r[1] += (gy - r[1]) * 0.01f
                val x = ((r[0] - gx) * 2.5f).coerceIn(-1f, 1f)
                val y = ((gy - r[1]) * 2.5f).coerceIn(-1f, 1f)
                val old = tilt.value
                tilt.value = Offset(old.x + (x - old.x) * 0.2f, old.y + (y - old.y) * 0.2f)
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sensors.unregisterListener(listener) }
    }
    return tilt
}

/** A scene's colours: the theme's. */
class SceneColors(val accent: Color, val accent2: Color, val text: Color, val text2: Color, val bg: Color)

/** The time, cut for drawing: [hour24] 0…24, [min] 0…60 and [sec] 0…60 with their fractions, [t] a slow time in seconds. */
class SceneTime(val hour24: Float, val min: Float, val sec: Float, val t: Float, val label: String) {
    companion object {
        private val cal = Calendar.getInstance()
        fun of(millis: Long, label: String): SceneTime {
            cal.timeInMillis = millis
            val sec = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
            val min = cal.get(Calendar.MINUTE) + sec / 60f
            val hour = cal.get(Calendar.HOUR_OF_DAY) + min / 60f
            return SceneTime(hour, min, sec, (millis % 3_600_000L) / 1000f, label)
        }
    }
}

private fun DrawScope.label(measurer: TextMeasurer, text: String, family: androidx.compose.ui.text.font.FontFamily, size: Float, color: Color, weight: FontWeight = FontWeight.Medium): TextLayoutResult =
    measurer.measure(text, TextStyle(color = color, fontFamily = family, fontWeight = weight, fontSize = size.toSp()))

private fun rand(x: Float): Float { val v = sin(x) * 43758.547f; return v - floor(v) }

private fun ease(p: Float): Float { val x = p.coerceIn(0f, 1f); return x * x * (3 - 2 * x) }

/** Faint stars that twinkle, a little apart with the tilt (they are far). */
private fun DrawScope.stars(count: Int, t: Float, tilt: Offset, alpha: Float, seed: Float = 0f) {
    if (alpha <= 0.01f) return
    for (i in 0 until count) {
        val x = rand(i * 12.9898f + seed) * size.width - tilt.x * 3.dp.toPx()
        val y = rand(i * 78.233f + seed) * size.height - tilt.y * 3.dp.toPx()
        val tw = 0.45f + 0.4f * sin(t * (0.5f + (i % 5) * 0.23f) + i)
        drawCircle(Color.White.copy(alpha = (tw * alpha).coerceIn(0f, 1f)), (0.5f + (i % 3) * 0.35f).dp.toPx(), Offset(x, y))
    }
}

// ================================================================ Spirale du jour

/**
 * The day as a ribbon of light wound in a spiral: one turn is one hour,
 * going up. A bright pearl is now; the past fades below, the next hour is
 * faint above. Its place round the turn is the minutes, its floor the hour.
 */
private fun DrawScope.spiral(time: SceneTime, tilt: Offset, c: SceneColors, measurer: TextMeasurer, family: androidx.compose.ui.text.font.FontFamily) {
    val w = size.width
    val h = size.height
    val radius = min(w * 0.3f, h * 0.42f)
    val floor = h * 0.15f
    val yaw = 0.35f * sin(time.t * 0.08f) + tilt.x * 0.5f
    val pitch = 0.42f + tilt.y * 0.25f
    val origin = Offset(w * 0.42f, h * 0.5f)
    val depth = radius * 4f

    fun project(hours: Float): Triple<Offset, Float, Float> {
        // Minute 0 at the back, going round clockwise seen from above.
        val a = ((hours % 1f) * 2f * PI.toFloat()) - PI.toFloat() / 2
        val x0 = radius * cos(a)
        val z0 = radius * sin(a)
        val y0 = (hours - time.hour24) * floor
        val x1 = x0 * cos(yaw) - z0 * sin(yaw)
        val z1 = x0 * sin(yaw) + z0 * cos(yaw)
        val y2 = y0 * cos(pitch) - z1 * sin(pitch)
        val z2 = y0 * sin(pitch) + z1 * cos(pitch)
        val f = depth / (depth + z2)
        return Triple(Offset(origin.x + x1 * f, origin.y - y2 * f), z2, f)
    }

    // A faint axis of light through the middle.
    drawLine(Brush.verticalGradient(listOf(Color.Transparent, c.text.copy(alpha = 0.12f), Color.Transparent), 0f, h), Offset(origin.x, 0f), Offset(origin.x, h), 1.dp.toPx())

    val steps = 360
    val from = time.hour24 - 3f
    val to = time.hour24 + 1f
    var prev = project(from)
    for (k in 1..steps) {
        val hours = from + (to - from) * k / steps
        val cur = project(hours)
        val past = hours <= time.hour24
        val age = (time.hour24 - hours) / 3f
        val back = ((cur.second / radius) * 0.5f + 0.5f).coerceIn(0f, 1f) // 1 at the back
        val alpha = if (past) (1f - age).pow(1.4f) * (0.95f - 0.55f * back) else 0.14f * (1f - back * 0.5f)
        val color = if (past) lerp(c.accent2, c.accent, 1f - age) else c.text
        drawLine(color.copy(alpha = alpha.coerceIn(0f, 1f)), prev.first, cur.first, strokeWidth = (if (past) 3.2f else 1.4f).dp.toPx() * cur.third, cap = StrokeCap.Round)
        prev = cur
    }
    // The hours: a small mark and their number where each turn begins.
    var hour = floor(from) + 1
    while (hour <= to) {
        val (p, _, f) = project(hour)
        drawCircle(c.text.copy(alpha = 0.7f), 2.dp.toPx() * f, p)
        val n = (hour.toInt() % 24).toString().padStart(2, '0')
        val layout = label(measurer, "${n}h", family, h * 0.075f * f, c.text2)
        drawText(layout, topLeft = Offset(p.x - layout.size.width - 6.dp.toPx(), p.y - layout.size.height / 2f))
        hour += 1
    }
    // Now: the pearl, and the time beside it.
    val (now, _, f) = project(time.hour24)
    drawCircle(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.6f), Color.Transparent), now, 22.dp.toPx() * f), 22.dp.toPx() * f, now)
    drawCircle(Color.White, 4.dp.toPx() * f, now)
    val layout = label(measurer, time.label, family, h * 0.16f, c.text, FontWeight.SemiBold)
    drawText(layout, topLeft = Offset(min(w - layout.size.width.toFloat(), now.x + 14.dp.toPx()), now.y - layout.size.height * 1.1f))
}

// ================================================================ Planète jour/nuit

/**
 * A small globe lit by the sun: the line between day and night turns with
 * the hour (noon: lit in full, facing us; midnight: dark, a thin lit rim).
 * A dot marks home; the moon goes round; the time below.
 */
private fun DrawScope.planet(time: SceneTime, tilt: Offset, c: SceneColors, measurer: TextMeasurer, family: androidx.compose.ui.text.font.FontFamily) {
    val w = size.width
    val h = size.height
    stars(36, time.t, tilt, 0.8f)
    val r = min(w, h) * 0.33f
    val centre = Offset(w * 0.5f + tilt.x * 6.dp.toPx(), h * 0.43f + tilt.y * 6.dp.toPx())
    val a = (time.hour24 - 12f) / 24f * 2f * PI.toFloat()
    val lx = sin(a)
    val lz = cos(a)
    val day = lerp(c.accent2, c.text, 0.35f)
    val night = lerp(c.bg, Color(0xFF0B1630), 0.6f)

    // The moon, opposite the sun: behind the globe or in front of it.
    val m = a + PI.toFloat() + 0.35f
    val moon = Offset(centre.x + r * 1.55f * sin(m), centre.y - r * 0.32f * cos(m) - r * 0.1f)
    val moonFront = cos(m) > 0
    fun drawMoon() {
        val mr = r * 0.16f * (if (moonFront) 1.05f else 0.9f)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.25f), Color.Transparent), moon, mr * 3), mr * 3, moon)
        drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFB8B4C8)), Offset(moon.x + lx * mr * 0.5f, moon.y - mr * 0.3f), mr * 1.6f), mr, moon)
    }
    if (!moonFront) drawMoon()

    // The air: a glow on the lit side.
    drawCircle(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.35f), Color.Transparent), Offset(centre.x + lx * r * 0.3f, centre.y), r * 1.35f), r * 1.35f, Offset(centre.x + lx * r * 0.3f, centre.y))
    // Night: the whole globe, with the lights of towns.
    drawCircle(Brush.radialGradient(listOf(night.copy(alpha = 1f), Color.Black), Offset(centre.x - r * 0.3f, centre.y - r * 0.3f), r * 1.4f), r, centre)
    for (i in 0 until 30) {
        val u = rand(i * 3.17f) * 2 - 1
        val v = rand(i * 9.71f) * 1.6f - 0.8f
        if (u * u + v * v < 0.85f) drawCircle(Color(0xFFFFD28A).copy(alpha = 0.55f), 0.9.dp.toPx(), Offset(centre.x + u * r, centre.y + v * r))
    }
    // Day: as the phases of the moon, a half disc on the sun's side with an ellipse added or taken away.
    val disc = Rect(centre.x - r, centre.y - r, centre.x + r, centre.y + r)
    val half = Path().apply {
        if (lx >= 0) arcTo(disc, -90f, 180f, true) else arcTo(disc, 90f, 180f, true)
        close()
    }
    val ellipse = Path().apply { addOval(Rect(centre.x - r * abs(lz), centre.y - r, centre.x + r * abs(lz), centre.y + r)) }
    val lit = if (abs(lx) < 0.02f) (if (lz > 0) Path().apply { addOval(disc) } else Path())
    else Path.combine(if (lz >= 0) PathOperation.Union else PathOperation.Difference, half, ellipse)
    val sunSpot = Offset(centre.x + lx * r * 0.55f, centre.y - r * 0.25f)
    drawPath(lit, Brush.radialGradient(listOf(Color.White, day, lerp(day, c.accent, 0.5f)), sunSpot, r * 1.5f))
    // Lines of latitude and longitude, very faint: the globe's roundness.
    clipPath(Path().apply { addOval(disc) }) {
        for (lat in listOf(-0.5f, 0f, 0.5f)) {
            val y = centre.y + lat * r
            val rx = r * sqrt(1 - lat * lat)
            drawOval(Color.White.copy(alpha = 0.12f), Offset(centre.x - rx, y - rx * 0.18f), Size(rx * 2, rx * 0.36f), style = Stroke(0.7.dp.toPx()))
        }
        for (k in 0 until 4) {
            val phi = (k * 45f + time.t * 1.5f) * PI.toFloat() / 180f
            val rx = r * abs(sin(phi))
            drawOval(Color.White.copy(alpha = 0.08f), Offset(centre.x - rx, centre.y - r), Size(rx * 2, r * 2), style = Stroke(0.7.dp.toPx()))
        }
    }
    // Home: a soft beating dot.
    val home = Offset(centre.x - r * 0.12f, centre.y - r * 0.42f)
    val beat = 0.5f + 0.5f * sin(time.t * 2.4f)
    drawCircle(c.accent.copy(alpha = 0.35f * beat), (5 + 5 * beat).dp.toPx(), home)
    drawCircle(Color.White, 2.2.dp.toPx(), home)
    if (moonFront) drawMoon()

    val layout = label(measurer, time.label, family, h * 0.13f, c.text, FontWeight.SemiBold)
    drawText(layout, topLeft = Offset(w / 2 - layout.size.width / 2f, centre.y + r + 6.dp.toPx()))
}

// ================================================================ Sablier de lumière

/** Half the width of a bulb at [v] (0 at its wide end, 1 at the neck). */
private fun bulb(v: Float, wide: Float, neck: Float) = neck + (wide - neck) * sqrt(max(0f, 1 - v.pow(2.2f)))

/**
 * An hourglass of glass where grains of light run: above, what is left of
 * the hour; below, the minutes gone. It turns over softly on the hour.
 */
private fun DrawScope.hourglass(time: SceneTime, tilt: Offset, c: SceneColors, measurer: TextMeasurer, family: androidx.compose.ui.text.font.FontFamily) {
    val w = size.width
    val h = size.height
    val gh = h * 0.86f
    val wide = gh * 0.26f
    val neck = gh * 0.025f
    val cx = min(w * 0.3f, gh * 0.42f) + tilt.x * 3.dp.toPx()
    val cy = h / 2
    val top = cy - gh / 2 + gh * 0.05f
    val bottom = cy + gh / 2 - gh * 0.05f
    val half = (bottom - top) / 2

    fun side(upper: Boolean): Path = Path().apply {
        val n = 24
        for (k in 0..n) {
            val v = k / n.toFloat()
            val y = if (upper) top + v * half else bottom - v * half
            val x = cx - bulb(v, wide, neck)
            if (k == 0) moveTo(x, y) else lineTo(x, y)
        }
        for (k in n downTo 0) {
            val v = k / n.toFloat()
            val y = if (upper) top + v * half else bottom - v * half
            lineTo(cx + bulb(v, wide, neck), y)
        }
        close()
    }
    val upper = side(true)
    val lower = side(false)
    val left = 1f - time.min / 60f
    val sand = Brush.verticalGradient(listOf(Color.White, c.accent2, c.accent), top, bottom)
    // On the hour: the glass turns over (the full lower bulb becomes the upper one).
    val secOfHour = (time.min * 60f)
    val turn = if (secOfHour < 1.4f) 180f * (1f - ease(secOfHour / 1.4f)) else 0f

    rotate(turn, Offset(cx, cy)) {
        // Light of the sand inside, glowing through the glass.
        drawCircle(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.22f), Color.Transparent), Offset(cx, cy), gh * 0.5f), gh * 0.5f, Offset(cx, cy))
        // The sand above, against the neck, its top dipping a little in the middle.
        clipPath(upper) {
            val level = top + half * (1f - left * 0.9f)
            val path = Path().apply {
                moveTo(cx - wide * 1.2f, level)
                quadraticBezierTo(cx, level + half * 0.08f * left, cx + wide * 1.2f, level)
                lineTo(cx + wide * 1.2f, cy)
                lineTo(cx - wide * 1.2f, cy)
                close()
            }
            if (left > 0.01f) drawPath(path, sand)
        }
        // The sand below: a mound growing with the minutes.
        clipPath(lower) {
            val done = 1f - left
            val level = bottom - half * done * 0.85f
            val path = Path().apply {
                moveTo(cx - wide * 1.2f, bottom)
                lineTo(cx - wide * 1.2f, level + half * 0.06f)
                quadraticBezierTo(cx, level - half * 0.16f * done, cx + wide * 1.2f, level + half * 0.06f)
                lineTo(cx + wide * 1.2f, bottom)
                close()
            }
            if (done > 0.01f) drawPath(path, sand)
        }
        // The thread of grains falling through the neck.
        if (left > 0.005f && turn == 0f) {
            val fall = half * (1f - (1f - left) * 0.85f)
            drawLine(c.accent2.copy(alpha = 0.35f), Offset(cx, cy), Offset(cx, cy + fall), 1.dp.toPx())
            for (i in 0 until 12) {
                val p = (time.t * 1.4f + i / 12f) % 1f
                val y = cy + p * fall
                drawCircle(Color.White.copy(alpha = 0.85f - p * 0.4f), 1.2.dp.toPx(), Offset(cx + sin(i * 1.7f + time.t * 3) * 0.8.dp.toPx(), y))
            }
        }
        // The glass: fine outlines, a light down the left side of each bulb.
        for (b in listOf(upper, lower)) {
            drawPath(b, c.text.copy(alpha = 0.06f))
            drawPath(b, Brush.horizontalGradient(listOf(c.text.copy(alpha = 0.7f), c.text.copy(alpha = 0.2f), c.text.copy(alpha = 0.55f)), cx - wide, cx + wide), style = Stroke(1.1.dp.toPx()))
        }
        drawLine(Color.White.copy(alpha = 0.35f), Offset(cx - wide * 0.7f, top + half * 0.15f), Offset(cx - wide * 0.5f, top + half * 0.55f), 2.dp.toPx(), cap = StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.25f), Offset(cx - wide * 0.5f, bottom - half * 0.55f), Offset(cx - wide * 0.7f, bottom - half * 0.15f), 2.dp.toPx(), cap = StrokeCap.Round)
        // The two plates and the pillars.
        for (y in listOf(top - gh * 0.04f, bottom)) {
            drawRoundRect(Brush.horizontalGradient(listOf(c.accent.copy(alpha = 0.5f), c.accent2.copy(alpha = 0.8f), c.accent.copy(alpha = 0.5f)), cx - wide * 1.2f, cx + wide * 1.2f), Offset(cx - wide * 1.2f, y), Size(wide * 2.4f, gh * 0.04f), CornerRadius(gh * 0.02f))
        }
        for (x in listOf(cx - wide * 1.1f, cx + wide * 1.1f)) drawLine(c.text.copy(alpha = 0.35f), Offset(x, top), Offset(x, bottom), 1.2.dp.toPx())
    }
    // The time, beside: the hour large and thin, the minutes after it.
    val (hh, mm) = time.label.split(":")
    val big = label(measurer, hh, family, h * 0.36f, c.text, FontWeight.Light)
    val small = label(measurer, ":$mm", family, h * 0.18f, c.accent, FontWeight.Medium)
    val x = cx + wide * 1.5f + 10.dp.toPx()
    drawText(big, topLeft = Offset(x, cy - big.size.height / 2f))
    drawText(small, topLeft = Offset(x + big.size.width + 2.dp.toPx(), cy + big.size.height * 0.5f - small.size.height * 1.05f))
}

// ================================================================ Verre 3D

/**
 * The time in thick glass digits, in relief: their sides go into the
 * depth, the light glides across their face; tilting the phone turns them.
 */
private fun DrawScope.glass3d(time: SceneTime, tilt: Offset, c: SceneColors, measurer: TextMeasurer, family: androidx.compose.ui.text.font.FontFamily) {
    val w = size.width
    val h = size.height
    var layout = label(measurer, time.label, family, h * 0.62f, c.text, FontWeight.Black)
    if (layout.size.width > w * 0.92f) layout = label(measurer, time.label, family, h * 0.62f * w * 0.92f / layout.size.width, c.text, FontWeight.Black)
    val at = Offset((w - layout.size.width) / 2f - tilt.x * 4.dp.toPx(), (h - layout.size.height) / 2f - tilt.y * 4.dp.toPx() - h * 0.04f)
    val depth = 12.dp.toPx()
    val dir = Offset(0.45f + tilt.x * 0.7f, 0.55f + tilt.y * 0.7f)
    // A soft shadow on the ground.
    drawOval(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent), Offset(w / 2, at.y + layout.size.height * 0.95f), layout.size.width * 0.55f), Offset(w / 2 - layout.size.width * 0.55f, at.y + layout.size.height * 0.85f), Size(layout.size.width * 1.1f, layout.size.height * 0.22f))
    // The sides: the same digits, again and again into the depth, darker as they go.
    val layers = 14
    for (k in layers downTo 1) {
        val f = k / layers.toFloat()
        drawText(layout, color = lerp(c.accent, Color.Black, 0.25f + 0.45f * f).copy(alpha = 0.95f), topLeft = at + dir * (depth * f))
    }
    // The face: glass lit from above, the main colours inside.
    drawText(layout, brush = Brush.verticalGradient(listOf(Color.White, lerp(c.text, c.accent2, 0.35f), c.accent), at.y, at.y + layout.size.height), topLeft = at)
    // A glint gliding over the face (with the tilt, and slowly by itself).
    val band = (0.5f + tilt.x * 0.6f + 0.25f * sin(time.t * 0.3f)) * w
    drawText(
        layout,
        brush = Brush.linearGradient(
            listOf(Color.Transparent, Color.White.copy(alpha = 0.75f), Color.Transparent),
            Offset(band - w * 0.12f, at.y), Offset(band + w * 0.02f, at.y + layout.size.height),
        ),
        topLeft = at,
    )
}

// ================================================================ Horizon vivant

/** The sky's colours through the day: (hour, top, bottom). */
private val SKY = listOf(
    Triple(0f, Color(0xFF070B1E), Color(0xFF1A1838)),
    Triple(5f, Color(0xFF0B1030), Color(0xFF2A2350)),
    Triple(6.5f, Color(0xFF3B3A78), Color(0xFFF59A8B)),
    Triple(8f, Color(0xFF6FA8E8), Color(0xFFFFD9B0)),
    Triple(12f, Color(0xFF4F9BEA), Color(0xFFBFE3FF)),
    Triple(17f, Color(0xFF5C8FD8), Color(0xFFFFE0B8)),
    Triple(19f, Color(0xFF5B4A9A), Color(0xFFFF8A6B)),
    Triple(20.5f, Color(0xFF231C4C), Color(0xFF7A3E6C)),
    Triple(22f, Color(0xFF0B0F2A), Color(0xFF221D44)),
    Triple(24f, Color(0xFF070B1E), Color(0xFF1A1838)),
)

private fun skyAt(hour: Float): Pair<Color, Color> {
    val i = SKY.indexOfLast { it.first <= hour }.coerceIn(0, SKY.size - 2)
    val a = SKY[i]
    val b = SKY[i + 1]
    val f = ((hour - a.first) / (b.first - a.first)).coerceIn(0f, 1f)
    return lerp(a.second, b.second, f) to lerp(a.third, b.third, f)
}

/**
 * A little sky that follows the real hour: dawn, day, dusk, starry night,
 * the sun or the moon on their way. The minutes: a fine wave of light
 * running along the sea, from the left edge (0) to the right (60).
 */
private fun DrawScope.horizon(time: SceneTime, tilt: Offset, c: SceneColors, measurer: TextMeasurer, family: androidx.compose.ui.text.font.FontFamily) {
    val w = size.width
    val h = size.height
    val shape = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, w, h, CornerRadius(22.dp.toPx()))) }
    clipPath(shape) {
        val (skyTop, skyLow) = skyAt(time.hour24)
        val sea = h * 0.66f
        drawRect(Brush.verticalGradient(listOf(skyTop, skyLow), 0f, sea))
        val nightness = when {
            time.hour24 < 5.5f || time.hour24 > 21f -> 1f
            time.hour24 < 7f -> 1f - (time.hour24 - 5.5f) / 1.5f
            time.hour24 > 19.5f -> (time.hour24 - 19.5f) / 1.5f
            else -> 0f
        }
        stars(40, time.t, tilt, nightness * 0.9f, seed = 3f)
        // The sun by day, the moon by night, on their arc.
        val dayP = (time.hour24 - 6.5f) / 14f
        val nightP = ((time.hour24 - 20.5f + 24f) % 24f) / 10f
        val sunUp = dayP in -0.05f..1.05f
        val p = if (sunUp) dayP else nightP
        val body = Offset(w * (0.08f + 0.84f * p) - tilt.x * 4.dp.toPx(), sea - sin(p.coerceIn(0f, 1f) * PI.toFloat()) * sea * 0.75f + h * 0.04f)
        if (sunUp) {
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF2C8).copy(alpha = 0.7f), Color(0xFFFFB46A).copy(alpha = 0.25f), Color.Transparent), body, h * 0.42f), h * 0.42f, body)
            drawCircle(Color(0xFFFFF6DC), h * 0.07f, body)
        } else {
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.3f), Color.Transparent), body, h * 0.22f), h * 0.22f, body)
            drawCircle(Color(0xFFF1EEFF), h * 0.055f, body)
            drawCircle(skyTop.copy(alpha = 0.9f), h * 0.05f, body + Offset(h * 0.025f, -h * 0.012f))
        }
        // Hills, far to near (they move apart a little with the tilt).
        for (layer in 0 until 3) {
            val base = sea - h * (0.16f - layer * 0.045f)
            val shade = lerp(skyLow, Color(0xFF141026), 0.45f + layer * 0.2f)
            val shift = -tilt.x * (2 + layer * 4).dp.toPx()
            val hill = Path().apply {
                moveTo(0f, sea)
                var x = 0f
                while (x <= w) {
                    val y = base - (sin((x + shift) / w * (3f + layer) + layer * 1.7f) * 0.5f + 0.5f) * h * (0.08f + 0.02f * layer)
                    lineTo(x, y)
                    x += w / 40f
                }
                lineTo(w, sea)
                close()
            }
            drawPath(hill, shade)
        }
        // The sea: the sky upside down, darker; the sun's reflection.
        drawRect(Brush.verticalGradient(listOf(lerp(skyLow, Color.Black, 0.35f), lerp(skyTop, Color.Black, 0.55f)), sea, h), Offset(0f, sea), Size(w, h - sea))
        for (k in 0 until 6) {
            val y = sea + (h - sea) * (k + 1) / 7f
            val len = w * 0.06f * (1 + k * 0.4f)
            drawLine(Color.White.copy(alpha = (if (sunUp) 0.35f else 0.18f) * (1 - k / 7f)), Offset(body.x - len, y), Offset(body.x + len, y), 1.dp.toPx())
        }
        // The minutes: a wave of light running along the sea.
        val end = w * time.min / 60f
        val wave = Path().apply {
            moveTo(0f, sea)
            var x = 0f
            while (x < end) {
                lineTo(x, sea + sin(x / (8.dp.toPx()) - time.t * 2.2f) * 1.6.dp.toPx())
                x += 3.dp.toPx()
            }
            lineTo(end, sea + sin(end / (8.dp.toPx()) - time.t * 2.2f) * 1.6.dp.toPx())
        }
        drawPath(wave, c.accent.copy(alpha = 0.35f), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
        drawPath(wave, Brush.horizontalGradient(listOf(c.accent.copy(alpha = 0.4f), Color.White), 0f, max(end, 1f)), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.8f), Color.Transparent), Offset(end, sea), 9.dp.toPx()), 9.dp.toPx(), Offset(end, sea))
        // The time, thin, in the sky.
        val layout = label(measurer, time.label, family, h * 0.2f, Color.White.copy(alpha = 0.95f), FontWeight.Light)
        drawText(layout, topLeft = Offset(14.dp.toPx(), 8.dp.toPx()))
    }
    drawPath(shape, Color.White.copy(alpha = 0.14f), style = Stroke(1.dp.toPx()))
}

// ================================================================ Nuée de particules

/** The particles of the swarm: where they are, how they move, and where they go. */
private class Flock(val count: Int) {
    val x = FloatArray(count)
    val y = FloatArray(count)
    val vx = FloatArray(count)
    val vy = FloatArray(count)
    var tx = FloatArray(count)
    var ty = FloatArray(count)
    var key = ""
    var last = 0L
    var placed = false
    var scatterUntil = 0L
    var scatterAt = Offset.Zero

    /** Where to go: points taken inside the drawn digits of [text]. */
    fun aim(scope: DrawScope, text: String, measurer: TextMeasurer, family: androidx.compose.ui.text.font.FontFamily) {
        val k = "$text ${scope.size}"
        if (k == key) return
        key = k
        val w = (scope.size.width / 3).toInt().coerceAtLeast(8)
        val h = (scope.size.height / 3).toInt().coerceAtLeast(8)
        var layout = measurer.measure(text, TextStyle(color = Color.White, fontFamily = family, fontWeight = FontWeight.Black, fontSize = with(scope) { (h * 0.78f).toSp() }))
        if (layout.size.width > w * 0.94f) layout = measurer.measure(text, TextStyle(color = Color.White, fontFamily = family, fontWeight = FontWeight.Black, fontSize = with(scope) { (h * 0.78f * w * 0.94f / layout.size.width).toSp() }))
        val image = ImageBitmap(w, h)
        CanvasDrawScope().draw(scope, scope.layoutDirection, androidx.compose.ui.graphics.Canvas(image), Size(w.toFloat(), h.toFloat())) {
            drawText(layout, topLeft = Offset((w - layout.size.width) / 2f, (h - layout.size.height) / 2f))
        }
        val pixels = IntArray(w * h)
        image.readPixels(pixels)
        val inside = ArrayList<Int>()
        for (i in pixels.indices) if ((pixels[i] ushr 24) > 140) inside.add(i)
        if (inside.isEmpty()) return
        val nx = FloatArray(count)
        val ny = FloatArray(count)
        for (p in 0 until count) {
            val i = inside[((rand(p * 1.618f + 0.5f) * inside.size).toInt()).coerceIn(0, inside.size - 1)]
            nx[p] = (i % w + rand(p * 7.1f)) * 3f
            ny[p] = (i / w + rand(p * 3.3f)) * 3f
        }
        tx = nx
        ty = ny
    }

    fun step(millis: Long, sec: Float, w: Float, h: Float, still: Boolean) {
        if (!placed || still) {
            for (p in 0 until count) { x[p] = tx[p]; y[p] = ty[p] }
            placed = true
            last = millis
            if (still) return
        }
        val dt = ((millis - last) / 1000f).coerceIn(0f, 0.05f)
        last = millis
        if (dt == 0f) return
        // Free round the minute's change (and when touched), gathered the rest of the time.
        val free = sec >= 57.5f || sec < 1.6f || millis < scatterUntil
        val cx = w / 2
        val cy = h / 2
        for (p in 0 until count) {
            var ax: Float
            var ay: Float
            if (free) {
                // A swirl round the middle, a breath of noise, a pull back so they stay in sight.
                val dx = x[p] - cx
                val dy = y[p] - cy
                val d = sqrt(dx * dx + dy * dy) + 1f
                ax = -dy / d * 260f - dx * 0.6f + sin(y[p] * 0.02f + millis * 0.0013f + p) * 120f
                ay = dx / d * 260f - dy * 0.9f + cos(x[p] * 0.02f + millis * 0.0011f + p) * 120f
                if (millis < scatterUntil) {
                    val sx = x[p] - scatterAt.x
                    val sy = y[p] - scatterAt.y
                    val s = sx * sx + sy * sy + 400f
                    ax += sx / s * 90000f
                    ay += sy / s * 90000f
                }
                ax -= vx[p] * 1.2f
                ay -= vy[p] * 1.2f
            } else {
                // A spring to its place, with a shimmer.
                ax = (tx[p] - x[p]) * 22f - vx[p] * 7.5f + sin(millis * 0.004f + p * 1.3f) * 30f
                ay = (ty[p] - y[p]) * 22f - vy[p] * 7.5f + cos(millis * 0.0037f + p * 0.7f) * 30f
            }
            vx[p] += ax * dt
            vy[p] += ay * dt
            x[p] += vx[p] * dt
            y[p] += vy[p] * dt
        }
    }
}

/**
 * Hundreds of particles of light, as a flight of birds: each minute they
 * scatter, swirl and gather again to write the new time. A touch scatters them.
 */
@Composable
private fun Swarm(label: String, millis: State<Long>, c: SceneColors, measurer: TextMeasurer, modifier: Modifier, still: Boolean) {
    val flock = remember { Flock(1000) }
    val family = Fonts.digits
    Canvas(
        modifier.pointerInput(Unit) {
            detectTapGestures { at ->
                flock.scatterAt = at
                flock.scatterUntil = System.currentTimeMillis() + 1300
            }
        },
    ) {
        val ms = millis.value
        flock.aim(this, label, measurer, family)
        val sec = ((ms / 1000) % 60).toFloat() + (ms % 1000) / 1000f
        flock.step(ms, sec, size.width, size.height, still)
        val groups = listOf(c.accent, c.accent2, Color.White)
        for ((g, color) in groups.withIndex()) {
            val points = ArrayList<Offset>(flock.count / 3 + 1)
            var p = g
            while (p < flock.count) { points.add(Offset(flock.x[p], flock.y[p])); p += 3 }
            drawPoints(points, PointMode.Points, color.copy(alpha = 0.18f), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
            drawPoints(points, PointMode.Points, color.copy(alpha = 0.95f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

// ================================================================ Tubes de liquide

/**
 * Four glass tubes, one per digit: the coloured liquid stands at the
 * digit's height (0 at the bottom, 9 at the top) and sloshes into place
 * when it changes. The digit is written under its tube.
 */
@Composable
private fun Tubes(label: String, millis: State<Long>, tilt: State<Offset>, c: SceneColors, measurer: TextMeasurer, modifier: Modifier) {
    val digits = label.filter { it.isDigit() }.padStart(4, '0').takeLast(4)
    val levels = List(4) { i -> remember { Animatable(digits[i].digitToInt().toFloat()) } }
    for (i in 0 until 4) {
        val target = digits[i].digitToInt().toFloat()
        LaunchedEffect(target) { levels[i].animateTo(target, spring(dampingRatio = 0.32f, stiffness = Spring.StiffnessVeryLow)) }
    }
    val family = Fonts.digits
    Canvas(modifier) {
        val t = (millis.value % 3_600_000L) / 1000f
        val tl = tilt.value
        val w = size.width
        val h = size.height
        val tubeW = min(w / 6.2f, h * 0.24f)
        val gap = tubeW * 0.42f
        val colon = tubeW * 0.7f
        val total = tubeW * 4 + gap * 2 + colon
        var x = (w - total) / 2 + tl.x * 3.dp.toPx()
        val top = h * 0.08f
        val bottom = h * 0.74f
        val ell = tubeW * 0.22f
        for (i in 0 until 4) {
            val level = levels[i].value
            val speed = levels[i].velocity
            val frac = (level / 9f).coerceIn(0f, 1.03f)
            val left = x
            val right = x + tubeW
            val liquidTop = bottom - (bottom - top) * frac
            // The liquid: colour rising from the bottom, its top a waving ellipse.
            val body = Path().apply {
                moveTo(left, bottom)
                lineTo(left, liquidTop)
                val n = 16
                for (k in 0..n) {
                    val px = left + tubeW * k / n
                    val wave = sin(k / n.toFloat() * PI.toFloat() * 2 + t * 2.4f + i) * (1.2.dp.toPx() + abs(speed) * 2.dp.toPx())
                    lineTo(px, liquidTop + wave)
                }
                lineTo(right, bottom)
                close()
            }
            if (frac > 0f) {
                drawPath(body, Brush.verticalGradient(listOf(c.accent2, c.accent, lerp(c.accent, Color.Black, 0.35f)), liquidTop, bottom))
                drawOval(lerp(c.accent2, Color.White, 0.35f).copy(alpha = 0.8f), Offset(left, liquidTop - ell / 2), Size(tubeW, ell))
                // Bubbles rising in the liquid.
                for (b in 0 until 3) {
                    val p = (t * 0.25f + b / 3f + i * 0.17f) % 1f
                    val by = bottom - (bottom - liquidTop) * p
                    drawCircle(Color.White.copy(alpha = 0.45f * (1 - p)), (1.2f + b * 0.4f).dp.toPx(), Offset(left + tubeW * (0.3f + 0.4f * rand(b + i * 3f)) + sin(t * 2 + b) * 2.dp.toPx(), by))
                }
            }
            // The glass: faint body, a light down the left, a bright rim at the top, the bottom rounded.
            drawRect(Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.03f), Color.White.copy(alpha = 0.1f)), left, right), Offset(left, top), Size(tubeW, bottom - top))
            drawLine(Color.White.copy(alpha = 0.45f), Offset(left + tubeW * 0.18f, top + ell), Offset(left + tubeW * 0.18f, bottom - ell), 1.6.dp.toPx(), cap = StrokeCap.Round)
            drawLine(c.text.copy(alpha = 0.35f), Offset(left, top), Offset(left, bottom), 1.dp.toPx())
            drawLine(c.text.copy(alpha = 0.35f), Offset(right, top), Offset(right, bottom), 1.dp.toPx())
            drawOval(c.text.copy(alpha = 0.5f), Offset(left, top - ell / 2), Size(tubeW, ell), style = Stroke(1.dp.toPx()))
            drawArc(c.text.copy(alpha = 0.35f), 0f, 180f, false, Offset(left, bottom - ell / 2), Size(tubeW, ell), style = Stroke(1.dp.toPx()))
            // Fine marks for 0…9 on the right side.
            for (k in 0..9) {
                val y = bottom - (bottom - top) * k / 9f
                drawLine(c.text.copy(alpha = if (k % 5 == 0) 0.5f else 0.22f), Offset(right - tubeW * 0.2f, y), Offset(right - 1.dp.toPx(), y), 0.8.dp.toPx())
            }
            // The digit under its tube.
            val digit = label(measurer, digits[i].toString(), family, h * 0.18f, c.text, FontWeight.SemiBold)
            drawText(digit, topLeft = Offset(left + tubeW / 2 - digit.size.width / 2f, bottom + 4.dp.toPx()))
            x = right + if (i == 1) colon else gap
            if (i == 1) {
                val cxp = right + colon / 2
                val breathe = 0.5f + 0.5f * sin(t * PI.toFloat())
                for (y in listOf(top + (bottom - top) * 0.38f, top + (bottom - top) * 0.62f)) {
                    drawCircle(c.accent.copy(alpha = 0.25f + 0.35f * breathe), 4.dp.toPx(), Offset(cxp, y))
                }
            }
        }
    }
}
