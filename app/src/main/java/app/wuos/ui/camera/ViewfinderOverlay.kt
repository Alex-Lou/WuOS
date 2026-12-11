package app.wuos.ui.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.camera.core.FocusMeteringAction
import androidx.camera.view.CameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.wuos.camera.Level
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** The rule of thirds: two lines each way, thin and pale. */
@Composable
internal fun ThirdsGrid(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Color.White.copy(alpha = 0.38f)
        val w = 1.dp.toPx()
        for (i in 1..2) {
            drawLine(c, Offset(size.width * i / 3f, 0f), Offset(size.width * i / 3f, size.height), w)
            drawLine(c, Offset(0f, size.height * i / 3f), Offset(size.width, size.height * i / 3f), w)
        }
    }
}

/** A filter's darkened edges over the live picture (the saved photo gets the same, [Render.vignette]). */
@Composable
internal fun VignetteVeil(strength: Float, modifier: Modifier = Modifier) {
    if (strength <= 0f) return
    Canvas(modifier) {
        val edge = Color.Black.copy(alpha = (strength * 200f / 255f).coerceIn(0f, 1f))
        val radius = kotlin.math.hypot(size.width, size.height) / 2f
        drawRect(Brush.radialGradient(0f to Color.Transparent, 0.5f to Color.Transparent, 1f to edge, center = center, radius = radius))
    }
}

/**
 * The level: the horizon as two short lines, white, then the accent once straight.
 * The accelerometer is only listened to while the window is in front (resumed),
 * and let go as soon as it leaves or the level is switched off.
 */
@Composable
internal fun LevelLine(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val angle = remember { mutableFloatStateOf(Float.NaN) }
    DisposableEffect(owner) {
        val sensors = runCatching { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }.getOrNull()
        val sensor = runCatching { sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }.getOrNull()
        val smooth = FloatArray(3)
        var primed = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (e.values.size < 3) return
                // A light low-pass: the line holds still in a steady hand.
                for (i in 0..2) smooth[i] = if (primed) smooth[i] + 0.2f * (e.values[i] - smooth[i]) else e.values[i]
                primed = true
                val screen = when (view.display?.rotation) { Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0 }
                angle.floatValue = Level.angle(smooth[0], smooth[1], smooth[2], screen) ?: Float.NaN
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        fun on() { if (sensor != null) runCatching { sensors?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI) } }
        fun off() { runCatching { sensors?.unregisterListener(listener) }; primed = false; angle.floatValue = Float.NaN }
        val watch = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) on()
            if (e == Lifecycle.Event.ON_PAUSE) off()
        }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch); off() }
    }
    val accent = Wu.cyan
    Canvas(modifier) {
        val a = angle.floatValue
        if (a.isNaN()) return@Canvas
        val straight = Level.straight(a)
        val shown = if (straight) a - Level.offStraight(a) else a
        val color = if (straight) accent else Color.White
        val half = 50.dp.toPx(); val gap = 14.dp.toPx()
        rotate(-shown, center) {
            val y = center.y
            drawLine(color, Offset(center.x - half, y), Offset(center.x - gap, y), 2.dp.toPx(), StrokeCap.Round)
            drawLine(color, Offset(center.x + gap, y), Offset(center.x + half, y), 2.dp.toPx(), StrokeCap.Round)
            drawCircle(color, 5.dp.toPx(), center, style = Stroke(1.6.dp.toPx()))
        }
    }
}

/** An exposure value as the mockup shows it: « +0,7 », « −1 », « 0 ». */
internal fun evLabel(ev: Float): String {
    if (kotlin.math.abs(ev) < 0.05f) return "0"
    val s = String.format(Locale.ROOT, "%.1f", kotlin.math.abs(ev)).removeSuffix(".0").replace('.', ',')
    return (if (ev > 0) "+" else "−") + s
}

/**
 * Touches on the live picture: a tap focuses and meters there (a ring shows it,
 * with the little sun beside it: dragged up or down, it sets the exposure), two
 * fingers zoom. All through CameraX; a camera not ready just does nothing.
 */
