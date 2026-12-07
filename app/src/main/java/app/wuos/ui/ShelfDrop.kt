package app.wuos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * A category of the home opened as a drop of water: touched, its card swells from where it is
 * into a big bubble in the middle of the screen, its apps in full size; a touch beside it, ← or
 * ✕ and it shrinks back into its card. Drawn in the home's own window (not a dialog), so the
 * app's menu (long press) comes over it, and an app carried away closes it to be put down.
 */
class ShelfDrop {
    /** The category open ([id]) and where its card is ([from], in the root's coordinates). */
    data class Opened(val id: String, val from: Rect)

    var opened by mutableStateOf<Opened?>(null)
        private set
    /** Asked to close: the drop shrinks back, then [opened] goes. */
    var closing by mutableStateOf(false)
        private set

    fun open(id: String, from: Rect) { closing = false; opened = Opened(id, from) }
    fun close() { if (opened != null) closing = true }
    /** At once, without shrinking (an app carried away, the home left). */
    fun gone() { closing = false; opened = null }
}

val LocalShelfDrop = staticCompositionLocalOf { ShelfDrop() }

/** Over the whole home: the drop of the category open, if one is. [body] draws its apps. */
@Composable
internal fun ShelfDropLayer(
    drop: ShelfDrop,
    front: (String) -> Front?,
    body: @Composable (Front) -> Unit,
) {
    val opened = drop.opened ?: return
    val f = front(opened.id) ?: run { LaunchedEffect(Unit) { drop.gone() }; return }
    val carry = LocalCarry.current
    // An app carried out of it: the drop goes, so it can be put down on the home.
    LaunchedEffect(carry.active) { if (carry.active) drop.gone() }
    // An app opened from it (the home left): closed for the return.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { drop.gone() }
    BackHandler { drop.close() }

    // Its life in seconds, since it opened, or since it was asked to close.
    var t by remember(opened) { mutableFloatStateOf(0f) }
    val closing = drop.closing
    LaunchedEffect(opened, closing) {
        t = 0f
        var last = 0L
        while (true) {
            withFrameNanos { now -> if (last != 0L) t += ((now - last) / 1e9f).coerceAtMost(0.05f); last = now }
            if (!closing && t > OPEN_END) break
            if (closing && t > CLOSE_END) { drop.gone(); break }
        }
    }
    val wobble = remember(opened) { Wobble(opened.id.hashCode()) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(Size.Zero) }
    val density = LocalDensity.current
    val margin = with(density) { 16.dp.toPx() }
    val corner = with(density) { 28.dp.toPx() }
    // The colours of the theme in use, and the category's own.
    val glassTop = Wu.elev2
    val glassBottom = Wu.elev1
    val ink = Wu.text
    val tint = f.color

    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInRoot().topLeft; area = it.size.toSize() }) {
        if (area.width <= 0f) return@Box
        val box = Rect(margin, (area.height - minOf(area.height * 0.62f, with(density) { 470.dp.toPx() })) / 2f, area.width - margin,
            (area.height + minOf(area.height * 0.62f, with(density) { 470.dp.toPx() })) / 2f)
        val card = opened.from.translate(-origin.x, -origin.y)
        // The veil: the home behind darkens; a touch on it closes the drop.
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = DropFrame.at(t, closing, card, box, corner).dim }.background(Color.Black.copy(alpha = 0.58f))
                .clickable(onClickLabel = "Fermer ${f.name}", role = Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }) { drop.close() },
        )
        // The water: the drop leaving its card (its neck), the drop, the ring where it lands back.
        Canvas(Modifier.fillMaxSize()) {
            val d = DropFrame.at(t, closing, card, box, corner)
            if (d.neck >= 0f) {
                val start = wobble.outline(card.center.x, card.center.y, d.cardR, 0f, 2f, t, null, corner)
                water(start, tint, glassTop, glassBottom, 0f)
                neckPath(card.center.x, card.center.y, d.cardR, d.x, d.y, d.r * (1 - d.s), 1 - d.neck)?.let { n ->
                    drawPath(n, glassTop.copy(alpha = 0.96f)); drawPath(n, tint.copy(alpha = 0.55f), style = Stroke(1.2.dp.toPx()))
                }
            }
            if (d.visible) water(wobble.outline(d.x, d.y, d.r, d.s, d.wave, t, box, corner), tint, glassTop, glassBottom, d.s)
            if (d.ring >= 0f) {
                val k = d.ring
                drawOval(tint.copy(alpha = 0.8f * (1 - k)), Offset(card.center.x - (10 + k * 90), card.center.y - (4 + k * 30)), Size(2 * (10 + k * 90), 2 * (4 + k * 30)), style = Stroke(2.dp.toPx()))
            }
        }
        // Its apps, behind the water's skin (clipped to the drop's outline), coming up as it settles.
        Box(
            Modifier
                .layout { measurable, _ ->
                    val placeable = measurable.measure(Constraints.fixed(box.width.toInt(), box.height.toInt()))
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
                .offset { IntOffset(box.left.toInt(), box.top.toInt()) }
                .graphicsLayer {
                    val d = DropFrame.at(t, closing, card, box, corner)
                    alpha = d.shown
                    translationY = (1 - d.shown) * 14.dp.toPx()
                    shape = DropShape(wobble.outline(d.x - box.left, d.y - box.top, d.r, d.s, d.wave, t, Rect(0f, 0f, box.width, box.height), corner))
                    clip = true
                }
                // Touches inside the drop never reach the veil (which would close it).
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Column(Modifier.fillMaxSize().padding(14.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(tint))
                    Text(f.name, color = ink, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).weight(1f))
                    Text(f.count.toString(), color = Wu.muted, fontFamily = Fonts.digits, fontSize = 13.sp, modifier = Modifier.padding(end = 6.dp))
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = "Fermer", role = Role.Button) { drop.close() },
                        contentAlignment = Alignment.Center,
                    ) { Text("✕", color = Wu.text2, fontSize = 16.sp) }
                }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Top) {
                    body(f)
                }
            }
        }
    }
}

