package app.wuos.ui

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The drawers as a silk sheet: a grid of [COLS]×[ROWS] cells over the
 * screen, each point on a spring. Pulled off ([s] going to 1), the sheet
 * goes to one point on the floor under the thumb, the part held first, the
 * rest following, narrowing into a funnel of regular folds. Opened
 * ([s] going from 1 to 0), it comes out of the point under the thumb, the
 * part near it first, the far edge last.
 * Pure arithmetic (px), tested on its own; [SilkSheet] draws it.
 */
class Cloth {
    val n = (COLS + 1) * (ROWS + 1)
    /** Where each point lies on the open sheet (the drawers' picture is pinned there). */
    val rx = FloatArray(n); val ry = FloatArray(n)
    /** Where each point is now. */
    val px = FloatArray(n); val py = FloatArray(n)
    private val vx = FloatArray(n); private val vy = FloatArray(n)
    private val tx = FloatArray(n); private val ty = FloatArray(n)
    /** -1..1: the side of a fold each point is on (lit or in shade). */
    val fold = FloatArray(n)
    private val squeeze = FloatArray(n)
    private val cells = FloatArray(n)

    var w = 0f; private set
    var h = 0f; private set
    /** One unit of the design (a dp-like step: the screen's width / 360). */
    private var u = 1f
    /** Where the thumb took it (0..1 of the screen). */
    var gx = 0.5f
    var gy = 0.5f
    /** Pulled off (true) or unfolding (false): which part goes first. */
    var closing = true

    fun size(width: Float, height: Float) {
        if (width == w && height == h) return
        w = width; h = height; u = width / 360f
        for (j in 0..ROWS) for (i in 0..COLS) {
            val k = j * (COLS + 1) + i
            rx[k] = i * width / COLS; ry[k] = j * height / ROWS
        }
        cells.fill(0f)
        for (j in 0 until ROWS) for (i in 0 until COLS) corners(i, j) { cells[it]++ }
    }

    /** At once where [s] puts it (no spring): the start of a motion. */
    fun place(s: Float) {
        targets(s)
        for (k in 0 until n) { px[k] = tx[k]; py[k] = ty[k]; vx[k] = 0f; vy[k] = 0f }
    }

    /** [dt] s of motion toward where [s] puts it. False once still. */
    fun step(dt: Float, s: Float): Boolean {
        targets(s)
        val x0 = gx * w; val y0 = gy * h; val far = hypot(w, h)
        var moving = false
        repeat(2) {
            val d = dt / 2
            for (k in 0 until n) {
                // Stiffer near the hand, softer far away: the far edge trails.
                val near = 1f - min(1f, hypot(rx[k] - x0, ry[k] - y0) / far * 1.6f)
                val kk = K_FAR + (K_NEAR - K_FAR) * near
                val c = 2f * sqrt(kk) * DAMPING
                vx[k] += (kk * (tx[k] - px[k]) - c * vx[k]) * d
                vy[k] += (kk * (ty[k] - py[k]) - c * vy[k]) * d
                px[k] += vx[k] * d; py[k] += vy[k] * d
            }
        }
        for (k in 0 until n) if (abs(vx[k]) + abs(vy[k]) > 2f * u || abs(tx[k] - px[k]) + abs(ty[k] - py[k]) > 0.5f) { moving = true; break }
        return moving
    }

    private fun targets(s: Float) {
        if (!closing) { unfolding(s); return }
        val x0 = gx * w; val y0 = gy * h; val floor = h - 14f * u; val far = hypot(w, h)
        // The funnel's top rises as it is pulled: above, the sheet keeps its width; in it, it narrows to the point.
        // Laid out (s 0), it is below the screen: the sheet is flat, the drawers themselves.
        val top = h * (1f - 0.95f * s) - 20f * u * s
        for (k in 0 until n) {
            val ax = rx[k]; val ay = ry[k]
            val lag = 0.5f * hypot((ax - x0) * 0.8f, ay - y0) / far
            val t = if (closing) ((s - lag) / (1f - lag)).coerceIn(0f, 1f) else min(1f, s / (1f - lag * 0.25f))
            val e = t * t * (3f - 2f * t) * 0.55f + t * 0.45f
            val y = ay + (floor - ay) * e
            val q = ((y - top) / max(1f, floor - top)).coerceIn(0f, 1f)
            val wy = q * q * (3f - 2f * q)
            var x = x0 + (ax - x0) * (1f - 0.95f * wy.pow(GATHER))
            val ph = (ax / w) * FOLDS * 2f * PI.toFloat() + (ay / h) * 0.9f
            val fo = min(1f, wy * 3f) * (1f - wy * 0.7f)
            x += sin(ph) * FOLD_AMP * u * fo
            tx[k] = x; ty[k] = y; fold[k] = cos(ph) * fo
        }
    }

