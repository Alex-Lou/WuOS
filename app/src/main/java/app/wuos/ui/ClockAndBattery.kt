package app.wuos.ui

import androidx.compose.ui.graphics.graphicsLayer
import android.content.Intent
import android.provider.AlarmClock
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.apps.Family
import app.wuos.apps.Installed
import app.wuos.home.Prefs
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Locale

// --------------------------------------------------------------- Clock --

/** 24 h or 12 h, as the phone is set. */
@Composable
fun is24h(): Boolean = DateFormat.is24HourFormat(LocalContext.current)

fun timeOf(millis: Long, h24: Boolean): String =
    java.text.SimpleDateFormat(if (h24) "HH:mm" else "h:mm", Locale.FRENCH).format(millis)

fun amPm(millis: Long): String =
    if (Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"

/**
 * The time, in digits or with hands, and the date. Tap: MemoClock (alarms,
 * stopwatch…), or Android's clock without it. The ⇄ button switches
 * digits and hands. Moves on each minute.
 */
@Composable
fun Clock(model: WuModel, modifier: Modifier) {
    val context = LocalContext.current
    val prefs = model.prefs
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000 - value % 60_000 + 50)
        }
    }
    val h24 = is24h()
    val date = java.text.SimpleDateFormat("EEEE d MMMM", Locale.FRENCH).format(now).replaceFirstChar { it.titlecase(Locale.FRENCH) }
    val openClock = {
        if (!model.open(context, Family.CLOCK)) Installed.start(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))
    }

    Column(modifier) {
        if (prefs.showClock && prefs.clockScene != Prefs.ClockScene.NONE) Box(
            // The scene melts into the background at its edges: no frame cuts it.
            Modifier
                .graphicsLayer()
                .meltEdges()
                .clickable(onClickLabel = "Ouvrir les réveils", role = Role.Button) { openClock() }
                .semantics { contentDescription = timeOf(now, h24) + if (h24) "" else " " + amPm(now) },
        ) {
            ClockScene(prefs.clockScene, rememberClockMillis(), rememberTilt(prefs.tilt && prefs.clockScene != app.wuos.home.Prefs.ClockScene.SWARM), h24, Modifier.fillMaxWidth().height(170.dp))
        } else if (prefs.showClock) Box(
            // A living dial melts into the background around it: nothing cuts it.
            Modifier
                .graphicsLayer() // its own layer: its seconds do not redraw the whole home
                .then(if (prefs.analogClock && prefs.dialStyle.live) Modifier else Modifier.clip(RoundedCornerShape(16.dp)))
                .clickable(onClickLabel = "Ouvrir les réveils", role = Role.Button) { openClock() }
                .semantics { contentDescription = timeOf(now, h24) + if (h24) "" else " " + amPm(now) },
        ) {
            if (prefs.analogClock) {
                AnalogDial(now, prefs, Modifier.padding(4.dp).size(132.dp))
            } else {
                val second = rememberSecond()
                val (h, m) = timeOf(now, h24).split(":")
                Row(verticalAlignment = Alignment.Bottom) {
                    DigitalClock(prefs.clockStyle, h, m, second, animate = true)
                    if (!h24) Text(amPm(now), color = Wu.text2, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(start = 6.dp, bottom = 14.dp))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(date, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
            if (prefs.showClock) SwapButton(if ((prefs.clockScene != Prefs.ClockScene.NONE) == prefs.analogClock) "Heure à aiguilles" else "Heure en chiffres") {
                // From a living clock: back to the digits or the hands.
                model.updatePrefs(if (prefs.clockScene != Prefs.ClockScene.NONE) prefs.copy(clockScene = Prefs.ClockScene.NONE) else prefs.copy(analogClock = !prefs.analogClock))
            }
        }
    }
}

/** The clock with hands at [now], drawn as chosen in Personnaliser. */
@Composable
private fun AnalogDial(now: Long, prefs: Prefs, modifier: Modifier) {
    if (prefs.dialStyle.live) return LiveDial(rememberClockMillis(), prefs.dialStyle, prefs.dialColor, modifier)
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val minutes = cal.get(Calendar.MINUTE)
    Dial(cal.get(Calendar.HOUR) + minutes / 60f, minutes, prefs.dialNumbers, prefs.dialStyle, prefs.dialColor, modifier)
}

private val ROMANS = mapOf(0 to "XII", 3 to "III", 6 to "VI", 9 to "IX")

/**
 * A round dial: its face ([style]), marks or [numbers] in the numbers'
 * font, the hands ([color], or the theme's text) and the hub in the main
 * colour. Halo and Néon glow: the same line drawn wider and fainter below.
 */
@Composable
internal fun Dial(hours: Float, minutes: Int, numbers: Prefs.DialNumbers, style: Prefs.DialStyle, color: Long?, modifier: Modifier) {
    if (style.live) return LiveDialStill(hours, minutes, style, color, modifier)
    val measurer = rememberTextMeasurer()
    val family = Fonts.digits
    val accent = Wu.teal
    val hand = color?.let { Color(it.toInt()) } ?: if (style == Prefs.DialStyle.NEON) accent else Wu.text
    val glows = style == Prefs.DialStyle.HALO || style == Prefs.DialStyle.NEON
    Canvas(modifier) {
        val r = size.minDimension / 2
        val c = center
        when (style) {
            Prefs.DialStyle.CLASSIC -> {
                drawCircle(Wu.surface, r)
                drawCircle(Wu.elev3, r, style = Stroke(1.5.dp.toPx()))
            }
            Prefs.DialStyle.HALO -> {
                drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.45f), Color.Transparent), c, r), r)
                drawCircle(Wu.surface.copy(alpha = 0.85f), r * 0.86f)
            }
            Prefs.DialStyle.NEON -> {
                val ring = r - 4.dp.toPx()
                for (k in 3 downTo 1) drawCircle(accent.copy(alpha = 0.12f), ring, style = Stroke(k * 3.dp.toPx()))
                drawCircle(accent, ring, style = Stroke(1.5.dp.toPx()))
            }
            Prefs.DialStyle.PASTEL -> drawCircle(accent.copy(alpha = 0.2f), r)
            else -> {}
        }

        // Numbers (in the numbers' font) where chosen, a mark elsewhere.
        val labelSize = (r * if (numbers == Prefs.DialNumbers.ALL) 0.22f else 0.26f).toSp()
        for (i in 0 until 12) {
            val label = when (numbers) {
                Prefs.DialNumbers.NONE -> null
                Prefs.DialNumbers.FOUR -> if (i % 3 == 0) (if (i == 0) "12" else i.toString()) else null
                Prefs.DialNumbers.ALL -> if (i == 0) "12" else i.toString()
                Prefs.DialNumbers.ROMAN -> ROMANS[i]
            }
            val long = i % 3 == 0
            if (label != null) {
                val text = measurer.measure(label, TextStyle(color = if (i == 0) accent else Wu.text2, fontFamily = family, fontWeight = FontWeight.Bold, fontSize = labelSize))
                val a = Math.toRadians(i * 30.0 - 90.0)
                val d = r * 0.74f
                drawText(text, topLeft = Offset(
                    c.x + d * Math.cos(a).toFloat() - text.size.width / 2f,
                    c.y + d * Math.sin(a).toFloat() - text.size.height / 2f,
                ))
            } else if (style == Prefs.DialStyle.MINIMAL || numbers != Prefs.DialNumbers.NONE) {
                rotate(i * 30f, c) { drawCircle(if (long) Wu.text2 else Wu.muted, (if (long) 2.5f else 1.8f).dp.toPx(), Offset(c.x, c.y - r + 10.dp.toPx())) }
            } else {
                rotate(i * 30f, c) {
                    drawLine(
                        if (i == 0) accent else if (long) Wu.text2 else Wu.muted,
                        Offset(c.x, c.y - r + 7.dp.toPx()),
                        Offset(c.x, c.y - r + (if (long) 16 else 12).dp.toPx()),
                        strokeWidth = (if (long) 2.5f else 1.5f).dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
        }

        // Shorter hands when numbers stand around: they never cross them.
        val reach = if (numbers == Prefs.DialNumbers.NONE) 1f else 0.82f
        fun drawHand(angle: Float, length: Float, width: Float) = rotate(angle, c) {
            val end = Offset(c.x, c.y - r * length * reach)
            if (glows) for (k in 3 downTo 1) drawLine(hand.copy(alpha = 0.14f), c, end, strokeWidth = (width + k * 4).dp.toPx(), cap = StrokeCap.Round)
            drawLine(hand, c, end, strokeWidth = width.dp.toPx(), cap = StrokeCap.Round)
        }
        drawHand(hours * 30f, 0.5f, 5f)
        drawHand(minutes * 6f, 0.74f, 3f)
        drawCircle(accent, 4.5.dp.toPx(), c)
        drawCircle(Wu.bg, 1.8.dp.toPx(), c)
    }
}

/** The second of the minute, ticking each second (for the colon and the seconds' arc). */
@Composable
fun rememberSecond(): Int {
    val second by produceState(Calendar.getInstance().get(Calendar.SECOND)) {
        while (true) {
            val ms = System.currentTimeMillis()
            value = ((ms / 1000) % 60).toInt()
            delay(1000 - ms % 1000 + 5)
        }
    }
    return second
}

/** A small round ⇄ button (two arrows, drawn: no font needed). */
@Composable
private fun SwapButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(start = 6.dp)
            .size(36.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(16.dp)) {
            val w = size.width
            val h = size.height
            val s = 1.6.dp.toPx()
            val head = w * 0.22f
            // → on top, ← below.
            drawLine(Wu.teal, Offset(w * 0.1f, h * 0.32f), Offset(w * 0.9f, h * 0.32f), s, StrokeCap.Round)
            drawLine(Wu.teal, Offset(w * 0.9f, h * 0.32f), Offset(w * 0.9f - head, h * 0.32f - head), s, StrokeCap.Round)
            drawLine(Wu.teal, Offset(w * 0.1f, h * 0.68f), Offset(w * 0.9f, h * 0.68f), s, StrokeCap.Round)
            drawLine(Wu.teal, Offset(w * 0.1f, h * 0.68f), Offset(w * 0.1f + head, h * 0.68f + head), s, StrokeCap.Round)
        }
    }
}
