package app.wuos.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.asComposeRenderEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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
import kotlin.math.atan2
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
/**
 * How the drawers come and go: the silk sheet (on springs), or one of the
 * themes' passages, drawn straight from s: the drawers turning to spray
 * under a jellyfish, a sheet folding into an accordion, a black hole
 * swallowing them.
 */
enum class Passage { SILK, JELLY, ORIGAMI, HOLE }

class Cloth {
    val n = (COLS + 1) * (ROWS + 1)
    /** Which passage ([Passage.SILK] by default). */
    var kind = Passage.SILK
    /** Seconds of motion (the jellyfish's pulse, the folds' sway). */
    var time = 0f; private set
    /** The jellyfish's place, following the thumb's a little behind (0..1). */
    var jx = 0.5f; private set
    /** The passages' own light and shade at each point (the silk works them out from its folds). */
    private val lit = FloatArray(n); private val dim = FloatArray(n)
    /** The jellyfish's height (px), for its drawing: the spray starts under it. */
    var jy = 0f; private set
    /** The jellyfish's passage: how far each point has turned to spray (0 whole, 1 gone). */
    val ee = FloatArray(n)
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
        if (kind != Passage.SILK) { jx = gx; passage(s) } else targets(s)
        for (k in 0 until n) { px[k] = tx[k]; py[k] = ty[k]; vx[k] = 0f; vy[k] = 0f }
    }

    /** [dt] s of motion toward where [s] puts it. False once still. */
    fun step(dt: Float, s: Float): Boolean {
        if (kind != Passage.SILK) {
            // Drawn straight from s: where the curtain is, the passage is.
            time += dt
            jx += (gx - jx) * min(1f, dt * 4f)
            passage(s)
            for (k in 0 until n) { px[k] = tx[k]; py[k] = ty[k] }
            return false
        }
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
        if (kind != Passage.SILK) { lit.copyInto(light); dim.copyInto(dark); return }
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

    /** Where [s] puts each point (and its light and shade) for the themes' passages. */
    private fun passage(s: Float) {
        val q = w / 390f
        val wave = sin(PI.toFloat() * s)
        when (kind) {
            Passage.JELLY -> {
                // Nothing slides: the drawers stay where they are and turn to spray, from under the jellyfish
                // outward; what is going lifts a hair (the grain itself is the shader's, see GRAIN).
                jy = h * (0.2f - 0.06f * s)
                val x0 = jx * w
                for (k in 0 until n) {
                    val ax = rx[k]; val ay = ry[k]
                    val e = gone(ax, ay, s); ee[k] = e
                    tx[k] = ax + (ax - x0) / w * e * e * 10f * q
                    ty[k] = ay - e * e * 12f * q
                    lit[k] = 0f; dim[k] = 0f
                }
            }
            Passage.ORIGAMI -> {
                // Eight bands, folded like an accordion as it goes; each band a plane, lit or in shade by its side.
                val th = smooth(0f, 0.85f, s) * 1.45f
                val band = h / BANDS
                val ph = band * cos(th); val dz = band * sin(th)
                val base = h + smooth(0.8f, 1f, s) * h * 0.14f
                val far = w * 2.2f
                for (k in 0 until n) {
                    val ax = rx[k]; val ay = ry[k]
                    val b = ay / h * BANDS
                    val i = min(BANDS.toInt() - 1, b.toInt()); val fr = b - i
                    val z0 = if (i % 2 == 1) dz else 0f; val z1 = if (i % 2 == 1) 0f else dz
                    val z = z0 + (z1 - z0) * fr
                    val y = base - (BANDS - i) * ph + ph * fr
                    val scale = far / (far - z)
                    tx[k] = w / 2f + (ax - w / 2f) * scale
                    ty[k] = y - z * 0.12f
                    // A crease point takes the band above's side; the band's own points, its own.
                    val side = if (fr < 0.01f && i > 0) i - 1 else i
                    lit[k] = if (side % 2 == 0) 0.1f * sin(th) else 0f
                    dim[k] = if (side % 2 == 1) 0.42f * sin(th) else 0f
                }
            }
            Passage.HOLE -> {
                // The nearest goes first; each turns faster as it nears the hole under the thumb.
                val x0 = gx * w; val y0 = gy * h; val far = hypot(w, h) * 0.8f
                for (k in 0 until n) {
                    val dx = rx[k] - x0; val dy = ry[k] - y0
                    val r = hypot(dx, dy); val rn = min(1f, r / far)
                    val e = ((s * 1.8f - 0.8f * rn)).coerceIn(0f, 1f)
                    val ee = e * e * (3f - 2f * e)
                    val a = atan2(dy, dx) + 3.2f * ee.pow(1.4f) / (rn + 0.35f)
                    val rr = r * (1f - ee).pow(1.25f)
                    tx[k] = x0 + cos(a) * rr; ty[k] = y0 + sin(a) * rr
                    lit[k] = min(0.35f, ee * (1f - ee) * 1.6f)
                    dim[k] = min(0.85f, ee * 0.9f)
                }
            }
            Passage.SILK -> {}
        }
    }

    /**
     * How far the point at [x], [y] has turned to spray for [s] (0..1): the
     * front spreads from the jellyfish, ragged by a soft noise. The same sum
     * as the shader's (GRAIN), so the specks fly off where the grain goes.
     */
    fun gone(x: Float, y: Float, s: Float): Float {
        val d = hypot(x - jx * w, y - jy) / hypot(w, h) + 0.2f * valueNoise(x / w * 16f, y / h * 32f)
        return ((s * 1.75f - d) * 2.2f).coerceIn(0f, 1f)
    }

    private inline fun corners(i: Int, j: Int, f: (Int) -> Unit) {
        val a = j * (COLS + 1) + i
        f(a); f(a + 1); f(a + COLS + 1); f(a + COLS + 2)
    }

    companion object {
        const val COLS = 16
        /** 32: the origami's eight bands fall on rows. */
        const val ROWS = 32
        private const val BANDS = 8f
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
        if (lively && draped && !cloth.closing) smooth(liveFrom(), 1f, curtain.progress) else 1f

    /** From where the drawers themselves come in: later for a passage that moves them as a whole (less doubled). */
    internal fun liveFrom(): Float = if (cloth.kind == Passage.SILK) 0.75f else 0.88f
}

/** [passage]: how the drawers come and go; null, a plain slide. */
@Composable
fun rememberSilk(curtain: Curtain, passage: Passage? = Passage.SILK): Silk {
    val lively = rememberLively() && passage != null
    val layer = rememberGraphicsLayer()
    val silk = remember(curtain) { Silk(curtain, layer) }
    silk.lively = lively
    // Never changed in the middle of a motion.
    if (!silk.draped && passage != null) silk.cloth.kind = passage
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
 * see-through). The jellyfish's passage: the whole turns to fine grain
 * (Android 13 and later; before, a soft fade), with specks flying off.
 */
@Composable
fun SilkSheet(silk: Silk, fill: () -> Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val cloth = silk.cloth
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val picturePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val plain = remember { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) } }
    val buf = remember { Buffers(cloth.n) }
    val grain = remember { Grain() }
    val spray = remember { Spray() }
    Box(
        modifier.fillMaxSize()
            .onSizeChanged { cloth.size(it.width.toFloat(), it.height.toFloat()) }
            .drawWithContent {
                drawContent()
                // The jellyfish and its specks, over the drawers (never grained).
                if (!silk.lively || !silk.draped || cloth.kind != Passage.JELLY) { spray.clear(); return@drawWithContent }
                silk.frame
                val s = 1f - silk.curtain.progress
                spray.draw(this, cloth, s)
                if (s > 0f && s < 1f) jelly(cloth, s)
            },
    ) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val s = 1f - silk.curtain.progress
                    silk.frame
                    renderEffect = if (silk.lively && silk.draped && cloth.kind == Passage.JELLY && s > 0f && s < 1f)
                        grain.effect(size.width, size.height, cloth.jx * size.width, cloth.jy, s, 1.4f * density) else null
                }
                .drawBehind {
                    if (!silk.lively || !silk.draped) return@drawBehind
                    silk.frame // redrawn each frame of the motion
                    // The jellyfish's drawers all gone (the last frame, before the grain is off): nothing left to draw.
                    if (cloth.kind == Passage.JELLY && silk.curtain.progress <= 0f) return@drawBehind
                    cloth.shade(buf.light, buf.dark)
                    for (k in 0 until cloth.n) { buf.verts[2 * k] = cloth.px[k]; buf.verts[2 * k + 1] = cloth.py[k] }
                    val f = fill()
                    // No shader (before Android 13): the jellyfish's drawers fade softly where the spray goes.
                    val soft = cloth.kind == Passage.JELLY && !grain.on
                    for (k in 0 until cloth.n) {
                        val d = 1f - buf.dark[k]
                        val keep = if (soft) 1f - cloth.ee[k] else 1f
                        val fa = (f.alpha * keep * 255).toInt().coerceIn(0, 255)
                        buf.fill[k] = android.graphics.Color.argb(fa, (f.red * d * 255).toInt(), (f.green * d * 255).toInt(), (f.blue * d * 255).toInt())
                        val g = (d * 255).toInt()
                        buf.tone[k] = android.graphics.Color.argb((keep * 255).toInt(), g, g, g)
                        buf.shine[k] = (shineOf(cloth.kind) and 0xFFFFFF) or ((buf.light[k] * keep * 255).toInt().coerceIn(0, 255) shl 24)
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
                    // The black hole, over the sheet.
                    val s = 1f - silk.curtain.progress
                    if (cloth.kind == Passage.HOLE && s > 0f) hole(cloth, s)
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
                        val opening = !cloth.closing && silk.curtain.progress > silk.liveFrom()
                        if (!silk.lively || !silk.draped || (silk.picture == null && cloth.closing) || opening) drawLayer(silk.layer)
                    },
            ) { content() }
        }
    }
}

