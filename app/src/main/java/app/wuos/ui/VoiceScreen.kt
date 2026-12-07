package app.wuos.ui

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.gallery.Media
import app.wuos.voice.Voice
import app.wuos.voice.VoicePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A recording of the Dictaphone's folder. */
private data class Clip(val id: Long, val uri: Uri, val name: String, val at: Long, val length: Long, val path: String?)

private fun clips(context: Context): List<Clip> {
    val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    @Suppress("DEPRECATION")
    val cols = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DURATION, MediaStore.MediaColumns.DATA)
    val out = ArrayList<Clip>()
    runCatching {
        context.contentResolver.query(collection, cols, "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(Voice.folder), "${MediaStore.MediaColumns.DATE_ADDED} DESC")
    }.getOrNull()?.use { c ->
        while (c.moveToNext()) {
            val id = c.getLong(0)
            out += Clip(id, ContentUris.withAppendedId(collection, id), (c.getString(1) ?: "").substringBeforeLast('.'), c.getLong(2) * 1000, c.getLong(3), c.getString(4))
        }
    }
    return out
}

/**
 * WuOS's Dictaphone: the red button records (on with the screen off, from its
 * notification too), the wave shows the voice; below, the recordings. Touch:
 * play here. Long touch: rename, play in Lumo, share, show in Fold-Up, delete.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VoiceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { VoicePrefs(context) }
    var high by remember { mutableStateOf(prefs.high) }
    var screenOn by remember { mutableStateOf(prefs.screenOn) }
    var list by remember { mutableStateOf<List<Clip>>(emptyList()) }
    var changes by remember { mutableStateOf(0) }
    LaunchedEffect(Voice.saved, changes) { list = withContext(Dispatchers.IO) { clips(context) } }

    var noMic by remember { mutableStateOf(false) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.RECORD_AUDIO] == true) Voice.start(context) else noMic = true
    }
    fun record() {
        val need = buildList {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isEmpty()) Voice.start(context) else askMic.launch(need.toTypedArray())
    }

    // The screen stays on while recording, if asked.
    val view = LocalView.current
    val recording = Voice.state != Voice.State.IDLE
    DisposableEffect(recording, screenOn) {
        view.keepScreenOn = recording && screenOn
        onDispose { view.keepScreenOn = false }
    }
    var now by remember { mutableStateOf(0L) }
    LaunchedEffect(recording) { while (recording) { now = Voice.elapsed(); delay(200) } ; now = 0 }

    // Playing here, one at a time.
    var playing by remember { mutableStateOf<Long?>(null) }
    var progress by remember { mutableStateOf(0f) }
    val player = remember { arrayOfNulls<MediaPlayer>(1) }
    fun stopPlaying() { player[0]?.runCatching { stop(); release() }; player[0] = null; playing = null; progress = 0f }
    DisposableEffect(Unit) { onDispose { stopPlaying() } }
    // Away from its window (Home, another app): nothing plays on off-screen.
    androidx.lifecycle.compose.LifecycleStartEffect(Unit) { onStopOrDispose { stopPlaying() } }
    LaunchedEffect(playing) {
        while (playing != null) {
            player[0]?.let { p -> runCatching { if (p.duration > 0) progress = p.currentPosition.toFloat() / p.duration } }
            delay(100)
        }
    }
    fun play(c: Clip) {
        if (playing == c.id) return stopPlaying()
        stopPlaying()
        runCatching {
            MediaPlayer().apply {
                setDataSource(context, c.uri); prepare(); start()
                setOnCompletionListener { stopPlaying() }
            }
        }.onSuccess { player[0] = it; playing = c.id }.onFailure { Toast.makeText(context, "Lecture impossible", Toast.LENGTH_SHORT).show() }
    }

    var renaming by remember { mutableStateOf<Clip?>(null) }
    var after by remember { mutableStateOf<(() -> Unit)?>(null) }
    val androidSays = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) after?.invoke()
        after = null; changes++
    }
    fun remove(c: Clip) {
        if (playing == c.id) stopPlaying()
        if (Media.full) runCatching { androidSays.launch(IntentSenderRequest.Builder(Media.trash(context, listOf(c.uri), true)).build()) }
        else { runCatching { context.contentResolver.delete(c.uri, null, null) }; changes++ }
    }
    fun rename(c: Clip, name: String) {
        val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.m4a") }
        val ok = runCatching { context.contentResolver.update(c.uri, v, null, null) > 0 }.getOrDefault(false)
        if (ok) changes++
        else if (Media.full) { after = { runCatching { context.contentResolver.update(c.uri, v, null, null) } }; runCatching { androidSays.launch(IntentSenderRequest.Builder(Media.write(context, listOf(c.uri))).build()) } }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Dictaphone", onBack) {
            var menu by remember { mutableStateOf(false) }
            Box {
                Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Réglages") { menu = true }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Réglages", tint = Wu.text2)
                }
                DropdownMenu(menu, { menu = false }, containerColor = Wu.elev2) {
                    DropdownMenuItem({ Text("Qualité : " + if (high) "Haute" else "Normale", color = Wu.text) }, onClick = { high = !high; prefs.high = high })
                    DropdownMenuItem({ Text((if (screenOn) "✓ " else "") + "Écran allumé pendant l'enregistrement", color = Wu.text) }, onClick = { screenOn = !screenOn; prefs.screenOn = screenOn })
                }
            }
        }
        if (!Voice.supported) {
            Text("Le Dictaphone demande Android 10 ou plus récent.", color = Wu.text2, fontFamily = Fonts.body, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
            return@Column
        }
        Wave(Modifier.fillMaxWidth().height(150.dp).padding(horizontal = 20.dp))
        Text(Voice.clock(now), color = Wu.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 44.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text(when (Voice.state) { Voice.State.RECORDING -> "Enregistrement…"; Voice.State.PAUSED -> "En pause"; else -> if (noMic) "Le micro n'est pas autorisé" else "Prêt" },
            color = if (noMic && !recording) Wu.danger else Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (recording) {
                SmallRound(if (Voice.state == Voice.State.PAUSED) "Reprendre" else "Pause") {
                    if (Voice.state == Voice.State.PAUSED) Voice.resume(context) else Voice.pause(context)
                }
                Spacer(Modifier.size(28.dp))
            }
            // The red button: a circle to start, a rounded square to stop.
            val shape = if (recording) RoundedCornerShape(22.dp) else CircleShape
            Box(Modifier.size(80.dp).clip(CircleShape).border(4.dp, Wu.elev3, CircleShape).padding(8.dp).clip(shape).background(Wu.danger)
                .clickable(onClickLabel = if (recording) "Arrêter" else "Enregistrer") { if (recording) Voice.stop(context) else record() })
            if (recording) { Spacer(Modifier.size(28.dp)); Spacer(Modifier.size(56.dp)) }
        }
        if (list.isEmpty()) Text("Pas encore d'enregistrement.", color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(16.dp))
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list, key = { it.id }) { c ->
                var menu by remember { mutableStateOf(false) }
                Box {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.elev2)
                        .combinedClickable(onClick = { play(c) }, onLongClick = { menu = true }).padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp).clip(CircleShape).background(Wu.elev3), contentAlignment = Alignment.Center) {
                            if (playing == c.id) PauseBars(Wu.teal) else Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Wu.teal, modifier = Modifier.size(22.dp))
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(c.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (playing == c.id) Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Wu.elev3)) {
                                Box(Modifier.fillMaxWidth(progress).height(4.dp).background(Wu.teal))
                            }
                            else Text(SimpleDateFormat("d MMM, HH:mm", Locale.FRANCE).format(Date(c.at)), color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
                        }
                        Text(Voice.clock(c.length), color = Wu.text2, fontFamily = Fonts.digits, fontSize = 14.sp)
                    }
                    DropdownMenu(menu, { menu = false }, containerColor = Wu.elev2) {
                        DropdownMenuItem({ Text("Renommer", color = Wu.text) }, onClick = { menu = false; renaming = c })
                        DropdownMenuItem({ Text("Écouter dans Lumo", color = Wu.text) }, onClick = { menu = false; stopPlaying(); Media.play(context, c.uri, "audio/mp4") })
                        DropdownMenuItem({ Text("Partager", color = Wu.text) }, onClick = {
                            menu = false
                            runCatching {
                                context.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("audio/mp4")
                                    .putExtra(android.content.Intent.EXTRA_STREAM, c.uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), "Partager"))
                            }
                        })
                        Media.inFoldUp(context, c.path)?.let { i -> DropdownMenuItem({ Text("Voir dans Fold-Up", color = Wu.text) }, onClick = { menu = false; context.startActivity(i) }) }
                        DropdownMenuItem({ Text("Supprimer", color = Wu.danger) }, onClick = { menu = false; remove(c) })
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    renaming?.let { c ->
        var text by remember(c.id) { mutableStateOf(c.name) }
        val name = text.replace('/', ' ').trim()
        AlertDialog(onDismissRequest = { renaming = null }, containerColor = Wu.elev1,
            title = { Text("Renommer", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(text, { text = it }, singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Wu.text, unfocusedTextColor = Wu.text, focusedBorderColor = Wu.teal, unfocusedBorderColor = Wu.line, cursorColor = Wu.teal))
            },
            confirmButton = { TextButton({ renaming = null; rename(c, name) }, enabled = name.isNotEmpty()) { Text("OK", color = Wu.teal) } },
            dismissButton = { TextButton({ renaming = null }) { Text("Annuler", color = Wu.text2) } })
    }
}

/** The voice as it comes: bars sliding in from the right, a dotted line before. */
@Composable
private fun Wave(modifier: Modifier) {
    val color = Wu.teal
    val dots = Wu.teal.copy(alpha = 0.35f)
    val levels = Voice.levels.toList()
    Canvas(modifier) {
        val step = size.width / Voice.WAVE
        val bar = step * 0.55f
        val mid = size.height / 2
        val first = Voice.WAVE - levels.size
        for (i in 0 until Voice.WAVE) {
            val x = i * step + (step - bar) / 2
            if (i < first) drawCircle(dots, radius = 1.6.dp.toPx(), center = Offset(x + bar / 2, mid))
            else {
                val h = (levels[i - first] * size.height).coerceAtLeast(3.dp.toPx())
                drawRoundRect(color, Offset(x, mid - h / 2), Size(bar, h), CornerRadius(bar / 2))
            }
        }
    }
}

@Composable
private fun PauseBars(color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(2) { Box(Modifier.size(width = 4.dp, height = 14.dp).clip(RoundedCornerShape(2.dp)).background(color)) }
    }
}

@Composable
private fun SmallRound(label: String, onClick: () -> Unit) {
    Box(Modifier.size(56.dp).clip(CircleShape).background(Wu.elev2).border(1.dp, Wu.line, CircleShape).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center) {
        if (label == "Pause") PauseBars(Wu.text) else Icon(Icons.Filled.PlayArrow, contentDescription = label, tint = Wu.text)
    }
}
