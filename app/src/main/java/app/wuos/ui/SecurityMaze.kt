package app.wuos.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.security.Event
import app.wuos.security.Feed
import app.wuos.security.Maze
import app.wuos.security.Maze.Spot
import app.wuos.security.Overview
import app.wuos.security.SecurityStore
import app.wuos.security.Stops
import app.wuos.security.Stuck
import java.time.Instant
import java.time.ZoneId

// The labyrinth's own colours (MemoCat's mock-up), a little deeper on a light theme.
private val Cyan = Color(0xFF38D6E6)
private val Red = Color(0xFFFF5D6C)
private val Violet = Color(0xFFA58BFF)
private val Orange = Color(0xFFFFAB4C)
private val Teal = Color(0xFF2BB8A3)
private val Green = Color(0xFF4EE08F)
private val Sand = Color(0xFFC79A5B)
private val Pink = Color(0xFFFF7AB6)

@Composable
private fun ink(c: Color) = if (Wu.palette.light) lerp(c, Color.Black, 0.25f) else c

private fun whoColor(e: Event) = when (Maze.whoOf(e)) {
    Maze.Who.US -> Green
    Maze.Who.ROBOT -> Red
    Maze.Who.UNKNOWN -> Orange
}

/** The way in, from Internet (top) to the heart (bottom), in the 360 × 600 plan. */
private val ROUTE = listOf(
    180 to 20, 180 to 70, 180 to 160, 180 to 220, 180 to 300, 180 to 340, 300 to 340, 300 to 390,
    60 to 390, 60 to 450, 300 to 450, 300 to 510, 180 to 510, 180 to 548,
).map { (x, y) -> Offset(x.toFloat(), y.toFloat()) }

/** The way a dot walks to [spot]: along the route, then aside to where it stops. */
private fun pathTo(spot: Spot): List<Offset> {
    fun upTo(i: Int, vararg then: Pair<Int, Int>) = ROUTE.take(i + 1) + then.map { (x, y) -> Offset(x.toFloat(), y.toFloat()) }
    return when (spot) {
        Spot.TUNNEL -> upTo(0, 180 to 60)
        Spot.TRAP_LEFT -> upTo(2, 120 to 160, 66 to 160, 66 to 122)
        Spot.TRAP_RIGHT -> upTo(2, 240 to 160, 294 to 160, 294 to 122)
        Spot.SENTINEL -> upTo(2, 180 to 208)
        Spot.SAND -> upTo(3, 210 to 240, 288 to 280)
        Spot.LOCK -> upTo(3, 180 to 286)
        Spot.DEVICE -> upTo(6, 300 to 348)
        Spot.PASSWORD -> upTo(8, 60 to 408)
        Spot.TOKEN -> upTo(10, 300 to 468)
        Spot.HEART -> ROUTE
    }
}

private fun along(points: List<Offset>, t: Float): Offset {
    if (points.size < 2) return points.firstOrNull() ?: Offset.Zero
    val lengths = points.zipWithNext { a, b -> (b - a).getDistance() }
    var left = lengths.sum() * t.coerceIn(0f, 1f)
    for ((i, l) in lengths.withIndex()) {
        if (left <= l) return points[i] + (points[i + 1] - points[i]) * (if (l == 0f) 0f else left / l)
        left -= l
    }
    return points.last()
}

/** Several dots at one place: spread around it a little. */
private fun spread(at: Offset, k: Int): Offset {
    if (k == 0) return at
    val angle = k * 2.4f
    val r = 9f + 4f * (k / 6)
    return at + Offset(kotlin.math.cos(angle) * r, kotlin.math.sin(angle) * r * 0.6f)
}

/** One dot on the plan: an event, or a banned address stuck in the quicksand. */
private data class Dot(val key: String, val spot: Spot, val mark: String, val color: Color, val words: List<Maze.Part>, val alpha: Float)

private fun placed(dots: List<Dot>): List<Pair<Dot, Offset>> {
    val seen = mutableMapOf<Spot, Int>()
    return dots.map { d ->
        val n = seen.getOrDefault(d.spot, 0)
        seen[d.spot] = n + 1
        d to spread(pathTo(d.spot).last(), n)
    }
}