/** The light on the folds, by passage: warm on silk, sea-blue under the jellyfish, paper-white, the hole's glow. */
private fun shineOf(kind: Passage): Int = when (kind) {
    Passage.SILK -> 0xFFF6EC
    Passage.JELLY -> 0xBEF0FF
    Passage.ORIGAMI -> 0xFFFAF0
    Passage.HOLE -> 0xFFBE73
}

/**
 * The jellyfish over the drawers: a soft glowing bell that pulses, fine
 * threads under it. It fades in while swelling a little, and fades out the
 * same way; nothing in it is a hard line.
 */
private fun DrawScope.jelly(c: Cloth, s: Float) {
    val f0 = smooth(0.02f, 0.3f, s) * (1f - smooth(0.62f, 0.96f, s))
    if (f0 <= 0f) return
    val fade = f0 * f0 * (3f - 2f * f0)
    val w = c.w; val q = w / 390f; val t = c.time; val x = c.jx * w
    val grow = 0.9f + 0.1f * smooth(0f, 0.35f, s)
    val pulse = sin(t * 5f)
    val bw = w * 0.26f * grow * (1f + 0.06f * pulse); val bh = w * 0.17f * grow * (1f - 0.07f * pulse); val by = c.jy + bh * 0.4f
    for (i in 0 until 7) {
        val sx = x + (i - 3) * bw * 0.13f; val len = (58f + (i % 3) * 16f) * q; val sw = sin(t * 3.4f + i) * 6f * q
        val thread = Path().apply { moveTo(sx, by + 2f * q); cubicTo(sx + sw, by + len * 0.35f, sx - sw, by + len * 0.7f, sx + sw * 0.5f, by + len) }
        drawPath(thread, Brush.verticalGradient(listOf(Color(0x47FFCDEE), Color.Transparent), startY = by, endY = by + len), alpha = fade, style = Stroke(1.1f * q, cap = StrokeCap.Round))
    }
    val haloAt = Offset(x, by - bh * 0.3f)
    drawCircle(Brush.radialGradient(listOf(Color(0x3396E6FF), Color.Transparent), haloAt, bw), bw, haloAt, alpha = fade)
    val bell = Path().apply {
        moveTo(x - bw / 2f, by)
        cubicTo(x - bw / 2f, by - bh * 1.3f, x + bw / 2f, by - bh * 1.3f, x + bw / 2f, by)
        for (i in 0 until 8) {
            val fx = x + bw / 2f - (i + 1) * bw / 8f
            quadraticTo(fx + bw / 16f, by + (5f + 3f * sin(t * 5f + i)) * q, fx, by)
        }
    }
    val core = Offset(x, by - bh * 0.45f)
    drawPath(bell, Brush.radialGradient(0f to Color(0xCCFFE6F8), 0.4f to Color(0x73AFE6FF), 0.85f to Color(0x1F6EBEF0), 1f to Color.Transparent, center = core, radius = bw * 0.62f), alpha = fade)
    val glint = Offset(x - bw * 0.1f, by - bh * 0.7f)
    drawCircle(Brush.radialGradient(listOf(Color(0x52FFFFFF), Color.Transparent), glint, bw * 0.2f), bw * 0.2f, glint, alpha = fade)
}

