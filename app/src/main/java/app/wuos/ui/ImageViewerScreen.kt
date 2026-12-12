package app.wuos.ui

import android.Manifest
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.gallery.Days
import app.wuos.ui.camera.Studio
import app.wuos.ui.camera.granted
import app.wuos.ui.camera.toast
import app.wuos.viewer.Facts
import app.wuos.viewer.Hand
import app.wuos.viewer.Handed
import app.wuos.viewer.Picture
import app.wuos.viewer.Reading
import app.wuos.viewer.Sizing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The image viewer ([app.wuos.ImageViewerActivity], a process of its own): the images
 * handed over, one per page (swiped left and right), on black; zoomed as in the Galerie
 * ([ZoomBox]); the bars go after a few seconds, a touch brings them back. Partager,
 * Infos, Modifier (the camera's Studio: a copy in Pictures/WuOS, the image untouched),
 * Fond d'écran, and Supprimer only when [canDelete] (Fold-Up: [onDelete] takes it out
 * of the list, Fold-Up puts it in its trash once the viewer is closed).
 * [onSystemBars]: Android's own bars shown or not, their icons dark or light.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImageViewerScreen(
    items: List<Handed.Shown>,
    start: Int,
    canDelete: Boolean,
    onDelete: (Handed.Shown) -> Unit,
    onClose: () -> Unit,
    onSystemBars: (shown: Boolean, darkIcons: Boolean) -> Unit,
) {
    val context = LocalContext.current
    var page by rememberSaveable { mutableIntStateOf(start) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var waitingEdit by rememberSaveable { mutableStateOf<String?>(null) }
    var showInfo by remember { mutableStateOf(false) }
    var bars by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }
    val lightTheme = Wu.palette.light

    LaunchedEffect(bars, editing, lightTheme) { onSystemBars(bars || editing != null, editing != null && lightTheme) }
    // The bars go by themselves a few seconds after the last touch (not while Infos is open).
    LaunchedEffect(bars, touched, showInfo, editing) { if (bars && !showInfo && editing == null) { delay(3500); bars = false } }

    // Before Android 10, the Studio's copy needs the storage permission (the camera asks it the same way).
    val askWrite = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val want = waitingEdit
        waitingEdit = null
        if (ok && want != null) editing = want
        else if (!ok) toast(context, "Sans accès au stockage, la copie ne peut pas être enregistrée")
    }
    fun edit(item: Handed.Shown) {
        if (Build.VERSION.SDK_INT < 29 && !granted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            waitingEdit = item.uri
            askWrite.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else editing = item.uri
    }

    // « Modifier »: the Studio over the whole window (its own Back asks before losing changes).
    editing?.let { e ->
        Studio(Uri.parse(e), onClose = { editing = null }, onSaved = { editing = null })
        return
    }
    if (items.isEmpty()) return

    val pager = rememberPagerState(initialPage = page.coerceIn(0, items.lastIndex)) { items.size }
    var zoomed by remember { mutableStateOf(false) }
    LaunchedEffect(pager.currentPage, items.size) { page = pager.currentPage; zoomed = false }
    val current = items.getOrNull(pager.currentPage.coerceIn(0, items.lastIndex)) ?: return
    var facts by remember(current.uri) { mutableStateOf<Facts?>(null) }
    LaunchedEffect(current.uri) {
        facts = withContext(Dispatchers.IO) { runCatching { Facts.read(context, Uri.parse(current.uri), current.path) }.getOrNull() }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val boxW = constraints.maxWidth
        val boxH = constraints.maxHeight
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, beyondViewportPageCount = 1, key = { items[it].uri }) { p ->
            val item = items[p]
            Page(item, boxW, boxH, onTap = { bars = !bars; touched++ }, onZoom = { if (p == pager.currentPage) zoomed = it })
        }

        AnimatedVisibility(bars, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Row(Modifier.fillMaxWidth().background(Color(0x88000000)).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Fermer", onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(facts?.name ?: "", color = Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (items.size > 1) Text("${pager.currentPage + 1} / ${items.size}", color = Color(0xCCFFFFFF), fontFamily = Fonts.digits, fontSize = 13.sp)
                }
            }
        }
        AnimatedVisibility(bars, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Row(Modifier.fillMaxWidth().background(Color(0x88000000)).navigationBarsPadding().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                val uri = Uri.parse(current.uri)
                BarAction(Icons.Filled.Share, "Partager") { touched++; if (!Hand.share(context, uri, facts?.mime)) toast(context, "Partage impossible") }
                BarAction(Icons.Filled.Info, "Infos") { showInfo = true }
                BarAction(Icons.Filled.Edit, "Modifier") { edit(current) }
                BarAction(Icons.Filled.Home, "Fond d'écran") { touched++; if (!Hand.wallpaper(context, uri, facts?.mime)) toast(context, "Aucune appli pour le fond d'écran") }
                if (canDelete && current.path != null) BarAction(Icons.Filled.Delete, "Supprimer") {
                    touched++
                    onDelete(current)
                    toast(context, "Supprimée : à la corbeille de Fold-Up en sortant")
                }
            }
        }
    }

    if (showInfo) InfoSheet(facts) { showInfo = false; touched++ }
}