/** How long it takes to open (fall, then swell and settle) and to close (gather, fall back, the ring). */
private const val FALL = 0.42f
private const val SWELL = 0.55f
private const val OPEN_END = FALL + SWELL + 1.2f
private const val CLOSE_END = 0.62f + 0.6f

/** Where the drop is at a moment: its centre, radius, how far it has spread into the box ([s]), its wave, the veil… */
private class DropFrame(
    val x: Float, val y: Float, val r: Float, val s: Float, val wave: Float, val dim: Float, val shown: Float,
    /** The card's own bulge and the neck to the drop: from 0 (whole) to 1 (broken); below 0, none. */
    val neck: Float, val cardR: Float,
    /** The ring where it falls back: 0 to 1; below 0, none. */
    val ring: Float, val visible: Boolean,
) {
    companion object {
        private fun cl(v: Float) = v.coerceIn(0f, 1f)
        private fun easeOut(v: Float) = 1 - (1 - v) * (1 - v) * (1 - v)
        private fun easeIn(v: Float) = v * v * v

        fun at(t: Float, closing: Boolean, card: Rect, box: Rect, corner: Float): DropFrame {
            val cx0 = card.center.x; val cy0 = card.center.y
            val r0 = minOf(card.width, card.height) * 0.38f
            val r1 = 58f * (box.width / 330f).coerceIn(0.8f, 1.4f)
            val bx = box.center.x; val by = box.center.y
            return if (!closing) {
                val f = cl(t / FALL); val g = cl((t - FALL * 0.7f) / SWELL)
                val p = easeOut(f)
                val s = easeOut(g) * (1 + kotlin.math.sin(g * Math.PI).toFloat() * 0.06f)
                val wave = if (f < 1) 4 + 6 * kotlin.math.sin(f * Math.PI).toFloat() else 10 * (1 - g) + 3 * kotlin.math.exp(-(t - FALL - SWELL) * 3).toFloat()
                DropFrame(
                    cx0 + (bx - cx0) * p, cy0 + (by - cy0) * p - kotlin.math.sin(p * Math.PI).toFloat() * 40f, r0 + (r1 - r0) * p, s, wave,
                    dim = cl(t / (FALL + SWELL)), shown = cl((t - FALL - SWELL * 0.45f) / 0.35f),
                    neck = if (t < FALL) f else -1f, cardR = r0 * (1 - f * 0.6f), ring = -1f, visible = true,
                )
            } else {
                val g = cl(t / 0.26f); val f = cl((t - 0.2f) / 0.34f)
                val p = 1 - easeIn(f)
                val landed = t - 0.62f
                DropFrame(
                    cx0 + (bx - cx0) * p, cy0 + (by - cy0) * p - kotlin.math.sin(p * Math.PI).toFloat() * 30f, r0 * 0.8f + (r1 - r0 * 0.8f) * p, 1 - easeOut(g),
                    4 + 5 * kotlin.math.sin(g * Math.PI).toFloat(), dim = 1 - cl(t / 0.6f), shown = 1 - cl(g * 2.5f),
                    neck = if (f > 0.7f && f < 1f) 1 - (f - 0.7f) / 0.3f else -1f, cardR = r0 * 0.7f,
                    ring = if (landed >= 0f) cl(landed / 0.6f) else -1f, visible = f < 1f,
                )
            }
        }
    }
}

