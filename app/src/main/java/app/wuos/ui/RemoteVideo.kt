package app.wuos.ui

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.wuos.remote.Kde
import app.wuos.remote.Remote
import app.wuos.remote.Taps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import kotlin.math.roundToInt

/**
 * The PC's screen in the « Écran » tab: the picture (see [LiveScreen]) and,
 * under it, the keys most needed. ⛶ and 🎮 go full screen ([RemoteFullScreen]).
 */
@Composable
fun RemoteScreenView(remote: Remote, link: Remote.Link, onFull: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LiveScreen(remote, link, touch = true, fill = false)
            if (remote.sound) RemoteSound(remote, link, Modifier.align(Alignment.TopStart).padding(8.dp))
        }
        ScreenKeys(remote, link, onFull)
    }
}

/**
 * Full screen, the phone on its side, Android's bars hidden: the picture
 * alone, with a few small buttons on it (⛶), or the gamepad (🎮, see
 * [GameScreen]). The picture stays the same when going from one to the
 * other (no new video). Back or ✕ leaves.
 */
@Composable
fun RemoteFullScreen(remote: Remote, link: Remote.Link, onExit: () -> Unit) {
    Immersive(onExit)
    var keys by remember { mutableStateOf(false) }
    val game = remote.game
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LiveScreen(remote, link, touch = !game, fill = game && remote.pad.fill)
            if (remote.sound) RemoteSound(remote, link, Modifier.align(Alignment.TopStart).padding(8.dp))
            if (game) GameScreen(remote, link, onExit = { remote.game(false) })
            else Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Floating(gameLabel(false)) { remote.game(true) }
                Floating(soundLabel(remote.sound)) { remote.sound(!remote.sound) }
                Floating(if (keys) "⌨✕" else "⌨") { keys = !keys }
                Floating("✕", onExit)
            }
        }
        if (keys && !game) ScreenKeys(remote, link, onFull = null)
    }
}

/**
 * The PC's screen, live (WuLink only: KDE Connect does not show it): asks
 * for it while shown, says so when it does not come.
 * With [touch], touch it as the PC's screen: a touch clicks there, two quick
 * touches double-click, three right-click, a finger that slides drags (the
 * button held). Held still then slid, it holds the button and moves the
 * pointer by how far it slides. Two fingers: pinch to zoom, slide to move
 * the view when zoomed, or to scroll the page when not. Without [touch]
 * (game mode), the gamepad over it takes the fingers.
 * [fill]: the picture covers the whole place (its edges cut) instead of fitting.
 */
@Composable
fun LiveScreen(remote: Remote, link: Remote.Link, touch: Boolean, fill: Boolean) {
    val context = LocalContext.current
    val metrics = context.resources.displayMetrics
    val maxWidth = remember { maxOf(metrics.widthPixels, metrics.heightPixels).coerceIn(960, 1920) }
    DisposableEffect(link) {
        remote.watchScreen(link, maxWidth)
        onDispose { remote.stopScreen(link) }
    }
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(link.screen) {
        late = false
        if (link.screen == null) {
            // Asked again once: when the screen turns (plein écran), the PC may still be closing the last picture.
            delay(2500)
            if (link.screen == null) remote.watchScreen(link, maxWidth)
            delay(3500)
            if (link.screen == null) late = true
        }
    }
    val offer = link.screen
    Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds(), contentAlignment = Alignment.Center) {
        when {
            offer != null -> Video(remote, link, offer, touch, fill)
            late -> Text(
                "Le PC ne montre pas son écran.\n\nVérifie que WuLink est ouvert et allumé sur le PC. KDE Connect n'est pas utile pour l'écran : il vaut mieux qu'il soit fermé.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp),
            )
            else -> Text("Connexion à l'écran…", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
        }
    }
}

/**
 * Plein écran: the phone on its side (either way), Android's bars hidden (a
 * swipe from the edge shows them a moment), the picture under the camera's
 * notch too, the screen kept on. All put back on leaving.
 */
