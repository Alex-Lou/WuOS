package app.wuos.keyboard

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** What a touch throws out of its key, by style (as in the « Claviers, version forte » mock-up). */
internal enum class Fx { NONE, FROST, GLITCH, BOLT, PRISM, GRIND, RIPPLE, INK, COMET, CONFETTI, STAMP, PETALS, PEARLS, GOLD }

/** What drifts over the keyboard while one types. */
internal enum class Drift { SNOW, RAIN, PETALS, BUBBLES }

/**
 * The particles over the keys: each touch throws its style's burst, and a
 * few drift by while typing (only then: still, nothing moves, nothing is drawn).
 * Distances are in dp ([u] px each) and time in frames of 1/60 s, as in the
 * mock-up. [strength] (« Effet au toucher ») thins the many small bits out
 * and makes everything paler; 0 throws nothing.
 */
internal class Sparks {
    private enum class S { DOT, SQ, RING, IRIS, BLOB, SHARD, SPARK, STAR, CHAR, SLICE, BOLT, BOX, PETAL, BUBBLE, COMET, ORBIT }

    private class P(
        val s: S, var x: Float, var y: Float, val life: Float, var col: Color,
        var vx: Float = 0f, var vy: Float = 0f, val g: Float = 0f, val drag: Float = 1f,
        var rot: Float = 0f, val vr: Float = 0f, var r: Float = 3f, val gr: Float = 0f, val a: Float = 1f,
        val sway: Float = 0f, val ph: Float = 0f, val lw: Float = 2f, val drift: Boolean = false,
        val x2: Float = 0f, val y2: Float = 0f, val w: Float = 0f, val h: Float = 0f, val ch: String = "", var delay: Float = 0f,
    ) {
        var t = 0f
        /** « Fondu »: the colour it ends in. */
        var col2: Color? = null
        // Orbit (Prune & or): its centre rises, its radius grows.
        var cx = x; var cy = y; var an = 0f; var spin = 0f; var rr = 0f; var up = 0f; var grow = 0f
        val trail = ArrayList<Offset>()
    }

    private val all = ArrayList<P>()
    /** One path for every shape drawn (rewound each time): no new path per particle per frame. */
    private val path = Path()
    /** Typing goes on until then (ms): the drift keeps coming. */
    var driftUntil = 0L
        private set
    private var driftClock = 0f

    val alive: Boolean get() = all.isNotEmpty()

    /** How many particles are alive (never more than [MAX]). */
    val count: Int get() = all.size

    /** The style's colours turned round the wheel by this many degrees (« Du thème »). */
    var shift = 0f
    /** One colour for every particle (« Les miennes »), else null. */
    var only: Color? = null
    /** A second colour with [only]: each particle one or the other, or ([fade]) each going from [only] to this one. Néon's arcs: their halo. */
    var second: Color? = null
    var fade = false

    /**
     * What this phone can afford right now ([EffectBudget.factor], 1 = all): fewer bits per touch, fewer
     * alive at once and the simple drawing sooner as it goes down; 0 = no particles. On top of the user's
     * strength, which keeps setting how pale they are: a slow phone gets fewer particles, not greyer ones.
     */
    var budget = 1f
        set(v) { field = if (v.isNaN()) 1f else v.coerceIn(0f, 1f) }
    /** The live cap at this budget (never below a couple of bursts' single marks while particles are on). */
    private val cap: Int get() = if (budget <= 0f) 0 else maxOf(MIN_CAP, (MAX * budget).toInt())

    /** [q] in the colours chosen (« Les miennes »), if any. */
    private fun mine(q: P) {
        val a = only ?: return
        val b = second
        q.col = if (b != null && !fade && rnd.nextBoolean()) b else a
        q.col2 = if (b != null && fade) b else null
    }

    /** A colour of the style's own, in the theme's hues. */
    private fun h(c: Color) = if (shift == 0f) c else hueShift(c, shift)
    /** The same, or the one colour chosen for every particle. */
    private fun tone(c: Color) = only ?: h(c)

    private val rnd = Random.Default
    private fun R(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)
    private fun <T> pick(vararg c: T) = c[rnd.nextInt(c.size)]

