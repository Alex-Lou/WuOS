package app.wuos.ui.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.util.Size
import android.view.View
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ZoomState
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.video.AudioConfig
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.wuos.apps.Installed
import app.wuos.camera.CamSettings
import app.wuos.camera.Code
import app.wuos.camera.Colors
import app.wuos.camera.Countdown
import app.wuos.camera.Delay
import app.wuos.camera.Develop
import app.wuos.camera.Filters
import app.wuos.camera.PhoneModes
import app.wuos.camera.Reader
import app.wuos.camera.Shape
import app.wuos.camera.Shots
import app.wuos.gallery.Media
import app.wuos.ui.Fonts
import app.wuos.ui.Found
import app.wuos.ui.PageCorners
import app.wuos.ui.Wu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

internal fun granted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == android.content.pm.PackageManager.PERMISSION_GRANTED

internal fun toast(context: Context, text: String) {
    runCatching { Toast.makeText(context.applicationContext, text, Toast.LENGTH_SHORT).show() }
}

/** The live picture tinted by a filter's matrix (none: as it comes): the PreviewView's own layer, on the GPU. */
private fun PreviewView.tint(matrix: FloatArray?) {
    runCatching {
        if (matrix == null || Colors.isIdentity(matrix)) setLayerType(View.LAYER_TYPE_NONE, null)
        else setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) })
    }
}

/** One aspect ratio's selector, the same object each time (CameraX only rebinds when it changes). */
private fun ratioSelector(wide: Boolean, highest: Boolean): ResolutionSelector =
    ResolutionSelector.Builder()
        .setAspectRatioStrategy(if (wide) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .apply { if (highest) setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY) }
        .build()

/**
 * The viewfinder: photos (the phone's own modes too, when it offers them), videos,
 * and the scanner. The camera follows the window's life (CameraX's lifecycle): off
 * as soon as it leaves the screen, let go when this leaves. Everything that can
 * fail (a mode, a lens, a capture) says so in a word and the camera goes on.
 */