@Composable
private fun Immersive(onExit: () -> Unit) {
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.activity.compose.BackHandler(onBack = onExit)
    DisposableEffect(Unit) {
        val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
        val window = activity?.window
        activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val bars = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val notch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) window?.attributes?.layoutInDisplayCutoutMode else null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) window?.let { w ->
            w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        }
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            // Turning the phone rebuilds the screen: stay as we are then.
            if (activity?.isChangingConfigurations != true) {
                bars?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && notch != null) window?.let { w ->
                    w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = notch }
                }
                // Not « as it was before »: after the turn, that would be the landscape itself.
                activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
}

/** 🎮 on the bar: into game mode, or out of it. */
fun gameLabel(on: Boolean) = if (on) "🎮✕" else "🎮"

@Composable
fun Floating(text: String, onClick: () -> Unit) {
    Box(
        Modifier.height(40.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
}

@Composable
private fun Video(remote: Remote, link: Remote.Link, offer: Kde.ScreenOffer, touch: Boolean, fill: Boolean) {
    val scope = rememberCoroutineScope()
    var problem by remember(offer) { mutableStateOf<String?>(null) }
    var scale by remember(offer) { mutableFloatStateOf(1f) }
    var pan by remember(offer) { mutableStateOf(Offset.Zero) }
    var job by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(offer) { onDispose { job?.cancel() } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cw = constraints.maxWidth.toFloat()
        val ch = constraints.maxHeight.toFloat()
        val ratio = offer.width.toFloat() / offer.height
        // Where the video lies when not zoomed: centred, as large as fits (or, to [fill], as small as covers).
        val bw = if ((cw / ch > ratio) != fill) ch * ratio else cw
        val bh = bw / ratio
        val bx = (cw - bw) / 2
        val by = (ch - bh) / 2
        val centre = Offset(cw / 2, ch / 2)
        /** A finger's place → the place on the PC's screen (0 to 1), or null outside. */
        fun place(p: Offset): Offset? {
            val q = centre + (p - centre - pan) / scale
            val x = (q.x - bx) / bw
            val y = (q.y - by) / bh
            return if (x in 0f..1f && y in 0f..1f) Offset(x, y) else null
        }
        fun send(p: Offset, action: String) = place(p)?.let { remote.pointer(link, it.x, it.y, action) }
        /** The same, kept on the image's edge (to let go of a drag that ended outside). */
        fun edge(p: Offset): Offset {
            val q = centre + (p - centre - pan) / scale
            return Offset(((q.x - bx) / bw).coerceIn(0f, 1f), ((q.y - by) / bh).coerceIn(0f, 1f))
        }

        Box(
            // In game mode the gamepad takes the touches: none of these gestures.
            Modifier.fillMaxSize()
                .then(if (!touch) Modifier else Modifier.pointerInput(offer, cw, ch, fill) {
                    awaitEachGesture {
                        var taps = 0 // quick taps made, waiting to see if more come
                        var tapAt = Offset.Zero
                        var upAt = 0L
                        var down = awaitFirstDown(requireUnconsumed = false)
                        fun flush() { if (taps > 0) { send(tapAt, Taps.action(taps)); taps = 0 } }
                        while (true) {
                            val touch = down
                            // A touch too late or too far from the last tap is a new count: the old one goes now.
                            if (taps > 0 && !Taps.joins(taps, touch.uptimeMillis - upAt, (touch.position - tapAt).getDistance(), viewConfiguration.touchSlop)) flush()
                            val origin = touch.position
                            var mode = 0 // 0: touch, 1: drag, 2: two fingers
                            val decided = withTimeoutOrNull(450) {
                                while (true) {
                                    val e = awaitPointerEvent()
                                    if (e.changes.count { it.pressed } >= 2) { mode = 2; break }
                                    val c = e.changes.firstOrNull { it.id == touch.id } ?: break
                                    if (!c.pressed) { upAt = c.uptimeMillis; break }
                                    if ((c.position - origin).getDistance() > viewConfiguration.touchSlop) { mode = 1; break }
                                }
                                true
                            }
                            if (decided != null && mode == 0) {
                                // A tap: one clicks, two double-click, three right-click; wait a moment for the next one.
                                if (taps == 0) tapAt = origin
                                taps++
                                if (Taps.final(taps)) { flush(); return@awaitEachGesture }
                                val next = withTimeoutOrNull(Taps.WINDOW) { awaitFirstDown(requireUnconsumed = false) }
                                if (next == null) { flush(); return@awaitEachGesture }
                                down = next
                                continue
                            }
                            flush()
                            when {
                                decided == null -> {
                                    // Held still: the left button goes down and the finger now moves the pointer by
                                    // how far it slides (not to a place), so a game that holds the mouse follows too.
                                    val e0 = edge(origin)
                                    remote.pointer(link, e0.x, e0.y, "move")
                                    remote.hold(link, true)
                                    try {
                                        val k = offer.width / (bw * scale)
                                        var rest = Offset.Zero
                                        while (true) {
                                            val e = awaitPointerEvent()
                                            val c = e.changes.firstOrNull { it.id == touch.id } ?: break
                                            if (c.positionChanged()) {
                                                val d = (c.position - c.previousPosition) * k + rest
                                                val ix = d.x.roundToInt()
                                                val iy = d.y.roundToInt()
                                                // What was rounded away is kept for the next move.
                                                rest = Offset(d.x - ix, d.y - iy)
                                                if (ix != 0 || iy != 0) remote.move(link, ix.toFloat(), iy.toFloat())
                                                c.consume()
                                            }
                                            if (!c.pressed) break
                                        }
                                    } finally {
                                        remote.hold(link, false)
                                    }
                                }
                                mode == 1 -> {
                                    send(origin, "down")
                                    var last = origin
                                    while (true) {
                                        val e = awaitPointerEvent()
                                        val c = e.changes.firstOrNull { it.id == touch.id } ?: break
                                        if (c.positionChanged()) { last = c.position; send(last, "move"); c.consume() }
                                        if (!c.pressed) break
                                    }
                                    // Lifted outside the image: let go at its edge.
                                    edge(last).let { remote.pointer(link, it.x, it.y, "up") }
                                }
                                else -> {
                                    var zoomed = false
                                    var scroll = 0f
                                    while (true) {
                                        val e = awaitPointerEvent()
                                        if (e.changes.none { it.pressed }) break
                                        val z = e.calculateZoom()
                                        val p = e.calculatePan()
                                        if (z != 1f && (zoomed || kotlin.math.abs(z - 1f) > 0.02f)) zoomed = true
                                        if (zoomed || scale > 1.01f) {
                                            scale = (scale * z).coerceIn(1f, 6f)
                                            val limit = Offset(cw * (scale - 1) / 2, ch * (scale - 1) / 2)
                                            pan = Offset((pan.x + p.x).coerceIn(-limit.x, limit.x), (pan.y + p.y).coerceIn(-limit.y, limit.y))
                                        } else {
                                            // Not zoomed: two fingers scroll the page (as on a touchpad).
                                            scroll += p.y
                                            val steps = (scroll / 24f).toInt()
                                            // Fingers down: the page goes up (as on a touchscreen).
                                            if (steps != 0) { remote.scroll(link, -steps.toFloat()); scroll -= steps * 24f }
                                        }
                                        e.changes.forEach { it.consume() }
                                    }
                                }
                            }
                            return@awaitEachGesture
                        }
                    }
                }),
        ) {
            Box(Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = pan.x; translationY = pan.y }, contentAlignment = Alignment.Center) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            keepScreenOn = true
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    job?.cancel()
                                    job = scope.launch(Dispatchers.IO) {
                                        problem = play(remote, link, offer, Surface(st))
                                    }
                                }
                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { job?.cancel(); return true }
                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                            }
                        }
                    },
                    modifier = with(LocalDensity.current) { Modifier.requiredSize(bw.toDp(), bh.toDp()) },
                )
            }
            problem?.let {
                Text(it, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(16.dp))
            }
        }
    }
}

