package app.wuos.ui

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream

/**
 * The PC's screen, live (WuLink only: KDE Connect does not show it).
 * Touch it as the PC's screen: a touch clicks there, two quick touches
 * double-click, a held touch is the right click, a finger that slides
 * drags (the button held). Two fingers: pinch to zoom, slide to move the
 * view when zoomed, or to scroll the page when not.
 */
@Composable
fun RemoteScreenView(remote: Remote, link: Remote.Link, full: Boolean = false, onFull: (Boolean) -> Unit = {}) {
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
    if (full) FullScreen(onExit = { onFull(false) })
    var keys by remember { mutableStateOf(!full) }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) {
            when {
                offer != null -> Video(remote, link, offer)
                late -> Text(
                    "Le PC ne montre pas son écran.\n\nVérifie que WuLink est ouvert et allumé sur le PC. KDE Connect n'est pas utile pour l'écran : il vaut mieux qu'il soit fermé.",
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp),
                )
                else -> Text("Connexion à l'écran…", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
            }
            // Full screen: two small buttons on the picture, the keys only when asked.
            if (full) Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Floating(if (keys) "⌨✕" else "⌨") { keys = !keys }
                Floating("✕") { onFull(false) }
            }
        }
        if (keys) ScreenKeys(remote, link, if (full) null else ({ onFull(true) }))
    }
}

/** Plein écran: the phone on its side, Android's bars hidden (a swipe from the edge shows them a moment). */
@Composable
private fun FullScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.activity.compose.BackHandler(onBack = onExit)
    DisposableEffect(Unit) {
        val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
        activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val bars = activity?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose {
            // Turning the phone rebuilds the screen: stay as we are then.
            if (activity?.isChangingConfigurations != true) {
                bars?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                // Not « as it was before »: after the turn, that would be the landscape itself.
                activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
}

@Composable
private fun Floating(text: String, onClick: () -> Unit) {
    Box(
        Modifier.height(40.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
}

@Composable
private fun Video(remote: Remote, link: Remote.Link, offer: Kde.ScreenOffer) {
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
        // Where the video lies when not zoomed: centred, as large as fits.
        val bw = if (cw / ch > ratio) ch * ratio else cw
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
            Modifier.fillMaxSize()
                .pointerInput(offer) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val origin = down.position
                        var mode = 0 // 0: touch, 1: drag, 2: two fingers
                        val decided = withTimeoutOrNull(450) {
                            while (true) {
                                val e = awaitPointerEvent()
                                if (e.changes.count { it.pressed } >= 2) { mode = 2; break }
                                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                if ((c.position - origin).getDistance() > viewConfiguration.touchSlop) { mode = 1; break }
                            }
                            true
                        }
                        when {
                            decided == null -> {
                                send(origin, "rightclick")
                                do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
                            }
                            mode == 0 -> send(origin, "click")
                            mode == 1 -> {
                                send(origin, "down")
                                var last = origin
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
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
                    }
                },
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
                    modifier = Modifier.aspectRatio(ratio),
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
        val info = MediaCodec.BufferInfo()
        var frame = ByteArray(1 shl 18)
        kotlinx.coroutines.currentCoroutineContext().let { ctx ->
            while (ctx.isActive) {
                val n = input.readInt()
                if (n <= 0 || n > 16_000_000) return "Image illisible"
                if (n > frame.size) frame = ByteArray(n)
                input.readFully(frame, 0, n)
                var slot = -1
                while (slot < 0 && ctx.isActive) {
                    slot = c.dequeueInputBuffer(10_000)
                    drain(c, info)
                }
                if (slot < 0) break
                c.getInputBuffer(slot)!!.apply { clear(); put(frame, 0, n) }
                c.queueInputBuffer(slot, 0, n, System.nanoTime() / 1000, 0)
                drain(c, info)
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

/** Under the screen: typing, and the keys most needed. */
@Composable
private fun ScreenKeys(remote: Remote, link: Remote.Link, onFull: (() -> Unit)?) {
    var typing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    fun send() { if (text.isNotEmpty()) { remote.type(link, text); text = "" } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (typing) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                text, { text = it }, modifier = Modifier.weight(1f), singleLine = true, placeholder = { Text("Écrire sur le PC") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
            )
            Key("Envoyer", Modifier.width(96.dp)) { send() }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Key(if (typing) "✕" else "⌨", Modifier.weight(1f)) { typing = !typing }
            Key("Entrée", Modifier.weight(1.4f)) { remote.key(link, Kde.Key.ENTER) }
            Key("⌫", Modifier.weight(1f)) { remote.key(link, Kde.Key.BACKSPACE) }
            Key("Échap", Modifier.weight(1.3f)) { remote.key(link, Kde.Key.ESCAPE) }
            Key("Tab", Modifier.weight(1f)) { remote.key(link, Kde.Key.TAB) }
            if (onFull != null) Key("⛶", Modifier.weight(1f)) { onFull() }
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