/**
 * The labyrinth from above (MemoCat's docs/console-securite.md, § 7):
 * Internet at the top, the doors in their order, the heart at the bottom.
 * Each attempt of the last 24 h is a dot where it stopped, with its mark;
 * a new one walks there live. A tap on a dot says what it was.
 */
@Composable
fun SecurityMaze(overview: Overview, store: SecurityStore, now: Instant) {
    val events = Maze.recent(store.events, now)
    val dots = buildList {
        events.asReversed().forEachIndexed { i, e ->
            val stop = Maze.stopOf(e) ?: return@forEachIndexed
            val age = (events.size - 1 - i).toFloat() / maxOf(1, events.size - 1)
            add(Dot("e${e.id}", stop.spot, stop.mark, if (stop.neutral) Color.Gray else whoColor(e), Maze.sentence(e), 1f - 0.55f * age))
        }
        store.stuck.asReversed().forEach { s -> add(Dot("s${s.ip}${s.at}", Spot.SAND, Maze.SAND_MARK, Red, Maze.stuckSentence(s.ip), 0.9f)) }
    }
    val freshKey = store.fresh?.let { "e$it" }?.takeIf { k -> dots.any { it.key == k } }
    val stuckKey = store.freshStuck?.let { "s${it.ip}${it.at}" }
    var walking by remember { mutableStateOf<String?>(null) }
    val walk = remember { Animatable(1f) }
    LaunchedEffect(freshKey) { if (freshKey != null) { walking = freshKey; walk.snapTo(0f); walk.animateTo(1f, tween(2600, easing = LinearEasing)) } }
    LaunchedEffect(stuckKey) { if (stuckKey != null) { walking = stuckKey; walk.snapTo(0f); walk.animateTo(1f, tween(1400, easing = LinearEasing)) } }

    var selected by remember { mutableStateOf<String?>(null) }
    val shown = dots.lastOrNull { it.key == selected } ?: dots.lastOrNull()
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val status = overview.gates.associate { it.id to it.status }
    val trapped = events.count { it.kind == "TRAP" }
    val plan = remember(dots) { placed(dots) }

    val panel = lerp(Wu.bg, Wu.surface, 0.5f)
    val colors = MazeColors(
        wall = lerp(Wu.text, panel, 0.78f), grid = lerp(Wu.text, panel, 0.94f), muted = Wu.muted,
        cyan = ink(Cyan), red = ink(Red), violet = ink(Violet), orange = ink(Orange), teal = ink(Teal), green = ink(Green), sand = ink(Sand), pink = ink(Pink),
        panel = panel, light = Wu.palette.light,
    )
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(panel).border(1.dp, Wu.line, RoundedCornerShape(20.dp)).padding(6.dp)
                .semantics { contentDescription = "Le labyrinthe vu d'en haut : ${dots.size} tentatives ces dernières 24 h" },
        ) {
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(360f / 600f).pointerInput(plan) {
                    detectTapGestures { tap ->
                        val k = size.width / 360f
                        selected = plan.minByOrNull { (_, at) -> (at * k - tap).getDistance() }
                            ?.takeIf { (_, at) -> (at * k - tap).getDistance() < 36.dp.toPx() }?.first?.key
                    }
                },
            ) {
                val k = size.width / 360f
                withTransform({ scale(k, k, Offset.Zero) }) {
                    drawPlan(colors, measurer, k, status, trapped, overview.now.bannedIps)
                    for ((d, at) in plan) {
                        val moving = d.key == walking && walk.value < 1f
                        drawDot(measurer, k, d, if (moving) along(pathTo(d.spot), walk.value) else at, !moving, d.key == shown?.key)
                    }
                }
            }
        }
        Row(Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Legend(Red, "robot")
            Legend(Orange, "inconnu")
            Legend(Green, "vous deux")
            Text("${Maze.CROSS} arrêté ici", color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
        }
        shown?.let { Text(words(it.words), color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, start = 2.dp)) }
        // A device waiting for a yes: its Oui / Non right here, or why there is nothing to answer.
        val pending = shown?.key?.removePrefix("e")?.toLongOrNull()?.let { id -> events.firstOrNull { it.id == id && it.kind == "DEVICE_PENDING" } }
        if (pending != null) {
            val request = store.waiting.firstOrNull { it.account.equals(pending.account ?: "", ignoreCase = true) } ?: store.waiting.firstOrNull()
            if (request != null) {
                Box(Modifier.padding(top = 10.dp)) { EntryRequestCard(store, request, now) }
            } else {
                Text(
                    "Plus rien à répondre : la demande a expiré ou a déjà eu sa réponse.",
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, start = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(start = 5.dp))
    }
}

