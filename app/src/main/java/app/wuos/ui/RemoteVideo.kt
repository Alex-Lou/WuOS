package app.wuos.ui

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.wuos.remote.Kde
import app.wuos.remote.Remote
import app.wuos.remote.Taps
import app.wuos.remote.Trackpad
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.DataInputStream

/**
 * The PC's screen in the « Écran » tab, the phone upright: the picture (see
 * [LiveScreen]) and, under it, the keys most needed. ⛶ and 🎮 go full screen
 * ([RemoteFullScreen]); the phone on its side does too, by itself.
 */
@Composable
fun RemoteScreenView(remote: Remote, link: Remote.Link, onFull: () -> Unit) {
    val ask = remember { KeyboardAsk() }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LiveScreen(remote, link, touch = true, fill = false)
            if (remote.sound) RemoteSound(remote, link, Modifier.align(Alignment.TopStart).padding(8.dp))
            PcKeyboard(remote, link, ask)
        }
        ScreenKeys(remote, link, ask, onFull)
    }
}

/**
 * The PC's screen, live (WuLink only: KDE Connect does not show it): asks
 * for it while shown, says so when it does not come.
 * With [touch], the picture is a laptop's trackpad (see [trackpad]): the
 * cursor kept on the phone moves by how far a finger slides, taps click
 * where it is; two fingers zoom, move the zoomed picture or scroll. Without
 * [touch] (game mode), the gamepad over it takes the fingers.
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
            // Asked again once: when the screen turns, the PC may still be closing the last picture.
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
    val view = remember(offer) { mutableStateOf(Trackpad.View()) }
    var job by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(offer) { onDispose { job?.cancel() } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cw = constraints.maxWidth.toFloat()
        val ch = constraints.maxHeight.toFloat()
        val ratio = offer.width.toFloat() / offer.height
        // Where the video lies when not zoomed: centred, as large as fits (or, to [fill], as small as covers).
        val bw = if ((cw / ch > ratio) != fill) ch * ratio else cw
        val bh = bw / ratio
        val box = Trackpad.Box((cw - bw) / 2, (ch - bh) / 2, bw, bh)
        val pad = rememberTouchPad(remote, link, view, box, cw, ch)

        Box(Modifier.fillMaxSize().then(if (touch) Modifier.trackpad(pad) else Modifier)) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val v = view.value
                    scaleX = v.zoom; scaleY = v.zoom; translationX = v.pan.x; translationY = v.pan.y
                },
                contentAlignment = Alignment.Center,
            ) {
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
            if (touch) CursorRing(link, box, view, cw, ch)
            problem?.let {
                Text(it, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(16.dp))
            }
        }
    }
}

/**
 * What the fingers do to the cursor and the picture ([TouchPad]): the cursor
 * kept on the phone, its new place sent to the PC (the newest only, every
 * [Trackpad.SEND_MS]); clicks where it is; the zoomed picture following it.
 */
@Composable
private fun rememberTouchPad(remote: Remote, link: Remote.Link, view: MutableState<Trackpad.View>, box: Trackpad.Box, w: Float, h: Float): State<TouchPad> {
    val haptic = LocalHapticFeedback.current
    val sends = remember(link) { Channel<Unit>(Channel.CONFLATED) }
    LaunchedEffect(link) {
        for (s in sends) {
            val c = link.cursor
            remote.pointerTo(link, c.x, c.y)
            delay(Trackpad.SEND_MS)
        }
    }
    val follow = rememberFollow(link, view, box, w, h)
    return rememberUpdatedState(object : TouchPad {
        override val zoomed get() = view.value.zoom > 1.01f
        override fun move(dx: Float, dy: Float, ms: Long) {
            link.cursor = Trackpad.move(link.cursor, dx, dy, ms, box.w, box.h, view.value.zoom, remote.gain)
            sends.trySend(Unit)
            follow.nudge()
        }
        override fun taps(count: Int) = at(Taps.action(count))
        override fun hold(down: Boolean) {
            if (down) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            at(if (down) "down" else "up")
        }
        override fun rightClick() = at("rightclick")
        override fun resetZoom() { follow.stop(); view.value = Trackpad.View() }
        override fun pinch(zoom: Float, centre: Offset, pan: Offset) {
            follow.stop()
            val zoomed = Trackpad.zoomAround(view.value, zoom, Trackpad.Pt(centre.x, centre.y), w, h)
            view.value = Trackpad.panBy(zoomed, Trackpad.Pt(pan.x, pan.y), w, h)
        }
        override fun scroll(dy: Float) { remote.scroll(link, dy) }
        private fun at(action: String) { val c = link.cursor; remote.pointer(link, c.x, c.y, action) }
    })
}