    /** A key touched, at ([kx], [ky]) its centre, [kw] × [kh] (px); [near] other keys' centres (Néon's arcs). */
    fun burst(fx: Fx, tint: Color, kx: Float, ky: Float, kw: Float, kh: Float, width: Float, near: List<Offset>, strength: Float, u: Float, now: Long) {
        if (strength <= 0f || budget <= 0f || fx == Fx.NONE) return
        driftUntil = now + DRIFT_MS
        val alpha = 0.55f + 0.45f * strength
        // The many small bits are thinned out; the single marks (ring, ink, frame, arc, comet) always come.
        // At the cap, the oldest bit goes (nearly faded by then): typing fast never piles up more than [MAX] to move
        // and draw each frame, yet each new touch still shows its own burst.
        val keep = strength * budget
        fun add(p: P, many: Boolean = true) {
            if (many && rnd.nextFloat() > keep) return
            while (all.isNotEmpty() && all.size >= cap) all.removeAt(0)
            all += p.also { q -> mine(q) }
        }
        fun ang() = R(0f, TAU)
        when (fx) {
            Fx.FROST -> {
                add(P(S.BLOB, kx, ky, 26f, h(Color(0xFFC8D7FF)), r = 6 * u, gr = 2.2f * u, a = alpha), false)
                repeat(12) { val an = ang(); val sp = R(2.5f, 5.5f) * u
                    add(P(S.SHARD, kx, ky, R(26f, 40f), h(pick(Color(0xFFE6EEFF), Color(0xFFA9C2FF), Color(0xFFCFE0FF))), vx = cos(an) * sp, vy = sin(an) * sp, drag = .92f, rot = an, r = R(5f, 9f) * u, a = alpha)) }
            }
            Fx.GLITCH -> {
                repeat(3) { add(P(S.SLICE, 0f, ky + R(-kh, kh), R(6f, 12f), h(pick(CYAN, MAGENTA, YELLOW)), w = width, h = R(2f, 6f) * u, a = alpha * .55f)) }
                repeat(9) { add(P(S.CHAR, kx + R(-kw / 2, kw / 2), ky, R(30f, 50f), h(pick(CYAN, MAGENTA, YELLOW)), vx = R(-.6f, .6f) * u, vy = R(-3.5f, -1.5f) * u, r = pick(11f, 13f, 15f), ch = pick("0", "1", "<", ">", "/", "#", "{", "}", "$", "&"), a = alpha)) }
            }
            Fx.BOLT -> {
                near.shuffled().take(2).forEachIndexed { i, n -> add(P(S.BOLT, kx, ky, 12f, h(if (i == 0) NEON_PINK else NEON_CYAN), x2 = n.x, y2 = n.y, a = alpha), false) }
                add(P(S.RING, kx, ky, 18f, h(NEON_PINK), r = 8 * u, gr = 3.2f * u, lw = 2 * u, a = alpha), false)
            }
            Fx.PRISM -> repeat(14) { val an = ang(); val sp = R(1f, 3.2f) * u
                add(P(S.STAR, kx, ky, R(30f, 50f), h(Color.hsl(R(0f, 360f), .9f, .75f)), vx = cos(an) * sp, vy = sin(an) * sp - .6f * u, drag = .95f, r = R(2.5f, 5f) * u, a = .8f * alpha)) }
            Fx.GRIND -> repeat(22) { val an = R((-PI * .95).toFloat(), (-PI * .05).toFloat()); val sp = R(4f, 9f) * u
                add(P(S.SPARK, kx, ky + kh * .3f, R(18f, 34f), h(pick(Color(0xFFFFB347), Color(0xFFFF6A13), Color(0xFFFFE08A))), vx = cos(an) * sp, vy = sin(an) * sp, g = .35f * u, lw = R(1.2f, 2.2f) * u, a = alpha)) }
            Fx.RIPPLE -> {
                add(P(S.RING, kx, ky, 22f, tint, r = 6 * u, gr = 3 * u, lw = 3 * u, a = alpha), false)
                add(P(S.RING, kx, ky, 26f, tint, r = 2 * u, gr = 2.2f * u, lw = 2 * u, a = alpha, delay = 5f), false)
                val light = lerpTo(tint, Color.White, .35f)
                for (j in 0 until 8) { val an = j / 8f * TAU; add(P(S.DOT, kx, ky, 24f, light, vx = cos(an) * 3.2f * u, vy = sin(an) * 3.2f * u, drag = .9f, r = 2.6f * u, a = alpha)) }
            }
            Fx.INK -> {
                add(P(S.BLOB, kx, ky, 30f, tint, r = 8 * u, gr = 2.6f * u, a = alpha), false)
                val light = lerpTo(tint, Color.White, .3f)
                repeat(6) { val an = ang(); val sp = R(2f, 4.5f) * u; add(P(S.DOT, kx, ky, R(28f, 40f), light, vx = cos(an) * sp, vy = sin(an) * sp, drag = .88f, r = R(2f, 4.5f) * u, a = alpha)) }
            }
            Fx.COMET -> {
                add(P(S.COMET, kx, ky, 34f, h(Color(0xFFFFD56B)), vx = R(-1.2f, 1.2f) * u, vy = -7.5f * u, drag = .97f, r = 5 * u, a = alpha), false)
                repeat(8) { add(P(S.STAR, kx + R(-14f, 14f) * u, ky, R(26f, 40f), h(pick(Color(0xFFFFB36B), Color(0xFFFF6A88), Color(0xFFFFD56B), Color(0xFFC58BFF))), vx = R(-1.5f, 1.5f) * u, vy = R(-2f, 0f) * u, g = .08f * u, r = R(2f, 3.5f) * u, a = alpha)) }
            }
            Fx.CONFETTI -> repeat(18) {
                add(P(if (rnd.nextInt(3) == 0) S.SQ else S.DOT, kx, ky, R(36f, 55f), h(pick(Color(0xFFFF9EC0), Color(0xFF8FE0C4), Color(0xFFFFE07A), Color(0xFFC4B1FF), Color(0xFF8FD1FF))),
                    vx = R(-3.5f, 3.5f) * u, vy = R(-7.5f, -3f) * u, g = .28f * u, drag = .985f, rot = ang(), vr = R(-.3f, .3f), r = R(3f, 5.5f) * u, a = alpha))
            }
            Fx.STAMP -> {
                add(P(S.BOX, kx, ky, 14f, tint, w = kw, h = kh, gr = 3 * u, lw = 4 * u, a = alpha), false)
                for ((dx, dy) in listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f)) add(P(S.SQ, kx, ky, 18f, tint, vx = dx * 4.5f * u, vy = dy * 3.5f * u, drag = .9f, r = 5 * u, a = alpha))
            }
            Fx.PETALS -> repeat(11) {
                add(P(S.PETAL, kx + R(-8f, 8f) * u, ky, R(70f, 110f), h(pick(Color(0xFFFFC1D0), Color(0xFFF7A6BB), Color(0xFFFFD9E2), Color(0xFFF08AA6))),
                    vx = R(-3f, 3f) * u, vy = R(-6.5f, -2.5f) * u, g = .07f * u, drag = .97f, rot = ang(), vr = R(-.12f, .12f), sway = R(.4f, 1.1f) * u, ph = ang(), r = R(5f, 8f) * u, a = alpha))
            }
            Fx.PEARLS -> {
                add(P(S.IRIS, kx, ky, 24f, tint, r = 6 * u, gr = 2.4f * u, lw = 2.5f * u, a = alpha), false)
                repeat(7) { add(P(S.BUBBLE, kx + R(-10f, 10f) * u, ky, R(50f, 75f), tint, vy = R(-2.6f, -1.2f) * u, sway = R(.6f, 1.4f) * u, ph = ang(), r = R(3.5f, 7.5f) * u, a = alpha)) }
            }
            Fx.GOLD -> {
                repeat(22) {
                    val p = P(S.ORBIT, kx, ky, R(40f, 60f), h(pick(Color(0xFFF3D39D), Color(0xFFFFE9C2), Color(0xFFD9AB63))), r = R(1.2f, 2.4f) * u, a = alpha)
                    p.an = ang(); p.spin = R(.12f, .22f); p.rr = R(2f, 8f) * u; p.up = R(1.1f, 2.1f) * u; p.grow = R(.6f, 1.2f) * u
                    add(p)
                }
                repeat(3) { add(P(S.STAR, kx + R(-16f, 16f) * u, ky - R(6f, 18f) * u, 40f, h(Color(0xFFFFE9C2)), vy = -.6f * u, r = R(4f, 6f) * u, a = alpha)) }
            }
            Fx.NONE -> {}
        }
    }

    /** One step of [f] frames: everything moves, the drift comes while typing, the finished go. */
    fun step(f: Float, drift: Drift?, w: Float, h: Float, strength: Float, u: Float, now: Long) {
        // The budget lowered mid-burst: the oldest (most faded) go at once, so the next frames are cheaper.
        val limit = cap
        while (all.size > limit) all.removeAt(0)
        if (drift != null && strength > 0f && budget > 0f && now < driftUntil) {
            driftClock += f
            val every = 26f / (strength * budget)
            while (driftClock >= every) { driftClock -= every; spawnDrift(drift, w, h, u) }
        }
        val it = all.iterator()
        while (it.hasNext()) {
            val p = it.next()
            if (p.delay > 0f) { p.delay -= f; continue }
            p.t += f
            if (p.t > p.life) { it.remove(); continue }
            if (p.s == S.ORBIT) {
                p.an += p.spin * f; p.rr += p.grow * f; p.cy -= p.up * f
                p.x = p.cx + cos(p.an) * p.rr; p.y = p.cy + sin(p.an) * p.rr * .45f
                continue
            }
            val d = p.drag.pow(f)
            p.vx *= d; p.vy = p.vy * d + p.g * f
            p.x += (p.vx + if (p.sway != 0f) sin(p.t * .06f + p.ph) * p.sway else 0f) * f
            p.y += p.vy * f
            p.rot += p.vr * f
            if (p.s != S.BOX) p.r += p.gr * f
            if (p.s == S.COMET) { p.trail += Offset(p.x, p.y); if (p.trail.size > 14) p.trail.removeAt(0) }
        }
    }

    private fun spawnDrift(d: Drift, w: Float, h: Float, u: Float) {
        if (all.size >= cap) return
        all += when (d) {
            Drift.SNOW -> P(S.DOT, R(0f, w), -4 * u, h / (.7f * u), h(Color(0xFFDFE8FF)), vx = R(-.3f, .3f) * u, vy = R(.5f, 1.1f) * u, r = R(1f, 2.2f) * u, a = .6f, drift = true)
            Drift.PETALS -> P(S.PETAL, R(-20 * u, w), -10 * u, h / (.8f * u), h(pick(Color(0xFFFFC1D0), Color(0xFFFFD9E2))), vx = R(.3f, 1f) * u, vy = R(.6f, 1.2f) * u, rot = R(0f, TAU), vr = R(-.04f, .04f), sway = R(.3f, .8f) * u, ph = R(0f, TAU), r = R(4f, 6f) * u, a = .7f, drift = true)
            Drift.BUBBLES -> P(S.BUBBLE, R(0f, w), h + 6 * u, h / (.45f * u), Color.White, vy = R(-.7f, -.4f) * u, sway = R(.4f, .9f) * u, ph = R(0f, TAU), r = R(2.5f, 5f) * u, a = .55f, drift = true)
            Drift.RAIN -> P(S.CHAR, R(0f, w), -10 * u, h / (1.6f * u), h(CYAN), vy = R(1.5f, 2.5f) * u, r = 11f, ch = pick("0", "1"), a = .25f, drift = true)
        }.also { q -> mine(q) }
    }

    fun draw(scope: DrawScope, measurer: TextMeasurer, u: Float) = with(scope) {
        // Many alive at once (typing fast with « Fort »): the dearest shapes drawn the simple way (a disc for a
        // gradient blob, a star, a petal, a bubble; one stroke for an arc or a trail), each frame cheap enough
        // on a mid-range phone. Nobody sees the difference in a crowd of fading bits.
        // A lower budget switches to it sooner.
        val busy = all.size > BUSY * budget
        for (p in all) {
            if (p.delay > 0f) continue
            val f = p.t / p.life
            val a = (p.a * if (p.drift) min(1f, min((1 - f) * 4, p.t / 20f)) else 1 - f * f).coerceIn(0f, 1f)
            if (a <= 0f) continue
            // Two colours in « Fondu »: from the first to the second over its life.
            val base = p.col2?.let { androidx.compose.ui.graphics.lerp(p.col, it, f) } ?: p.col
            val c = base.copy(alpha = base.alpha * a)
            val at = Offset(p.x, p.y)
            when (p.s) {
                S.DOT, S.ORBIT -> drawCircle(c, p.r, at)
                S.SQ -> rotate(p.rot * DEG, at) { drawRect(c, Offset(p.x - p.r, p.y - p.r * .7f), Size(p.r * 2, p.r * 1.4f)) }
                S.RING -> drawCircle(c, p.r, at, style = Stroke(p.lw))
                S.IRIS -> drawCircle((only ?: Color.hsl((280f + p.t * 6) % 360f, .8f, .75f)).copy(alpha = a), p.r, at, style = Stroke(p.lw))
                S.BLOB -> if (busy) drawCircle(p.col.copy(alpha = .3f * a), p.r * .7f, at) else drawCircle(Brush.radialGradient(listOf(p.col.copy(alpha = .55f * a), p.col.copy(alpha = 0f)), at, p.r), p.r, at)
                S.SHARD -> if (busy) drawCircle(c, p.r * .4f, at) else rotate(p.rot * DEG, at) {
                    drawPath(path.apply { rewind(); moveTo(p.x + p.r, p.y); lineTo(p.x - p.r * .5f, p.y + p.r * .32f); lineTo(p.x - p.r * .5f, p.y - p.r * .32f); close() }, c)
                }
                S.SPARK -> drawLine(c, at, Offset(p.x - p.vx * 2.2f, p.y - p.vy * 2.2f), p.lw, StrokeCap.Round)
                S.STAR -> {
                    val r = p.r * (1 - f * .4f)
                    if (busy) drawCircle(c, r * .55f, at) else drawPath(path.apply {
                        rewind()
                        for (j in 0 until 8) {
                            val an = j / 8f * TAU + p.t * .05f
                            val rr = if (j % 2 == 1) r * .3f else r
                            val x = p.x + cos(an) * rr; val y = p.y + sin(an) * rr
                            if (j == 0) moveTo(x, y) else lineTo(x, y)
                        }
                        close()
                    }, c)
                }
                S.CHAR -> {
                    // Measured in white once per glyph and size (the measurer keeps it), then painted its colour.
                    val t = measurer.measure(p.ch, TextStyle(color = Color.White, fontSize = p.r.sp, fontWeight = FontWeight.SemiBold))
                    drawText(t, color = c, topLeft = Offset(p.x, p.y - t.size.height))
                }
                S.SLICE -> drawRect(c, Offset(p.x + R(-6f, 6f) * u, p.y), Size(p.w, p.h))
                S.BOLT -> {
                    path.apply {
                        rewind()
                        moveTo(p.x, p.y)
                        for (j in 1 until 6) { val q = j / 6f; lineTo(p.x + (p.x2 - p.x) * q + R(-7f, 7f) * u, p.y + (p.y2 - p.y) * q + R(-7f, 7f) * u) }
                        lineTo(p.x2, p.y2)
                    }
                    // A soft glow under the arc, then the arc itself, white-hot at its core.
                    // In two colours of mine: the arc in the first, its halo in the second.
                    val halo = second?.takeIf { only != null }
                    val arc = if (halo != null) only!!.copy(alpha = a) else c
                    if (!busy) drawPath(path, (halo ?: c).copy(alpha = .3f * a), style = Stroke(7 * u, cap = StrokeCap.Round))
                    drawPath(path, arc, style = Stroke(2 * u, cap = StrokeCap.Round))
                    if (!busy) drawPath(path, Color.White.copy(alpha = .6f * a), style = Stroke(.8f * u, cap = StrokeCap.Round))
                }
                S.BOX -> {
                    val g = p.t * p.gr
                    drawRect(c, Offset(p.x - p.w / 2 - g, p.y - p.h / 2 - g), Size(p.w + 2 * g, p.h + 2 * g), style = Stroke(p.lw))
                }
                S.PETAL -> if (busy) drawCircle(c, p.r * .6f, at) else withTransform({ rotate(p.rot * DEG, at); scale(1f, .55f + .45f * abs(sin(p.t * .08f + p.ph)), at) }) {
                    drawPath(path.apply {
                        rewind()
                        moveTo(p.x - p.r, p.y)
                        quadraticTo(p.x, p.y - p.r * 1.1f, p.x + p.r, p.y)
                        quadraticTo(p.x + p.r * .4f, p.y + p.r * .2f, p.x + p.r * .6f, p.y + p.r * .55f)
                        quadraticTo(p.x, p.y + p.r * .9f, p.x - p.r, p.y)
                        close()
                    }, c)
                }
                S.BUBBLE -> if (busy) drawCircle(Color.White.copy(alpha = .5f * a), p.r, at, style = Stroke(1.4f * u)) else {
                    drawCircle(Color.White.copy(alpha = .35f * a), p.r, at)
                    drawCircle((only ?: Color.hsl((p.t * 4 + p.ph * 60) % 360f, .7f, .72f)).copy(alpha = a), p.r, at, style = Stroke(1.4f * u))
                    drawCircle(Color.White.copy(alpha = .9f * a), p.r * .25f, Offset(p.x - p.r * .35f, p.y - p.r * .35f))
                }
                S.COMET -> {
                    if (p.trail.size > 1) {
                        path.apply { rewind(); moveTo(p.trail[0].x, p.trail[0].y); for (o in p.trail) lineTo(o.x, o.y); lineTo(p.x, p.y) }
                        if (busy) drawPath(path, tone(Color(0xFFFF6A88)).copy(alpha = .6f * a), style = Stroke(p.r, cap = StrokeCap.Round))
                        else drawPath(path, Brush.linearGradient(listOf(tone(Color(0xFFC58BFF)).copy(alpha = 0f), tone(Color(0xFFFF6A88)).copy(alpha = .8f * a), tone(Color(0xFFFFD56B)).copy(alpha = a)), p.trail[0], at), style = Stroke(p.r, cap = StrokeCap.Round))
                    }
                    drawCircle(tone(Color(0xFFFFF3D6)).copy(alpha = a), p.r * .8f, at)
                }
            }
        }
    }

    companion object {
        /** After the last touch, the drift keeps coming this long (then stops: nothing runs on a still keyboard). */
        const val DRIFT_MS = 3500L
        /**
         * The most particles alive at once. Each is drawn every frame on the main thread (paths,
         * gradients, text); a mid-range phone typing fast with « Fort » used to reach 300 and drop
         * frames, delaying the letters too. About five bursts' worth is plenty to see.
         */
        const val MAX = 120
        /** Above this many alive, each is drawn the simple way (see [draw]). */
        const val BUSY = 60
        /** The live cap never goes below this while particles are on at all. */
        private const val MIN_CAP = 24
        private const val TAU = (PI * 2).toFloat()
        private const val DEG = (180 / PI).toFloat()
        private val CYAN = Color(0xFF00F0FF)
        private val MAGENTA = Color(0xFFFF2BD6)
        private val YELLOW = Color(0xFFF5E600)
        private val NEON_PINK = Color(0xFFFF3EA5)
        private val NEON_CYAN = Color(0xFF00E5FF)

        private fun lerpTo(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

        /** Keys whose centre is within 2.6 key widths of ([x], [y]) (Néon's arcs jump to two of them). */
        fun neighbours(centres: List<Offset>, x: Float, y: Float, keyWidth: Float): List<Offset> =
            centres.filter { val d = hypot(it.x - x, it.y - y); d > 1f && d < keyWidth * 2.6f }
    }
}

