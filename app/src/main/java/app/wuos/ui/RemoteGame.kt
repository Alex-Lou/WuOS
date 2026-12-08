package app.wuos.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.wuos.remote.Camera
import app.wuos.remote.GameInput
import app.wuos.remote.GamePad
import app.wuos.remote.PadButton
import app.wuos.remote.PadGeometry
import app.wuos.remote.PadMode
import app.wuos.remote.PadType
import app.wuos.remote.Remote
import app.wuos.remote.Stick
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The joystick's reach: pushed this far, it is at its edge. */
val STICK = 64.dp

/** The left share of the screen where a thumb is the joystick (the rest turns the camera). */
const val STICK_ZONE = 0.4f

/**
 * 🎮 « Mode jeu », full screen over the PC's picture: the gamepad of the
 * profile in use (keyboard and mouse, or an Xbox controller), ⚙ (profiles
 * and settings, while playing) and ✕ in the corner. From ⚙, « Personnaliser
 * la manette » opens [PadEditor]. Back closes what is open, then leaves.
 */
@Composable
fun GameScreen(remote: Remote, link: Remote.Link, onExit: () -> Unit) {
    var panel by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    BackHandler { if (panel) panel = false else onExit() }
    val profile = remote.profile
    // Under a notch nothing can be touched: the buttons keep out of it (the picture does not).
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
        if (editing) {
            PadEditor(remote, onDone = { editing = false })
            return@Box
        }
        // Another profile: the last one lets go of all (its own leaving), the new one starts clean.
        key(profile.id, profile.type) {
            if (profile.padType == PadType.XBOX) XboxLayer(remote, link) else GamePadLayer(remote, link)
        }
        Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Floating("⚙") { panel = !panel }
            Floating("✕", onExit)
        }
        if (panel) GameSettings(
            remote,
            onCustomize = { panel = false; editing = true },
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp, bottom = 8.dp),
        )
    }
}

/**
 * The gamepad at play: the left 40 % is a joystick that appears under the
 * thumb, the rest turns the camera (the mouse moves, no button ever), and
 * the owner's buttons where he put them. All at once, each finger on its
 * own. Leaving it, the screen or the app lets go of everything on the PC.
 */
