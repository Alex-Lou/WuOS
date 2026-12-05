package app.wuos.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.wuos.home.Prefs.DialStyle
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The living dials: Goutte liquide, Orbites, Anneaux d'encre, Verre.
 * Fine lines, light and matter that moves slowly. They only move while the
 * home is on screen (about 30 images a second, and only the drawing is
 * redone, nothing else); still otherwise, and in the previews.
 */
val DialStyle.live get() = this == DialStyle.LIQUID || this == DialStyle.ORBITS || this == DialStyle.INK || this == DialStyle.GLASS

/** The time in ms, renewed about 30 times a second while the screen is in use (read it in a drawing only). */
@Composable
fun rememberClockMillis(): State<Long> {
    val millis = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val running = state.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(running) {
        var last = 0L
        while (running) {
            // On the screen's own frames, at most ~30 a second: no frame of its own in between.
            androidx.compose.runtime.withFrameMillis { at -> if (at - last >= 31) { last = at; millis.longValue = System.currentTimeMillis() } }
        }
    }
    return millis
}

/** A living dial at [millis] (moving if [millis] moves). */
@Composable
internal fun LiveDial(millis: State<Long>, style: DialStyle, color: Long?, modifier: Modifier, aura: Boolean = true) {
    val liquid = rememberLiquid()
    val auraShader = rememberAura()
    val light = Wu.palette.light
    val measurer = rememberTextMeasurer()
    val family = Fonts.digits
    val accent = Wu.teal
    val accent2 = Wu.cyan
    val text = Wu.text
    val hand = color?.let { Color(it.toInt()) } ?: text
    val cal = remember { Calendar.getInstance() }
    Canvas(modifier) {
        val ms = millis.value
        cal.timeInMillis = ms
        val sec = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        val min = cal.get(Calendar.MINUTE) + sec / 60f
        val hour = cal.get(Calendar.HOUR) + min / 60f
        // A slow time for the matter's flow (seconds, kept small for the shader's precision).
        val t = (ms % 3_600_000L) / 1000f
        val clock = Time(hour, min, sec, t)
        // Around the dial: it melts into the home's background (drawn outside its square, under it).
        if (aura) aura(t, auraShader, accent, accent2, light)
        when (style) {
            DialStyle.LIQUID -> liquidDial(clock, liquid, accent, accent2, text, hand)
            DialStyle.ORBITS -> orbitsDial(clock, accent, accent2, text, hand)
            DialStyle.INK -> {
                inkDial(clock, accent, accent2, text)
                // The time, small and thin in the middle: the rings read at a glance with it.
                val label = "%d:%02d".format(cal.get(Calendar.HOUR).let { if (it == 0) 12 else it }, cal.get(Calendar.MINUTE))
                val r = size.minDimension / 2
                val layout = measurer.measure(label, TextStyle(color = text, fontFamily = family, fontWeight = FontWeight.Medium, fontSize = (r * 0.24f).toSp()))
                drawText(layout, topLeft = Offset(center.x - layout.size.width / 2f, center.y - layout.size.height / 2f))
            }
            else -> glassDial(clock, accent, text, hand)
        }
    }
}

/** A still living dial (the previews in Personnaliser). */
@Composable
internal fun LiveDialStill(hours: Float, minutes: Int, style: DialStyle, color: Long?, modifier: Modifier) {
    val millis = remember(hours, minutes) {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR, hours.toInt())
        cal.set(Calendar.MINUTE, minutes)
        cal.set(Calendar.SECOND, 38)
        mutableLongStateOf(cal.timeInMillis)
    }
    LiveDial(millis, style, color, modifier, aura = false)
}

// ------------------------------------------------------------------ Aura

/** The aura's reach, in dial radii: it fades out before that. */
private const val AURA_REACH = 1.6f

/** The aura's shader (Android 13+), or null: then only a soft glow and the particles. */
@Composable
private fun rememberAura(): RuntimeShader? = remember {
    if (Build.VERSION.SDK_INT < 33) null else runCatching { RuntimeShader(AURA) }.getOrNull()
}

/**
 * Sand and ink dissolving: from under the dial's edge outwards, the colours
 * thin out in grains and slow wisps that drift away, until only the
 * background is left. Premultiplied output.
 */
