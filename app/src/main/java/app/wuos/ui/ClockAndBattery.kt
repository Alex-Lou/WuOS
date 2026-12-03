package app.wuos.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.provider.AlarmClock
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Path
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
import androidx.core.content.ContextCompat
import app.wuos.apps.Family
import app.wuos.apps.Installed
import app.wuos.home.Prefs
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Locale

// --------------------------------------------------------------- Clock --

/** 24 h or 12 h, as set in the settings ("Système": as the phone). */
@Composable
fun is24h(clock: Prefs.Clock): Boolean {
    val context = LocalContext.current
    return when (clock) {
        Prefs.Clock.SYSTEM -> DateFormat.is24HourFormat(context)
        Prefs.Clock.H24 -> true
        Prefs.Clock.H12 -> false
    }
}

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
    val h24 = is24h(prefs.clock)
    val date = java.text.SimpleDateFormat("EEEE d MMMM", Locale.FRENCH).format(now).replaceFirstChar { it.titlecase(Locale.FRENCH) }
    val openClock = {
        if (!model.open(context, Family.CLOCK)) Installed.start(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))
    }

    Column(modifier) {
        Box(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClickLabel = "Ouvrir les réveils", role = Role.Button) { openClock() }
                .semantics { contentDescription = timeOf(now, h24) + if (h24) "" else " " + amPm(now) },
        ) {
            if (prefs.analogClock) {
                AnalogDial(now, Modifier.padding(4.dp).size(132.dp))
            } else {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(timeOf(now, h24), color = Wu.text, fontFamily = Fonts.display, fontWeight = FontWeight.Bold, fontSize = 60.sp, letterSpacing = (-2).sp, lineHeight = 62.sp)
                    if (!h24) Text(amPm(now), color = Wu.text2, fontFamily = Fonts.display, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(date, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
            SwapButton(if (prefs.analogClock) "Heure en chiffres" else "Heure à aiguilles") {
                model.updatePrefs(prefs.copy(analogClock = !prefs.analogClock))
            }
        }
    }
}

/** A round dial: night face, twelve marks (12 o'clock in turquoise), white hands, turquoise hub. */
@Composable
private fun AnalogDial(now: Long, modifier: Modifier) {
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val minutes = cal.get(Calendar.MINUTE)
    val hours = cal.get(Calendar.HOUR) + minutes / 60f
    Canvas(modifier) {
        val r = size.minDimension / 2
        val c = center
        drawCircle(Wu.surface, r)
        drawCircle(Wu.elev3, r, style = Stroke(1.5.dp.toPx()))
        for (i in 0 until 12) {
            rotate(i * 30f, c) {
                val long = i % 3 == 0
                drawLine(
                    if (i == 0) Wu.teal else if (long) Wu.text2 else Wu.muted,
                    Offset(c.x, c.y - r + 7.dp.toPx()),
                    Offset(c.x, c.y - r + (if (long) 16 else 12).dp.toPx()),
                    strokeWidth = (if (long) 2.5f else 1.5f).dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
        rotate(hours * 30f, c) {
            drawLine(Wu.text, c, Offset(c.x, c.y - r * 0.5f), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
        }
        rotate(minutes * 6f, c) {
            drawLine(Wu.text, c, Offset(c.x, c.y - r * 0.74f), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        }
        drawCircle(Wu.teal, 4.5.dp.toPx(), c)
        drawCircle(Wu.bg, 1.8.dp.toPx(), c)
    }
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

// ------------------------------------------------------------- Battery --

private data class BatteryState(val percent: Int, val charging: Boolean)

/** Level and charging, from Android's battery broadcast (kept up to date while shown). */
@Composable
private fun rememberBattery(): BatteryState? {
    val context = LocalContext.current
    var state by remember { mutableStateOf<BatteryState?>(null) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                state = read(intent)
            }
        }
        val sticky = ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        sticky?.let { state = read(it) }
        onDispose { context.unregisterReceiver(receiver) }
    }
    return state
}

private fun read(intent: Intent): BatteryState? {
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level < 0 || scale <= 0) return null
    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    return BatteryState(level * 100 / scale, charging)
}

/** "87 %" and a small battery: turquoise, red under 15 %, a bolt while charging. */
@Composable
fun Battery(modifier: Modifier = Modifier) {
    val battery = rememberBattery() ?: return
    val low = battery.percent < 15 && !battery.charging
    val fill = if (low) Wu.danger else Wu.teal
    Row(
        modifier.semantics(mergeDescendants = true) {
            contentDescription = "Batterie ${battery.percent} %" + if (battery.charging) ", en charge" else ""
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${battery.percent} %", color = if (low) Wu.danger else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.Medium, fontSize = 13.sp)
        Canvas(Modifier.padding(start = 6.dp).size(width = 24.dp, height = 12.dp)) {
            val stroke = 1.3.dp.toPx()
            val body = Size(size.width - 3.dp.toPx(), size.height)
            drawRoundRect(Wu.text2, size = body, cornerRadius = CornerRadius(3.dp.toPx()), style = Stroke(stroke))
            drawRoundRect(
                Wu.text2,
                topLeft = Offset(body.width + 0.5.dp.toPx(), size.height * 0.3f),
                size = Size(2.dp.toPx(), size.height * 0.4f),
                cornerRadius = CornerRadius(1.dp.toPx()),
            )
            val inset = 2.5.dp.toPx()
            drawRoundRect(
                fill,
                topLeft = Offset(inset, inset),
                size = Size((body.width - 2 * inset) * battery.percent / 100f, body.height - 2 * inset),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
            if (battery.charging) {
                val w = body.width
                val h = size.height
                val bolt = Path().apply {
                    moveTo(w * 0.56f, h * 0.08f)
                    lineTo(w * 0.36f, h * 0.56f)
                    lineTo(w * 0.5f, h * 0.56f)
                    lineTo(w * 0.44f, h * 0.92f)
                    lineTo(w * 0.66f, h * 0.42f)
                    lineTo(w * 0.52f, h * 0.42f)
                    close()
                }
                drawPath(bolt, Wu.bg, style = Stroke(2.dp.toPx()))
                drawPath(bolt, Wu.text)
            }
        }
    }
}