/** The drop's trembling: a few slow waves around its edge, the same for a category each time. */
private class Wobble(seed: Int) {
    private val waves: List<Triple<Int, Float, Float>>
    init {
        var s = (seed.toLong() and 0x7fffffff) % 2147483646 + 1
        fun next(): Float { s = s * 16807 % 2147483647; return s / 2147483647f }
        waves = listOf(2, 3, 4, 5).map { k -> Triple(k, (0.5f + next()) * if (k == 2) 1f else 0.6f, next() * 6.28f) }
    }

    /** Its outline around (x, y): a circle of [r] spread by [s] into the rounded [box], waving by [amp]. */
    fun outline(x: Float, y: Float, r: Float, s: Float, amp: Float, t: Float, box: Rect?, corner: Float): List<Offset> {
        val n = 72
        return List(n) { i ->
            val a = i * 6.2832f / n
            val edge = if (box != null) rrRadius(box.width, box.height, corner, a) else r
            var rr = r * (1 - s) + edge * s
            var w = 0f
            for ((k, amp0, ph) in waves) w += amp0 * kotlin.math.sin(k * a + ph + t * 7.5f) * kotlin.math.cos(k * t * 3f)
            rr += w * amp
            Offset(x + kotlin.math.cos(a) * rr, y + kotlin.math.sin(a) * rr)
        }
    }

    /** From a rounded rectangle's centre to its edge, along angle [a]. */
    private fun rrRadius(w: Float, h: Float, r: Float, a: Float): Float {
        val c = kotlin.math.abs(kotlin.math.cos(a)); val s = kotlin.math.abs(kotlin.math.sin(a)); val hw = w / 2; val hh = h / 2
        var t = minOf(if (c > 1e-6f) hw / c else 1e9f, if (s > 1e-6f) hh / s else 1e9f)
        val px = c * t; val py = s * t
        if (px > hw - r && py > hh - r) {
            val cx = hw - r; val cy = hh - r
            val b = -(c * cx + s * cy); val q = cx * cx + cy * cy - r * r
            t = -b + kotlin.math.sqrt(maxOf(0f, b * b - q))
        }
        return t
    }
}

/** A smooth closed path through the outline's points (through their midpoints, curving at each). */
private fun smooth(pts: List<Offset>): Path = Path().apply {
    val n = pts.size
    if (n < 3) return@apply
    fun mid(i: Int) = (pts[i % n] + pts[(i + 1) % n]) / 2f
    moveTo(mid(0).x, mid(0).y)
    for (i in 1..n) { val p = pts[i % n]; val m = mid(i); quadraticTo(p.x, p.y, m.x, m.y) }
    close()
}