private fun words(parts: List<Maze.Part>): AnnotatedString = buildAnnotatedString {
    for (p in parts) if (p.bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(p.text) } else append(p.text)
}

private class MazeColors(
    val wall: Color, val grid: Color, val muted: Color,
    val cyan: Color, val red: Color, val violet: Color, val orange: Color, val teal: Color, val green: Color, val sand: Color, val pink: Color,
    val panel: Color, val light: Boolean,
)

/** Text in plan units: [size] is in the 360-wide plan, whatever the screen. */
private fun DrawScope.planText(m: TextMeasurer, k: Float, s: String, x: Float, y: Float, color: Color, size: Float, bold: Boolean, align: TextAlign) {
    val t = m.measure(s, TextStyle(color = color, fontSize = (size * k / density / fontScale).sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontFamily = Fonts.body))
    val w = t.size.width / k
    val h = t.size.height / k
    val left = when (align) { TextAlign.End -> x - w; TextAlign.Start -> x; else -> x - w / 2f }
    withTransform({ translate(left, y - h * 0.8f); scale(1f / k, 1f / k, Offset.Zero) }) { drawText(t) }
}

/** The walls, the doors (dim when off), their names and the heart: the plan of the mock-up. */
private fun DrawScope.drawPlan(c: MazeColors, m: TextMeasurer, k: Float, status: Map<String, String>, trapped: Int, banned: Int) {
    fun line(color: Color, x1: Int, y1: Int, x2: Int, y2: Int, glow: Boolean = false, dashed: Boolean = false) {
        val a = Offset(x1.toFloat(), y1.toFloat())
        val b = Offset(x2.toFloat(), y2.toFloat())
        val effect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) else null
        if (glow) drawLine(color.copy(alpha = if (c.light) 0.15f else 0.25f), a, b, 10f, StrokeCap.Round, pathEffect = effect)
        drawLine(color, a, b, 4f, if (dashed) StrokeCap.Butt else StrokeCap.Round, pathEffect = effect)
    }
    fun text(s: String, x: Int, y: Int, color: Color, size: Float = 10f, bold: Boolean = false, align: TextAlign = TextAlign.Center) =
        planText(m, k, s, x.toFloat(), y.toFloat(), color, size, bold, align)
    // Each door keeps its own colour (they would mix up otherwise); off: grey.
    fun door(id: String, color: Color) = if (status[id] == "off") c.muted.copy(alpha = 0.5f) else color

    // A faint grid, then the outer walls (open at the top: Internet).
    for (x in 0..360 step 20) drawLine(c.grid, Offset(x.toFloat(), 0f), Offset(x.toFloat(), 600f), 1f)
    for (y in 0..600 step 20) drawLine(c.grid, Offset(0f, y.toFloat()), Offset(360f, y.toFloat()), 1f)
    line(c.wall, 10, 10, 150, 10); line(c.wall, 210, 10, 350, 10); line(c.wall, 350, 10, 350, 590); line(c.wall, 350, 590, 10, 590); line(c.wall, 10, 590, 10, 10)
    text("🌐 INTERNET", 180, 16, c.muted)

    // 1 · tunnel
    val tunnel = door("tunnel", c.cyan)
    line(tunnel, 10, 70, 160, 70, glow = true); line(tunnel, 200, 70, 350, 70, glow = true)
    text("1 · TUNNEL CHIFFRÉ", 350, 60, tunnel, bold = true, align = TextAlign.End)

    // 2 · traps: two dead ends with spikes
    val trap = door("trap", c.red)
    line(c.wall, 10, 150, 120, 150); line(c.wall, 240, 150, 350, 150); line(c.wall, 120, 100, 120, 150); line(c.wall, 240, 100, 240, 150)
    line(c.wall, 24, 100, 110, 100); line(c.wall, 250, 100, 336, 100)
    for (x in listOf(22, 40, 58, 282, 300, 318)) {
        drawPath(Path().apply { moveTo(x.toFloat(), 140f); lineTo(x + 6f, 128f); lineTo(x + 12f, 140f); close() }, trap.copy(alpha = 0.9f))
    }
    val trapText = if (c.light) trap else lerp(trap, Color.White, 0.35f)
    text("/wp-admin · /.env", 66, 95, trapText, 8.5f)
    text("/phpmyadmin · *.php", 294, 95, trapText, 8.5f)
    text("2 · PIÈGES", 180, 88, trap, bold = true)
    text(if (trapped == 0) "aucun robot piégé en 24 h" else "$trapped robot${if (trapped > 1) "s" else ""} piégé${if (trapped > 1) "s" else ""} en 24 h", 180, 182, c.muted, 9f)

    // 3 · sentinel and its quicksand
    val sentinel = door("sentinel", c.violet)
    line(sentinel, 10, 220, 150, 220, glow = true); line(sentinel, 210, 220, 350, 220, glow = true)
    drawCircle(c.panel, 10f, Offset(180f, 220f)); drawCircle(sentinel, 10f, Offset(180f, 220f), style = Stroke(2f))
    drawCircle(sentinel, 3.2f, Offset(180f, 220f))
    text("3 · SENTINELLE", 16, 210, sentinel, bold = true, align = TextAlign.Start)
    drawRoundRect(c.sand.copy(alpha = 0.06f), Offset(232f, 230f), Size(112f, 64f), CornerRadius(12f))
    for (x in 238..340 step 8) for (y in 236..290 step 8) drawCircle(c.sand.copy(alpha = if ((x + y) % 16 == 0) 0.35f else 0.2f), 1.1f, Offset(x.toFloat(), y.toFloat()))
    drawRoundRect(c.sand.copy(alpha = 0.5f), Offset(232f, 230f), Size(112f, 64f), CornerRadius(12f), style = Stroke(1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))))
    text("SABLES MOUVANTS", 288, 243, c.sand, 9f, bold = true)
    text("$banned adresse${if (banned > 1) "s" else ""} bannie${if (banned > 1) "s" else ""}", 288, 254, c.muted, 9f)

    // 4 · lock
    val lock = door("lock", c.orange)
    line(lock, 10, 300, 160, 300, glow = true); line(lock, 200, 300, 350, 300, glow = true)
    drawRoundRect(c.panel, Offset(168f, 290f), Size(24f, 20f), CornerRadius(5f)); drawRoundRect(lock, Offset(168f, 290f), Size(24f, 20f), CornerRadius(5f), style = Stroke(2f))
    drawRoundRect(lock, Offset(176f, 297f), Size(8f, 7f), CornerRadius(1.5f))
    drawArc(lock, 180f, 180f, false, Offset(177f, 293f), Size(6f, 7f), style = Stroke(1.6f))
    text("4 · VERROU", 16, 290, lock, bold = true, align = TextAlign.Start)
    text("5 essais → 15 min · 1 h · 24 h", 16, 320, c.muted, 9f, align = TextAlign.Start)

    // The winding corridor.
    line(c.wall, 10, 360, 250, 360); line(c.wall, 110, 420, 350, 420); line(c.wall, 10, 480, 250, 480)

    // 5 · devices (dashed and grey while off)
    val deviceOff = status["device"] == null || status["device"] == "off"
    val device = if (deviceOff) c.muted.copy(alpha = 0.55f) else door("device", lerp(c.muted, c.cyan, 0.5f))
    line(device, 260, 360, 350, 360, glow = !deviceOff, dashed = deviceOff)
    text("5 · APPAREILS" + if (deviceOff) " · bientôt" else "", 344, 376, device, 9.5f, bold = true, align = TextAlign.End)

    // 6 · peppered password
    val pepper = door("password", c.teal)
    line(pepper, 10, 420, 100, 420, glow = true)
    text("6 · MOT DE PASSE POIVRÉ", 16, 438, pepper, bold = true, align = TextAlign.Start)

    // 7 · signed token
    val token = door("token", c.green)
    line(token, 260, 480, 350, 480, glow = true)
    text("7 · JETON SIGNÉ", 344, 498, token, bold = true, align = TextAlign.End)

    // The heart.
    drawCircle(Brush.radialGradient(listOf(c.pink, c.pink.copy(alpha = 0.33f), Color.Transparent), Offset(180f, 548f), 34f), 34f, Offset(180f, 548f))
    text("💗", 180, 552, c.pink, 18f)
    text("VOS SOUVENIRS", 180, 572, if (c.light) c.pink else lerp(c.pink, Color.White, 0.4f), 9.5f, bold = true)
}