/**
 * The specks of the jellyfish's passage, finer than a dot, faint, short-lived.
 * Closing, they lift off the front and drift away; opening, they gather from
 * just above and settle where the drawers come back. Faded out at both ends.
 */
private class Spray {
    private val max = 320
    private val x = FloatArray(max); private val y = FloatArray(max)
    private val a = FloatArray(max); private val b = FloatArray(max)   // closing: speed; opening: the offset it comes from
    private val tx = FloatArray(max); private val ty = FloatArray(max) // opening: where it lands
    private val life = FloatArray(max); private val span = FloatArray(max); private val r = FloatArray(max)
    private val out = BooleanArray(max)
    private var count = 0
    private var lastS = -1f
    private var last = 0L
    private val random = kotlin.random.Random(7)

    fun clear() { count = 0; lastS = -1f; last = 0L }

    fun draw(scope: DrawScope, c: Cloth, s: Float) {
        val now = System.nanoTime()
        val dt = if (last == 0L) 1 / 60f else ((now - last) / 1e9f).coerceIn(0.001f, 0.05f)
        last = now
        val ds = if (lastS < 0f) 0f else s - lastS
        lastS = s
        val u = c.w / 390f
        if (s > 0f && s < 1f && abs(ds) > 1e-5f) {
            val want = min(18, 2 + kotlin.math.ceil(abs(ds) * 1800f).toInt())
            var made = 0; var tries = 0
            while (made < want && tries < 120 && count < max) {
                tries++
                val k = random.nextInt(c.n)
                if (c.ee[k] < 0.1f || c.ee[k] > 0.75f) continue
                made++
                val i = count++
                val px = c.px[k] + (random.nextFloat() - 0.5f) * c.w / 20f
                val py = c.py[k] + (random.nextFloat() - 0.5f) * c.h / 40f
                out[i] = ds > 0f; life[i] = 0f; r[i] = (0.5f + random.nextFloat() * 0.8f) * u
                if (out[i]) {
                    x[i] = px; y[i] = py; a[i] = (random.nextFloat() - 0.5f) * 26f * u; b[i] = -(10f + random.nextFloat() * 34f) * u
                    span[i] = 0.7f + random.nextFloat() * 0.9f
                } else {
                    tx[i] = px; ty[i] = py; a[i] = (random.nextFloat() - 0.5f) * 30f * u; b[i] = -(12f + random.nextFloat() * 26f) * u
                    span[i] = 0.35f + random.nextFloat() * 0.35f
                }
            }
        }
        // Gone at both ends: nothing flying once the drawers are all gone or all back.
        val ends = smooth(0f, 0.08f, s) * (1f - smooth(0.9f, 1f, s))
        var i = 0
        while (i < count) {
            life[i] += dt
            if (life[i] > span[i]) { count--; copy(count, i); continue }
            val k = life[i] / span[i]
            val px: Float; val py: Float
            if (out[i]) {
                a[i] *= 1f - 1.6f * dt; b[i] *= 1f - 1.2f * dt
                a[i] += sin(life[i] * 5f + i) * 8f * u * dt
                x[i] += a[i] * dt; y[i] += b[i] * dt
                px = x[i]; py = y[i]
            } else {
                val e = 1f - (1f - k) * (1f - k) * (1f - k)
                px = tx[i] + a[i] * (1f - e); py = ty[i] + b[i] * (1f - e)
            }
            val alpha = sin(PI.toFloat() * k) * (if (out[i]) 0.45f else 0.35f) * ends
            val rad = r[i] * if (out[i]) 1f - k * 0.5f else 0.6f + 0.4f * k
            scope.drawCircle(SPECK, rad, Offset(px, py), alpha = alpha, blendMode = BlendMode.Plus)
            i++
        }
    }