/**
 * Reads WuLink's frames (4 bytes of length, then one H.264 frame) and
 * shows them through Android's video decoder, as they come (no waiting).
 * Returns why it stopped (null: asked to stop).
 */
private suspend fun play(remote: Remote, link: Remote.Link, offer: Kde.ScreenOffer, surface: Surface): String? {
    var codec: MediaCodec? = null
    val socket = try { remote.openScreen(link, offer) } catch (e: Exception) {
        if (e is CancellationException) throw e
        return "L'écran ne vient pas (${e.message ?: "réseau"})"
    }
    try {
        val input = DataInputStream(socket.inputStream.buffered(1 shl 16))
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, offer.width, offer.height)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec = c
        c.configure(format, surface, null, 0)
        c.start()
        // A whole picture to begin with (a PC that does not know this asks nothing more).
        remote.keyframe(link)
        var errors = 0
        val info = MediaCodec.BufferInfo()
        var frame = ByteArray(1 shl 18)
        kotlinx.coroutines.currentCoroutineContext().let { ctx ->
            while (ctx.isActive) {
                val n = input.readInt()
                if (n <= 0 || n > 16_000_000) return "Image illisible"
                if (n > frame.size) frame = ByteArray(n)
                input.readFully(frame, 0, n)
                try {
                    var slot = -1
                    while (slot < 0 && ctx.isActive) {
                        slot = c.dequeueInputBuffer(10_000)
                        drain(c, info)
                    }
                    if (slot < 0) break
                    c.getInputBuffer(slot)!!.apply { clear(); put(frame, 0, n) }
                    c.queueInputBuffer(slot, 0, n, System.nanoTime() / 1000, 0)
                    drain(c, info)
                    errors = 0
                } catch (e: MediaCodec.CodecException) {
                    // The decoder tripped: start it clean and ask for a whole picture; give up if it keeps failing.
                    if (++errors > 5) throw e
                    c.flush()
                    c.start()
                    remote.keyframe(link)
                }
            }
        }
        return null
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        return "L'écran s'est arrêté (${e.message ?: "réseau"})"
    } finally {
        runCatching { socket.close() }
        remote.screenClosed(socket)
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        surface.release()
    }
}

