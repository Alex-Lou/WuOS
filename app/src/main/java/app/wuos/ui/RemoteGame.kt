package app.wuos.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.wuos.remote.Camera
import app.wuos.remote.GameInput
import app.wuos.remote.GamePad
import app.wuos.remote.Remote
import app.wuos.remote.Scan
import app.wuos.remote.Stick
import kotlinx.coroutines.delay

/** The joystick's reach: pushed this far, it is at its edge. */
private val STICK = 60.dp

/**
 * « Mode jeu » over the PC's picture: the left half is a joystick that
 * appears under the thumb (W/A/S/D, Shift at the edge), the right half turns
 * the camera (the mouse moves, no button ever), and buttons on the right
 * fire, aim, jump… All at once, each finger on its own. Leaving it, the
 * screen or the app lets go of everything on the PC.
 */
@Composable
fun GameOverlay(remote: Remote, link: Remote.Link) {
    val pad = remember(link) { GamePad() }
    val camera = remember(link) { Camera() }
    camera.sensitivity = remote.sensitivity
    var aiming by remember(link) { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    fun send(inputs: List<GameInput>) {
        remote.game(link, inputs)
        aiming = pad.aiming
    }

    DisposableEffect(link) { onDispose { remote.game(link, pad.release()) } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { send(pad.release()) }
    // The camera's leftovers go every few ms; « still here » every second while something is held.
    LaunchedEffect(link) {
        var beat = 0L
        while (true) {
            delay(Camera.EVERY)
            val now = SystemClock.uptimeMillis()
            camera.take(now)?.let { (x, y) -> remote.move(link, x.toFloat(), y.toFloat()) }
            if (pad.holding && now - beat >= 1000) { remote.held(link); beat = now }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Thumbs(
            camera,
            onStick = { dx, dy, radius -> send(pad.stick(Stick.keys(dx, dy, radius, remote.sprint))) },
            onLook = { now -> camera.take(now)?.let { (x, y) -> remote.move(link, x.toFloat(), y.toFloat()) } },
        )
        Row(Modifier.align(Alignment.TopCenter).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Floating("⚙") { settings = !settings }
            KeyButton("Échap", Scan.ESCAPE, 56.dp, pad, ::send)
        }
        if (settings) GameSettings(remote, Modifier.align(Alignment.TopCenter).padding(top = 72.dp))
        Row(Modifier.align(Alignment.BottomEnd).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                KeyButton("Accroupi", Scan.C, 60.dp, pad, ::send)
                KeyButton("Saut", Scan.SPACE, 64.dp, pad, ::send)
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                KeyButton("R", Scan.R, 56.dp, pad, ::send)
                KeyButton("E", Scan.E, 56.dp, pad, ::send)
                PadButton("Viser", 60.dp, lit = aiming, onDown = { send(pad.aim()) })
                PadButton("Tir", 76.dp, onDown = { send(pad.fire(true)) }, onUp = { send(pad.fire(false)) })
            }
        }
    }
}

/**
 * The two halves: a finger landing on the left is the joystick (one at a
 * time), on the right the camera (one at a time). Other fingers are left
 * alone; a finger that lands on a button belongs to the button.
 */
@Composable
private fun Thumbs(camera: Camera, onStick: (Float, Float, Float) -> Unit, onLook: (Long) -> Unit) {
    var stickAt by remember { mutableStateOf<Offset?>(null) }
    var knob by remember { mutableStateOf(Offset.Zero) }
    val stick by rememberUpdatedState(onStick)
    val look by rememberUpdatedState(onLook)
    Box(
        Modifier.fillMaxSize().pointerInput(camera) {
            val radius = STICK.toPx()
            awaitPointerEventScope {
                var stickId: PointerId? = null
                var cameraId: PointerId? = null
                var lastAt = 0L
                while (true) {
                    val e = awaitPointerEvent()
                    for (c in e.changes) {
                        val p = c.position / density
                        when {
                            c.changedToDownIgnoreConsumed() -> when {
                                c.position.x < size.width / 2 -> if (stickId == null) {
                                    stickId = c.id; stickAt = c.position; knob = Offset.Zero
                                }
                                cameraId == null -> { cameraId = c.id; camera.down(p.x, p.y); lastAt = c.uptimeMillis }
                            }
                            c.id == stickId -> {
                                val from = stickAt ?: c.position
                                val d = c.position - from
                                if (c.pressed) {
                                    knob = if (d.getDistance() > radius) d * (radius / d.getDistance()) else d
                                    stick(d.x, d.y, radius)
                                } else {
                                    stickId = null; stickAt = null
                                    stick(0f, 0f, radius)
                                }
                            }
                            c.id == cameraId -> {
                                camera.move(p.x, p.y, c.uptimeMillis - lastAt)
                                lastAt = c.uptimeMillis
                                look(c.uptimeMillis)
                                if (!c.pressed) cameraId = null
                            }
                        }
                        c.consume()
                    }
                }
            }
        },
    ) {
        stickAt?.let { at ->
            Canvas(Modifier.fillMaxSize()) {
                val r = STICK.toPx()
                drawCircle(Color.White.copy(alpha = 0.18f), r, at)
                drawCircle(Color.White.copy(alpha = 0.4f), r, at, style = Stroke(2.dp.toPx()))
                drawCircle(Color.White.copy(alpha = 0.55f), r * 0.45f, at + knob)
            }
        }
    }
}

/** A key on the PC held as long as the finger is on the button. */
@Composable
private fun KeyButton(label: String, scan: Int, size: Dp, pad: GamePad, send: (List<GameInput>) -> Unit) =
    PadButton(label, size, onDown = { send(pad.press(scan)) }, onUp = { send(pad.lift(scan)) })

/** A see-through round button: [onDown] when touched, [onUp] when let go (lit meanwhile, or while [lit]). */
@Composable
private fun PadButton(label: String, size: Dp, lit: Boolean = false, onDown: () -> Unit, onUp: () -> Unit = {}) {
    var down by remember { mutableStateOf(false) }
    val pressed by rememberUpdatedState(onDown)
    val released by rememberUpdatedState(onUp)
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(if (lit || down) Wu.teal.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.35f))
            .border(1.5.dp, Color.White.copy(alpha = 0.4f), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    down = true
                    pressed()
                    try {
                        while (true) {
                            val e = awaitPointerEvent()
                            e.changes.forEach { it.consume() }
                            if (e.changes.none { it.pressed }) break
                        }
                    } finally {
                        down = false
                        released()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = if (label.length > 5) 11.sp else 14.sp, textAlign = TextAlign.Center, maxLines = 1)
    }
}

/** ⚙ in game mode: the camera's sensitivity, and sprint at the joystick's edge. */
@Composable
private fun GameSettings(remote: Remote, modifier: Modifier) {
    Column(
        modifier.width(280.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.75f)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Sensibilité de la caméra : ${"%.1f".format(remote.sensitivity)}×", color = Color.White, fontFamily = Fonts.body, fontSize = 14.sp)
        Slider(
            remote.sensitivity, { remote.sensitivity(it) }, valueRange = Camera.SLOWEST..Camera.FASTEST,
            colors = SliderDefaults.colors(thumbColor = Wu.teal, activeTrackColor = Wu.teal),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Courir au bord du joystick", color = Color.White, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(remote.sprint, { remote.sprint(it) }, colors = SwitchDefaults.colors(checkedTrackColor = Wu.teal))
        }
    }
}