private fun DrawScope.drawDot(m: TextMeasurer, k: Float, d: Dot, at: Offset, arrived: Boolean, selected: Boolean) {
    val a = d.alpha
    drawCircle(d.color.copy(alpha = 0.25f * a), 10f, at)
    drawCircle(d.color.copy(alpha = a), 5.5f, at)
    drawCircle(d.color.copy(alpha = (if (selected) 0.8f else 0.35f) * a), if (selected) 14f else 11f, at, style = Stroke(if (selected) 2f else 1f))
    if (arrived) planText(m, k, d.mark, at.x, at.y - 13f, d.color, 10f, false, TextAlign.Center)
}

/** « Ce qui se passe » : the last attempts in plain words, with their time (HH:mm). */
@Composable
fun WhatHappens(events: List<Event>, stuck: List<Stuck>, zone: ZoneId) {
    val lines = (events.take(7).map { it.at to Maze.sentence(it) } + stuck.map { it.at to Maze.stuckSentence(it.ip) })
        .sortedByDescending { Feed.instant(it.first) ?: Instant.EPOCH }.take(7)
    MazeCard("Ce qui se passe", "en mots simples") {
        if (lines.isEmpty()) Text("Rien ces derniers temps.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
        lines.forEachIndexed { i, (at, parts) ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Wu.line))
            Row(Modifier.padding(vertical = 7.dp)) {
                Text(Maze.clock(at, zone), color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.width(44.dp))
                Text(words(parts), color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp)
            }
        }
    }
}

