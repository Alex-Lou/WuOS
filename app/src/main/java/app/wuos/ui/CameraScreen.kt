package app.wuos.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.video.AudioConfig
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.wuos.OwnAppActivity
import app.wuos.apps.Installed
import app.wuos.apps.OwnApp
import app.wuos.camera.Code
import app.wuos.camera.Corners
import app.wuos.camera.Reader
import app.wuos.camera.Shots
import app.wuos.gallery.GalleryOpen
import app.wuos.gallery.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

private enum class Mode(val title: String) { PHOTO("Photo"), VIDEO("Vidéo"), SCAN("Scanner") }

/** The last photo or video taken here: its small picture leads to it in the Galerie. */
private class Last(val uri: Uri, val video: Boolean, val thumb: ImageBitmap?)

private fun granted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

/**
 * « Appareil photo », WuOS's own camera: photos, videos, and a scanner (QR codes
 * and barcodes, or a document straightened by its four corners). The camera is
 * tied to the window's life (CameraX's lifecycle): off as soon as the window
 * leaves the screen, and let go when it closes. The camera is asked for at
 * once; the microphone only when « Vidéo » is chosen.
 */
@Composable
fun CameraScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    // Before Android 10, writing into Pictures/Movies/Documents also needs the storage permission.
    val needed = if (Build.VERSION.SDK_INT < 29) arrayOf(Manifest.permission.CAMERA, Manifest.permission.WRITE_EXTERNAL_STORAGE) else arrayOf(Manifest.permission.CAMERA)
    var allowed by remember { mutableStateOf(granted(context, Manifest.permission.CAMERA)) }
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = granted(context, Manifest.permission.CAMERA)
        refused = !allowed
    }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(needed) }
    // Back from Android's settings (the camera allowed there): seen at once.
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) allowed = granted(context, Manifest.permission.CAMERA) }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }

    if (!allowed) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Header("Appareil photo", onBack)
            if (refused) Ask("L'appareil photo n'a pas accès à la caméra. Autorise « Caméra » dans les réglages d'Android pour prendre des photos.",
                "Ouvrir les réglages") { Installed.details(context, context.packageName) }
            else Ask("L'appareil photo a besoin de la caméra. Les photos restent sur le téléphone.", "Autoriser") { ask.launch(needed) }
        }
        return
    }
    Camera(onBack)
}

