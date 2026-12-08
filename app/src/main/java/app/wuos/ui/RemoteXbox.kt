package app.wuos.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.remote.Remote
import app.wuos.remote.StickClick
import app.wuos.remote.XSender
import app.wuos.remote.Xbox
import app.wuos.remote.XboxPad
import app.wuos.remote.XboxSetup
import kotlinx.coroutines.delay

/** Who holds L3 / R3 when a stick is clicked (never a button's id). */
private const val LEFT_CLICK = "stick-l"
private const val RIGHT_CLICK = "stick-r"

/** No answer to « plug in » after this long (ms): the PC's WuLink does not know the Xbox controller. */
private const val ANSWER_MS = 4000L

/**
 * « Manette Xbox » at play: the PC is asked for a virtual controller while
 * this is shown (and the app in front); the left 40 % is the left stick
 * (under the thumb), the rest the right stick or the camera drag; the
 * buttons where the owner put them. The state goes at most every
 * [Xbox.SEND_MS] when it changes, « still here » every second. Leaving, a
 * pause or a lost PC: all at rest, then the controller taken out.
 */
@Composable
fun XboxLayer(remote: Remote, link: Remote.Link) {
    val setup = remote.profile.xbox
    val pad = remember(link) { XboxPad() }
    val sender = remember(link) { XSender() }
    var lit by remember(link) { mutableStateOf(emptySet<String>()) }
    // The camera drag's way (dp) since the last state sent.
    val look = remember(link) { floatArrayOf(0f, 0f) }

    fun push() {
        lit = pad.on
        sender.next(SystemClock.uptimeMillis(), pad.state())?.let { remote.xboxState(link, it) }
    }

    LifecycleResumeEffect(link) {
        sender.reset()
        remote.xboxPlug(link)
        onPauseOrDispose {
            pad.neutral()
            lit = emptySet()
            remote.xboxUnplug(link)
        }
    }
    // Ready: the state as it is now goes at once.
    LaunchedEffect(link.padReady) { if (link.padReady?.ready == true) { sender.reset(); push() } }
    LaunchedEffect(link) {
        var beat = 0L
        var lookAt = SystemClock.uptimeMillis()
        while (true) {
            delay(Xbox.SEND_MS)
            val now = SystemClock.uptimeMillis()
            if (remote.profile.xbox.camera) {
                val x = remote.profile.xbox
                val (rx, ry) = Xbox.cameraAxes(look[0], look[1], now - lookAt, x.sensitivity, x.invertY)
                look[0] = 0f; look[1] = 0f
                lookAt = now
                pad.right(rx, ry)
            }
            push()
            if (link.padReady?.ready == true && now - beat >= Xbox.HELD_MS) { remote.held(link); beat = now }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        XboxThumbs(
            camera = setup.camera,
            onLeft = { x, y -> pad.left(x, y); push() },
            onRight = { x, y -> pad.right(x, y); push() },
            onLook = { dx, dy -> look[0] += dx; look[1] += dy },
            onClick = { left, down ->
                val who = if (left) LEFT_CLICK else RIGHT_CLICK
                if (down) pad.press(who, if (left) Xbox.LS else Xbox.RS) else pad.release(who)
                push()
            },
        )
        val density = LocalDensity.current.density
        setup.buttons.forEach { b ->
            key(b.id) {
                val code = b.action.code
                val drag = setup.triggerDrag && Xbox.isTrigger(code)
                RoundButton(
                    b.label, b.size, lit = b.id in lit, modifier = Modifier.padPlace(b, w, h),
                    onDown = { pad.press(b.id, code, if (drag) Xbox.trigger(0f) else 1f); push() },
                    onUp = { pad.release(b.id); push() },
                    onSlide = if (drag) { up -> pad.pull(b.id, Xbox.trigger(up / density)); push() } else null,
                )
            }
        }
        PadNotice(link, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
    }
}

/** What the PC said to « plug in », when it is not « ready »: said plainly, nothing else breaks. */
@Composable
private fun PadNotice(link: Remote.Link, modifier: Modifier) {
    val ready = link.padReady
    var late by remember(link) { mutableStateOf(false) }
    LaunchedEffect(link, ready) {
        late = false
        if (ready == null) { delay(ANSWER_MS); late = true }
    }
    val text = when {
        ready == null && late -> "Le PC ne répond pas pour la manette Xbox : mets WuLink à jour sur le PC."
        ready == null -> "Branchement de la manette Xbox…"
        ready.ready -> return
        ready.reason == "driver" -> "Installe le pilote ViGEmBus sur le PC (WuLink t'a ouvert le lien)"
        else -> "La manette Xbox n'a pas pu être branchée sur le PC."
    }
    Text(
        text, color = Color.White, fontFamily = Fonts.body, fontSize = 14.sp, textAlign = TextAlign.Center,
        modifier = modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.75f)).padding(12.dp),
    )
}

/**
 * The two thumbs: one landing on the left 40 % is the left stick (where it
 * landed), elsewhere the right stick, or with [camera] a drag that turns
 * the view ([onLook], dp). A quick tap then a touch again on a stick's side
 * clicks it (L3 / R3, held while that touch stays). Sticks go as axes
 * (-1 to 1, y up, see [Xbox.axes]); a finger that lands on a button is the button's.
 */