private const val AURA = """
uniform float2 center;
uniform float radius;
uniform float reach;
uniform float t;
uniform float strength;
uniform float4 c1;
uniform float4 c2;

float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), u.x), mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x), u.y);
}
float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int k = 0; k < 4; k++) { v += a * noise(p); p *= 2.0; a *= 0.5; }
    return v;
}
half4 main(float2 xy) {
    float2 uv = (xy - center) / radius;
    float d = length(uv);
    if (d > reach) { return half4(0.0); }
    float2 dir = uv / max(d, 0.001);
    // Wisps flowing slowly outwards, and turning a little.
    float2 flow = uv * 1.6 - dir * t * 0.12 + float2(t * 0.02, 0.0);
    float w = fbm(flow + fbm(uv * 2.3 + t * 0.03));
    // Where the colour still holds: from under the edge to the reach, torn by the wisps.
    float edge = 0.86 + (reach - 0.86) * (0.35 + 0.65 * w);
    float body = smoothstep(edge, 0.86, d);
    // Grains of sand: past the edge the colour breaks into specks that thin out.
    float grain = hash(floor(xy / 2.0));
    float sand = step(grain, body * 1.15) * smoothstep(reach, 0.9, d);
    float a = (body * 0.55 + sand * 0.25) * strength * (0.6 + 0.4 * w);
    float3 col = mix(c1.rgb, c2.rgb, smoothstep(0.35, 0.7, w));
    return half4(half3(col * a), half(a));
}
"""

private fun DrawScope.aura(t: Float, shader: RuntimeShader?, accent: Color, accent2: Color, light: Boolean) {
    val r = size.minDimension / 2
    val reach = r * AURA_REACH
    val strength = if (light) 0.5f else 0.8f
    val hardware = drawContext.canvas.nativeCanvas.isHardwareAccelerated
    val box = Offset(center.x - reach, center.y - reach)
    if (shader != null && hardware && Build.VERSION.SDK_INT >= 33) {
        shader.setFloatUniform("center", center.x, center.y)
        shader.setFloatUniform("radius", r)
        shader.setFloatUniform("reach", AURA_REACH)
        shader.setFloatUniform("t", t)
        shader.setFloatUniform("strength", strength)
        shader.setFloatUniform("c1", accent.red, accent.green, accent.blue, 1f)
        shader.setFloatUniform("c2", accent2.red, accent2.green, accent2.blue, 1f)
        drawRect(ShaderBrush(shader), box, Size(reach * 2, reach * 2))
    } else {
        // Without the shader: a soft glow fading into the background.
        drawCircle(
            Brush.radialGradient(
                0.5f to accent.copy(alpha = 0.22f * strength), 0.75f to accent2.copy(alpha = 0.08f * strength), 1f to Color.Transparent,
                center = center, radius = reach,
            ),
            reach,
        )
    }
    // Particles leaving the dial: each one drifts out, slows and goes out, then starts again.
    for (i in 0 until 46) {
        val seed = i * 7.31f
        val speed = 0.05f + 0.06f * rand(seed + 1f)
        val life = (t * speed + rand(seed + 2f)) % 1f
        val angle = rand(seed) * 360f + t * (if (i % 2 == 0) 2.5f else -2f)
        val dist = r * (0.88f + (AURA_REACH - 0.88f) * life)
        val fade = (1f - life) * (1f - life) * minOf(1f, life * 8f)
        val c = if (i % 3 == 0) accent2 else accent
        drawCircle(c.copy(alpha = 0.75f * fade * strength), (0.7f + 1.1f * rand(seed + 3f)).dp.toPx() * (1f - 0.5f * life), at(angle, dist))
    }
}

private class Time(val hour: Float, val min: Float, val sec: Float, val t: Float)

private fun DrawScope.at(angleDeg: Float, radius: Float): Offset {
    val a = (angleDeg - 90f) * PI.toFloat() / 180f
    return Offset(center.x + radius * cos(a), center.y + radius * sin(a))
}

/** A fine needle: tapered to a point, a little tail behind the centre, a soft glow. */
private fun DrawScope.needle(angle: Float, length: Float, width: Float, color: Color, glow: Boolean = true) {
    val r = size.minDimension / 2
    val c = center
    rotate(angle, c) {
        val tip = c.y - r * length
        val w = width.dp.toPx()
        val path = Path().apply {
            moveTo(c.x, tip)
            lineTo(c.x + w / 2, c.y)
            lineTo(c.x + w / 4, c.y + r * 0.12f)
            lineTo(c.x - w / 4, c.y + r * 0.12f)
            lineTo(c.x - w / 2, c.y)
            close()
        }
        if (glow) drawLine(color.copy(alpha = 0.07f), Offset(c.x, c.y), Offset(c.x, tip), strokeWidth = w * 2.2f, cap = StrokeCap.Round)
        drawPath(path, color)
    }
}