/**
 * [c] turned [degrees] round the colour wheel, keeping how light and how
 * vivid it is (a grey stays grey): the style's colours, in the theme's hue.
 */
internal fun hueShift(c: Color, degrees: Float): Color {
    val max = maxOf(c.red, c.green, c.blue)
    val min = minOf(c.red, c.green, c.blue)
    val d = max - min
    if (d < 1e-4f) return c
    val hue = when (max) {
        c.red -> 60f * (((c.green - c.blue) / d) % 6f)
        c.green -> 60f * ((c.blue - c.red) / d + 2f)
        else -> 60f * ((c.red - c.green) / d + 4f)
    }
    return Color.hsv(((hue + degrees) % 360f + 360f) % 360f, d / max, max, c.alpha)
}

/** [c]'s place on the colour wheel (degrees), or null when it is (nearly) grey. */
internal fun hueOf(c: Color): Float? {
    val max = maxOf(c.red, c.green, c.blue)
    val min = minOf(c.red, c.green, c.blue)
    val d = max - min
    if (max <= 0f || d / max < 0.15f) return null
    val hue = when (max) {
        c.red -> 60f * (((c.green - c.blue) / d) % 6f)
        c.green -> 60f * ((c.blue - c.red) / d + 2f)
        else -> 60f * ((c.red - c.green) / d + 4f)
    }
    return (hue + 360f) % 360f
}
