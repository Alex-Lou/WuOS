package app.wuos.ui.companion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Miko, the companion living on the home: plain Kotlin (no Android), so it is tested
 * on the computer. The body and its gait are MemoChat's (Cybwuji vivants: phase-driven
 * walk and gallop, two-bone legs, a tail of nine angular springs with moods, the turn
 * « fv », arcs and landings); the head, the eyes and the home's gestures are WuOS's
 * (the screen's edges, the apps, hairballs). Ported from the validated prototype.
 */

/** An app tile of the home, where he can perch, hang, nibble (its key: the package). */
data class CompanionApp(val key: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val centerX get() = (left + right) / 2
}

/** A critically damped-ish follower (MemoChat's). */
class Spring(var v: Float, var k: Float = 90f, var d: Float = 16f) {
    var t = v
    var vel = 0f
    fun step(dt: Float): Float { val a = k * (t - v) - d * vel; vel += a * dt; v += vel * dt; return v }
    fun kick(by: Float) { vel += by }
}

internal fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun clampf(v: Float, a: Float, b: Float) = max(a, min(b, v))
internal fun easeIO(t: Float) = if (t < .5f) 2 * t * t else 1 - (-2 * t + 2).pow(2) / 2

/** Two bones from (ax, ay) towards (tx, ty): the joint, then the foot (clamped to reach). */
internal fun ik(ax: Float, ay: Float, tx0: Float, ty0: Float, l1: Float, l2: Float, bend: Float): FloatArray {
    var tx = tx0; var ty = ty0
    var dx = tx - ax; var dy = ty - ay; var d = hypot(dx, dy)
    val mx = l1 + l2 - .01f
    if (d > mx) { tx = ax + dx / d * mx; ty = ay + dy / d * mx; dx = tx - ax; dy = ty - ay; d = mx }
    d = max(d, .01f)
    val a = atan2(dy, dx); val c = clampf((l1 * l1 + d * d - l2 * l2) / (2 * l1 * d), -1f, 1f)
    val ang = a + bend * acos(c)
    return floatArrayOf(ax + cos(ang) * l1, ay + sin(ang) * l1, tx, ty)
}

/**
 * Where his feet are: a frame maps his own floor (x along it, feet at y = [g]) onto a
 * surface of the screen: the floor, a wall, the ceiling, the top of an app.
 */
class Frame(val kind: Kind, val th: Float, val ox: Float, val oy: Float, var x0: Float, var x1: Float, val g: Float, val side: Int = 0, val app: CompanionApp? = null) {
    enum class Kind { FLOOR, WALL, CEIL, PERCH }
    fun toWorld(lx: Float, ly: Float): FloatArray { val c = cos(th); val s = sin(th); val dy = ly - g; return floatArrayOf(ox + c * lx - s * dy, oy + s * lx + c * dy) }
    fun toLocal(wx: Float, wy: Float): FloatArray { val c = cos(th); val s = sin(th); val dx = wx - ox; val dy = wy - oy; return floatArrayOf(c * dx + s * dy, g + (-s * dx + c * dy)) }
}

/** A mark of his on an app: bites out of its bottom edge or claw lines, fading after [HEAL] s. */
data class Wear(val key: String, val bite: Boolean, val u: Float, val at: Float)

/** Something that goes up or falls: a heart, a « z », a word, a hairball, a claw mark, a crumb. */
class Fx(val kind: Char, var x: Float, var y: Float, var vx: Float = 0f, var vy: Float = 0f, var life: Float = 1f, val text: String = "", val size: Float = 1f, var rest: Boolean = false)

class MikoEngine(private val random: kotlin.random.Random = kotlin.random.Random(7)) {
    // ── the world (set by [resize]) ──
    var w = 400f; var h = 800f; var g = 700f
    /** One of MemoChat's units, in px; [s] the prototype's scale for small things. */
    var u = 2f; var s = 1.4f
    var apps: List<CompanionApp> = emptyList()
    var time = 0f

    fun resize(width: Float, height: Float, floor: Float, unit: Float) {
        val first = w == 400f && h == 800f
        w = width; h = height; g = floor; u = unit; s = unit / 1.45f
        if (first || frame.kind == Frame.Kind.FLOOR) { frame = floorFrame(); x = clampf(if (first) w * .3f else x, frame.x0, frame.x1); y = g; legs.forEach { it.fx = x; it.fy = g } }
    }

    // ── his state (MemoChat's body) ──
    var frame = Frame(Frame.Kind.FLOOR, 0f, 0f, g, 40f, 360f, g)
    var fly: Flight? = null
    var x = 120f; var y = 700f; var vx = 0f; var vy = 0f; var ground = true
    var face = 1f
    val fv = Spring(1f, 260f, 26f)
    var gait = 0f; var gallop = 0f; var mood = ""
    val crouch = Spring(0f); val sit = Spring(0f); val stretch = Spring(0f); val loaf = Spring(0f); val curl = Spring(0f)
    val headDown = Spring(0f); val headTurn = Spring(0f); val wiggle = Spring(0f); val breathe = Spring(0f); val squash = Spring(0f, 220f, 14f)
    private val poseSprings get() = listOf(crouch, sit, stretch, loaf, curl, headDown, headTurn, wiggle)
    class Leg(val front: Boolean, val near: Boolean) { var fx = 0f; var fy = 0f; var override: ((Points) -> FloatArray)? = null }
    /** Front near, front far, rear near, rear far (the gait's offsets go by this order). */
    val legs = listOf(Leg(true, true), Leg(true, false), Leg(false, true), Leg(false, false))
    val tailA = FloatArray(9) { .9f }; private val tailV = FloatArray(9)
    // the face (WuOS's)
    var eye = 1f; var happy = 0f; var mouth = 0f; var tilt = 0f; var blink = 1f; private var blinkT = 2f; private var blinkAt = 0f
    var ear = 0f; private var earT = 3f; private var earAt = 0f
    /** Hanging from an app by the front paws. */
    var hang: Hang? = null
    class Hang(val x: Float, val y: Float, var t: Float = 0f, var amp: Float)
    class Flight(var cx: Float, var cy: Float, var phi: Float)

    val wear = mutableListOf<Wear>()
    val fx = mutableListOf<Fx>()
    var bowlOn = false; var bowlX = 0f; var bowlA = 0f; var bowlFood = 1f
    var ballOn = false; var ballX = 0f; var ballY = 0f; var ballVx = 0f; var ballVy = 0f; var ballRot = 0f
    val ballR get() = 7 * u

    // ── frames ──
    private val ceilY get() = 6 * s
    fun floorFrame() = Frame(Frame.Kind.FLOOR, 0f, 0f, g, 22 * u, w - 22 * u, g)
    fun wallFrame(side: Int): Frame {
        val top = g - ceilY - 22 * u
        return if (side > 0) Frame(Frame.Kind.WALL, (-PI / 2).toFloat(), w - 2 * s, g, 20 * u, top, g, side)
        else Frame(Frame.Kind.WALL, (PI / 2).toFloat(), 2 * s, g, -top, -20 * u, g, side)
    }
    fun ceilFrame() = Frame(Frame.Kind.CEIL, PI.toFloat(), 0f, ceilY, -(w - 24 * u), -24 * u, g)
    fun perchFrame(a: CompanionApp) = Frame(Frame.Kind.PERCH, 0f, 0f, a.top, a.left + 5 * u, a.right - 5 * u, g, app = a)

    private val mid get() = 14 * u
    fun center(): FloatArray = fly?.let { floatArrayOf(it.cx, it.cy) } ?: frame.toWorld(x, g - mid)

    // ── the body's key points (MemoChat's bodyPoints, in px) ──
    class Points(val rx: Float, val ry: Float, val fx: Float, val fy: Float, val hx: Float, val hy: Float, val f: Float)

    fun points(): Points {
        val f = fv.v
        hang?.let { hg ->
            val sw = sin(hg.t * 2.2f) * hg.amp
            return Points(hg.x + sw, hg.y + 29 * u, hg.x + sw * .3f, hg.y + 7 * u, hg.x + f * 1.2f * u, hg.y + 1.5f * u, f)
        }
        val sq = squash.v
        var rearH = 17 - crouch.v * 7 - sit.v * 10 + stretch.v * 4 - loaf.v * 9 - curl.v * 10
        var frontH = 17 - crouch.v * 6 + sit.v * 6 - stretch.v * 11 - loaf.v * 9 - curl.v * 10
        rearH *= 1 - sq * .25f; frontH *= 1 - sq * .25f
        if (ground) {
            val gg = 2 * PI.toFloat() * gait; val sp = clampf(abs(vx) / u / 60, 0f, 1f); val gal = gallop
            rearH += sin(gg * 2) * .7f * sp * (1 - gal) + sin(gg) * 3 * gal
            frontH += sin(gg * 2 + 1) * .7f * sp * (1 - gal) - sin(gg) * 3 * gal
        }
        val len = 11 + stretch.v * 3 - curl.v * 5 - sit.v * 2; val wig = wiggle.v
        val rx = x - f * len * u + wig * f * .6f * u; val ry = y - (rearH - abs(wig) * .2f - breathe.v * .6f) * u
        val fx = x + f * (len - 2) * u; val fy = y - (frontH - breathe.v * .4f) * u
        val hd = headDown.v; val ht = headTurn.v
        val hx = fx + (f * (5.5f - hd * 1.5f + curl.v * 8) + ht * 1.6f) * u
        val hy = fy + (-9.5f + hd * 11 - sit.v * 1.5f + curl.v * 10 + stretch.v * 3) * u
        return Points(rx, ry, fx, fy, hx, hy, f)
    }

    private fun stepLegs(dt: Float, p: Points) {
        val speed = abs(vx) / u; val f = p.f
        gait = (gait + if (ground) speed * dt / (4 * (6 + speed * .07f)) else 0f) % 1f
        gallop = lerp(gallop, if (speed > 95) 1f else 0f, 1 - exp(-dt * 5))
        legs.forEachIndexed { i, l ->
            val ax0 = if (l.front) p.fx else p.rx; val ay0 = if (l.front) p.fy else p.ry
            val ax = ax0 + if (l.near) 0f else f * 2.5f * u
            val base = (if (l.front) f else -f) * u
            val o = l.override
            if (o != null) { val t = o(p); l.fx = lerp(l.fx, t[0], .45f); l.fy = lerp(l.fy, t[1], .45f); return@forEachIndexed }
            val hg = hang
            if (hg != null && l.front) { l.fx = lerp(l.fx, hg.x + (if (l.near) 3 else -3) * u, .5f); l.fy = lerp(l.fy, hg.y - 1.5f * u, .5f); return@forEachIndexed }
            if (hg != null) { l.fx = lerp(l.fx, ax0 + (if (l.near) 2 else -2) * u + sin(hg.t * 3 + i) * 1.5f * u, .3f); l.fy = lerp(l.fy, ay0 + 16 * u, .3f); return@forEachIndexed }
            if (!ground) { l.fx = lerp(l.fx, ax - vx * .02f - f * 2 * u, .35f); l.fy = lerp(l.fy, ay0 + (if (l.front) 15 else 17) * u, .35f); return@forEachIndexed }
            if (sit.v > .5f || loaf.v > .5f || curl.v > .5f) {
                l.fx = lerp(l.fx, ax + (if (l.front) f * 1.5f else f * 4) * u, .25f); l.fy = lerp(l.fy, y, .25f); return@forEachIndexed
            }
            val amp = clampf(speed / 18, 0f, 1f); val half = (6 + speed * .07f) * u
            val offs = lerp(floatArrayOf(.25f, .75f, 0f, .5f)[i], floatArrayOf(.5f, .6f, 0f, .1f)[i], gallop)
            val ph = 2 * PI.toFloat() * (gait + offs); val dir = if (vx != 0f) sign(vx) else f
            val lift = (2.6f + speed * .03f) * u * max(0f, sin(ph))
            val tx = ax + base + dir * -half * cos(ph) * amp; val ty = y - lift * amp
            val k = if (amp > .05f) .8f else .3f
            l.fx = lerp(l.fx, tx, k); l.fy = lerp(l.fy, ty, k)
        }
    }

    private fun tailTarget(i: Int, t: Float): Float {
        val k = i / 8f
        return when (mood) {
            "up" -> 1.35f - k * .2f + (if (k > .7f) (k - .7f) * 3.2f else 0f) + sin(t * 1.6f + i * .45f) * .08f
            "low" -> .15f - k * .1f + if (k > .7f) sin(t * 9) * .5f * (k - .6f) else 0f
            "wrap" -> -.9f - k * 2.6f + if (k > .75f) sin(t * 1.4f) * .5f * (k - .6f) * 3 else 0f
            "curl" -> -1.3f - k * 3.4f + if (k > .8f) max(0f, sin(t * .8f)).pow(6) * 1.6f else 0f
            "hang" -> -1.5f + sin(t * 2.2f + i * .4f) * .25f * k
            "swish" -> .6f + sin(t * 4 + i * .5f) * .55f * k
            else -> .9f + sin(t * 2 + i * .4f) * .18f * k
        }
    }

    private fun stepTail(dt: Float) {
        for (i in 0 until 9) {
            val k = 70 - i * 6f; val d = 9 - i * .4f
            val drag = -vx / u * .0025f * i - vy / u * .0015f * i * (if (fv.v >= 0) 1 else -1)
            tailV[i] += (k * (tailTarget(i, time) + drag - tailA[i]) - d * tailV[i]) * dt
            tailA[i] += tailV[i] * dt
        }
    }

    /** The tail's points, from the hips. */
    fun tailPoints(p: Points): FloatArray {
        val f = p.f; val back = if (f >= 0) PI.toFloat() else 0f; val sg = if (f >= 0) 1 else -1
        var tx = p.rx - f * 4 * u; var ty = p.ry - u
        val out = FloatArray(20); out[0] = tx; out[1] = ty
        for (i in 0 until 9) {
            val a = back + sg * tailA[i]
            tx += cos(a) * 3.4f * u * max(.35f, abs(f)); ty += sin(a) * 3.4f * u
            if (hang == null) ty = min(g - 1.5f * u, ty)
            out[2 + i * 2] = tx; out[3 + i * 2] = ty
        }
        return out
    }

    // ── moving along his frame, or through the air ──
    var target: Float? = null
    var speedWanted = 38f
    private var onLand: (() -> Unit)? = null

    private fun stepBody(dt: Float) {
        if (fly != null) return
        hang?.let { it.t += dt; it.amp = lerp(it.amp, 1.2f * u, 1 - exp(-1.5f * dt)); return }
        if (ground) {
            val tg = target
            if (tg != null) {
                val dx = tg - x; val dist = abs(dx)
                val want = if (dist < 2) 0f else sign(dx) * min(speedWanted, dist * 3.2f + 8 * u)
                vx = lerp(vx, want, 1 - exp(-dt * 6)); if (dist > 1.5f) face = sign(dx)
            } else vx = lerp(vx, 0f, 1 - exp(-dt * 8))
            x += vx * dt; y = g
        } else {
            vy += GRAV * u * dt; x += vx * dt; y += vy * dt
            if (vy > 0 && y >= g) land()
        }
        x = clampf(x, frame.x0, frame.x1)
    }

    private fun land() {
        ground = true; y = g; squash.kick(min(9f, vy / u * .012f)); vy = 0f; vx *= .3f
        legs.forEach { it.fy = g }
        onLand?.let { onLand = null; it() }
    }

    private fun jumpUp(apex: Float, then: (() -> Unit)? = null) {
        val up = apex * u; vy = -sqrt(2 * GRAV * u * up); vx = 0f; ground = false; squash.kick(-4f); onLand = then
    }

    // ── what he does (WuOS's little scenes, on MemoChat's body) ──
    var mode = "walk"; private set
    private var mt = 0f; private var step = 0
    var auto = true
    private var script: Iterator<Unit>? = null
    private var dtNow = 0f
    var label = "Il se promène"; private set

    private fun pose(crouchT: Float = 0f, sitT: Float = 0f, stretchT: Float = 0f, loafT: Float = 0f, curlT: Float = 0f, headDownT: Float = 0f) {
        crouch.t = crouchT; sit.t = sitT; stretch.t = stretchT; loaf.t = loafT; curl.t = curlT; headDown.t = headDownT; headTurn.t = 0f; wiggle.t = 0f
    }

    fun setMode(m: String) {
        mode = m; mt = 0f; step = 0; script = null; label = LABEL[m] ?: ""
        pose(); mood = ""; happy = 0f; eye = 1f; mouth = 0f; tilt = 0f; target = null; legs.forEach { it.override = null }
        if (m == "walk") { target = newTarget(false); speedWanted = 38 * u; mood = if (random.nextBoolean()) "up" else "" }
        if (m == "run") { target = newTarget(true); speedWanted = 140 * u; mood = "low" }
        if (m == "eat") { bowlOn = true; bowlA = 0f; bowlFood = 1f; bowlX = clampf(x + face * 80 * s, 70 * s, w - 70 * s) }
        if (m == "play") { ballOn = true; ballX = clampf(x + face * 170 * s, 50 * s, w - 50 * s); ballY = g - ballR; ballVx = 0f; ballVy = 0f }
    }

    private fun newTarget(far: Boolean) = clampf(x + (if (random.nextBoolean()) -1 else 1) * (if (far) 260f else 120f + random.nextFloat() * 220) * s, frame.x0, frame.x1)
    private fun next() { setMode(if (auto) NEXT.getValue(mode).random(random) else mode) }
    private fun stopped() = (target == null || abs(target!! - x) < 3) && abs(vx) < 4 * u

    /** Apps he can reach from the floor (fully on screen, not too high). */
    private fun reachable() = apps.filter { it.left > 0 && it.right < w && it.bottom < g - 40 * u && g - it.bottom < 150 * u && it.top > ceilY + 10 * s }

    private fun brain(dt: Float) {
        mt += dt
        if (mode == "climb") {
            val sc = script ?: B_climb().iterator().also { script = it }
            dtNow = dt
            if (!sc.hasNext()) { script = null; if (frame.kind != Frame.Kind.FLOOR || fly != null) { fly = null; frame = floorFrame(); y = g; ground = true }; next() } else sc.next()
            return
        }
        when (mode) {
            "walk", "run" -> if (stopped()) { if (auto) next() else target = newTarget(mode == "run") }
            "sit" -> { pose(sitT = 1f); mood = "wrap"; headTurn.t = sin(mt * .8f) * 2; tilt = sin(mt * .9f) * .12f; if (auto && mt > 6) next() }
            "groom" -> {
                pose(sitT = 1f, headDownT = .25f); mood = "wrap"
                legs[0].override = { p -> floatArrayOf(p.hx + p.f * 4 * u, p.hy + (6 + sin(mt * 8) * 2) * u) }
                eye = .1f; happy = 1f; mouth = .3f + .3f * sin(mt * 9); if (auto && mt > 5) next()
            }
            "eat" -> if (step == 0) {
                target = bowlX - sign1(bowlX - x) * 26 * u; speedWanted = 38 * u
                if (stopped()) { step = 1; target = null; face = sign1(bowlX - x) }
            } else {
                pose(crouchT = .4f, headDownT = 1f); mood = "up"; eye = .4f; mouth = .5f + .5f * sin(mt * 12)
                if (random.nextFloat() < dt * 5) fx += Fx('c', bowlX + (random.nextFloat() - .5f) * 12 * s, g - 12 * s, (random.nextFloat() - .5f) * 40, -60 - random.nextFloat() * 40)
                bowlFood = max(.15f, bowlFood - dt * .08f)
                if (auto && mt > 7) { bowlOn = false; next() }
            }
            "play" -> {
                when (step) {
                    0 -> { target = ballX - sign1(ballX - x) * 80 * u; speedWanted = 50 * u; mood = "low"; if (stopped()) { step = 1; mt = 0f; target = null; face = sign1(ballX - x) } }
                    1 -> {
                        pose(crouchT = 1f); mood = "low"; wiggle.t = sin(mt * 20) * 2.2f; eye = 1.1f
                        if (mt > 1.3f) {
                            step = 2; wiggle.t = 0f; pose()
                            // the pounce: an arc onto the ball, which flies off
                            val tx = ballX - face * 6 * u; val up = 30 * u; vy = -sqrt(2 * GRAV * u * up); val tt = -vy / (GRAV * u) * 2
                            vx = (tx - x) / tt; ground = false; squash.kick(-4f)
                            onLand = { ballVx = face * (260 + random.nextFloat() * 120) * s; ballVy = -200 * s; step = 3; mt = 0f }
                        }
                    }
                    3 -> { pose(sitT = .5f); happy = 1f; mood = "swish"; if (mt > 1.2f) { step = 0; happy = 0f } }
                }
                if (auto && mode == "play" && mt > 9 && step == 0) { ballOn = false; next() }
            }
            "stretch" -> { val k = if (mt < 2.4f) 1f else 0f; pose(stretchT = k); eye = if (k > 0) .1f else 1f; mouth = if (k > 0 && mt > .6f) min(1f, (mt - .6f) * 1.5f) else 0f; mood = "up"; if (mt > 3.2f) next() }
            "sleep" -> if (step < 2) {
                if (mt > .35f) { face = -face; mt = 0f; step++ } // turns round twice before lying down
            } else {
                pose(curlT = 1f); mood = "curl"; eye = 0f; breathe.t = sin(mt * 1.8f)
                if (random.nextFloat() < dt * .8f) fx += Fx('z', x + face * 12 * u, g - 26 * u, size = .6f + random.nextFloat() * .5f)
                if (auto && mt > 14) setMode("stretch")
            }
            "knead" -> {
                pose(crouchT = .4f, loafT = .35f); mood = "wrap"; happy = 1f; val i = (mt / .32f).toInt() % 2
                legs[0].override = { p -> floatArrayOf(p.fx + p.f * 4 * u, g - if (i == 0) 4 * u else 0f) }
                legs[1].override = { p -> floatArrayOf(p.fx + p.f * 4 * u, g - if (i == 1) 4 * u else 0f) }
                if (random.nextFloat() < dt * 1.2f) fx += Fx('w', x + face * 16 * u, g - 34 * u, text = "rrr")
                if (auto && mt > 5) { legs.forEach { it.override = null }; next() }
            }
            "scratch" -> {
                val side = if (x > w / 2) 1 else -1; val wx = if (side > 0) w - 8 * s else 8 * s
                if (step == 0) { target = wx - side * 26 * u; speedWanted = 40 * u; if (stopped()) { step = 1; mt = 0f; target = null; face = side.toFloat() } }
                else {
                    pose(sitT = .9f, stretchT = .2f); mood = "swish"; eye = .55f
                    legs[0].override = { floatArrayOf(wx - side * 2 * u, g - (30 + sin(mt * 14) * 6) * u) }
                    legs[1].override = { floatArrayOf(wx - side * 2 * u, g - (30 + sin(mt * 14 + PI.toFloat()) * 6) * u) }
                    if (random.nextFloat() < dt * 5) fx += Fx('m', wx - side * 1.5f * u, g - (28 + random.nextFloat() * 14) * u, vx = (6 + random.nextFloat() * 6) * u)
                    if (mt > 4) { legs.forEach { it.override = null }; next() }
                }
            }
            "hairball" -> if (step == 0) {
                pose(crouchT = .8f, headDownT = .6f); mood = "low"; eye = .3f; val heave = max(0f, sin(mt * 7))
                if (heave > .95f && !hrrk) { hrrk = true; squash.kick(6f); mouth = .8f; fx += Fx('w', x + face * 26 * u, g - 34 * u, text = "hrrk") }
                if (heave < .5f) { hrrk = false; mouth = 0f }
                if (mt > 2.6f) { step = 1; mt = 0f; val p = points(); fx += Fx('f', p.hx + face * 6 * u, p.hy + 6 * u, face * 90 * s, -60 * s) }
            } else { pose(sitT = 1f); mood = "up"; happy = if (mt < 1.6f) 1f else 0f; mouth = 0f; if (mt > 3.5f) next() }
            "nibble" -> nibble(dt)
            "hello" -> if (step == 0) { step = 1; happy = 1f; jumpUp(20f) } else { pose(sitT = 1f); mood = "up"; happy = 1f; if (mt > 2.2f) setMode(if (auto) NEXT.getValue("hello").random(random) else "sit") }
        }
    }
    private var hrrk = false
    private var app: CompanionApp? = null
    private var bites = 0; private var claw = false

    /** Under an app, a jump, the front paws on its bottom edge, a few nibbles hanging there, and down. */
    private fun nibble(dt: Float) {
        val a = app ?: reachable().randomOrNull(random)?.also { app = it } ?: run { next(); return }
        val edge = a.bottom
        when (step) {
            0 -> { target = clampf(a.centerX, frame.x0, frame.x1); speedWanted = 42 * u; mood = "up"; if (stopped()) { step = 1; mt = 0f; target = null } }
            1 -> {
                pose(crouchT = 1f); wiggle.t = sin(mt * 18) * 1.2f; eye = 1.1f; mood = "low"
                if (mt > .8f) { wiggle.t = 0f; pose(); step = 2; val up = max(4 * u, g - edge - 24 * u); vy = -sqrt(2 * GRAV * u * up); vx = 0f; ground = false; squash.kick(-4f) }
            }
            2 -> { vy += 0f; if (vy >= -30 * u) { hang = Hang(a.centerX, edge, amp = 3 * u); vy = 0f; step = 3; mt = 0f; bites = 0; claw = random.nextFloat() < .3f } }
            3 -> {
                mood = "hang"; eye = if (claw) .6f else .35f; mouth = if (claw) 0f else .4f + .5f * sin(mt * 14)
                if (mt > .6f * (bites + 1) && bites < 5) { bites++; wear += Wear(a.key, !claw, clampf(.5f + (bites - 3) * .16f, 0f, 1f), time) }
                if (bites >= 5 && mt > 3.6f) { hang = null; vy = 0f; vx = 0f; ground = false; step = 4; mt = 0f; y = edge + 40 * u; onLand = { step = 5; mt = 0f } }
            }
            5 -> { pose(sitT = 1f); mood = "up"; happy = 1f; mouth = 0f; if (mt > 1.8f) { app = null; next() } }
        }
        if (step == 4 && ground) { step = 5; mt = 0f }
    }

    // ── climbing: a little adventure, played as a script (Kotlin's sequence as a coroutine) ──
    private suspend fun SequenceScope<Unit>.wait(seconds: Float) { var t = 0f; while (t < seconds) { yield(Unit); t += dtNow } }
    private suspend fun SequenceScope<Unit>.walkTo(lx: Float, sp: Float) { target = clampf(lx, frame.x0, frame.x1); speedWanted = sp; while (!stopped()) yield(Unit); target = null }

    /** A leap: his middle on an arc to (cx, cy), his body turning to [phi1], the angle of where he lands. */
    private suspend fun SequenceScope<Unit>.leap(cx: Float, cy: Float, phi1: Float, apex: Float, dur: Float = 0f) {
        val from = center(); val phi0 = fly?.phi ?: frame.th
        val tt = if (dur > 0) dur else clampf(hypot(cx - from[0], cy - from[1]) / (240 * u), .32f, .9f)
        val fl = Flight(from[0], from[1], phi0); fly = fl; ground = false; vx = 0f
        legs.forEach { it.fx = from[0]; it.fy = from[1] + mid }
        var t = 0f
        while (t < tt) {
            val k = t / tt
            fl.cx = lerp(from[0], cx, k); fl.cy = lerp(from[1], cy, k) - apex * u * 4 * k * (1 - k); fl.phi = lerp(phi0, phi1, easeIO(k))
            x = fl.cx; y = fl.cy + mid
            yield(Unit); t += dtNow
        }
        fl.cx = cx; fl.cy = cy; fl.phi = phi1; x = cx; y = cy + mid
    }

    /** Paws on it: his feet take the surface (a little squash), his middle where it was. */
    private fun attach(f: Frame) {
        val c = center(); val l = f.toLocal(c[0], c[1])
        fly = null; frame = f; x = clampf(l[0], f.x0, f.x1); y = g; ground = true; vy = 0f; vx = 0f
        squash.kick(5f); legs.forEach { it.fx = x; it.fy = g }
    }

    private suspend fun SequenceScope<Unit>.landOnFloor(atX: Float) {
        val fl = floorFrame(); val tx = clampf(atX, fl.x0, fl.x1)
        val fromCeil = abs(abs(fly?.phi ?: frame.th) - PI.toFloat()) < .1f
        leap(tx, g - mid, 0f, if (fromCeil) 6f else 18f); attach(fl); squash.kick(4f)
    }

    private suspend fun SequenceScope<Unit>.oops() {
        label = "Oups ! Il se rattrape comme il peut"; val c = center()
        leap(c[0] + (random.nextFloat() - .5f) * 30 * u, g - mid, (if (random.nextBoolean()) 1 else -1) * 2 * PI.toFloat(), 4f, .55f)
        fly?.phi = 0f; attach(floorFrame()); squash.kick(8f)
        fx += Fx('w', x, g - 40 * u, text = "oups"); pose(sitT = 1f); mood = "swish"
        var t = 0f; while (t < 1.2f) { headTurn.t = sin(t * 18) * 2.5f * (1 - t / 1.2f); yield(Unit); t += dtNow }
        headTurn.t = 0f; pose()
    }

    private suspend fun SequenceScope<Unit>.hopApps() {
        var last: CompanionApp? = null
        repeat(1 + random.nextInt(3)) {
            val c = center()
            val cands = apps.filter { it !== last && it.left > 0 && it.right < w && it.top > ceilY + 20 * s && it.bottom < g }
                .sortedBy { hypot(it.centerX - c[0], it.top - c[1]) }
            val b = cands.take(3).randomOrNull(random) ?: return@repeat
            mood = "low"; label = "Il saute d'appli en appli"; wait(.35f)
            if (random.nextFloat() < .22f) { leap(b.centerX + (random.nextFloat() - .5f) * 10 * u, b.top + b.width * .4f, 0f, 34f); oops(); return } // missed it
            leap(b.centerX, b.top - mid, 0f, 34f); attach(perchFrame(b)); last = b; mood = "up"
            if (random.nextBoolean()) pose(sitT = 1f); wait(.6f + random.nextFloat() * .8f); pose()
        }
        landOnFloor(center()[0] + (random.nextFloat() - .5f) * 80 * u)
    }

    private fun B_climb() = sequence {
        frame = floorFrame(); val side = if (x > w / 2) 1 else -1
        label = "Il vise le bord de l'écran"; mood = "up"
        walkTo(if (side > 0) w - 80 * u else 80 * u, 42 * u); face = side.toFloat(); wait(.15f)
        // the run-up: low, the bottom wiggling
        mood = "low"; pose(crouchT = 1f); var t = 0f
        while (t < .75f) { wiggle.t = sin(t * 22) * 1.8f; yield(Unit); t += dtNow }
        wiggle.t = 0f; pose()
        // hop: onto the wall, the paws catch it
        label = "Hop, sur le mur !"; val wf = wallFrame(side); val yc = g - (60 + random.nextFloat() * 70) * u
        leap((if (side > 0) w - 2 * s else 2 * s) - side * mid, yc, wf.th, 22f); attach(wf); face = side.toFloat(); mood = "up"
        label = "Il grimpe au mur"; walkTo(x + side * (40 + random.nextFloat() * 60) * u, 34 * u)
        val r = random.nextFloat()
        when {
            r < .45f && apps.isNotEmpty() -> hopApps()
            r < .75f -> { // the ceiling, upside down, then a drop (on his feet)
                walkTo(if (side > 0) wf.x1 else wf.x0, 40 * u); label = "Il passe au plafond, la tête en bas"
                val cf = ceilFrame(); leap(if (side > 0) w - 30 * u else 30 * u, ceilY + mid, if (side > 0) -PI.toFloat() else PI.toFloat(), 0f, .3f); attach(cf)
                face = if (side > 0) 1f else -1f; walkTo(-(if (side > 0) w - (120 + random.nextFloat() * 200) * s else (120 + random.nextFloat() * 200) * s), 34 * u); wait(.5f)
                label = "Et il se laisse tomber"; landOnFloor(center()[0])
            }
            r < .9f -> { // over the edge: out of the screen, back in from the other side
                label = "Il passe de l'autre côté du mur"; leap(if (side > 0) w + 60 * u else -60 * u, yc - 50 * u, 0f, 30f)
                wait(1.2f); fly = null; frame = floorFrame().also { it.x0 = -60 * u; it.x1 = w + 60 * u }
                x = if (side > 0) -50 * u else w + 50 * u; y = g; ground = true; face = if (side > 0) 1f else -1f; legs.forEach { it.fx = x; it.fy = g }
                label = "… et revient de l'autre côté"; walkTo(if (side > 0) 90 * u else w - 90 * u, 60 * u); frame = floorFrame()
            }
            else -> { label = "Il saute du mur"; landOnFloor(if (side > 0) w - 150 * u else 150 * u) }
        }
        pose(sitT = 1f); mood = "up"; happy = 1f; wait(1.2f); happy = 0f
    }

    // ── each frame ──
    fun step(dt: Float) {
        time += dt
        brain(dt)
        fv.t = face; fv.step(dt); (poseSprings + breathe + squash).forEach { it.step(dt) }
        stepBody(dt); stepLegs(dt, points()); stepTail(dt)
        blinkT -= dt; if (blinkT < 0) { blinkT = 2 + random.nextFloat() * 4; blinkAt = .18f }
        blink = if (blinkAt > 0) { blinkAt -= dt; abs(blinkAt - .09f) / .09f } else 1f
        earT -= dt; if (earT < 0) { earT = 1.5f + random.nextFloat() * 5; earAt = .25f }
        ear = if (earAt > 0) { earAt -= dt; sin(earAt / .25f * PI.toFloat()) } else 0f
        if (ballOn) {
            ballVy += 700 * s * dt; ballX += ballVx * dt; ballY += ballVy * dt; ballVx *= exp(-1.6f * dt); ballRot += ballVx * dt / ballR
            if (ballY > g - ballR) { ballY = g - ballR; ballVy *= -.45f }
            if (ballX < 30 * s || ballX > w - 30 * s) { ballVx *= -.7f; ballX = clampf(ballX, 30 * s, w - 30 * s) }
        }
        if (bowlOn) bowlA = lerp(bowlA, 1f, 1 - exp(-5 * dt))
        val it = fx.iterator()
        while (it.hasNext()) {
            val f = it.next()
            f.life -= dt * when (f.kind) { 'f' -> .09f; 'w' -> .9f; 'z' -> .45f; 'h' -> .6f; 'm' -> .35f; else -> 1.4f }
            when (f.kind) {
                'f' -> if (!f.rest) { f.vy += 500 * s * dt; f.x += f.vx * dt; f.y += f.vy * dt; if (f.y > g - 4 * s) { f.y = g - 4 * s; f.vy *= -.3f; f.vx *= .5f; if (abs(f.vy) < 20) f.rest = true } }
                'c' -> { f.vy += 300 * dt; f.x += f.vx * dt; f.y += f.vy * dt; if (f.y > g) f.y = g }
                'm' -> {}
                else -> { f.y -= (if (f.kind == 'z') 22 else if (f.kind == 'w') 14 else 40) * s * dt; f.x += sin(f.life * 6) * 8 * dt * s }
            }
            if (f.life <= 0) it.remove()
        }
        wear.removeAll { it.at + HEAL < time }
    }

    /** A touch at (tx, ty): on him (on the floor), a hop and hearts, or awake if asleep. True if it was him. */
    fun tap(tx: Float, ty: Float): Boolean {
        if (fly != null || !ground || frame.kind != Frame.Kind.FLOOR || hang != null) return false
        if (abs(tx - x) > 34 * u || ty < g - 50 * u || ty > g + 6 * u) return false
        if (mode == "sleep") setMode("stretch") else { face = if (tx > x) 1f else -1f; setMode("hello") }
        repeat(3) { i -> fx += Fx('h', x + (random.nextFloat() - .5f) * 24 * s, g - 56 * u - i * 8 * s, life = 1 + i * .15f, size = .7f + random.nextFloat() * .5f) }
        return true
    }

    private fun sign1(v: Float) = if (v >= 0) 1f else -1f

    companion object {
        const val GRAV = 1100f
        /** How long his marks stay on an app (seconds), then it is as new. */
        const val HEAL = 180f
        val LABEL = mapOf(
            "walk" to "Il se promène", "run" to "Il galope", "sit" to "Il s'assoit et regarde autour", "groom" to "Il se lave",
            "eat" to "Il mange", "play" to "Il joue à la balle", "stretch" to "Il s'étire en bâillant", "sleep" to "Il fait la sieste",
            "knead" to "Il pétrit, il ronronne", "climb" to "Il grimpe", "scratch" to "Il se fait les griffes sur le bord",
            "hairball" to "Il crache une boule de poils", "nibble" to "Il grignote une appli", "hello" to "Coucou !",
        )
        val NEXT = mapOf(
            "walk" to listOf("sit", "walk", "groom", "stretch", "play", "eat", "run", "sleep", "climb", "scratch", "nibble", "hairball", "knead"),
            "run" to listOf("sit", "walk"), "sit" to listOf("walk", "groom", "sleep", "knead"), "groom" to listOf("sit", "walk"),
            "eat" to listOf("groom", "sit"), "play" to listOf("run", "sit"), "stretch" to listOf("walk"), "sleep" to listOf("stretch"),
            "knead" to listOf("sleep", "walk"), "climb" to listOf("walk", "sit"), "scratch" to listOf("walk", "groom"),
            "hairball" to listOf("sit", "groom"), "nibble" to listOf("walk", "sit"), "hello" to listOf("walk", "sit"),
        )
    }
}
