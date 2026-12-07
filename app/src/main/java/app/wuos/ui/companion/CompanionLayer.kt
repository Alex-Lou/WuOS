package app.wuos.ui.companion

import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.min

/**
 * Miko living on the home: his engine ([MikoEngine]) and a frame counter, the only
 * thing the drawing reads, so a frame redraws his layer and nothing else of the home.
 */
class CompanionState {
    val engine = MikoEngine()
    internal var frame by mutableLongStateOf(0L)
    /** Stopped for good after an error: the home never pays for a bug of his. */
    internal var broken = false

    /** A touch at [at] (the layer's px): true if it was on him (a hop, hearts; asleep, he wakes). */
    fun tap(at: Offset): Boolean = !broken && runCatching { engine.tap(at.x, at.y) }.getOrDefault(false)
}

private const val TAG = "WuOS.Miko"
private const val DT = 1f / 60f

/**
 * Miko himself, to be placed UNDER the home's content: he always lives behind the apps,
 * the cards and the bubbles. [apps]: the home's app tiles in this layer's coordinates, read
 * each frame (where he perches, hangs, nibbles). [floor]: where he walks, from the top (the top
 * of the dock), null while unknown. Runs only while WuOS is in front; the animations switched
 * off in Android: he sits still.
 */
@Composable
fun CompanionLayer(state: CompanionState, apps: () -> List<CompanionApp>, floor: () -> Float?, back: Color, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val still = remember { runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val e = state.engine
    LaunchedEffect(state, still) {
        if (still) { e.setMode("sit"); e.auto = false }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            var acc = 0f
            while (!state.broken) {
                withFrameNanos { now ->
                    try {
                        if (last != 0L) acc += min(.1f, (now - last) / 1e9f)
                        last = now
                        e.apps = apps()
                        var n = 0
                        while (acc >= DT && n < 4) { e.step(DT); acc -= DT; n++ }
                        if (n == 4) acc = 0f
                        state.frame = now
                    } catch (t: Throwable) {
                        state.broken = true
                        Log.w(TAG, "Miko stopped", t)
                    }
                }
                if (still) break
            }
        }
    }
    Canvas(modifier.graphicsLayer()) {
        state.frame // redraw on each of his frames (read here only: no recomposition)
        if (state.broken) return@Canvas
        val unit = with(density) { 1.15f * this.density } // small: a little cat between the apps
        val g = floor() ?: (size.height - 90 * density.density)
        if (e.w != size.width || e.h != size.height || kotlin.math.abs(e.g - g) > 1f) e.resize(size.width, size.height, g, unit)
        try { drawMiko(e, back) } catch (t: Throwable) { state.broken = true; Log.w(TAG, "Miko not drawn", t) }
    }
}

/** His marks on the apps (bites, claw lines), to be placed OVER the home's content; takes no touch. */
@Composable
fun CompanionWear(state: CompanionState, apps: () -> List<CompanionApp>, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        state.frame
        val e = state.engine
        if (state.broken || e.wear.isEmpty()) return@Canvas
        val list = apps()
        for (m in e.wear) {
            val a = list.firstOrNull { it.key == m.key } ?: continue
            val k = ((m.at + MikoEngine.HEAL - e.time) / 4f).coerceIn(0f, 1f)
            if (k <= 0f) continue
            val mx = a.left + 6 * e.s + m.u * (a.width - 12 * e.s)
            if (m.bite) for (o in listOf(-3.5f, 0f, 3.5f)) drawCircle(Color(0xFF120A14).copy(alpha = k), 3.2f * e.s, Offset(mx + o * e.s, a.bottom))
            else for (o in listOf(-4f, 0f, 4f)) drawLine(Color(0x8C1E0E1C).copy(alpha = .55f * k), Offset(mx + o * e.s, a.bottom - 5 * e.s), Offset(mx + o * e.s + 4 * e.s, a.bottom - a.width * .5f), 1.3f * e.s)
        }
    }
}