    /** Unfolding: the sheet comes out of the point under the thumb, the part near it first, the far edge last. */
    private fun unfolding(s: Float) {
        val x0 = gx * w; val y0 = gy * h; val far = hypot(w, h)
        for (k in 0 until n) {
            val ax = rx[k]; val ay = ry[k]
            val lag = 0.5f * hypot((ax - x0) * 0.8f, ay - y0) / far
            val t = min(1f, s / (1f - lag * 0.25f))
            val e = t * t * (3f - 2f * t) * 0.55f + t * 0.45f
            var x = x0 + (ax - x0) * (1f - e)
            val y = y0 + (ay - y0) * (1f - e)
            val ph = (ax / w) * FOLDS * 2f * PI.toFloat() + (ay / h) * 0.9f
            // Folded while it comes out; none left once all in the hand (a point) or laid out.
            val fo = min(1f, e * 3f) * min(1f, (1f - e) * 1.5f)
            x += sin(ph) * FOLD_AMP * u * fo
            tx[k] = x; ty[k] = y; fold[k] = cos(ph) * fo
        }
    }

    /**
     * Light (0..1) and shade (0..1) at each point: the lit side of a fold,
     * the other side and the cloth bunched up darker.
     */
    fun shade(light: FloatArray, dark: FloatArray) {
        val rest = (w / COLS) * (h / ROWS)
        squeeze.fill(0f)
        for (j in 0 until ROWS) for (i in 0 until COLS) {
            val a = j * (COLS + 1) + i; val b = a + 1; val c = a + COLS + 2; val e = a + COLS + 1
            val area = abs((px[c] - px[a]) * (py[e] - py[b]) - (px[e] - px[b]) * (py[c] - py[a])) / 2f
            val q = max(0f, 1f - area / max(1f, rest))
            corners(i, j) { squeeze[it] += q }
        }
        for (k in 0 until n) {
            light[k] = max(0f, fold[k]) * SHEEN
            dark[k] = min(0.9f, max(0f, -fold[k]) * 0.32f + squeeze[k] / max(1f, cells[k]) * 0.22f)
        }
    }

    private inline fun corners(i: Int, j: Int, f: (Int) -> Unit) {
        val a = j * (COLS + 1) + i
        f(a); f(a + 1); f(a + COLS + 1); f(a + COLS + 2)
    }

    companion object {
        const val COLS = 16
        const val ROWS = 30
        private const val FOLDS = 7f
        private const val FOLD_AMP = 14f
        private const val GATHER = 0.9f
        private const val K_NEAR = 300f
        private const val K_FAR = 60f
        private const val DAMPING = 0.5f
        private const val SHEEN = 0.2f
    }
}

/**
 * A curtain's silk sheet: its [Cloth], moved each frame while the curtain
 * moves or the cloth settles, asleep otherwise. [draped]: on the move, the
 * cloth is drawn (keep the sheet on screen until it is false again).
 * [lively] off (animations off, battery saving): no cloth, a plain slide.
 */
class Silk internal constructor(val curtain: Curtain, internal val layer: GraphicsLayer) {
    internal val cloth = Cloth()
    internal var frame by mutableLongStateOf(0L)
    var draped by mutableStateOf(false); internal set
    internal var picture by mutableStateOf<Bitmap?>(null)
    internal var lively = true

    /**
     * Opening: the drawers themselves come in over the cloth at the end (0..1),
     * so the search, the keyboard and the list are live at once, never waiting
     * for the cloth's far edge to be still. 1 otherwise.
     */
    internal fun live(): Float =
        if (lively && draped && !cloth.closing) smooth(LIVE_FROM, 1f, curtain.progress) else 1f

    internal companion object { const val LIVE_FROM = 0.75f }
}