    private fun copy(from: Int, to: Int) {
        x[to] = x[from]; y[to] = y[from]; a[to] = a[from]; b[to] = b[from]; tx[to] = tx[from]; ty[to] = ty[from]
        life[to] = life[from]; span[to] = span[from]; r[to] = r[from]; out[to] = out[from]
    }
}

private val SPECK = Color(0xFFC8F0FF)

/**
 * The jellyfish's grain (Android 13 and later): each speck of the drawers
 * goes once the spray's front (the same sum as [Cloth.gone]) passes its own
 * random threshold, with a faint glow on those about to go. Built once; if it
 * fails, [on] is false and the drawers fade softly instead.
 */
private class Grain {
    private val shader: Any? = if (Build.VERSION.SDK_INT >= 33) runCatching { make() }.getOrNull() else null
    val on: Boolean get() = shader != null

    fun effect(w: Float, h: Float, ox: Float, oy: Float, s: Float, size: Float): androidx.compose.ui.graphics.RenderEffect? =
        if (Build.VERSION.SDK_INT >= 33 && shader != null) runCatching { build(w, h, ox, oy, s, size) }.getOrNull() else null

    @RequiresApi(33)
    private fun make(): Any = RuntimeShader(GRAIN)

    @RequiresApi(33)
    private fun build(w: Float, h: Float, ox: Float, oy: Float, s: Float, size: Float): androidx.compose.ui.graphics.RenderEffect {
        val sh = shader as RuntimeShader
        sh.setFloatUniform("size", w, h)
        sh.setFloatUniform("origin", ox, oy)
        sh.setFloatUniform("s", s)
        sh.setFloatUniform("grain", size)
        return android.graphics.RenderEffect.createRuntimeShaderEffect(sh, "content").asComposeRenderEffect()
    }
}