/** Hairline marks: the 60 minutes, faint, and the 12 hours a little longer. */
private fun DrawScope.hairlines(color: Color, from: Float, minutes: Boolean = true) {
    val r = size.minDimension / 2
    for (i in 0 until 60) {
        val hourMark = i % 5 == 0
        if (!hourMark && !minutes) continue
        val a = at(i * 6f, r * from)
        val b = at(i * 6f, r * (from - if (hourMark) 0.09f else 0.04f))
        drawLine(color.copy(alpha = if (hourMark) 0.75f else 0.28f), a, b, strokeWidth = (if (hourMark) 1.4f else 0.8f).dp.toPx(), cap = StrokeCap.Round)
    }
}

// ---------------------------------------------------------------- Goutte liquide

/** The liquid drop's shader (Android 13+), or null: the drop is then drawn with soft moving colours. */
@Composable
private fun rememberLiquid(): RuntimeShader? = remember {
    if (Build.VERSION.SDK_INT < 33) null else runCatching { RuntimeShader(LIQUID) }.getOrNull()
}

/**
 * A drop of coloured glass: its edge waves, colours flow in it like ink in
 * water, light on its rim and a highlight up left. Premultiplied output.
 */
private const val LIQUID = """
uniform float2 size;
uniform float t;
uniform float4 c1;
uniform float4 c2;
uniform float4 c3;

float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), u.x), mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x), u.y);
}
float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int k = 0; k < 4; k++) { v += a * noise(p); p *= 2.0; a *= 0.5; }
    return v;
}
half4 main(float2 xy) {
    float2 uv = (xy - size * 0.5) / (min(size.x, size.y) * 0.5);
    float r = length(uv);
    float ang = atan(uv.y, uv.x);
    float edge = 0.9 + 0.022 * sin(ang * 3.0 + t * 0.7) + 0.014 * sin(ang * 5.0 - t * 1.1);
    float inside = smoothstep(edge, edge - 0.05, r);
    if (inside <= 0.0) { return half4(0.0); }
    float2 q = float2(fbm(uv * 1.5 + float2(0.0, t * 0.09)), fbm(uv * 1.5 + float2(5.2, 1.3) - t * 0.07));
    float n = fbm(uv * 1.7 + q * 2.4 + t * 0.04);
    float3 col = mix(c1.rgb, c2.rgb, smoothstep(0.3, 0.72, n));
    col = mix(col, c3.rgb, smoothstep(0.5, 0.9, q.x) * 0.45);
    float rim = smoothstep(edge - 0.28, edge, r);
    float hl = smoothstep(0.38, 0.0, length(uv - float2(-0.36, -0.42)));
    // Thin filaments of light where the colours meet: the matter moving.
    float fil = smoothstep(0.46, 0.5, n) - smoothstep(0.5, 0.54, n);
    col = col * 1.1 + rim * 0.25 + hl * 0.45 + fil * 0.3 + (1.0 - r) * 0.12;
    float a = inside * (0.6 + 0.3 * rim + 0.1 * hl);
    return half4(half3(col * a), half(a));
}
"""

private fun DrawScope.liquidDial(time: Time, shader: RuntimeShader?, accent: Color, accent2: Color, text: Color, hand: Color) {
    val r = size.minDimension / 2
    // The shader draws only on the hardware canvas (not into a picture or a screenshot made in software).
    val hardware = drawContext.canvas.nativeCanvas.isHardwareAccelerated
    if (shader != null && hardware && Build.VERSION.SDK_INT >= 33) {
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("t", time.t)
        fun set(name: String, c: Color) = shader.setFloatUniform(name, c.red, c.green, c.blue, 1f)
        set("c1", accent)
        set("c2", accent2)
        set("c3", text)
        drawRect(ShaderBrush(shader))
    } else {
        // Without the shader: three soft blobs of colour drifting inside a glass circle.
        drawCircle(text.copy(alpha = 0.08f), r * 0.9f)
        val blobs = listOf(accent to 0f, accent2 to 2.1f, text to 4.2f)
        for ((c, phase) in blobs) {
            val p = Offset(center.x + r * 0.28f * cos(time.t * 0.3f + phase), center.y + r * 0.28f * sin(time.t * 0.23f + phase * 1.3f))
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.55f), Color.Transparent), p, r * 0.62f), r * 0.62f, p)
        }
        drawCircle(text.copy(alpha = 0.3f), r * 0.9f, style = Stroke(1.dp.toPx()))
    }
    hairlines(text, 0.8f, minutes = false)
    needle(time.hour * 30f, 0.46f, 3.2f, hand)
    needle(time.min * 6f, 0.7f, 2.2f, hand)
    // The seconds: a pearl of light gliding on the edge of the drop.
    val p = at(time.sec * 6f, r * 0.8f)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.7f), Color.Transparent), p, r * 0.1f), r * 0.1f, p)
    drawCircle(Color.White, 2.2.dp.toPx(), p)
    drawCircle(text, 3.dp.toPx())
    drawCircle(accent, 1.6.dp.toPx())
}