@Composable
fun rememberSilk(curtain: Curtain, on: Boolean = true): Silk {
    val lively = rememberLively() && on
    val layer = rememberGraphicsLayer()
    val silk = remember(curtain) { Silk(curtain, layer) }
    silk.lively = lively
    LaunchedEffect(silk, lively) {
        if (!lively) return@LaunchedEffect
        val cloth = silk.cloth
        var shot: Job? = null
        fun takeHold() {
            cloth.closing = curtain.progress > 0.5f
            cloth.gx = curtain.thumbX
            cloth.gy = curtain.thumbY
        }
        while (true) {
            // Asleep until the curtain moves.
            snapshotFlow { curtain.progress > 0f && curtain.progress < 1f }.first { it }
            if (cloth.w <= 0f) { delay(16); continue }
            takeHold()
            cloth.place(1f - curtain.progress)
            // The drawers' picture, as they are now (or as they open), once drawn.
            silk.picture = null
            shot?.cancel()
            shot = launch {
                withFrameNanos { }; withFrameNanos { }
                silk.picture = runCatching { layer.toImageBitmap().asAndroidBitmap() }.getOrNull()
            }
            silk.draped = true
            var last = 0L
            var wasHeld = curtain.held
            while (true) {
                val still = withFrameNanos { t ->
                    val dt = if (last == 0L) 1 / 60f else ((t - last) / 1e9f).coerceIn(0.001f, 0.033f)
                    last = t
                    if (curtain.held && !wasHeld) takeHold()
                    wasHeld = curtain.held
                    if (curtain.held) cloth.gx += (curtain.thumbX - cloth.gx) * 0.15f
                    val moving = cloth.step(dt, 1f - curtain.progress)
                    silk.frame++
                    val p = curtain.progress
                    // Opened: done (the drawers themselves are over it by now); pulled off: once the cloth is still.
                    !curtain.held && ((p == 1f && !cloth.closing) || (!moving && (p == 0f || p == 1f)))
                }
                if (still) break
            }
            shot?.cancel()
            silk.draped = false
            silk.picture = null
        }
    }
    return silk
}

/**
 * The drawers ([content]) on [silk]: still, they are themselves; on the
 * move, their picture on the cloth, over [fill] (the sheet's own colour,
 * see-through).
 */
@Composable
fun SilkSheet(silk: Silk, fill: () -> Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val cloth = silk.cloth
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val picturePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val plain = remember { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) } }
    val buf = remember { Buffers(cloth.n) }
    Box(
        modifier.fillMaxSize()
            .onSizeChanged { cloth.size(it.width.toFloat(), it.height.toFloat()) }
            .drawBehind {
                if (!silk.lively || !silk.draped) return@drawBehind
                silk.frame // redrawn each frame of the motion
                cloth.shade(buf.light, buf.dark)
                for (k in 0 until cloth.n) { buf.verts[2 * k] = cloth.px[k]; buf.verts[2 * k + 1] = cloth.py[k] }
                val f = fill()
                val fa = (f.alpha * 255).toInt().coerceIn(0, 255)
                for (k in 0 until cloth.n) {
                    val d = 1f - buf.dark[k]
                    buf.fill[k] = android.graphics.Color.argb(fa, (f.red * d * 255).toInt(), (f.green * d * 255).toInt(), (f.blue * d * 255).toInt())
                    val g = (d * 255).toInt()
                    buf.tone[k] = android.graphics.Color.argb(255, g, g, g)
                    buf.shine[k] = android.graphics.Color.argb((buf.light[k] * 255).toInt().coerceIn(0, 255), 255, 246, 236)
                }
                drawIntoCanvas { c ->
                    val nc = c.nativeCanvas
                    // The sheet's colour, then the drawers on it, then the light on the folds.
                    nc.drawBitmapMesh(plain, Cloth.COLS, Cloth.ROWS, buf.verts, 0, buf.fill, 0, paint)
                    // The picture gives way to the drawers themselves as they come in.
                    picturePaint.alpha = ((1f - (if (cloth.closing) 0f else silk.live())) * 255).toInt().coerceIn(0, 255)
                    silk.picture?.let { nc.drawBitmapMesh(it, Cloth.COLS, Cloth.ROWS, buf.verts, 0, buf.tone, 0, picturePaint) }
                    nc.drawBitmapMesh(plain, Cloth.COLS, Cloth.ROWS, buf.verts, 0, buf.shine, 0, paint)
                }
            },
    ) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    if (!silk.lively) translationY = (1f - silk.curtain.progress) * size.height
                    alpha = silk.live()
                }
                .drawWithContent {
                    // Kept as a picture for the cloth; shown as itself when still, while closing until pictured, and at the end of opening.
                    silk.layer.record { this@drawWithContent.drawContent() }
                    val opening = !cloth.closing && silk.curtain.progress > Silk.LIVE_FROM
                    if (!silk.lively || !silk.draped || (silk.picture == null && cloth.closing) || opening) drawLayer(silk.layer)
                },
        ) { content() }
    }
}

/** The arrays the cloth is drawn from, kept between frames. */
private class Buffers(n: Int) {
    val verts = FloatArray(n * 2)
    val light = FloatArray(n)
    val dark = FloatArray(n)
    val fill = IntArray(n)
    val tone = IntArray(n)
    val shine = IntArray(n)
}
