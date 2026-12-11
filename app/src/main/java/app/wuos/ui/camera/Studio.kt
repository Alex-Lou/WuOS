package app.wuos.ui.camera

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.camera.Crop
import app.wuos.camera.Develop
import app.wuos.camera.EditState
import app.wuos.camera.Enhance
import app.wuos.camera.Ratio
import app.wuos.camera.Render
import app.wuos.camera.Tool
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** At most this many steps back with « Annuler ». */
private const val UNDO_STEPS = 50

/** A bitmap no longer shown, let go a moment later (the frame on screen may still draw it). */
private fun recycleLater(b: Bitmap?) {
    if (b == null) return
    Handler(Looper.getMainLooper()).postDelayed({ runCatching { if (!b.isRecycled) b.recycle() } }, 500)
}

/**
 * The Studio: the photo [photo] retouched without ever touching it. Every change is
 * a number in an [EditState]; the preview is the photo read small (at most
 * [Render.PREVIEW]) and drawn again a moment after each change, off the screen's
 * thread; « Enregistrer » draws it at full size into a new photo beside it.
 */
@Composable
internal fun Studio(photo: Uri, onClose: () -> Unit, onSaved: (Uri) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var original by remember { mutableStateOf<ImageBitmap?>(null) }
    var sample by remember { mutableStateOf<ImageBitmap?>(null) }
    var rendered by remember { mutableStateOf<Bitmap?>(null) }
    var shown by remember { mutableStateOf<ImageBitmap?>(null) }
    // What [shown] is: the whole edit, or the crop tab's picture (turned and coloured, not cut).
    var shownUncut by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf(EditState()) }
    var savedState by remember { mutableStateOf(EditState()) }
    val history = remember { mutableStateListOf<EditState>() }
    // The state before a drag began (a slider, the frame, the dial): one step for « Annuler » when let go.
    var before by remember { mutableStateOf<EditState?>(null) }
    var tab by remember { mutableStateOf(StudioTab.ADJUST) }
    var tool by remember { mutableStateOf(Tool.LIGHT) }
    var comparing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var enhancing by remember { mutableStateOf(false) }
    var askLeave by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(true) }

    LaunchedEffect(photo) {
        val read = withContext(Dispatchers.IO) { runCatching { Render.decodeUpright(context, photo, Render.PREVIEW) }.getOrNull() }
        if (read == null) { toast(context, "Photo illisible"); onClose(); return@LaunchedEffect }
        source = read
        original = read.asImageBitmap()
        sample = withContext(Dispatchers.Default) {
            runCatching {
                val k = 120f / maxOf(read.width, read.height)
                Bitmap.createScaledBitmap(read, maxOf(1, (read.width * k).toInt()), maxOf(1, (read.height * k).toInt()), true).asImageBitmap()
            }.getOrNull()
        }
    }
    LaunchedEffect(Unit) { delay(5000); hint = false }
    // Gone: its pictures let go (the GC would, this is just sooner).
    DisposableEffect(Unit) { onDispose { recycleLater(rendered); recycleLater(source) } }

    // Drawn again a moment after the last change (the previous drawing given up), off the screen's thread.
    val cropping = tab == StudioTab.CROP
    // The crop tab's picture does not change with the frame or the dial (drawn over it): not drawn again for them.
    val drawn = if (cropping) state.copy(crop = Crop.FULL, straighten = 0f, ratio = Ratio.FREE) else state
    LaunchedEffect(source, drawn, cropping) {
        val src = source ?: return@LaunchedEffect
        delay(40)
        val out = withContext(Dispatchers.Default) { runCatching { Render.apply(src, drawn, geometry = !cropping) }.getOrNull() }
        if (out == null) { toast(context, "Aperçu impossible : mémoire pleine"); return@LaunchedEffect }
        val old = rendered
        rendered = out
        shown = out.asImageBitmap()
        shownUncut = cropping
        recycleLater(old)
    }

    fun change(next: EditState) {
        if (next == state) return
        history.add(state)
        if (history.size > UNDO_STEPS) history.removeAt(0)
        state = next
    }
    fun live(next: EditState) {
        if (before == null) before = state
        state = next
    }
    fun settle() {
        val b = before ?: return
        before = null
        if (b != state) { history.add(b); if (history.size > UNDO_STEPS) history.removeAt(0) }
    }
    fun undo() {
        if (history.isEmpty()) return
        before = null
        state = history.removeAt(history.lastIndex)
    }
    fun leave() { if (state != savedState) askLeave = true else onClose() }
    fun save() {
        if (saving) return
        saving = true
        val keep = state
        scope.launch {
            val uri = runCatching { Develop.copy(context, photo, keep) }.getOrNull()
            saving = false
            if (uri == null) toast(context, "Copie non enregistrée")
            else { savedState = keep; toast(context, "Copie enregistrée"); onSaved(uri) }
        }
    }
    fun enhance() {
        val src = source ?: return
        if (enhancing) return
        enhancing = true
        scope.launch {
            val hist = withContext(Dispatchers.Default) { runCatching { Render.histogram(src) }.getOrNull() }
            enhancing = false
            if (hist == null) toast(context, "Améliorer n'a pas pu lire la photo") else change(Enhance.auto(state, hist))
        }
    }

    BackHandler(!saving) { leave() }

    Column(Modifier.fillMaxSize().background(Wu.bg).statusBarsPadding().navigationBarsPadding()) {
        // ------------------------------------------------ top
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoundIcon(CamIcons.close, "Fermer le Studio", bg = Wu.elev2, tint = Wu.text, size = 38.dp, enabled = !saving) { leave() }
            // Held: the original, as long as the finger stays.
            Row(Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(if (comparing) Wu.elev3 else Wu.elev2)
                .semantics(mergeDescendants = true) { contentDescription = "Avant-après : maintenir pour voir l'original"; role = Role.Button }
                .pointerInput(Unit) { detectTapGestures(onPress = { comparing = true; tryAwaitRelease(); comparing = false }) }
                .padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                CamGlyph(CamIcons.ab, Wu.text, 16.dp)
                Text("Avant-après", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
            }
            Spacer(Modifier.weight(1f))
            val canUndo = history.isNotEmpty() && !saving
            Row(Modifier.height(36.dp).clip(RoundedCornerShape(50))
                .semantics(mergeDescendants = true) { contentDescription = "Annuler" }
                .clickable(enabled = canUndo, role = Role.Button) { undo() }.padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val c = if (canUndo) Wu.text2 else Wu.text2.copy(alpha = 0.4f)
                CamGlyph(CamIcons.undo, c, 15.dp)
                Text("Annuler", color = c, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
            }
            Box(Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(Wu.teal)
                .clickable(enabled = !saving && source != null, role = Role.Button, onClickLabel = "Enregistrer une copie") { save() }
                .padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
                if (saving) CircularProgressIndicator(color = Wu.onTeal, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                else Text("Enregistrer", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
            }
        }

        // ------------------------------------------------ the photo
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
            val src = source
            val picture = if (comparing) original else shown
            when {
                src == null -> CircularProgressIndicator(color = Wu.teal)
                cropping && !comparing -> if (picture != null && shownUncut) CropStage(picture, state, onChange = { live(it) }, onDone = { settle() })
                    else CircularProgressIndicator(color = Wu.teal)
                picture != null -> Image(picture, contentDescription = if (comparing) "Photo d'origine" else "Photo retouchée",
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
            if (hint && src != null) Row(Modifier.align(Alignment.TopCenter).padding(top = 12.dp).clip(RoundedCornerShape(50))
                .background(Color(0x9E140E15)).padding(start = 10.dp, end = 13.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                CamGlyph(CamIcons.touch, Wu.cyan, 16.dp)
                Text("Maintiens « Avant-après » pour comparer", color = Color.White, fontFamily = Fonts.body, fontSize = 12.sp)
            }
        }

        // ------------------------------------------------ « Améliorer », the tabs, the tools
        if (!cropping) Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Row(Modifier.height(46.dp).clip(RoundedCornerShape(50)).background(Wu.tealGlow)
                .semantics(mergeDescendants = true) { contentDescription = "Améliorer en un toucher" }
                .clickable(enabled = source != null && !enhancing, role = Role.Button) { enhance() }.padding(horizontal = 26.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("✨", fontSize = 17.sp)
                Text("Améliorer", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
        }
        StudioTabs(tab, onPick = { settle(); tab = it }, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp)) {
            when (tab) {
                StudioTab.ADJUST -> AdjustPanel(state, tool, onTool = { tool = it }, onChange = { live(it) }, onDone = { settle() })
                StudioTab.FILTERS -> FiltersPanel(state, sample, onPick = { id -> change(state.copy(filter = id, amount = if (id == state.filter) state.amount else 1f)) },
                    onChange = { live(it) }, onDone = { settle() })
                StudioTab.CROP -> {
                    val s = source
                    val (fw, fh) = if (s != null) state.turnedSize(s.width, s.height) else 1 to 1
                    CropPanel(state, fw.toFloat(), fh.toFloat(), onPick = { change(it) }, onChange = { live(it) }, onDone = { settle() })
                }
            }
        }
    }

    if (askLeave) AlertDialog(onDismissRequest = { askLeave = false }, containerColor = Wu.elev1,
        title = { Text("Quitter sans enregistrer ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { Text("Tes retouches seront perdues. La photo d'origine ne change pas.", color = Wu.text2, fontFamily = Fonts.body) },
        confirmButton = { TextButton({ askLeave = false; onClose() }) { Text("Quitter", color = Wu.teal) } },
        dismissButton = { TextButton({ askLeave = false }) { Text("Rester", color = Wu.text2) } })
}