// ── Drawing: the neon line (Miko's pink, its glow, a faint fill) ──
private val LINE = Color(0xFFFB60AD)
private val PINK2 = Color(0xFFFF9CCB)
private val GLOW = Color(0x29FB60AD)
private val FILL = Color(0x1AFB60AD)
private val INNER = Color(0xFF1A0E1C)

private object Shapes {
    private fun p(d: String) = PathParser().parsePathString(d).toPath()
    val head = p("M32 56 C32 38 44 30 60 30 C76 30 88 38 88 56 C88 74 76 82 60 82 C44 82 32 74 32 56 Z")
    val earL = p("M38 44 L34 19 L54 33")
    val earR = p("M82 44 L86 19 L66 33")
    val mouth = p("M56 66.5 q2 2.5 4 0 q2 2.5 4 0")
    val whisk = p("M40 62 h-10 M40 66 l-9 2.5 M80 62 h10 M80 66 l9 2.5")
    val shut = p("M46 56 q4 -4 8 0 M66 56 q4 -4 8 0")
    val smile = p("M45 57 q5 -6 10 0 M65 57 q5 -6 10 0")
    val nose = p("M58.3 62.2 h3.4 l-1.7 2.1 z")
}

private fun DrawScope.neon(path: Path, w: Float, glowExtra: Float, color: Color = LINE) {
    drawPath(path, GLOW, style = Stroke(w + glowExtra, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A neon tube (MemoChat's legs and tail): the pink outline, the dark inside. */
private fun DrawScope.tube(path: Path, outer: Float, inner: Float, glowExtra: Float, alpha: Float = 1f) {
    drawPath(path, GLOW.copy(alpha = GLOW.alpha * alpha), style = Stroke(outer + glowExtra, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, LINE.copy(alpha = alpha), style = Stroke(outer, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, INNER.copy(alpha = alpha), style = Stroke(inner, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A filled oval: what is behind it never shows through (the back colour), then the faint pink and the line. */
private fun DrawScope.oval(cx: Float, cy: Float, rx: Float, ry: Float, degrees: Float, back: Color, line: Float, glowExtra: Float, alpha: Float = 1f) {
    rotate(degrees, Offset(cx, cy)) {
        val tl = Offset(cx - rx, cy - ry); val sz = Size(rx * 2, ry * 2)
        drawOval(back.copy(alpha = alpha), tl, sz)
        drawOval(FILL.copy(alpha = FILL.alpha * alpha), tl, sz)
        drawOval(GLOW.copy(alpha = GLOW.alpha * alpha), tl, sz, style = Stroke(line + glowExtra))
        drawOval(LINE.copy(alpha = alpha), tl, sz, style = Stroke(line))
    }
}

private val scratchPath = Path()

private fun DrawScope.drawMiko(e: MikoEngine, back: Color) {
    val u = e.u; val s = e.s; val glow = 4 * s
    // props on his floor
    if (e.bowlOn) {
        val x = e.bowlX; val g = e.g
        val bowl = Path().apply { moveTo(x - 16 * s, g - 12 * s); lineTo(x + 16 * s, g - 12 * s); lineTo(x + 12 * s, g); lineTo(x - 12 * s, g); close() }
        drawPath(bowl, Color(0xFF5C3A66).copy(alpha = e.bowlA))
        drawOval(Color(0xFFE8B27A).copy(alpha = e.bowlA), Offset(x - 15 * s, g - 12 * s - 3.5f * s * e.bowlFood), Size(30 * s, 7 * s * e.bowlFood))
    }
    if (e.ballOn) {
        drawCircle(Color(0xFFFF5FA8), e.ballR, Offset(e.ballX, e.ballY))
        drawCircle(Color(0xFFFFD6EB), e.ballR * .45f, Offset(e.ballX - e.ballR * .3f, e.ballY - e.ballR * .3f))
    }
    val p = e.points()
    val fl = e.fly
    withTransform({
        if (fl != null) rotate(fl.phi * 180f / PI.toFloat(), Offset(fl.cx, fl.cy))
        else if (e.frame.th != 0f || e.frame.oy != e.g) { translate(e.frame.ox, e.frame.oy); rotate(e.frame.th * 180f / PI.toFloat(), Offset.Zero); translate(0f, -e.g) }
    }) {
        if (fl == null && e.frame.kind == Frame.Kind.FLOOR && e.hang == null) drawOval(Color(0x1AFB60AD), Offset(e.x - 24 * u, e.g - 2 * u), Size(48 * u, 5 * u))
        val wrapped = e.mood == "wrap" || e.mood == "curl"
        e.legs.filter { !it.near }.forEach { drawLeg(e, it, p, back, glow) }
        if (!wrapped) drawTail(e, p, glow)
        // the torso: one oval from the hips to the chest
        val mx = (p.rx + p.fx) / 2; val my = (p.ry + p.fy) / 2
        val ang = kotlin.math.atan2(p.fy - p.ry, p.fx - p.rx) * 180f / PI.toFloat()
        val len = kotlin.math.hypot(p.fx - p.rx, p.fy - p.ry) / 2 + 7 * u * .62f + e.curl.v * 4 * u
        val ht = (9.6f + e.sit.v * 1.2f + e.curl.v * 2) * u * .62f
        oval(mx, my, len, ht, ang, back, 1.8f * s, glow)
        e.legs.filter { it.near }.forEach { drawLeg(e, it, p, back, glow) }
        if (wrapped) drawTail(e, p, glow)
        drawHead(e, p.hx, p.hy, p.f, back)
    }
    // what goes up or falls
    for (f in e.fx) {
        val a = f.life.coerceIn(0f, 1f)
        when (f.kind) {
            'z', 'w' -> drawContext.canvas.nativeCanvas.drawText(if (f.kind == 'z') "z" else f.text, f.x, f.y, textPaint(PINK2.copy(alpha = a), (if (f.kind == 'z') 14 * f.size else 12f) * s))
            'h' -> { val k = s * f.size; val hp = Path().apply { moveTo(f.x, f.y + 4 * k); cubicTo(f.x - 10 * k, f.y - 4 * k, f.x - 6 * k, f.y - 12 * k, f.x, f.y - 6 * k); cubicTo(f.x + 6 * k, f.y - 12 * k, f.x + 10 * k, f.y - 4 * k, f.x, f.y + 4 * k) }; drawPath(hp, Color(0xFFFF7DB8).copy(alpha = a)) }
            'f' -> { drawOval(Color(0x2EFB60AD).copy(alpha = .18f * a), Offset(f.x - 7 * s, f.y - 6 * s), Size(14 * s, 9.6f * s))
                scratchPath.reset(); for (i in 0 until 26) { val r = (4.4f + (i * 37) % 4) * s; val t = i * 1.7f; val px = f.x + kotlin.math.cos(t) * r * 1.2f; val py = f.y - s + kotlin.math.sin(t) * r * .7f; if (i == 0) scratchPath.moveTo(px, py) else scratchPath.lineTo(px, py) }
                drawPath(scratchPath, LINE.copy(alpha = a), style = Stroke(1.2f * s)) }
            'm' -> for (o in listOf(-3f, 0f, 3f)) drawLine(PINK2.copy(alpha = a), Offset(f.x, f.y + o * s), Offset(f.x - (if (f.x > e.w / 2) 1 else -1) * 1.5f * s, f.y + o * s + f.vx), 1.1f * s)
            else -> drawRect(Color(0xFFE8B27A).copy(alpha = a), Offset(f.x, f.y), Size(2.2f * s, 2.2f * s))
        }
    }
}

private val paints = HashMap<Int, android.graphics.Paint>()
private fun textPaint(c: Color, size: Float): android.graphics.Paint =
    paints.getOrPut(1) { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true } }.apply {
        color = android.graphics.Color.argb((c.alpha * 255).toInt(), (c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()); textSize = size
    }

private fun DrawScope.drawLeg(e: MikoEngine, l: MikoEngine.Leg, p: MikoEngine.Points, back: Color, glow: Float) {
    val u = e.u; val f = p.f
    val ax = (if (l.front) p.fx else p.rx) + if (l.near) 0f else f * 2.5f * u
    val ay = (if (l.front) p.fy else p.ry) + 4 * u
    // Legs nearly straight when he stands and walks (their length ≈ the height of hips and shoulders), folded when he sits.
    val len = (if (l.front) 7f else 7.3f) * u
    val k = ik(ax, ay, l.fx, l.fy - 1.5f * u, len, len, (if (l.front) 1f else -1f) * (if (f >= 0) 1f else -1f))
    val a = if (l.near) 1f else .55f
    tube(Path().apply { moveTo(ax, ay); lineTo(k[0], k[1]); lineTo(k[2], k[3]) }, 7.6f * u * .5f, 3.6f * u * .5f, glow, a)
    oval(k[2] + f * 1.4f * u, k[3] + .3f * u, 3.9f * u * .62f, 2.4f * u * .62f, 0f, back, 1.8f * e.s, glow, a)
    if (!l.front && l.near && e.curl.v < .5f) {
        val sit = e.sit.v
        oval(ax + f * 1.5f * u, ay - (1 - sit * 2) * u, (6.8f + sit * 1.5f) * u * .62f, (7.8f - sit) * u * .62f, -f * 20, back, 1.8f * e.s, glow)
    }
}

private fun DrawScope.drawTail(e: MikoEngine, p: MikoEngine.Points, glow: Float) {
    val t = e.tailPoints(p)
    val path = Path().apply { moveTo(t[0], t[1]); for (i in 1 until 10) lineTo(t[i * 2], t[i * 2 + 1]) }
    tube(path, 5.4f * e.u * .5f, 2f * e.u * .5f, glow)
}

/** WuOS's head (the Cybwuji drawing): soft ovals for eyes, the blink squeezes them, ∩ closed or happy, a look towards where he goes. */
private fun DrawScope.drawHead(e: MikoEngine, hx: Float, hy: Float, f: Float, back: Color) {
    val k = e.u * .36f
    val d = if (f >= 0) 1f else -1f
    val w = 1.9f * e.s / k; val glow = 4 * e.s / k
    fun st(path: Path, wd: Float = w) = neon(path, wd, glow)
    translate(hx, hy) {
        rotate(d * e.tilt * 180f / PI.toFloat(), Offset.Zero) {
            scale(k, k, Offset.Zero) {
                translate(-60f, -56f) {
                    drawPath(Shapes.head, back); drawPath(Shapes.earL, back); drawPath(Shapes.earR, back)
                    // the near ear twitches now and then
                    rotate(d * e.ear * .3f * 180f / PI.toFloat(), Offset(if (d > 0) 82f else 38f, 44f)) {
                        val near = if (d > 0) Shapes.earR else Shapes.earL
                        drawPath(near, FILL); st(near)
                    }
                    val far = if (d > 0) Shapes.earL else Shapes.earR
                    drawPath(far, FILL); st(far)
                    drawPath(Shapes.head, FILL); st(Shapes.head)
                    translate(f * 3, 0f) {
                        val open = (e.eye * e.blink).coerceIn(0f, 1f)
                        when {
                            e.happy > .5f -> st(Shapes.smile, w * .75f)
                            open < .2f -> st(Shapes.shut, w * .75f)
                            else -> for (ex in listOf(50f, 70f)) drawOval(Color(0xFFFFDBED), Offset(ex - 3.6f, 56 - 4.6f * open), Size(7.2f, 9.2f * open))
                        }
                        drawOval(Color(0x73FF8CC8), Offset(43 - 4.5f, 66 - 2.6f), Size(9f, 5.2f))
                        drawOval(Color(0x73FF8CC8), Offset(77 - 4.5f, 66 - 2.6f), Size(9f, 5.2f))
                        drawPath(Shapes.nose, LINE)
                        if (e.mouth > .2f) {
                            val mh = 2.4f + 2 * e.mouth
                            drawOval(Color(0x40FB60AD), Offset(60 - 2.8f, 69 - mh), Size(5.6f, mh * 2))
                            drawOval(LINE, Offset(60 - 2.8f, 69 - mh), Size(5.6f, mh * 2), style = Stroke(w * .7f))
                        } else st(Shapes.mouth, w * .7f)
                        st(Shapes.whisk, w * .55f)
                    }
                }
            }
        }
    }
}

