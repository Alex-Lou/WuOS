package app.wuos.ui

import android.Manifest
import android.content.ContentUris
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.wuos.OwnAppActivity
import app.wuos.apps.Installed
import app.wuos.camera.Code
import app.wuos.camera.Corners
import app.wuos.camera.Shots
import app.wuos.ui.camera.Last
import app.wuos.ui.camera.Studio
import app.wuos.ui.camera.Viewfinder
import app.wuos.ui.camera.granted
import app.wuos.ui.camera.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * « Appareil photo », WuOS's own camera: photos (with live filters, and the phone's
 * own modes where it has them), videos, and a scanner (QR codes and barcodes, or a
 * document straightened by its four corners); the Studio retouches the last photo.
 * It runs in a process of its own ([app.wuos.CameraActivity]): whatever happens
 * here never takes the home down. The camera is asked for at once; the microphone
 * only when « Vidéo » is chosen.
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
    CameraHost(onBack)
}

/**
 * The viewfinder, or the Studio over the last photo. The viewfinder leaves the
 * screen while the Studio is open (the camera off, its memory free), its choices
 * kept for when it comes back.
 */
@Composable
private fun CameraHost(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keepState = rememberSaveableStateHolder()
    var last by remember { mutableStateOf<Last?>(null) }
    var studio by rememberSaveable { mutableStateOf<Uri?>(null) }

    fun keep(uri: Uri, video: Boolean) {
        scope.launch {
            val thumb = withContext(Dispatchers.IO) { Shots.thumb(context, uri) }
            last = Last(uri, video, thumb?.asImageBitmap())
        }
    }

    fun gallery(l: Last) {
        // The Galerie lives in the home's process: told which one to show through its window's intent.
        val id = runCatching { ContentUris.parseId(l.uri) }.getOrNull()
        if (!OwnAppActivity.openMedia(context, id, l.video)) toast(context, "La Galerie ne s'ouvre pas")
    }

    val photo = studio
    if (photo != null) Studio(photo, onClose = { studio = null }, onSaved = { copy -> studio = null; keep(copy, false) })
    else keepState.SaveableStateProvider("viewfinder") {
        Viewfinder(onBack, last, keep = ::keep, onStudio = { studio = it }, onGallery = ::gallery)
    }
}

/** What a code holds, and what can be done with it. */
@Composable
internal fun Found(code: Code, onAgain: () -> Unit) {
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
internal fun PageCorners(photo: Bitmap, onAgain: () -> Unit, onSave: (FloatArray) -> Unit) {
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