// ---------------------------------------------------------------- Orbites

/** A lit sphere (a planet): light from up left, a soft glow around. */
private fun DrawScope.planet(at: Offset, radius: Float, color: Color) {
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.45f), Color.Transparent), at, radius * 3f), radius * 3f, at)
    drawCircle(
        Brush.radialGradient(listOf(Color.White, color, color.copy(alpha = 0.9f).compositeDark()), Offset(at.x - radius * 0.4f, at.y - radius * 0.4f), radius * 1.6f),
        radius, at,
    )
}

private fun rand(x: Float): Float { val v = sin(x) * 43758.547f; return v - kotlin.math.floor(v) }

private fun Color.compositeDark() = Color(red * 0.35f, green * 0.35f, blue * 0.35f, alpha)

private fun DrawScope.orbitsDial(time: Time, accent: Color, accent2: Color, text: Color, hand: Color) {
    val r = size.minDimension / 2
    // Deep space: a dark disc, a faint nebula turning slowly, stars that twinkle.
    drawCircle(Brush.radialGradient(listOf(accent2.copy(alpha = 0.16f), Color.Black.copy(alpha = 0.35f), Color.Transparent), center, r), r)
    rotate(time.t * 2f, center) {
        drawCircle(Brush.sweepGradient(listOf(Color.Transparent, accent.copy(alpha = 0.12f), Color.Transparent, accent2.copy(alpha = 0.1f), Color.Transparent), center), r * 0.95f)
    }
    for (i in 0 until 40) {
        // Scattered (a fixed pseudo-random place for each star).
        val a = rand(i * 12.9898f) * 360f
        val d = r * (0.12f + rand(i * 78.233f) * 0.82f)
        val twinkle = 0.35f + 0.35f * sin(time.t * (0.6f + i % 5 * 0.2f) + i)
        drawCircle(Color.White.copy(alpha = twinkle.coerceIn(0.05f, 0.8f)), (0.6f + (i % 3) * 0.35f).dp.toPx(), at(a, d))
    }
    // The orbits, hairlines; the 12 hours as tiny stars on the outer one.
    val hourR = r * 0.48f
    val minR = r * 0.74f
    val secR = r * 0.92f
    for (d in listOf(hourR, minR)) drawCircle(text.copy(alpha = 0.2f), d, style = Stroke(0.8.dp.toPx()))
    for (i in 0 until 12) drawCircle(text.copy(alpha = if (i % 3 == 0) 0.8f else 0.4f), (if (i % 3 == 0) 1.6f else 1f).dp.toPx(), at(i * 30f, secR))
    // A sun in the middle, rays of light to each planet (they read as the hands).
    val hourAt = at(time.hour * 30f, hourR)
    val minAt = at(time.min * 6f, minR)
    drawLine(Brush.linearGradient(listOf(hand.copy(alpha = 0.7f), hand.copy(alpha = 0.1f)), center, hourAt), center, hourAt, strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
    drawLine(Brush.linearGradient(listOf(hand.copy(alpha = 0.7f), hand.copy(alpha = 0.1f)), center, minAt), center, minAt, strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round)
    drawCircle(Brush.radialGradient(listOf(Color.White, accent, Color.Transparent), center, r * 0.14f), r * 0.14f)
    planet(hourAt, r * 0.075f, accent)
    planet(minAt, r * 0.055f, accent2)
    // The seconds: a comet with its fading tail.
    val tail = 50f
    val start = time.sec * 6f - tail
    val steps = 14
    for (k in 0 until steps) {
        val f = k / (steps - 1f)
        drawCircle(text.copy(alpha = 0.05f + 0.5f * f * f), (0.6f + 1.4f * f).dp.toPx(), at(start + tail * f, secR))
    }
    val head = at(time.sec * 6f, secR)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.8f), Color.Transparent), head, r * 0.07f), r * 0.07f, head)
    drawCircle(Color.White, 2.dp.toPx(), head)
}

// ---------------------------------------------------------------- Anneaux d'encre