/** The drop's outline as a shape, to clip the apps to its skin. */
private class DropShape(private val pts: List<Offset>) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
        androidx.compose.ui.graphics.Outline.Generic(smooth(pts))
}

/** Water drawn on the outline: deep glass in the theme's colours, a light from the top left, the category's colour at its rim and foot. */
private fun DrawScope.water(pts: List<Offset>, tint: Color, top: Color, bottom: Color, s: Float) {
    val path = smooth(pts)
    var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
    for (p in pts) { x0 = minOf(x0, p.x); y0 = minOf(y0, p.y); x1 = maxOf(x1, p.x); y1 = maxOf(y1, p.y) }
    drawPath(path, Brush.linearGradient(listOf(top.copy(alpha = 0.97f), bottom.copy(alpha = 0.97f)), Offset(x0, y0), Offset(x1, y1)))
    clipPath(path) {
        val lx = x0 + (x1 - x0) * 0.3f; val ly = y0 + (y1 - y0) * 0.18f
        drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.14f), Color.Transparent), Offset(lx, ly), maxOf(1f, (x1 - x0) * 0.7f)), Offset(x0, y0), Size(x1 - x0, y1 - y0))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, tint.copy(alpha = 0.2f)), y1 - (y1 - y0) * 0.35f, y1), Offset(x0, y0), Size(x1 - x0, y1 - y0))
        if (s < 0.98f) drawArc(
            Color.White.copy(alpha = 0.38f * (1 - s)), 194f, 62f, false,
            Offset(x0 + (x1 - x0) * 0.08f, y0 + (y1 - y0) * 0.08f), Size((x1 - x0) * 0.84f, (y1 - y0) * 0.84f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
        )
    }
    drawPath(path, tint.copy(alpha = 0.8f), style = Stroke(1.6.dp.toPx()))
}

/** The neck of water between the card's bulge and the falling drop (two circles joined, as drops do), null once too far apart. */
private fun neckPath(x1: Float, y1: Float, r1: Float, x2: Float, y2: Float, r2: Float, v: Float): Path? {
    val d = kotlin.math.hypot(x2 - x1, y2 - y1)
    if (d < 1f || d > r1 + r2 + 120f || r2 <= 0f) return null
    val u = kotlin.math.acos(((r1 - r2) / d).coerceIn(-1f, 1f))
    val a = kotlin.math.atan2(y2 - y1, x2 - x1)
    val sp = u * (1 - v * 0.5f)
    val ang = (Math.PI.toFloat() - u) * (1 - v * 0.4f)
    val pi = Math.PI.toFloat()
    fun at(cx: Float, cy: Float, r: Float, an: Float) = Offset(cx + r * kotlin.math.cos(an), cy + r * kotlin.math.sin(an))
    val p1 = at(x1, y1, r1, a + sp); val p2 = at(x1, y1, r1, a - sp)
    val p3 = at(x2, y2, r2, a + pi - ang); val p4 = at(x2, y2, r2, a - pi + ang)
    val h = minOf(0.55f, (r1 + r2) / d) * d * 0.55f
    return Path().apply {
        moveTo(p1.x, p1.y)
        cubicTo(p1.x + kotlin.math.cos(a + sp + pi / 2) * h, p1.y + kotlin.math.sin(a + sp + pi / 2) * h,
            p3.x + kotlin.math.cos(a + pi / 2) * h * 0.4f, p3.y + kotlin.math.sin(a + pi / 2) * h * 0.4f, p3.x, p3.y)
        lineTo(p4.x, p4.y)
        cubicTo(p4.x + kotlin.math.cos(a - pi / 2) * h * 0.4f, p4.y + kotlin.math.sin(a - pi / 2) * h * 0.4f,
            p2.x + kotlin.math.cos(a - sp - pi / 2) * h, p2.y + kotlin.math.sin(a - sp - pi / 2) * h, p2.x, p2.y)
        close()
    }
}