/** Shows every image ready, at once. */
private fun drain(c: MediaCodec, info: MediaCodec.BufferInfo) {
    while (true) {
        val out = c.dequeueOutputBuffer(info, 0)
        if (out >= 0) c.releaseOutputBuffer(out, true)
        else if (out == MediaCodec.INFO_TRY_AGAIN_LATER) return
    }
}

/**
 * Under the screen: the keys most needed, and « Clavier » that unfolds a text
 * field here (the picture shrinks above it, it is not covered). The bar folds
 * to a small handle to give the picture all the room.
 */
@Composable
private fun ScreenKeys(remote: Remote, link: Remote.Link, onFull: (() -> Unit)?) {
    var open by remember { mutableStateOf(true) }
    var typing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    fun send() { if (text.isNotEmpty()) { remote.type(link, text); text = "" } }
    LaunchedEffect(typing) { if (typing) runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 10.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { open = !open },
            contentAlignment = Alignment.Center,
        ) { Text(if (open) "⌄" else "⌃  touches", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp) }
        if (open) {
            if (typing) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    text, { text = it }, modifier = Modifier.weight(1f).focusRequester(focus), singleLine = true, placeholder = { Text("Écrire sur le PC") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                )
                Key("Envoyer", Modifier.width(96.dp)) { send() }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Key(gameLabel(false), Modifier.width(68.dp)) { remote.game(true) }
                Key("Clic droit", Modifier.width(92.dp)) { remote.click(link, "rightclick") }
                Key("Échap", Modifier.width(72.dp)) { remote.key(link, Kde.Key.ESCAPE) }
                Key("Ctrl+C", Modifier.width(76.dp)) { remote.combo(link, text = "c", ctrl = true) }
                Key("Ctrl+V", Modifier.width(76.dp)) { remote.combo(link, text = "v", ctrl = true) }
                Key("Ctrl+Z", Modifier.width(76.dp)) { remote.combo(link, text = "z", ctrl = true) }
                Key("Tab", Modifier.width(60.dp)) { remote.key(link, Kde.Key.TAB) }
                if (typing) {
                    Key("Entrée", Modifier.width(76.dp)) { remote.key(link, Kde.Key.ENTER) }
                    Key("⌫", Modifier.width(60.dp)) { remote.key(link, Kde.Key.BACKSPACE) }
                }
                Key(if (typing) "Clavier ✕" else "Clavier", Modifier.width(96.dp)) { typing = !typing }
                Key(soundLabel(remote.sound), Modifier.width(60.dp)) { remote.sound(!remote.sound) }
                if (onFull != null) Key("⛶", Modifier.width(60.dp)) { onFull() }
            }
        }
    }
}

@Composable
private fun Key(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(Wu.elev2).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1) }
}