@Composable
private fun GamePadLayer(remote: Remote, link: Remote.Link) {
    val setup = remote.pad
    val pad = remember(link) { GamePad() }
    val camera = remember(link) { Camera() }
    camera.setup = setup.camera
    val scope = rememberCoroutineScope()
    var lit by remember(link) { mutableStateOf(emptySet<String>()) }
    fun send(inputs: List<GameInput>) {
        if (inputs.isNotEmpty()) remote.game(link, inputs)
        lit = pad.on
    }
    fun look(now: Long) = camera.take(now)?.let { (x, y) -> remote.move(link, x.toFloat(), y.toFloat()) }

    DisposableEffect(link) { onDispose { remote.game(link, pad.release()) } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { send(pad.release()) }
    // The camera's leftovers go every few ms; « still here » every second while something is held.
    LaunchedEffect(link) {
        var beat = 0L
        while (true) {
            delay(Camera.EVERY)
            val now = SystemClock.uptimeMillis()
            look(now)
            if (pad.holding && now - beat >= 1000) { remote.held(link); beat = now }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        Thumbs(
            camera,
            onStick = { dx, dy, radius -> send(pad.stick(Stick.keys(dx, dy, radius, remote.pad.stick))) },
            onLook = ::look,
        )
        setup.buttons.forEach { b ->
            key(b.id) {
                RoundButton(
                    b.label, b.size, lit = b.id in lit, modifier = Modifier.padPlace(b, w, h),
                    onDown = {
                        send(pad.touch(b))
                        // « Appui »: the key goes up by itself a moment later, the finger still down or not.
                        if (b.padMode == PadMode.TAP && b.action.holdable) scope.launch { delay(GamePad.TAP_MS); send(pad.tapEnd(b)) }
                    },
                    onUp = { send(pad.lift(b)) },
                )
            }
        }
    }
}

/** A button put where it is set ([b]'s centre, as shares of [w] × [h] pixels), kept whole on the screen. */
fun Modifier.padPlace(b: PadButton, w: Float, h: Float): Modifier = this.offset {
    val r = b.size.dp.toPx() / 2
    IntOffset(
        (PadGeometry.inside(PadGeometry.toPx(b.x, w), r, w) - r).roundToInt(),
        (PadGeometry.inside(PadGeometry.toPx(b.y, h), r, h) - r).roundToInt(),
    )
}.size(b.size.dp)

/**
 * The two thumbs: a finger landing on the left 40 % is the joystick (one at
 * a time), elsewhere the camera (one at a time). Other fingers are left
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
                                c.position.x < size.width * STICK_ZONE -> if (stickId == null) {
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
        stickAt?.let { StickRing(it, knob) }
    }
}

/** A joystick where the thumb landed ([at]), its knob pushed by [knob] (pixels). */
@Composable
fun StickRing(at: Offset, knob: Offset) {
    Canvas(Modifier.fillMaxSize()) {
        val r = STICK.toPx()
        drawCircle(Color.White.copy(alpha = 0.18f), r, at)
        drawCircle(Color.White.copy(alpha = 0.4f), r, at, style = Stroke(2.dp.toPx()))
        drawCircle(Color.White.copy(alpha = 0.55f), r * 0.45f, at + knob)
    }
}

/**
 * A see-through round button: [onDown] when touched, [onUp] when let go (lit
 * meanwhile, or while [lit]). [onSlide]: the finger's height (pixels) above
 * where it landed, as it moves.
 */
@Composable
fun RoundButton(
    label: String, size: Float, lit: Boolean, modifier: Modifier,
    onDown: () -> Unit, onUp: () -> Unit, onSlide: ((Float) -> Unit)? = null,
) {
    var down by remember { mutableStateOf(false) }
    val pressed by rememberUpdatedState(onDown)
    val released by rememberUpdatedState(onUp)
    val slid by rememberUpdatedState(onSlide)
    PadDisc(
        label, size, lit || down,
        modifier.pointerInput(Unit) {
            awaitEachGesture {
                val first = awaitFirstDown()
                first.consume()
                down = true
                pressed()
                try {
                    while (true) {
                        val e = awaitPointerEvent()
                        e.changes.firstOrNull { it.id == first.id }?.let { c -> slid?.invoke(first.position.y - c.position.y) }
                        e.changes.forEach { it.consume() }
                        if (e.changes.none { it.pressed }) break
                    }
                } finally {
                    down = false
                    released()
                }
            }
        },
    )
}

/** How a gamepad button looks (at play and in the editor): a see-through disc with its name. */
@Composable
fun PadDisc(label: String, size: Float, lit: Boolean, modifier: Modifier, ring: Color = Color.White.copy(alpha = 0.4f)) {
    Box(
        modifier.clip(CircleShape)
            .background(if (lit) Wu.teal.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.35f))
            .border(1.5.dp, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        val text = when {
            label.length > 7 -> (size / 6.5f).coerceIn(9f, 14f)
            label.length > 4 -> (size / 5f).coerceIn(10f, 16f)
            else -> (size / 4f).coerceIn(11f, 20f)
        }
        Text(label, color = Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = text.sp, textAlign = TextAlign.Center, maxLines = 1)
    }
}

/**
 * ⚙ while playing: the profiles (choose, rename, copy, remove, add), then
 * the profile's own settings (felt at once), the sound, and the way to
 * « Personnaliser la manette ».
 */
@Composable
private fun GameSettings(remote: Remote, onCustomize: () -> Unit, modifier: Modifier) {
    Column(
        modifier.width(340.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.8f))
            // Its own: a touch on it never reaches the gamepad under it.
            .pointerInput(Unit) { detectTapGestures { } }
            .verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ProfileSection(remote)
        if (remote.profile.padType == PadType.XBOX) XboxSettings(remote) else KeysSettings(remote)
        PanelSwitch("Son du PC", remote.sound) { remote.sound(it) }
        PanelAction("Personnaliser la manette", Modifier.fillMaxWidth().padding(top = 6.dp), onClick = onCustomize)
    }
}

/** The keyboard-and-mouse gamepad's feel: the camera, sprint, the picture's fit. */
@Composable
private fun KeysSettings(remote: Remote) {
    val s = remote.pad
    PanelText("Sensibilité de la caméra : ${"%.1f".format(s.camera.sensitivity)}×")
    Slider(
        s.camera.sensitivity,
        // Felt while the finger moves; kept once let go.
        { remote.pad(remote.pad.copy(camera = remote.pad.camera.copy(sensitivity = it)), save = false) },
        onValueChangeFinished = { remote.pad(remote.pad) },
        valueRange = Camera.SLOWEST..Camera.FASTEST,
        colors = SliderDefaults.colors(thumbColor = Wu.teal, activeTrackColor = Wu.teal),
    )
    PanelSwitch("Inverser l'axe vertical", s.camera.invertY) { remote.pad(remote.pad.copy(camera = remote.pad.camera.copy(invertY = it))) }
    PanelSwitch("Accélération (glisser vite va plus loin)", s.camera.acceleration) {
        remote.pad(remote.pad.copy(camera = remote.pad.camera.copy(acceleration = it)))
    }
    PanelSwitch("Courir au bord du joystick", s.stick.sprintOn) { remote.pad(remote.pad.copy(stick = remote.pad.stick.copy(sprintOn = it))) }
    PanelSwitch("Remplir l'écran (bords de l'image coupés)", s.fill) { remote.pad(remote.pad.copy(fill = it)) }
}

@Composable
fun PanelText(text: String, modifier: Modifier = Modifier) =
    Text(text, color = Color.White, fontFamily = Fonts.body, fontSize = 14.sp, modifier = modifier)

@Composable
fun PanelSwitch(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PanelText(text, Modifier.weight(1f))
        Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Wu.teal))
    }
}

/** A plain button on the dark panels; [strong]: the teal one. */
@Composable
fun PanelAction(text: String, modifier: Modifier = Modifier, strong: Boolean = true, color: Color = Wu.teal, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(if (strong) color else Color.White.copy(alpha = 0.14f))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (strong) Wu.onTeal else Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
    }
}