@SuppressLint("MissingPermission") // the microphone: checked just before each recording
@Composable
private fun Camera(onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val main = remember { ContextCompat.getMainExecutor(context) }
    // The scanner's own thread (ZXing never runs on the screen's), gone with the screen.
    val worker = remember { Executors.newSingleThreadExecutor() }
    val controller = remember {
        LifecycleCameraController(context).apply {
            // The scanner reads small frames (about 640×480): plenty for a code, light on the phone.
            imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
        }
    }
    // On while the window is on screen, off when it leaves (CameraX follows its lifecycle), let go when it closes.
    DisposableEffect(owner) {
        runCatching { controller.bindToLifecycle(owner) }
        onDispose {
            runCatching { controller.clearImageAnalysisAnalyzer(); controller.unbind() }
            worker.shutdown()
        }
    }

    var mode by rememberSaveable { mutableStateOf(Mode.PHOTO) }
    var page by rememberSaveable { mutableStateOf(false) } // scanner: false codes, true a document
    var flash by rememberSaveable { mutableStateOf(ImageCapture.FLASH_MODE_OFF) }
    var front by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var flashed by remember { mutableStateOf(0) }
    var last by remember { mutableStateOf<Last?>(null) }
    var found by remember { mutableStateOf<Code?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var recorded by remember { mutableLongStateOf(0L) }
    var paper by remember { mutableStateOf<Bitmap?>(null) }
    var saved by remember { mutableStateOf<Shots.Saved?>(null) }
    val scanning = mode == Mode.SCAN && !page

    // The microphone: asked only on entering « Vidéo » (refused: the videos are silent).
    var micAsked by rememberSaveable { mutableStateOf(false) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toast(context, "Sans le micro, les vidéos seront muettes")
    }
    LaunchedEffect(mode) {
        if (mode == Mode.VIDEO && !micAsked && !granted(context, Manifest.permission.RECORD_AUDIO)) { micAsked = true; askMic.launch(Manifest.permission.RECORD_AUDIO) }
    }

    // One use at a time (some phones can't do photo, video and analysis together): the scanner's
    // analysis is only bound while it reads codes and nothing is shown, and unbound as soon as it is left.
    LaunchedEffect(mode, page, found == null) {
        runCatching {
            controller.clearImageAnalysisAnalyzer()
            controller.setEnabledUseCases(when {
                mode == Mode.VIDEO -> CameraController.VIDEO_CAPTURE
                scanning -> CameraController.IMAGE_ANALYSIS
                else -> CameraController.IMAGE_CAPTURE
            })
            if (scanning && found == null) controller.setImageAnalysisAnalyzer(worker, Reader({ text ->
                main.execute { if (found == null && mode == Mode.SCAN && !page) found = Code.of(text) }
            }))
        }
    }
    LaunchedEffect(flash) { runCatching { controller.imageCaptureFlashMode = flash } }
    LaunchedEffect(front) {
        val want = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        runCatching { controller.cameraSelector = want }.onFailure { front = false }
    }
    // Left while filming (window closed): the video is ended and kept.
    DisposableEffect(Unit) { onDispose { recording?.stop() } }

    fun keep(uri: Uri, video: Boolean) {
        scope.launch {
            val thumb = withContext(Dispatchers.IO) { Shots.thumb(context, uri) }
            last = Last(uri, video, thumb?.asImageBitmap())
        }
    }

    fun photo() {
        if (busy) return
        busy = true
        val opts = ImageCapture.OutputFileOptions.Builder(context.contentResolver, Media.images,
            Shots.values(Shots.name("WuOS_", "jpg"), "image/jpeg", Shots.PHOTOS)).build()
        runCatching {
            controller.takePicture(opts, main, object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(out: ImageCapture.OutputFileResults) { busy = false; flashed++; out.savedUri?.let { keep(it, false) } }
                override fun onError(e: ImageCaptureException) { busy = false; toast(context, "Photo non enregistrée") }
            })
        }.onFailure { busy = false; toast(context, "La caméra n'est pas prête") }
    }

    fun document() {
        if (busy) return
        busy = true
        val file = File(context.cacheDir, "scan.jpg")
        runCatching {
            controller.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), main, object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(out: ImageCapture.OutputFileResults) {
                    flashed++
                    scope.launch {
                        val read = withContext(Dispatchers.IO) { Shots.readUpright(file).also { file.delete() } }
                        busy = false
                        if (read == null) toast(context, "Photo illisible, réessaie") else paper = read
                    }
                }
                override fun onError(e: ImageCaptureException) { busy = false; toast(context, "Photo non prise") }
            })
        }.onFailure { busy = false; toast(context, "La caméra n'est pas prête") }
    }

    fun video() {
        recording?.let { it.stop(); return }
        val opts = MediaStoreOutputOptions.Builder(context.contentResolver, Media.videos)
            .setContentValues(Shots.values(Shots.name("WuOS_", "mp4"), "video/mp4", Shots.MOVIES)).build()
        val sound = if (granted(context, Manifest.permission.RECORD_AUDIO)) AudioConfig.create(true) else AudioConfig.AUDIO_DISABLED
        recorded = 0
        recording = runCatching {
            controller.startRecording(opts, sound, main) { e ->
                when (e) {
                    is VideoRecordEvent.Status -> recorded = e.recordingStats.recordedDurationNanos / 1_000_000
                    is VideoRecordEvent.Finalize -> {
                        recording = null
                        val uri = e.outputResults.outputUri
                        // Stopped by the window leaving the screen still leaves a good video.
                        if (uri != Uri.EMPTY && (!e.hasError() || e.error == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE)) keep(uri, true)
                        else toast(context, "Vidéo non enregistrée")
                    }
                }
            }
        }.onFailure { toast(context, "La caméra n'est pas prête") }.getOrNull()
    }

    BackHandler(found != null || paper != null) {
        // The photo is not recycled by hand: it may still be on screen for a frame; the GC frees it.
        if (paper != null) paper = null else found = null
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { PreviewView(it).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; this.controller = controller } },
            modifier = Modifier.fillMaxSize(),
        )
        // A short white blink: the photo is taken.
        if (flashed > 0) {
            var on by remember(flashed) { mutableStateOf(true) }
            LaunchedEffect(flashed) { delay(90); on = false }
            if (on) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.6f)))
        }

        // ------------------------------------------------ top
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).clickable(onClickLabel = "Retour", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            if (recording != null) {
                val s = recorded / 1000
                Chip("● %d:%02d".format(s / 60, s % 60), Color(0xFFE53935)) {}
            }
            Spacer(Modifier.weight(1f))
            if (mode != Mode.VIDEO && !scanning) {
                val label = when (flash) { ImageCapture.FLASH_MODE_AUTO -> "Flash auto"; ImageCapture.FLASH_MODE_ON -> "Flash oui"; else -> "Flash non" }
                Chip(label, if (flash == ImageCapture.FLASH_MODE_OFF) Color.Black.copy(alpha = 0.35f) else Wu.teal) {
                    flash = when (flash) { ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO; ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON; else -> ImageCapture.FLASH_MODE_OFF }
                }
            }
        }

        // ------------------------------------------------ bottom
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).navigationBarsPadding().padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (mode == Mode.SCAN) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("QR / code-barres", if (!page) Wu.teal else Color.Black.copy(alpha = 0.35f)) { page = false }
                Chip("Document", if (page) Wu.teal else Color.Black.copy(alpha = 0.35f)) { page = true; found = null }
            }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Mode.entries.forEach { m ->
                    val on = m == mode
                    Text(m.title, color = if (on) Wu.onTeal else Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Color.Transparent)
                            .clickable(enabled = recording == null) { mode = m; found = null }.padding(horizontal = 16.dp, vertical = 8.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, start = 28.dp, end = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                // The last shot: opens in the Galerie.
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.12f))
                    .clickable(enabled = last != null) {
                        val l = last ?: return@clickable
                        runCatching { GalleryOpen.pending = GalleryOpen.Target(ContentUris.parseId(l.uri), l.video) }
                        OwnAppActivity.open(context, OwnApp.GALLERY)
                    }) {
                    last?.thumb?.let { Image(it, contentDescription = "Dernière prise", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
                Spacer(Modifier.weight(1f))
                if (!scanning) Shutter(video = mode == Mode.VIDEO, recording = recording != null, busy = busy) {
                    when {
                        mode == Mode.VIDEO -> video()
                        mode == Mode.SCAN -> document()
                        else -> photo()
                    }
                } else Text("Vise un code", color = Color.White, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.padding(vertical = 26.dp))
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))
                    .clickable(enabled = recording == null, onClickLabel = "Changer de caméra") { front = !front }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = Color.White)
                }
            }
        }

        found?.let { code -> Found(code, onAgain = { found = null }) }
        paper?.let { photo ->
            PageCorners(photo,
                onAgain = { paper = null },
                onSave = save@{ corners ->
                    if (busy) return@save
                    busy = true
                    scope.launch {
                        val done = withContext(Dispatchers.Default) {
                            runCatching { Shots.straighten(photo, corners) }.getOrNull()?.let { flat ->
                                withContext(Dispatchers.IO) { Shots.saveScan(context, flat) }.also { flat.recycle() }
                            }
                        }
                        busy = false
                        if (done == null) toast(context, "Scan non enregistré")
                        else { paper = null; saved = done }
                    }
                })
        }
        saved?.let { s ->
            val foldUp = remember(s) { Shots.inFoldUp(context, s) }
            AlertDialog(onDismissRequest = { saved = null }, containerColor = Wu.elev1,
                title = { Text("Scan enregistré", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
                text = { Text("Dans Documents › WuOS Scans.", color = Wu.text2, fontFamily = Fonts.body) },
                confirmButton = {
                    if (foldUp != null) TextButton({ saved = null; Installed.start(context, foldUp) }) { Text("Ouvrir dans Fold-Up", color = Wu.teal) }
                    else TextButton({ saved = null }) { Text("OK", color = Wu.teal) }
                },
                dismissButton = { if (foldUp != null) TextButton({ saved = null }) { Text("Fermer", color = Wu.text2) } })
        }
    }
}

