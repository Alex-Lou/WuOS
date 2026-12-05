package app.wuos.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The « voile d'eau »'s edge: a string of [N] points across the screen
 * (displacements in dp), pulled by the curtain's speed — it lags behind,
 * except under the thumb, which leads — and calmed by its own tension.
 * Drops leave it when it goes fast. Pure arithmetic, no Android: tested.
 */
class WaterString(private val random: Random = Random.Default) {
    /** Each point's displacement from the straight edge, in dp (down is positive). */
    val d = FloatArray(N)
    private val v = FloatArray(N)
    private val acc = FloatArray(N)
    /** The edge's speed, in dp/s, smoothed (down is positive). */
    var vel = 0f; private set
    private var lastY = Float.NaN

    class Drop(var x: Float, var y: Float, var vx: Float, var vy: Float, val g: Float, val r: Float, var life: Float)
    val drops = ArrayList<Drop>()

    /** At rest: flat, still, no drop in the air. */
    val calm: Boolean
        get() = drops.isEmpty() && abs(vel) < 1f && d.all { abs(it) < 0.05f } && v.all { abs(it) < 0.5f }

    /** The edge's next reading starts afresh (after a pause: no jump read as speed). */
    fun resync() { lastY = Float.NaN }

    /**
     * One frame of [dt] s: the edge is at [y] dp, [width] dp wide; [moving]
     * (between closed and open), [held] by a thumb at [thumb] (0..1 across);
     * [dir] 1 when the curtain lies below its edge (the drawers), -1 above (the panel).
     */
    fun step(dt: Float, y: Float, width: Float, moving: Boolean, held: Boolean, thumb: Float, dir: Int) {
        if (lastY.isNaN()) lastY = y
        val ve = (y - lastY) / dt
        lastY = y
        vel += (ve - vel) * min(1f, dt * 14f)
        val steps = max(1, (dt * 120f).roundToInt())
        val h = dt / steps
        val pull = if (moving) 1f else 0.2f
        repeat(steps) {
            for (i in 0 until N) {
                val x = i / (N - 1f)
                val near = if (held) exp(-((x - thumb) * (x - thumb)) / (2 * SIGMA * SIGMA)) else 0.45f
                val target = (-vel * LAG * (1 - near)).coerceIn(-MAX, MAX)
                val l = d[if (i > 0) i - 1 else 1]
                val r = d[if (i < N - 1) i + 1 else N - 2]
                acc[i] = TENSION * (l + r - 2 * d[i]) - STIFF * d[i] + PULL * (target - d[i]) * pull - DAMP * v[i]
            }
            for (i in 0 until N) { v[i] += acc[i] * h; d[i] += v[i] * h }
        }
        if (moving) spawn(abs(vel), dt, y, width, dir)
        val it = drops.iterator()
        while (it.hasNext()) {
            val q = it.next()
            q.life -= dt; q.vy += q.g * dt; q.x += q.vx * dt; q.y += q.vy * dt
            if (q.life <= 0f) it.remove()
        }
    }

    private fun spawn(speed: Float, dt: Float, y: Float, width: Float, dir: Int) {
        if (speed < DROP_SPEED) return
        var n = 22f * min(1f, (speed - DROP_SPEED) / 900f) * dt
        while (n > 0f && drops.size < MAX_DROPS) {
            if (random.nextFloat() > n) break
            n -= 1f
            val i = 1 + random.nextInt(N - 2)
            drops += Drop(
                x = i / (N - 1f) * width, y = y + d[i],
                vx = (random.nextFloat() - 0.5f) * 40f,
                vy = -dir * (60f + random.nextFloat() * 120f) + vel * 0.15f,
                g = if (dir > 0) 520f else 620f, r = 1f + random.nextFloat() * 1.8f, life = DROP_LIFE,
            )
        }
    }

    /** The displacement at [x] (0..1 across), between two points. */
    fun at(x: Float): Float {
        val f = x.coerceIn(0f, 1f) * (N - 1)
        val i = f.toInt().coerceAtMost(N - 2)
        val t = f - i
        return d[i] + (d[i + 1] - d[i]) * t
    }

    companion object {
        const val N = 40
        const val TENSION = 900f
        const val STIFF = 40f
        const val DAMP = 3.2f
        const val LAG = 0.035f
        const val PULL = 60f
        const val SIGMA = 0.2f
        const val MAX = 42f
        const val DROP_SPEED = 260f
        const val MAX_DROPS = 40
        const val DROP_LIFE = 0.9f
    }
}

/**
 * A curtain's water veil: its [WaterString], moved each frame while the
 * curtain moves or the water settles, asleep otherwise. [lively] off
 * (animations off, battery saving): a still, straight edge.
 */
class Veil internal constructor(val curtain: Curtain, internal val dir: Int) {
    internal val string = WaterString()
    /** Read by the drawings: each frame redraws them (never the screens below). */
    var frame by mutableLongStateOf(0L); private set
    internal var lively = true
    internal var widthPx = 0f

    internal fun tick() { frame++ }
}

/**
 * [below]: the veil lies below its edge (the drawers, raised from the
 * bottom); else above it (the panel). [edgeY]: where its edge is, in px
 * from the top of the screen.
 */