/** « Où ils s'arrêtent » over 1 h, 24 h or 7 days (MemoCat's /stops). */
@Composable
fun WhereTheyStop(stops: Stops, period: String, onPeriod: (String) -> Unit) {
    val rows = listOf(
        Triple("Pièges", stops.trap, Red),
        Triple("Sentinelle / sables", stops.sentinel + stops.quicksand, Violet),
        Triple("Verrou", stops.lock, Orange),
        Triple("Mot de passe", stops.password, Teal),
        Triple("Entrés (vous)", stops.inside, Green),
    )
    val max = maxOf(1, rows.maxOf { it.second })
    MazeCard("Où ils s'arrêtent", null) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, name) in listOf("1h" to "1 h", "24h" to "24 h", "7d" to "7 j")) {
                val on = id == period
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) Wu.elev2 else Wu.bg)
                        .border(1.dp, if (on) Wu.teal else Wu.line, RoundedCornerShape(10.dp)).clickable { onPeriod(id) }.padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(name, color = if (on) Wu.text else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }
            }
        }
        for ((name, value, color) in rows) Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.width(130.dp))
            Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(6.dp)).background(Wu.elev2)) {
                if (value > 0) Box(Modifier.fillMaxWidth(value / max.toFloat()).height(10.dp).clip(RoundedCornerShape(6.dp)).background(ink(color)))
            }
            Text("$value", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.width(30.dp))
        }
        // What the traps cost them (maze pages, waiting time, fake credentials).
        if (stops.maze > 0 || stops.drip > 0 || stops.honeytoken > 0) {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp).height(1.dp).background(Wu.line))
            Text("Ce que les pièges leur ont coûté", color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TrapCost("Fausses pages", "${stops.maze}", Modifier.weight(1f))
                TrapCost("Temps perdu", dripTime(stops.drip), Modifier.weight(1f))
                TrapCost("Faux identifiants", "${stops.honeytoken}", Modifier.weight(1f))
            }
        }
    }
}

/** A small tile: a big number and what it counts (the traps' cost). */
@Composable
private fun TrapCost(name: String, value: String, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(Wu.elev2).padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1)
        Text(name, color = Wu.text2, fontFamily = Fonts.body, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** Seconds into "45 s", "12 min", "3 h 20". */
private fun dripTime(seconds: Int): String = when {
    seconds < 60 -> "$seconds s"
    seconds < 3600 -> "${seconds / 60} min"
    else -> "${seconds / 3600} h ${(seconds % 3600) / 60}"
}

@Composable
private fun MazeCard(title: String, note: String?, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(16.dp)).padding(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            note?.let { Text(it, color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp) }
        }
        content()
    }
}