@Composable
private fun Chip(text: String, bg: Color, onClick: () -> Unit) {
    Text(text, color = if (bg == Wu.teal) Wu.onTeal else Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp))
}

/** The big round button: white for a photo, red for a video (a square while filming). */
@Composable
private fun Shutter(video: Boolean, recording: Boolean, busy: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(76.dp).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape)
        .clickable(enabled = !busy || recording, onClickLabel = if (video) (if (recording) "Arrêter" else "Filmer") else "Prendre la photo", onClick = onClick),
        contentAlignment = Alignment.Center) {
        when {
            recording -> Box(Modifier.size(26.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFE53935)))
            else -> Box(Modifier.fillMaxSize().clip(CircleShape).background(when { video -> Color(0xFFE53935); busy -> Color.White.copy(alpha = 0.5f); else -> Color.White }))
        }
    }
}

/** What a code holds, and what can be done with it. */
@Composable
private fun Found(code: Code, onAgain: () -> Unit) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable(onClick = onAgain), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(24.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Wu.elev1).clickable(enabled = false) {}.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val (title, body) = when (code) {
                is Code.Url -> "Lien" to code.url
                is Code.Wifi -> "Réseau Wi-Fi" to code.ssid + if (code.security == Code.Security.OPEN) " (ouvert)" else ""
                is Code.Text -> "Texte" to code.text
            }
            Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(body, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, maxLines = 8, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Pill("Scanner encore", false, onAgain)
                when (code) {
                    is Code.Url -> {
                        Pill("Copier", false) { Shots.copy(context, code.url); toast(context, "Lien copié") }
                        Pill("Ouvrir", true) { if (!Shots.openUrl(context, code.url)) toast(context, "Aucun navigateur pour l'ouvrir") }
                    }
                    is Code.Wifi -> Pill("Se connecter", true) { Shots.joinWifi(context, code)?.let { toast(context, it) } }
                    is Code.Text -> Pill("Copier", true) { Shots.copy(context, code.text); toast(context, "Copié") }
                }
            }
        }
    }
}