/** The zoomed picture following the cursor: [nudge] after it moved; [stop] when the fingers move the picture. */
private class Follow {
    @Volatile var on = false
    val nudges = Channel<Unit>(Channel.CONFLATED)
    fun nudge() { on = true; nudges.trySend(Unit) }
    fun stop() { on = false }
}

/**
 * Near the edges of what is seen (zoomed), the picture slides, frame by
 * frame, to keep the cursor in sight: one can keep sliding and the view
 * goes along. Also when the place shrinks (the keyboard comes up).
 */
@Composable
private fun rememberFollow(link: Remote.Link, view: MutableState<Trackpad.View>, box: Trackpad.Box, w: Float, h: Float): Follow {
    val follow = remember { Follow() }
    val target by rememberUpdatedState {
        val v = view.value
        Trackpad.followPan(Trackpad.toScreen(link.cursor, box, v, w, h), v, w, h)
    }
    LaunchedEffect(follow) {
        for (n in follow.nudges) {
            var frames = 0
            while (follow.on && frames++ < 90) {
                withFrameMillis { }
                val v = view.value
                val to = target()
                if (to == v.pan) break
                view.value = v.copy(pan = Trackpad.ease(v.pan, to))
            }
        }
    }
    LaunchedEffect(w, h) { follow.nudge() }
    return follow
}

/** A small ring where the phone keeps the cursor: seen at once, before the PC's picture shows it. */
@Composable
private fun CursorRing(link: Remote.Link, box: Trackpad.Box, view: State<Trackpad.View>, w: Float, h: Float) {
    val density = LocalDensity.current
    val radius = with(density) { 9.dp.toPx() }
    val line = with(density) { 2.dp.toPx() }
    Canvas(Modifier.fillMaxSize()) {
        val p = Trackpad.toScreen(link.cursor, box, view.value, w, h)
        val c = Offset(p.x, p.y)
        drawCircle(Color.Black.copy(alpha = 0.35f), radius = radius + line, center = c, style = Stroke(line))
        drawCircle(Color.White.copy(alpha = 0.6f), radius = radius, center = c, style = Stroke(line))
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
 * Under the screen (phone upright): the keys most needed. « Clavier » brings
 * the phone's keyboard up, typing on the PC live (it also comes by itself
 * when a text field is focused on the PC). The bar folds to a small handle
 * to give the picture all the room.
 */
@Composable
private fun ScreenKeys(remote: Remote, link: Remote.Link, ask: KeyboardAsk, onFull: (() -> Unit)?) {
    var open by remember { mutableStateOf(true) }
    var speed by remember { mutableStateOf(false) }
    val typing = ask.forced || link.textFocus
    Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 10.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { open = !open },
            contentAlignment = Alignment.Center,
        ) { Text(if (open) "⌄" else "⌃  touches", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp) }
        if (open) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
            Key(if (ask.forced) "Clavier ✕" else "Clavier", Modifier.width(96.dp)) { if (ask.forced) ask.close() else ask.open() }
            Key(soundLabel(remote.sound), Modifier.width(60.dp)) { remote.sound(!remote.sound) }
            Key("Vitesse", Modifier.width(84.dp)) { speed = true }
            if (onFull != null) Key("⛶", Modifier.width(60.dp)) { onFull() }
        }
    }
    if (speed) GainDialog(remote) { speed = false }
}

@Composable
private fun Key(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(Wu.elev2).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1) }
}