@SuppressLint("MissingPermission") // the microphone: checked just before each recording
@Composable
internal fun Viewfinder(onBack: () -> Unit, last: Last?, keep: (Uri, Boolean) -> Unit, onStudio: (Uri) -> Unit, onGallery: (Last) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val main = remember { ContextCompat.getMainExecutor(context) }
    val settings = remember { CamSettings(context) }
    // The scanner's own thread (ZXing never runs on the screen's), gone with the screen.
    val worker = remember { Executors.newSingleThreadExecutor() }
    val controller = remember {
        LifecycleCameraController(context).apply {
            // The scanner reads small frames (about 640×480): plenty for a code, light on the phone.
            imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            // Our own layer over the picture takes the touches (focus, exposure, zoom).
            isTapToFocusEnabled = false
            isPinchToZoomEnabled = false
        }
    }
    var view by remember { mutableStateOf<PreviewView?>(null) }
    // On while the window is on screen, off when it leaves (CameraX follows its lifecycle), let go when it closes.
    DisposableEffect(owner) {
        runCatching { controller.bindToLifecycle(owner) }.onFailure { toast(context, "La caméra ne répond pas") }
        onDispose {
            runCatching { controller.clearImageAnalysisAnalyzer(); controller.unbind() }
            worker.shutdown()
        }
    }

    var mode by rememberSaveable { mutableStateOf(Mode.PHOTO) }
    var page by rememberSaveable { mutableStateOf(false) } // scanner: false codes, true a document
    var flash by rememberSaveable { mutableIntStateOf(ImageCapture.FLASH_MODE_OFF) }
    var front by rememberSaveable { mutableStateOf(false) }
    var grid by remember { mutableStateOf(settings.grid) }
    var level by remember { mutableStateOf(settings.level) }
    var timer by remember { mutableStateOf(settings.delay) }
    var shape by remember { mutableStateOf(settings.shape) }
    var filterId by remember { mutableStateOf(settings.filter) }
    var strip by remember { mutableStateOf(settings.strip) }
    var settingsOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var flashed by remember { mutableIntStateOf(0) }
    var fresh by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Code?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var recorded by remember { mutableLongStateOf(0L) }
    var paper by remember { mutableStateOf<Bitmap?>(null) }
    var saved by remember { mutableStateOf<Shots.Saved?>(null) }
    var counting by remember { mutableStateOf<Int?>(null) }
    var countJob by remember { mutableStateOf<Job?>(null) }
    var zoom by remember { mutableStateOf<ZoomState?>(null) }
    var sample by remember { mutableStateOf<ImageBitmap?>(null) }
    val scanning = mode == Mode.SCAN && !page

    // The phone's own modes: asked once; any trouble and there are none (the camera goes on without).
    var phoneModes by remember { mutableStateOf(PhoneModes.NONE) }
    var modesAsked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { phoneModes = PhoneModes.load(context); modesAsked = true }
    val base = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
    val offered = remember(phoneModes, front) { phoneModes.available(base) }
    val modes = remember(offered) { Mode.entries.filter { it.phone == null || it.phone in offered } }
    // A phone mode this lens can't do (the other lens, another phone): back to Photo.
    LaunchedEffect(offered, mode, modesAsked) {
        val p = mode.phone
        if (modesAsked && p != null && p !in offered) mode = Mode.PHOTO
    }

    // The microphone: asked only on entering « Vidéo » (refused: the videos are silent).
    var micAsked by rememberSaveable { mutableStateOf(false) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toast(context, "Sans le micro, les vidéos seront muettes")
    }
    LaunchedEffect(mode) {
        if (mode == Mode.VIDEO && !micAsked && !granted(context, Manifest.permission.RECORD_AUDIO)) { micAsked = true; askMic.launch(Manifest.permission.RECORD_AUDIO) }
    }

    // The picture's shape: videos are 16:9, the scanner 4:3, photos as chosen (1:1 taken in 4:3).
    val wide = when (mode) { Mode.VIDEO -> true; Mode.SCAN -> false; else -> shape.wide }
    val previewSelector = remember(wide) { ratioSelector(wide, highest = false) }
    val captureSelector = remember(wide) { ratioSelector(wide, highest = true) }
    val selector = remember(phoneModes, front, mode) { mode.phone?.let { phoneModes.selector(base, it) } ?: base }

    // One use at a time (some phones can't do photo, video and analysis together): the scanner's
    // analysis is only bound while it reads codes and nothing is shown, and unbound as soon as it is left.
    // A phone mode is photo only: the plain camera comes back before a video, and photo only goes first before a mode.
    LaunchedEffect(mode, page, found == null, selector, previewSelector) {
        val cases = when {
            mode == Mode.VIDEO -> CameraController.VIDEO_CAPTURE
            scanning -> CameraController.IMAGE_ANALYSIS
            else -> CameraController.IMAGE_CAPTURE
        }
        val done = runCatching {
            controller.clearImageAnalysisAnalyzer()
            controller.previewResolutionSelector = previewSelector
            controller.imageCaptureResolutionSelector = captureSelector
            if (selector === base) { controller.cameraSelector = base; controller.setEnabledUseCases(cases) }
            else { controller.setEnabledUseCases(CameraController.IMAGE_CAPTURE); controller.cameraSelector = selector }
            if (scanning && found == null) controller.setImageAnalysisAnalyzer(worker, Reader({ text ->
                main.execute { if (found == null && mode == Mode.SCAN && !page) found = Code.of(text) }
            }))
        }
        if (done.isFailure) {
            when {
                mode.phone != null -> { toast(context, "« ${mode.title} » ne marche pas ici : retour à Photo"); mode = Mode.PHOTO }
                front -> { toast(context, "Pas de caméra avant utilisable"); front = false }
                else -> toast(context, "La caméra n'est pas prête")
            }
            // A failed switch leaves nothing bound: bound again as it was.
            runCatching { controller.unbind(); controller.bindToLifecycle(owner) }
        }
    }
    LaunchedEffect(flash) { runCatching { controller.imageCaptureFlashMode = flash } }
    // Left while filming (window closed): the video is ended and kept.
    DisposableEffect(Unit) { onDispose { runCatching { recording?.stop() } } }

    // The zoom the lens can do, for the 0,5× · 1× · 2× pills.
    DisposableEffect(owner) {
        val watch = Observer<ZoomState> { zoom = it }
        runCatching { controller.zoomState.observe(owner, watch) }
        onDispose { runCatching { controller.zoomState.removeObserver(watch) } }
    }

    // The filter: on the live picture for photos only (a video or a scan is never filtered).
    val filter = Filters.byId(filterId)
    val liveFilter = if (mode.still) filter else Filters.byId(null)
    LaunchedEffect(view, liveFilter) { view?.tint(liveFilter.matrix) }

    // The strip's small samples: the live picture, taken again every few seconds while the strip shows.
    LaunchedEffect(view, strip && mode.still) {
        if (!(strip && mode.still)) return@LaunchedEffect
        while (true) {
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                val full = runCatching { view?.bitmap }.getOrNull()
                if (full != null) {
                    val small = runCatching { Bitmap.createScaledBitmap(full, 96, maxOf(1, 96 * full.height / maxOf(1, full.width)), true) }.getOrNull()
                    if (small !== full) full.recycle()
                    if (small != null) sample = small.asImageBitmap()
                }
            }
            delay(if (sample == null) 700 else 4000)
        }
    }

    // The self-timer stops when the window leaves the screen (nothing is taken behind your back).
    fun stopCountdown() { countJob?.cancel(); countJob = null; counting = null }
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) stopCountdown() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch); stopCountdown() }
    }
    LaunchedEffect(last) {
        fresh = last != null && !last.video
        if (fresh) { delay(4000); fresh = false }
    }

    fun photo() {
        if (busy) return
        val square = shape == Shape.SQUARE
        val look = filter
        busy = true
        runCatching {
            if (look.natural && !square) {
                // As it comes: straight into Pictures/WuOS.
                val opts = ImageCapture.OutputFileOptions.Builder(context.contentResolver, Media.images,
                    Shots.values(Shots.name("WuOS_", "jpg"), "image/jpeg", Shots.PHOTOS)).build()
                controller.takePicture(opts, main, object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(out: ImageCapture.OutputFileResults) { busy = false; flashed++; out.savedUri?.let { keep(it, false) } }
                    override fun onError(e: ImageCaptureException) { busy = false; toast(context, "Photo non enregistrée") }
                })
            } else {
                // Filtered or square: taken into the cache, then developed (off the screen's thread) into Pictures/WuOS.
                val file = File(context.cacheDir, "shot_${System.nanoTime()}.jpg")
                controller.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), main, object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(out: ImageCapture.OutputFileResults) {
                        busy = false; flashed++
                        Develop.photo(context, file, look, square) { uri -> if (uri != null) keep(uri, false) else toast(context, "Photo non enregistrée") }
                    }
                    override fun onError(e: ImageCaptureException) { busy = false; file.delete(); toast(context, "Photo non enregistrée") }
                })
            }
        }.onFailure { busy = false; toast(context, "La caméra n'est pas prête") }
    }

    fun shoot() {
        if (countJob != null) { stopCountdown(); return }
        if (timer == Delay.OFF) { photo(); return }
        countJob = scope.launch {
            val me = coroutineContext[Job]
            try {
                var c = Countdown(timer.seconds)
                while (!c.done) { counting = c.left; delay(1000); c = c.tick() }
                counting = null
                photo()
            } finally {
                // Only its own: a countdown stopped then started again at once must not lose the new one.
                if (countJob === me) { counting = null; countJob = null }
            }
        }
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
        recording?.let { runCatching { it.stop() }; return }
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

    BackHandler(found != null || paper != null || settingsOpen || countJob != null) {
        // The photo is not recycled by hand: it may still be on screen for a frame; the GC frees it.
        when {
            settingsOpen -> settingsOpen = false
            countJob != null -> stopCountdown()
            paper != null -> paper = null
            else -> found = null
        }
    }

    val idle = recording == null && countJob == null
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.statusBarsPadding())
            TopBar(mode, scanning, if (recording != null) recorded else null, flash, timer, shape, grid,
                onBack = onBack,
                onFlash = {
                    flash = when (flash) { ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO; ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON; else -> ImageCapture.FLASH_MODE_OFF }
                },
                onTimer = { timer = timer.next(); settings.delay = timer },
                onShape = { if (idle) { shape = shape.next(); settings.shape = shape } },
                onGrid = { grid = !grid; settings.grid = grid },
                onSettings = { settingsOpen = true })
            // The picture: its own shape, from the top; a tall one (16:9) runs on under the buttons.
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val aspect = when (mode) { Mode.VIDEO -> 9f / 16f; Mode.SCAN -> 3f / 4f; else -> shape.portraitAspect }
                Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).aspectRatio(aspect)) {
                    AndroidView(
                        factory = {
                            PreviewView(it).apply {
                                // A TextureView (not a SurfaceView): its layer can carry the live filter.
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                                this.controller = controller
                                view = this
                            }
                        },
                        onRelease = { view = null },
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (mode.still) VignetteVeil(liveFilter.vignette, Modifier.fillMaxSize())
                    if (grid) ThirdsGrid(Modifier.fillMaxSize())
                    if (level && mode != Mode.SCAN) LevelLine(Modifier.fillMaxSize())
                    if (!scanning) FocusLayer(controller, view)
                    CountdownNumber(counting)
                    // A short white blink: the photo is taken.
                    if (flashed > 0) {
                        var on by remember(flashed) { mutableStateOf(true) }
                        LaunchedEffect(flashed) { delay(90); on = false }
                        if (on) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.6f)))
                    }
                }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                    if (!scanning) ZoomPills(zoom, Modifier.align(Alignment.Center)) { r -> runCatching { controller.setZoomRatio(r) } }
                    Box(Modifier.align(Alignment.CenterEnd)) {
                        RoundIcon(CamIcons.flip, "Changer de caméra", bg = Color.Black.copy(alpha = 0.32f), size = 42.dp, enabled = idle) { front = !front }
                    }
                }
            }
            // ------------------------------------------------ bottom
            Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).navigationBarsPadding().padding(top = 10.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (strip && mode.still) FilterStrip(filterId, sample) { filterId = it; settings.filter = it }
                if (mode == Mode.SCAN) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("QR / code-barres", !page) { page = false }
                    Chip("Document", page) { page = true; found = null }
                }
                ModeRow(modes, mode, enabled = idle) { mode = it; found = null }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (mode.still) {
                            val on = strip || !filter.natural
                            PillButton(if (filter.natural) "Filtres" else filter.label, CamIcons.filters,
                                bg = if (on) Wu.teal.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.10f), fg = if (on) Wu.teal else Color.White,
                                border = if (on) Wu.teal else null, label = if (strip) "Cacher les filtres" else "Montrer les filtres") {
                                strip = !strip; settings.strip = strip
                            }
                        }
                    }
                    if (!scanning) Shutter(video = mode == Mode.VIDEO, recording = recording != null, busy = busy, counting = countJob != null) {
                        when {
                            mode == Mode.VIDEO -> video()
                            mode == Mode.SCAN -> document()
                            else -> shoot()
                        }
                    } else Text("Vise un code", color = Color.White, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.padding(vertical = 26.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        LastThumb(last, fresh, enabled = idle,
                            onOpen = { last?.let { if (it.video) onGallery(it) else onStudio(it.uri) } },
                            onGallery = { last?.let(onGallery) })
                    }
                }
            }
        }

        if (settingsOpen) CameraSettingsCard(grid, level,
            onGrid = { grid = it; settings.grid = it },
            onLevel = { level = it; settings.level = it },
            onClose = { settingsOpen = false })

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
