package app.wuos.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.security.Event
import app.wuos.security.Feed
import app.wuos.security.Gate
import app.wuos.security.Maze
import java.time.Instant
import java.time.ZoneId

/** The green of a sign-in that got in (the same in every theme, like the amber). */
private val InGreen = Color(0xFF4CD08A)

private fun resultColor(e: Event) = when {
    e.result == "success" -> InGreen
    e.result == "blocked" || e.severity == "critical" -> Wu.danger
    else -> Amber
}

/**
 * The labyrinth from above: Internet on the left, the doors as walls (in
 * their state's colour, numbered as in the list below), MemoCat on the
 * right. Each attempt of the last 24 h is a trail through the openings: it
 * stops with a cross at the door that held it, or reaches MemoCat. A new
 * attempt runs its trail live. A tap on a trail's end shows what it was.
 */
@Composable
fun SecurityMaze(gates: List<Gate>, events: List<Event>, fresh: Long?, now: Instant, zone: ZoneId) {
    val trails = Maze.recent(events, now)
    val ids = gates.map { it.id }
    var selected by remember { mutableStateOf<Long?>(null) }
    val shown = trails.firstOrNull { it.id == selected } ?: trails.firstOrNull()
    // The newest attempt, when it just came live, runs its trail.
    val run = remember { Animatable(1f) }
    LaunchedEffect(fresh) {
        if (fresh != null && trails.firstOrNull()?.id == fresh) {
            run.snapTo(0f)
            run.animateTo(1f, tween(1400, easing = LinearEasing))
        }
    }
    val measurer = rememberTextMeasurer()
    val label = TextStyle(color = Wu.text2, fontFamily = Fonts.body, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    val number = TextStyle(color = Wu.bg, fontFamily = Fonts.body, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    val ends = remember { mutableMapOf<Long, Offset>() }
    val colors = MazeColors(Wu.teal, Wu.text2, Wu.muted, Wu.danger, Wu.line, Wu.bg, Wu.surface)
    val stopped = trails.count { it.result != "success" }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(18.dp)).padding(12.dp),
    ) {
        Canvas(
            Modifier.fillMaxWidth().height(210.dp)
                .semantics { contentDescription = "Schéma du labyrinthe : ${trails.size} tentatives en 24 h, dont $stopped arrêtées" }
                .pointerInput(trails) {
                    detectTapGestures { tap ->
                        ends.minByOrNull { (_, p) -> (p - tap).getDistance() }
                            ?.takeIf { (_, p) -> (p - tap).getDistance() < 36.dp.toPx() }
                            ?.let { selected = it.key }
                    }
                },
        ) {
            val geo = MazeGeometry(this, gates.size + 1)
            ends.clear()
            // The walls, each with its opening; the last one is the sign-in itself.
            for (i in 0 until geo.walls) {
                val gate = gates.getOrNull(i)
                val c = if (gate == null) colors.teal else when (gate.status) {
                    "off" -> colors.muted
                    "warn", "watch" -> Amber
                    else -> colors.teal
                }
                val dash = if (gate?.status == "off") PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) else null
                val x = geo.wallX(i)
                val (gapTop, gapBottom) = geo.gap(i)
                val w = 5.dp.toPx()
                drawLine(c, Offset(x, geo.top), Offset(x, gapTop), w, StrokeCap.Round, dash)
                drawLine(c, Offset(x, gapBottom), Offset(x, geo.bottom), w, StrokeCap.Round, dash)
                // Its number (as in the list below), or a key for the sign-in.
                val badge = Offset(x, geo.top - 2.dp.toPx())
                drawCircle(c, 9.dp.toPx(), badge)
                val t = measurer.measure(if (gate == null) "🔑" else "${i + 1}", number)
                drawText(t, topLeft = badge - Offset(t.size.width / 2f, t.size.height / 2f))
            }
            // Internet and MemoCat.
            drawInternet(geo.start, colors)
            drawMemoCat(geo.end, colors)
            listOf("Internet" to geo.start.x, "MemoCat" to geo.end.x).forEach { (s, x) ->
                val t = measurer.measure(s, label)
                drawText(t, topLeft = Offset((x - t.size.width / 2f).coerceIn(0f, size.width - t.size.width), geo.labelY))
            }
            // The trails, the oldest under the newest.
            trails.withIndex().reversed().forEach { (k, e) ->
                val stop = Maze.stopOf(e, ids)
                val lane = (k - (trails.size - 1) / 2f) * 3.dp.toPx()
                val path = geo.trail(stop, lane)
                val c = resultColor(e)
                val on = e.id == shown?.id
                val progress = if (k == 0) run.value else 1f
                val drawn = if (progress < 1f) Path().also { PathMeasure().apply { setPath(path, false); getSegment(0f, length * progress, it) } } else path
                drawPath(drawn, c.copy(alpha = if (on) 1f else 0.5f), style = Stroke(if (on) 3.dp.toPx() else 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                val end = geo.endOf(stop, lane)
                ends[e.id] = end
                if (progress < 1f) {
                    val head = PathMeasure().apply { setPath(path, false) }.let { it.getPosition(it.length * progress) }
                    drawCircle(c, 5.dp.toPx(), head)
                } else if (stop == Maze.IN) {
                    drawCircle(c, if (on) 5.dp.toPx() else 3.5.dp.toPx(), end)
                } else {
                    val r = if (on) 6.dp.toPx() else 4.dp.toPx()
                    val sw = if (on) 3.dp.toPx() else 2.dp.toPx()
                    drawLine(c, end + Offset(-r, -r), end + Offset(r, r), sw, StrokeCap.Round)
                    drawLine(c, end + Offset(-r, r), end + Offset(r, -r), sw, StrokeCap.Round)
                }
            }
        }
        // What the chosen trail was.
        Text(
            if (shown == null) "Aucune tentative ces dernières 24 h." else caption(shown, gates, ids, now, zone),
            color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Legend(InGreen, "entré")
            Legend(Amber, "refusé")
            Legend(Wu.danger, "bloqué")
            Text("Touche un trait", color = Wu.muted, fontFamily = Fonts.body, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}

@Composable
private fun Legend(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 11.sp, modifier = Modifier.padding(start = 5.dp))
    }
}

/** « 203.0.113.7 · Python-requests — arrêté à la porte 4, Pièges à robots · il y a 3 min ». */
private fun caption(e: Event, gates: List<Gate>, ids: List<String>, now: Instant, zone: ZoneId): String {
    val who = listOfNotNull(e.account ?: e.username, e.ip, e.device).joinToString(" · ").ifBlank { "Une adresse" }
    val where = when (val stop = Maze.stopOf(e, ids)) {
        Maze.IN -> "entré dans MemoCat"
        gates.size -> "arrêté à la connexion" + (Feed.doorName(e.door)?.let { " ($it)" } ?: "")
        else -> "arrêté à la porte ${stop + 1}, ${gates[stop].name}"
    }
    return "$who — $where · ${Feed.ago(e.at, now, zone)}"
}

private class MazeColors(val teal: Color, val text2: Color, val muted: Color, val danger: Color, val line: Color, val bg: Color, val surface: Color)

/** Where everything is in the drawing: [walls] walls between Internet and MemoCat. */
private class MazeGeometry(scope: DrawScope, val walls: Int) {
    private val d = scope.density
    private val w = scope.size.width
    private val h = scope.size.height
    val top = 14f * d
    val labelY = h - 16f * d
    val bottom = labelY - 6f * d
    private val mid = (top + bottom) / 2f
    val start = Offset(22f * d, mid)
    val end = Offset(w - 22f * d, mid)
    private val first = start.x + 46f * d
    private val last = end.x - 46f * d

    fun wallX(i: Int) = if (walls == 1) (first + last) / 2f else first + (last - first) * i / (walls - 1)

    /** The opening of wall [i]: high, low, high… so the trails wind through. */
    private fun doorY(i: Int) = mid + (if (i % 2 == 0) -1 else 1) * (bottom - top) * 0.24f
    private val half = 17f * d
    fun gap(i: Int) = (doorY(i) - half) to (doorY(i) + half)

    /** The trail of an attempt that stopped at [stop] ([Maze.IN]: got in), shifted by [lane]. */
    fun trail(stop: Int, lane: Float): Path = Path().apply {
        moveTo(start.x + 18f * d, start.y + lane)
        val through = if (stop == Maze.IN) walls else stop
        var x = start.x + 18f * d
        var y = start.y + lane
        for (i in 0 until through) {
            val wx = wallX(i)
            val wy = doorY(i) + lane
            cubicTo((x + wx) / 2f, y, (x + wx) / 2f, wy, wx - 10f * d, wy)
            lineTo(wx + 10f * d, wy)
            x = wx + 10f * d; y = wy
        }
        val e = endOf(stop, lane)
        cubicTo((x + e.x) / 2f, y, (x + e.x) / 2f, e.y, e.x, e.y)
    }

    fun endOf(stop: Int, lane: Float): Offset =
        if (stop == Maze.IN) Offset(end.x - 20f * d, end.y + lane) else Offset(wallX(stop) - 14f * d, doorY(stop) + lane)
}

private fun DrawScope.drawInternet(c: Offset, colors: MazeColors) {
    val r = 16.dp.toPx()
    val s = Stroke(1.6.dp.toPx())
    drawCircle(colors.text2, r, c, style = s)
    drawOval(colors.text2, Offset(c.x - r * 0.45f, c.y - r), androidx.compose.ui.geometry.Size(r * 0.9f, r * 2), style = s)
    drawLine(colors.text2, Offset(c.x - r, c.y), Offset(c.x + r, c.y), s.width)
}

private fun DrawScope.drawMemoCat(c: Offset, colors: MazeColors) {
    val r = 16.dp.toPx()
    // Two ears, then the head.
    listOf(-1f, 1f).forEach { side ->
        drawPath(
            Path().apply {
                moveTo(c.x + side * r * 0.95f, c.y - r * 0.2f)
                lineTo(c.x + side * r * 0.85f, c.y - r * 1.25f)
                lineTo(c.x + side * r * 0.2f, c.y - r * 0.8f)
                close()
            },
            colors.teal,
        )
    }
    drawCircle(colors.teal, r, c)
    drawCircle(colors.bg, r * 0.13f, c + Offset(-r * 0.38f, -r * 0.05f))
    drawCircle(colors.bg, r * 0.13f, c + Offset(r * 0.38f, -r * 0.05f))
}