@Composable
private fun Pill(text: String, main: Boolean, onClick: () -> Unit) {
    Text(text, color = if (main) Wu.onTeal else Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, textAlign = TextAlign.Center,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (main) Wu.teal else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp))
}

/**
 * The document's photo with its four corners to drag onto the page's own
 * (they start a little inside the photo); « Enregistrer » straightens it.
 */
@Composable
private fun PageCorners(photo: Bitmap, onAgain: () -> Unit, onSave: (FloatArray) -> Unit) {
    val image = remember(photo) { photo.asImageBitmap() }
    val bw = photo.width.toFloat(); val bh = photo.height.toFloat()
    var corners by remember(photo) { mutableStateOf(Corners.start(bw, bh)) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val reach = with(LocalDensity.current) { 48.dp.toPx() }
    val accent = Wu.teal
    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        Text("Place les coins sur ceux de la page", color = Color.White, fontFamily = Fonts.body, fontSize = 15.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(14.dp))
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp).onSizeChanged { box = it }) {
            Image(image, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            // The picture as Fit draws it: scaled to fit, centred.
            val scale = if (box.width == 0) 1f else minOf(box.width / bw, box.height / bh)
            val ox = (box.width - bw * scale) / 2f; val oy = (box.height - bh * scale) / 2f
            var held by remember { mutableStateOf(-1) }
            Canvas(Modifier.fillMaxSize().pointerInput(scale, ox, oy) {
                detectDragGestures(
                    onDragStart = { p -> held = Corners.nearest(corners, (p.x - ox) / scale, (p.y - oy) / scale, reach / scale) },
                    onDragEnd = { held = -1 }, onDragCancel = { held = -1 },
                ) { change, drag ->
                    if (held >= 0) {
                        change.consume()
                        corners = Corners.moved(corners, held, corners[2 * held] + drag.x / scale, corners[2 * held + 1] + drag.y / scale, bw, bh)
                    }
                }
            }) {
                fun at(i: Int) = Offset(ox + corners[2 * i] * scale, oy + corners[2 * i + 1] * scale)
                val edge = Path().apply { moveTo(at(0).x, at(0).y); for (i in 1..3) lineTo(at(i).x, at(i).y); close() }
                drawPath(edge, accent.copy(alpha = 0.18f))
                drawPath(edge, accent, style = Stroke(width = 2.dp.toPx()))
                for (i in 0..3) {
                    drawCircle(Color.White, radius = 13.dp.toPx(), center = at(i))
                    drawCircle(accent, radius = 9.dp.toPx(), center = at(i))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            Pill("Reprendre", false, onAgain)
            Pill("Enregistrer", true) { onSave(corners.copyOf()) }
        }
    }
}