/** A ring of glass, filled to [fraction] with a coloured ink that flows along it. */
private fun DrawScope.inkRing(radius: Float, width: Float, fraction: Float, from: Color, to: Color, glass: Color, flow: Float) {
    val tl = Offset(center.x - radius, center.y - radius)
    val box = Size(radius * 2, radius * 2)
    // The empty tube: faint glass with a lit edge.
    drawCircle(glass.copy(alpha = 0.08f), radius, style = Stroke(width))
    drawCircle(glass.copy(alpha = 0.22f), radius + width / 2, style = Stroke(0.7.dp.toPx()))
    drawCircle(glass.copy(alpha = 0.12f), radius - width / 2, style = Stroke(0.7.dp.toPx()))
    if (fraction <= 0.002f) return
    // The ink: a gradient that turns slowly (it flows), a bright meniscus at its front.
    rotate(-90f, center) {
        rotate(flow, center) {
            val ink = Brush.sweepGradient(listOf(from, to, from.copy(alpha = 0.85f), to, from), center)
            rotate(-flow, center) {
                drawArc(ink, 0f, 360f * fraction, false, tl, box, style = Stroke(width * 0.78f, cap = StrokeCap.Round))
            }
        }
        // A thin shine along the ink, as on glass.
        drawArc(Color.White.copy(alpha = 0.25f), 0f, 360f * fraction, false, Offset(tl.x + width * 0.18f, tl.y + width * 0.18f), Size(box.width - width * 0.36f, box.height - width * 0.36f), style = Stroke(width * 0.12f, cap = StrokeCap.Round))
    }
    val front = at(360f * fraction, radius)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.75f), to.copy(alpha = 0.3f), Color.Transparent), front, width * 1.2f), width * 1.2f, front)
}

private fun DrawScope.inkDial(time: Time, accent: Color, accent2: Color, text: Color) {
    val r = size.minDimension / 2
    val w = r * 0.13f
    inkRing(r * 0.84f, w, time.hour / 12f, accent2, accent, text, time.t * 12f)
    inkRing(r * 0.6f, w * 0.8f, time.min / 60f, accent, accent2, text, -time.t * 16f)
    // The seconds: a droplet going round on a hairline inside.
    val secR = r * 0.42f
    drawCircle(text.copy(alpha = 0.15f), secR, style = Stroke(0.7.dp.toPx()))
    val p = at(time.sec * 6f, secR)
    drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.6f), Color.Transparent), p, w * 0.9f), w * 0.9f, p)
    drawCircle(Color.White.copy(alpha = 0.95f), 2.dp.toPx(), p)
    for (i in 0 until 12) drawCircle(text.copy(alpha = if (i % 3 == 0) 0.7f else 0.3f), 1.dp.toPx(), at(i * 30f, r * 0.98f))
}

// ---------------------------------------------------------------- Verre

private fun DrawScope.glassDial(time: Time, accent: Color, text: Color, hand: Color) {
    val r = size.minDimension / 2
    // Frosted glass: translucent, lighter at the top; a rim of light where reflections glide round.
    drawCircle(Brush.verticalGradient(listOf(text.copy(alpha = 0.14f), text.copy(alpha = 0.04f)), center.y - r, center.y + r), r * 0.96f)
    rotate(time.t * 9f, center) {
        drawCircle(
            Brush.sweepGradient(listOf(text.copy(alpha = 0.05f), text.copy(alpha = 0.55f), text.copy(alpha = 0.05f), text.copy(alpha = 0.05f), accent.copy(alpha = 0.4f), text.copy(alpha = 0.05f)), center),
            r * 0.96f, style = Stroke(1.2.dp.toPx()),
        )
    }
    // A slow sheen crossing the glass.
    val sweep = ((time.t * 0.05f) % 1f) * 3f - 1f
    drawCircle(
        Brush.linearGradient(
            listOf(Color.Transparent, Color.White.copy(alpha = 0.1f), Color.Transparent),
            Offset(center.x + r * (sweep - 0.3f), center.y - r), Offset(center.x + r * (sweep + 0.3f), center.y + r),
        ),
        r * 0.95f,
    )
    hairlines(text, 0.9f)
    needle(time.hour * 30f, 0.5f, 3.4f, hand)
    needle(time.min * 6f, 0.76f, 2.3f, hand)
    // The seconds: a hairline in the main colour, with a small ring.
    rotate(time.sec * 6f, center) {
        drawLine(accent, Offset(center.x, center.y + r * 0.16f), Offset(center.x, center.y - r * 0.84f), strokeWidth = 0.9.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(accent, 3.dp.toPx(), Offset(center.x, center.y - r * 0.6f), style = Stroke(0.9.dp.toPx()))
    }
    drawCircle(hand, 3.2.dp.toPx())
    drawCircle(accent, 1.6.dp.toPx())
}