@Composable
internal fun BoxScope.FocusLayer(controller: CameraController, view: PreviewView?) {
    val accent = Wu.cyan
    var spot by remember { mutableStateOf<Offset?>(null) }
    var ev by remember { mutableIntStateOf(0) }
    var touched by remember { mutableIntStateOf(0) }
    LaunchedEffect(touched) { if (spot != null) { delay(4000); spot = null } }
    val density = LocalDensity.current

    fun focus(at: Offset) {
        val v = view ?: return
        val control = controller.cameraControl ?: return
        runCatching {
            val point = v.meteringPointFactory.createPoint(at.x, at.y)
            control.startFocusAndMetering(
                FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB)
                    .setAutoCancelDuration(5, TimeUnit.SECONDS).build())
            // A new spot starts from the camera's own exposure.
            if (ev != 0 && controller.cameraInfo?.exposureState?.isExposureCompensationSupported == true) control.setExposureCompensationIndex(0)
        }
        ev = 0
        spot = at
        touched++
    }

    Box(Modifier.matchParentSize()
        .pointerInput(controller, view) { detectTapGestures(onTap = { focus(it) }) }
        .pointerInput(controller) {
            detectTransformGestures { _, _, zoom, _ ->
                if (zoom == 1f) return@detectTransformGestures
                val z = controller.zoomState.value ?: return@detectTransformGestures
                runCatching { controller.setZoomRatio((z.zoomRatio * zoom).coerceIn(z.minZoomRatio, z.maxZoomRatio)) }
            }
        })

    val at = spot ?: return
    val exposure = remember(at) { runCatching { controller.cameraInfo?.exposureState }.getOrNull() }
    val ring = 70.dp
    val ringPx = with(density) { ring.toPx() }
    Canvas(Modifier.offset { IntOffset((at.x - ringPx / 2).roundToInt(), (at.y - ringPx / 2).roundToInt()) }.size(ring)) {
        drawCircle(accent, size.minDimension / 2f - 1.dp.toPx(), style = Stroke(1.6.dp.toPx()))
        drawCircle(accent, 2.dp.toPx())
    }
    if (exposure == null || !exposure.isExposureCompensationSupported) return
    val lower = exposure.exposureCompensationRange.lower
    val upper = exposure.exposureCompensationRange.upper
    if (upper <= lower) return
    val step = runCatching { exposure.exposureCompensationStep.toFloat() }.getOrDefault(0f)
    val track = 86.dp
    val trackPx = with(density) { track.toPx() }
    val perStep = maxOf(with(density) { 6.dp.toPx() }, with(density) { 150.dp.toPx() } / (upper - lower))
    val x = at.x + ringPx / 2 + with(density) { 14.dp.toPx() }
    // The track, then the sun on it: higher is brighter.
    Canvas(Modifier.offset { IntOffset(x.roundToInt(), (at.y - trackPx / 2).roundToInt()) }.size(2.dp, track)) {
        drawRect(accent.copy(alpha = 0.45f))
    }
    val part = (ev - lower).toFloat() / (upper - lower)
    val sunY = at.y + trackPx / 2 - part * trackPx
    val sun = 34.dp
    val sunPx = with(density) { sun.toPx() }
    var start by remember(at) { mutableIntStateOf(0) }
    var pulled by remember(at) { mutableFloatStateOf(0f) }
    Box(Modifier.offset { IntOffset((x + 1 - sunPx / 2).roundToInt(), (sunY - sunPx / 2).roundToInt()) }.size(sun)
        .semantics { contentDescription = "Lumière " + evLabel(ev * step) }
        .pointerInput(at) {
            detectVerticalDragGestures(
                onDragStart = { start = ev; pulled = 0f; touched++ },
                onDragEnd = { touched++ },
            ) { change, dy ->
                change.consume()
                pulled -= dy
                val want = (start + (pulled / perStep).roundToInt()).coerceIn(lower, upper)
                if (want != ev) {
                    ev = want
                    runCatching { controller.cameraControl?.setExposureCompensationIndex(want) }
                }
            }
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(Color(0x8C281828)), contentAlignment = Alignment.Center) {
            CamGlyph(CamIcons.sun, accent, 20.dp)
        }
    }
    Text(evLabel(ev * step), color = accent, fontFamily = Fonts.digits, fontWeight = FontWeight.Medium, fontSize = 12.sp,
        modifier = Modifier.offset { IntOffset((x + sunPx / 2 + 2).roundToInt(), (sunY - sunPx / 4).roundToInt()) })
}

/** The self-timer's big number over the picture. */
@Composable
internal fun BoxScope.CountdownNumber(left: Int?) {
    if (left == null) return
    Text("$left", color = Color.White, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 96.sp,
        modifier = Modifier.align(Alignment.Center).padding(16.dp))
}