@Composable
fun rememberVeil(curtain: Curtain, below: Boolean, edgeY: () -> Float): Veil {
    val lively = rememberLively()
    val density = LocalDensity.current.density
    val veil = remember(curtain) { Veil(curtain, if (below) 1 else -1) }
    veil.lively = lively
    LaunchedEffect(veil, lively, density) {
        if (!lively) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { t ->
                val dt = if (last == 0L) 1 / 60f else ((t - last) / 1e9f).coerceIn(0.001f, 0.05f)
                last = t
                val p = curtain.progress
                veil.string.step(dt, edgeY() / density, veil.widthPx / density, p > 0f && p < 1f, curtain.held, curtain.thumbX, veil.dir)
                veil.tick()
            }
            val p = curtain.progress
            if (veil.string.calm && !curtain.held && (p == 0f || p == 1f)) {
                // Asleep until the curtain moves again.
                snapshotFlow { curtain.progress != p || curtain.held }.first { it }
                last = 0L
                veil.string.resync()
            }
        }
    }
    return veil
}

/** Smoothly from 0 (at [a]) to 1 (at [b]). */
internal fun smooth(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

/** Blur behind a veil (Android 12+, animations on), [amount] 0..1. */
internal fun veilBlurs(lively: Boolean) = lively && Build.VERSION.SDK_INT >= 31

private fun lightOf() = if (Wu.palette.light) Color.White else Color(0xFFFFF4EE)

/**
 * The veil's edge as a path, from one side of the screen to the other, at
 * [y0] px plus the string; [corner] px rounds both ends toward the veil.
 * [close]: on to the far end of the veil ([far] px), to fill it.
 */
private fun edgePath(veil: Veil, w: Float, y0: Float, px: Float, corner: Float, close: Boolean, far: Float): Path {
    val s = veil.string
    val dir = veil.dir
    fun y(x: Float) = y0 + (if (veil.lively) s.at(x / w) * px else 0f)
    val p = Path()
    val r = corner.coerceAtMost(w / 2)
    if (r > 0f) {
        p.moveTo(0f, y(0f) + dir * r)
        p.quadraticBezierTo(0f, y(0f), r, y(r))
    } else p.moveTo(-2f, y(0f))
    val m = 48
    for (k in 1..m) {
        val x = r + (w - 2 * r) * k / m
        p.lineTo(x, y(x))
    }
    if (r > 0f) p.quadraticBezierTo(w, y(w), w, y(w) + dir * r) else p.lineTo(w + 2f, y(w))
    if (close) {
        p.lineTo(w + 2f, far)
        p.lineTo(-2f, far)
        p.close()
    }
    return p
}

/**
 * Behind the curtain's content: the shade it casts beyond its edge, then
 * the water itself ([fill]: colour and see-through, changing with the curtain).
 */
fun Modifier.veilBack(veil: Veil, edgeY: () -> Float, fill: () -> Color, corner: Float = 0f): Modifier = drawBehind {
    veil.frame
    veil.widthPx = size.width
    val y0 = edgeY()
    val w = size.width
    val px = density
    val dir = veil.dir
    val shade = 22f * px
    val dark = if (Wu.palette.light) 0.12f else 0.3f
    // The shade on what is below, outside the edge.
    val outside = if (dir > 0) y0 - 24f * px else y0 + 24f * px
    drawPath(
        edgePath(veil, w, y0, px, corner, close = true, far = outside),
        Brush.verticalGradient(listOf(Color.Black.copy(alpha = dark), Color.Transparent), startY = y0, endY = y0 - dir * shade),
    )
    val c = fill()
    if (c.alpha > 0.002f) drawPath(edgePath(veil, w, y0, px, corner, close = true, far = if (dir > 0) size.height + 4f else -4f), c)
}

/**
 * Over the curtain's content: the water's edge — a light band inside it
 * (the lens), the meniscus line and its echo — and the drops in the air.
 * [shown] 0..1 fades it all (an edge leaving the screen).
 */
fun Modifier.veilFront(veil: Veil, edgeY: () -> Float, shown: () -> Float = { 1f }, corner: Float = 0f): Modifier = drawWithContent {
    drawContent()
    veil.frame
    val k = shown()
    if (k <= 0.01f) return@drawWithContent
    val y0 = edgeY()
    val px = density
    val dir = veil.dir
    val light = lightOf()
    val edge = edgePath(veil, size.width, y0, px, corner, close = false, far = 0f)
    lens(edge, light, k, dir, px)
    drawPath(edge, light.copy(alpha = 0.75f * k), style = Stroke(1.3f * px))
    translate(top = dir * 3.5f * px) { drawPath(edge, light.copy(alpha = 0.16f * k), style = Stroke(1f * px)) }
    if (veil.lively) for (q in veil.string.drops) {
        val a = (q.life / WaterString.DROP_LIFE).coerceIn(0f, 1f)
        drawCircle(light.copy(alpha = 0.55f * a * k), q.r * px, Offset(q.x * px, q.y * px))
    }
}

/** The light caught just inside the edge, as through the water's rim. */
private fun DrawScope.lens(edge: Path, light: Color, k: Float, dir: Int, px: Float) {
    translate(top = dir * 5f * px) { drawPath(edge, light.copy(alpha = 0.07f * k), style = Stroke(9f * px)) }
    translate(top = dir * 11f * px) { drawPath(edge, light.copy(alpha = 0.035f * k), style = Stroke(6f * px)) }
}

/**
 * The curtain's content cut along the water's edge, in its own layer:
 * the edge at its top ([Veil.dir] 1) or its bottom (-1), [corner] px rounded.
 */
class VeilShape(private val veil: Veil, private val corner: Float = 0f, private val frame: Long = veil.frame) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val y0 = if (veil.dir > 0) 0f else size.height
        val far = if (veil.dir > 0) size.height + 4f else -4f
        return Outline.Generic(edgePath(veil, size.width, y0, density.density, corner, close = true, far = far))
    }

    override fun equals(other: Any?) = other is VeilShape && other.veil === veil && other.frame == frame && other.corner == corner
    override fun hashCode() = frame.hashCode()
}