private const val GRAIN = """
uniform shader content;
uniform float2 size;
uniform float2 origin;
uniform float s;
uniform float grain;
float hs(float2 p) {
    float3 q = fract(float3(p.x, p.y, p.x) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}
float vn(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hs(i), hs(i + float2(1.0, 0.0)), f.x), mix(hs(i + float2(0.0, 1.0)), hs(i + float2(1.0, 1.0)), f.x), f.y);
}
half4 main(float2 p) {
    float4 c = float4(content.eval(p));
    float d = length(p - origin) / length(size) + 0.2 * vn(p / size * float2(16.0, 32.0));
    float v = clamp((s * 1.75 - d) * 2.2, 0.0, 1.0) * 1.2;
    if (v < 0.002) return half4(c);
    float n = hs(floor(p / grain));
    float k = 1.0 - smoothstep(n - 0.1, n + 0.1, v);
    float ed = 1.0 - smoothstep(0.0, 0.14, abs(n - v));
    float3 rgb = c.rgb + float3(0.75, 0.95, 1.0) * c.a * ed * 0.3 * k;
    return half4(float4(rgb * k, c.a * k));
}
"""

/** The same hash as the shader's (GRAIN), so the cloth and the grain agree. */
private fun hash(x: Float, y: Float): Float {
    var a = fract(x * 0.1031f); var b = fract(y * 0.1031f); var c = fract(x * 0.1031f)
    val d = a * (b + 33.33f) + b * (c + 33.33f) + c * (a + 33.33f)
    a += d; b += d; c += d
    return fract((a + b) * c)
}

private fun fract(v: Float) = v - kotlin.math.floor(v)

/** A soft noise (0..1), the shader's vn. */
private fun valueNoise(x: Float, y: Float): Float {
    val ix = kotlin.math.floor(x); val iy = kotlin.math.floor(y)
    var fx = x - ix; var fy = y - iy
    fx = fx * fx * (3f - 2f * fx); fy = fy * fy * (3f - 2f * fy)
    val top = hash(ix, iy) + (hash(ix + 1f, iy) - hash(ix, iy)) * fx
    val bottom = hash(ix, iy + 1f) + (hash(ix + 1f, iy + 1f) - hash(ix, iy + 1f)) * fx
    return top + (bottom - top) * fy
}

/** The black hole under the thumb: a dark eye in a turning ring of light, growing as it swallows, gone once all is in. */
private fun DrawScope.hole(c: Cloth, s: Float) {
    val q = c.w / 390f; val t = c.time
    val at = Offset(c.gx * c.w, c.gy * c.h)
    val r = (8f + 26f * smooth(0f, 0.5f, s) * (1f - 0.5f * smooth(0.9f, 1f, s))) * q
    val fade = 1f - smooth(0.9f, 1f, s)
    if (fade <= 0f) return
    drawCircle(
        Brush.radialGradient(0f to Color(0x8CFFAA50), 0.4f to Color(0x40BE6EFF), 1f to Color.Transparent, center = at, radius = r * 3.2f),
        r * 3.2f, at, alpha = fade,
    )
    rotate(-20f, at) {
        for (i in 0 until 26) {
            val a = t * 2.2f + i * 0.2417f * PI.toFloat(); val rr = r * (1.35f + (i % 5) * 0.12f)
            drawCircle(if (i % 3 != 0) Color(0xE6FFC882) else Color(0xE6D2A0FF), 1.3f * q, Offset(at.x + cos(a) * rr * 1.5f, at.y + sin(a) * rr * 0.55f), alpha = fade)
        }
        drawOval(Color(0xCCFFD296), Offset(at.x - r * 1.9f, at.y - r * 0.6f), Size(r * 3.8f, r * 1.2f), alpha = fade, style = Stroke(1.5f * q))
    }
    drawCircle(Color.Black, r, at, alpha = fade)
    drawCircle(Color(0xB3FFF0DC), r * 1.06f, at, alpha = fade, style = Stroke(1f * q))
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