@Composable
private fun XboxThumbs(
    camera: Boolean,
    onLeft: (Float, Float) -> Unit,
    onRight: (Float, Float) -> Unit,
    onLook: (Float, Float) -> Unit,
    onClick: (left: Boolean, down: Boolean) -> Unit,
) {
    var leftAt by remember { mutableStateOf<Offset?>(null) }
    var leftKnob by remember { mutableStateOf(Offset.Zero) }
    var rightAt by remember { mutableStateOf<Offset?>(null) }
    var rightKnob by remember { mutableStateOf(Offset.Zero) }
    val left by rememberUpdatedState(onLeft)
    val right by rememberUpdatedState(onRight)
    val looked by rememberUpdatedState(onLook)
    val clicked by rememberUpdatedState(onClick)
    Box(
        Modifier.fillMaxSize().pointerInput(camera) {
            val radius = STICK.toPx()
            val slop = viewConfiguration.touchSlop
            val leftClick = StickClick()
            val rightClick = StickClick()
            awaitPointerEventScope {
                var leftId: PointerId? = null
                var rightId: PointerId? = null
                var leftMoved = 0f
                var rightMoved = 0f
                fun knob(d: Offset) = if (d.getDistance() > radius) d * (radius / d.getDistance()) else d
                while (true) {
                    val e = awaitPointerEvent()
                    for (c in e.changes) {
                        when {
                            c.changedToDownIgnoreConsumed() -> when {
                                c.position.x < size.width * STICK_ZONE -> if (leftId == null) {
                                    leftId = c.id; leftAt = c.position; leftKnob = Offset.Zero; leftMoved = 0f
                                    if (leftClick.down(c.uptimeMillis)) clicked(true, true)
                                }
                                rightId == null -> {
                                    rightId = c.id; rightMoved = 0f
                                    if (!camera) { rightAt = c.position; rightKnob = Offset.Zero }
                                    if (rightClick.down(c.uptimeMillis)) clicked(false, true)
                                }
                            }
                            c.id == leftId -> {
                                val d = c.position - (leftAt ?: c.position)
                                leftMoved = maxOf(leftMoved, d.getDistance())
                                if (c.pressed) {
                                    leftKnob = knob(d)
                                    val (x, y) = Xbox.axes(d.x, d.y, radius)
                                    left(x, y)
                                } else {
                                    leftId = null; leftAt = null
                                    left(0f, 0f)
                                    leftClick.up(c.uptimeMillis, leftMoved / slop)
                                    clicked(true, false)
                                }
                            }
                            c.id == rightId -> {
                                if (camera) {
                                    val d = (c.position - c.previousPosition) / density
                                    rightMoved += d.getDistance() * density
                                    if (c.pressed) looked(d.x, d.y)
                                } else {
                                    val d = c.position - (rightAt ?: c.position)
                                    rightMoved = maxOf(rightMoved, d.getDistance())
                                    if (c.pressed) {
                                        rightKnob = knob(d)
                                        val (x, y) = Xbox.axes(d.x, d.y, radius)
                                        right(x, y)
                                    }
                                }
                                if (!c.pressed) {
                                    rightId = null; rightAt = null
                                    if (!camera) right(0f, 0f)
                                    rightClick.up(c.uptimeMillis, rightMoved / slop)
                                    clicked(false, false)
                                }
                            }
                        }
                        c.consume()
                    }
                }
            }
        },
    ) {
        leftAt?.let { StickRing(it, leftKnob) }
        rightAt?.let { StickRing(it, rightKnob) }
    }
}

/** ⚙ for the Xbox controller: the right thumb (stick or camera), the triggers, the picture's fit. */
@Composable
fun XboxSettings(remote: Remote) {
    val x = remote.profile.xbox
    PanelText("Pouce droit")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        PanelAction("Joystick", strong = !x.camera) { remote.xbox(remote.profile.xbox.copy(right = XboxSetup.STICK)) }
        PanelAction("Caméra (glisser)", strong = x.camera) { remote.xbox(remote.profile.xbox.copy(right = XboxSetup.CAMERA)) }
    }
    if (x.camera) {
        PanelText("Sensibilité de la caméra : ${"%.1f".format(x.sensitivity)}×")
        Slider(
            x.sensitivity,
            // Felt while the finger moves; kept once let go.
            { remote.xbox(remote.profile.xbox.copy(sensitivity = it), save = false) },
            onValueChangeFinished = { remote.xbox(remote.profile.xbox) },
            valueRange = Xbox.SENS_MIN..Xbox.SENS_MAX,
            colors = SliderDefaults.colors(thumbColor = Wu.teal, activeTrackColor = Wu.teal),
        )
        PanelSwitch("Inverser l'axe vertical", x.invertY) { remote.xbox(remote.profile.xbox.copy(invertY = it)) }
    }
    PanelSwitch("Gâchettes progressives (glisser vers le haut)", x.triggerDrag) { remote.xbox(remote.profile.xbox.copy(triggerDrag = it)) }
    PanelSwitch("Remplir l'écran (bords de l'image coupés)", x.fill) { remote.xbox(remote.profile.xbox.copy(fill = it)) }
    PanelText("Double appui sur un joystick : L3 / R3.", Modifier.padding(top = 4.dp))
}