/** One image: read for the screen, read again sharper while zoomed in. */
@Composable
private fun Page(item: Handed.Shown, boxW: Int, boxH: Int, onTap: () -> Unit, onZoom: (Boolean) -> Unit) {
    val context = LocalContext.current
    val uri = remember(item.uri) { Uri.parse(item.uri) }
    var picture by remember(item.uri) { mutableStateOf<Picture?>(null) }
    var failed by remember(item.uri) { mutableStateOf(false) }
    var zoomedIn by remember(item.uri) { mutableStateOf(false) }
    var sharp by remember(item.uri) { mutableStateOf<ImageBitmap?>(null) }
    // Read again when the window changes size (turned): the last one stays shown meanwhile.
    LaunchedEffect(item.uri, boxW, boxH) {
        val read = withContext(Dispatchers.IO) { Reading.read(context, uri, boxW, boxH) }
        if (read != null) { picture = read; failed = false } else if (picture == null) failed = true
    }
    val still = picture as? Picture.Still
    val base = remember(still) { still?.bitmap?.asImageBitmap() }
    // Zoomed in on an image read smaller than it is: read bigger (at most Sizing's limits), let go once back.
    LaunchedEffect(zoomedIn, still) {
        if (!zoomedIn || still == null || still.whole) { sharp = null; return@LaunchedEffect }
        delay(250)
        val read = withContext(Dispatchers.IO) { Reading.read(context, uri, boxW, boxH, Sizing.ZOOMED) }
        sharp = (read as? Picture.Still)?.bitmap?.asImageBitmap()
    }
    ZoomBox(item.uri, onTap = onTap, onZoom = { zoomedIn = it; onZoom(it) }) { zoom ->
        when (val p = picture) {
            is Picture.Still -> (sharp ?: base)?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit, modifier = zoom) }
            is Picture.Moving -> Moving(p.drawable, zoom)
            null -> if (failed) Text("Cette image ne s'ouvre pas", color = Color(0xCCFFFFFF), fontFamily = Fonts.body, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
                else CircularProgressIndicator(color = Color(0x99FFFFFF), strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
        }
    }
}

/** A GIF or an animated WebP, fitted to its box and playing while shown. */
@Composable
private fun Moving(drawable: Drawable, modifier: Modifier) {
    var frame by remember { mutableIntStateOf(0) }
    // Held here: a Drawable keeps its callback only weakly.
    val frames = remember(drawable) { Frames { frame++ } }
    DisposableEffect(drawable) {
        drawable.callback = frames
        runCatching { (drawable as? Animatable)?.start() }
        onDispose {
            runCatching { (drawable as? Animatable)?.stop() }
            drawable.callback = null
            frames.clear()
        }
    }
    Canvas(modifier) {
        if (frame < 0) return@Canvas // read: drawn again at each frame
        val w = drawable.intrinsicWidth.coerceAtLeast(1).toFloat()
        val h = drawable.intrinsicHeight.coerceAtLeast(1).toFloat()
        val k = minOf(size.width / w, size.height / h)
        val left = ((size.width - w * k) / 2).toInt()
        val top = ((size.height - h * k) / 2).toInt()
        drawable.setBounds(left, top, left + (w * k).toInt(), top + (h * k).toInt())
        drawIntoCanvas { runCatching { drawable.draw(it.nativeCanvas) } }
    }
}

/** A moving image's next frames, asked on the screen's thread; all forgotten once it goes. */
private class Frames(private val tick: () -> Unit) : Drawable.Callback {
    private val handler = Handler(Looper.getMainLooper())
    override fun invalidateDrawable(who: Drawable) = tick()
    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) { handler.postAtTime(what, who, `when`) }
    override fun unscheduleDrawable(who: Drawable, what: Runnable) = handler.removeCallbacks(what, who)
    fun clear() = handler.removeCallbacksAndMessages(null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InfoSheet(facts: Facts?, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Wu.elev1, contentColor = Wu.text) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(facts?.name ?: "Image", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(bottom = 6.dp))
            if (facts == null) { Text("…", color = Wu.text2, fontFamily = Fonts.body); return@Column }
            facts.bytes?.let { Line("Taille", Days.size(it)) }
            if (facts.width > 0 && facts.height > 0) Line("Dimensions", "${facts.width} × ${facts.height}")
            facts.mime?.let { Line("Type", it.substringAfter('/').substringBefore('+').uppercase(Locale.ROOT)) }
            facts.taken?.let { Line("Date", SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", Locale.FRANCE).format(Date(it)).replaceFirstChar { c -> c.titlecase(Locale.FRANCE) }) }
            facts.folder?.let { Line("Dossier", it.substringAfterLast('/').ifEmpty { "/" }) }
            facts.path?.let { Line("Chemin", it) }
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row {
        Text(label, color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.width(100.dp))
        Text(value, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp)
    }
}

@Composable
private fun BarAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = Color.White)
        Text(label, color = Color.White, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 1)
    }
}
