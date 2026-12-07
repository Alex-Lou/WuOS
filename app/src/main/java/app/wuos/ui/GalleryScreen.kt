package app.wuos.ui

import android.app.Activity
import android.content.Context
import android.content.IntentSender
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.gallery.Album
import app.wuos.gallery.Days
import app.wuos.gallery.GalleryOpen
import app.wuos.gallery.Item
import app.wuos.gallery.Media
import app.wuos.gallery.Pictures
import app.wuos.gallery.rememberThumb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

/** What the gallery shows: all, one folder, the favourites, the videos, the bin. */
private enum class Show { ALL, ALBUM, FAVORITES, VIDEOS, BIN }

private val Item.key get() = (if (video) "v" else "i") + id

/**
 * WuOS's gallery: photos and videos by day, folders, favourites, the bin.
 * Short touch: open (or tick, while choosing). Long touch: start choosing, then
 * share, favourite, move, copy, delete. A day's title ticks the whole day.
 * Folders: long touch to rename, show in Fold-Up, delete. Videos play in Lumo.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(Media.canRead(context)) }
    val askRead = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed = Media.canRead(context) }

    var items by remember { mutableStateOf<List<Item>?>(null) }
    var bin by remember { mutableStateOf<List<Item>>(emptyList()) }
    var changes by remember { mutableStateOf(0) }
    fun reload() { changes++ }
    LaunchedEffect(allowed, changes) {
        if (!allowed) return@LaunchedEffect
        val (a, b) = withContext(Dispatchers.IO) { Media.all(context) to Media.all(context, bin = true) }
        items = a; bin = b
    }
    // Photos taken or changed elsewhere: shown at once.
    DisposableEffect(allowed) {
        val watch = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) { reload() } }
        if (allowed) {
            context.contentResolver.registerContentObserver(Media.images, true, watch)
            context.contentResolver.registerContentObserver(Media.videos, true, watch)
        }
        onDispose { context.contentResolver.unregisterContentObserver(watch) }
    }

    var tab by rememberSaveable { mutableStateOf(0) } // 0 Photos, 1 Albums
    var show by rememberSaveable { mutableStateOf(Show.ALL) }
    var bucket by rememberSaveable { mutableStateOf(0L) }
    var columns by rememberSaveable { mutableStateOf(3) }
    val chosen = remember { mutableStateListOf<String>() }
    val chosenAlbums = remember { mutableStateListOf<Long>() }
    var viewing by remember { mutableStateOf<Int?>(null) }
    var moving by remember { mutableStateOf<Pair<List<Item>, Boolean>?>(null) } // items, copy?
    var renaming by remember { mutableStateOf<Album?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var details by remember { mutableStateOf<Item?>(null) }
    var undo by remember { mutableStateOf<List<Item>?>(null) }

    val all = items.orEmpty()
    val albums = remember(all) { Media.albums(all) }
    val shown = when (show) {
        Show.ALL -> all
        Show.ALBUM -> all.filter { it.bucket == bucket }
        Show.FAVORITES -> all.filter { it.favorite }
        Show.VIDEOS -> all.filter { it.video }
        Show.BIN -> bin
    }
    val picked = shown.filter { it.key in chosen }

    // Android's say for the bin, favourites and moves (no window once « Gestion des médias » is on).
    var after by remember { mutableStateOf<(() -> Unit)?>(null) }
    val androidSays = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) after?.invoke()
        after = null
        reload()
    }
    fun ask(sender: () -> IntentSender, then: () -> Unit = {}) {
        val s = runCatching(sender).getOrNull() ?: return toast(context, "Android a refusé")
        after = then
        androidSays.launch(IntentSenderRequest.Builder(s).build())
    }
    fun done() { chosen.clear(); chosenAlbums.clear() }

    fun toBin(list: List<Item>) {
        if (list.isEmpty()) return
        if (Media.full) ask({ Media.trash(context, list.map { it.uri }, true) }) { undo = list; done(); if (viewing != null && shown.size <= 1) viewing = null }
        else confirm = "Supprimer ${Days.count(list.count { !it.video }, list.count { it.video })} pour de bon ?" to {
            if (!Media.deleteOld(context, list.map { it.uri })) toast(context, "Android a refusé pour certains")
            done(); reload()
        }
    }
    fun favorite(list: List<Item>) {
        val on = !list.all { it.favorite }
        ask({ Media.favorite(context, list.map { it.uri }, on) }) { done() }
    }
    fun moveTo(list: List<Item>, relPath: String, copy: Boolean) {
        if (copy) scope.launch {
            val failed = withContext(Dispatchers.IO) { Media.copyTo(context, list, relPath) }
            toast(context, if (failed == 0) "Copié" else "$failed non copié(s)")
            done(); reload()
        } else ask({ Media.write(context, list.map { it.uri }) }) {
            scope.launch {
                val failed = withContext(Dispatchers.IO) { Media.moveTo(context, list, relPath) }
                toast(context, if (failed == 0) "Déplacé" else "$failed non déplacé(s) : ce dossier ne les accepte pas")
                done(); reload()
            }
        }
    }

    BackHandler(viewing != null || chosen.isNotEmpty() || chosenAlbums.isNotEmpty() || show != Show.ALL) {
        when {
            viewing != null -> viewing = null
            chosen.isNotEmpty() || chosenAlbums.isNotEmpty() -> done()
            else -> { show = Show.ALL }
        }
    }
    LaunchedEffect(undo) { if (undo != null) { delay(5000); undo = null } }
    // Asked by the Appareil photo (its last shot): shown alone, among all photos, once the list has it.
    LaunchedEffect(GalleryOpen.pending, items) {
        val want = GalleryOpen.pending ?: return@LaunchedEffect
        val list = items ?: return@LaunchedEffect
        val at = list.indexOfFirst { it.id == want.id && it.video == want.video }
        if (at < 0) return@LaunchedEffect // not read yet (MediaStore a moment late): the next reload tries again
        GalleryOpen.pending = null
        show = Show.ALL; done(); viewing = at
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // ------------------------------------------------ top
            val choosing = chosen.isNotEmpty() || chosenAlbums.isNotEmpty()
            if (choosing) {
                val n = if (chosen.isNotEmpty()) chosen.size else chosenAlbums.size
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundIcon(Icons.Filled.Close, "Annuler le choix") { done() }
                    Text(if (chosen.isNotEmpty()) "$n sélectionné${if (n > 1) "s" else ""}" else "$n dossier${if (n > 1) "s" else ""}",
                        color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
                    val everything = if (chosen.isNotEmpty()) chosen.size == shown.size else chosenAlbums.size == albums.size
                    Text(if (everything) "Aucun" else "Tout", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                            if (chosen.isNotEmpty()) { chosen.clear(); if (!everything) chosen.addAll(shown.map { it.key }) }
                            else { chosenAlbums.clear(); if (!everything) chosenAlbums.addAll(albums.map { it.bucket }) }
                        }.padding(horizontal = 12.dp, vertical = 10.dp))
                }
            } else {
                val title = when (show) {
                    Show.ALL -> "Galerie"; Show.FAVORITES -> "Favoris"; Show.VIDEOS -> "Vidéos"; Show.BIN -> "Corbeille"
                    Show.ALBUM -> albums.firstOrNull { it.bucket == bucket }?.name ?: "Dossier"
                }
                Header(title, onBack = { if (show != Show.ALL) show = Show.ALL else onBack() }) {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        RoundIcon(Icons.Filled.MoreVert, "Plus") { menu = true }
                        DropdownMenu(menu, { menu = false }, containerColor = Wu.elev2) {
                            if (show == Show.BIN && bin.isNotEmpty()) DropdownMenuItem({ Text("Vider la corbeille", color = Wu.danger) }, onClick = {
                                menu = false; confirm = "Supprimer pour de bon les ${bin.size} éléments de la corbeille ?" to { ask({ Media.delete(context, bin.map { it.uri }) }) }
                            })
                            if (show == Show.ALBUM) albums.firstOrNull { it.bucket == bucket }?.let { a ->
                                Media.inFoldUp(context, a.path)?.let { i -> DropdownMenuItem({ Text("Voir dans Fold-Up", color = Wu.text) }, onClick = { menu = false; context.startActivity(i) }) }
                            }
                            DropdownMenuItem({ Text("Taille des vignettes : ${listOf("", "", "grandes", "moyennes", "petites", "minuscules")[columns]}", color = Wu.text) },
                                onClick = { columns = if (columns >= 5) 2 else columns + 1 })
                            if (Media.full && !Media.managing(context)) DropdownMenuItem({ Text("Supprimer sans la fenêtre d'Android…", color = Wu.text) },
                                onClick = { menu = false; runCatching { context.startActivity(Media.askManaging(context)) } })
                        }
                    }
                }
            }

            if (!allowed) {
                Ask("La Galerie a besoin de voir tes photos et vidéos. Elles restent sur le téléphone.", "Autoriser") { askRead.launch(Media.reading) }
                return@Column
            }
            if (show == Show.ALL && !choosing) GalleryTabs(tab) { tab = it }
            ManagingCard(context)

            if (items == null) { Note("…"); return@Column }
            if (show == Show.ALL && tab == 1) {
                Albums(albums, all, bin.size, chosenAlbums,
                    open = { s, b -> show = s; bucket = b; chosen.clear() })
            } else if (shown.isEmpty()) {
                Note(when (show) { Show.BIN -> "La corbeille est vide."; Show.FAVORITES -> "Pas encore de favoris : un cœur sur une photo l'ajoute ici."; else -> "Aucune photo ni vidéo." })
            } else {
                Grid(shown, columns, chosen, inBin = show == Show.BIN, onColumns = { columns = it }, open = { viewing = shown.indexOf(it) })
            }
            // ------------------------------------------------ bottom (while choosing)
            if (picked.isNotEmpty()) Actions {
                if (show == Show.BIN) {
                    Action(Icons.Filled.Refresh, "Restaurer") { ask({ Media.trash(context, picked.map { it.uri }, false) }) { done() } }
                    Action(Icons.Filled.Delete, "Supprimer", Wu.danger) { ask({ Media.delete(context, picked.map { it.uri }) }) { done() } }
                } else {
                    Action(Icons.Filled.Share, "Partager") { Media.share(context, picked) }
                    if (Media.full) {
                        Action(if (picked.all { it.favorite }) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favori") { favorite(picked) }
                        Action(null, "Déplacer") { moving = picked to false }
                        Action(null, "Copier") { moving = picked to true }
                    }
                    Action(Icons.Filled.Delete, "Supprimer", Wu.danger) { toBin(picked) }
                }
            }
            val pickedAlbums = albums.filter { it.bucket in chosenAlbums }
            if (pickedAlbums.isNotEmpty()) Actions {
                if (pickedAlbums.size == 1) {
                    val a = pickedAlbums[0]
                    if (Media.full) Action(null, "Renommer") { renaming = a }
                    Media.inFoldUp(context, a.path)?.let { i -> Action(null, "Fold-Up") { context.startActivity(i); done() } }
                }
                Action(Icons.Filled.Delete, "Supprimer", Wu.danger) {
                    val inside = all.filter { it.bucket in chosenAlbums }
                    confirm = "Mettre à la corbeille ${pickedAlbums.size} dossier${if (pickedAlbums.size > 1) "s" else ""} (${Days.count(inside.count { !it.video }, inside.count { it.video })}) ?" to { toBin(inside) }
                }
            }
        }

        undo?.let { list ->
            Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Wu.elev3)
                .padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Mis à la corbeille (30 jours)", color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Text("Annuler", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(10.dp))
                    .clickable { undo = null; ask({ Media.trash(context, list.map { it.uri }, false) }) }.padding(12.dp))
            }
        }

        viewing?.let { start ->
            if (shown.isEmpty()) { viewing = null; return@let }
            Viewer(shown, start.coerceIn(0, shown.lastIndex), inBin = show == Show.BIN,
                onClose = { viewing = null },
                onDelete = { toBin(listOf(it)) },
                onRestore = { ask({ Media.trash(context, listOf(it.uri), false) }) },
                onForget = { ask({ Media.delete(context, listOf(it.uri)) }) },
                onFavorite = { favorite(listOf(it)) },
                onMove = { item, copy -> moving = listOf(item) to copy },
                onDetails = { details = it })
        }
    }

    // ------------------------------------------------ windows
    moving?.let { (list, copy) ->
        Target(albums.filter { a -> list.any { it.bucket != a.bucket } }, if (copy) "Copier vers" else "Déplacer vers",
            onDismiss = { moving = null }) { rel -> moving = null; moveTo(list, rel, copy) }
    }
    renaming?.let { a ->
        NameWindow("Renommer le dossier", a.name, onDismiss = { renaming = null }) { name ->
            renaming = null
            val inside = all.filter { it.bucket == a.bucket }
            moveTo(inside, Days.renamed(a.relPath, name), copy = false)
        }
    }
    confirm?.let { (question, yes) ->
        AlertDialog(onDismissRequest = { confirm = null }, containerColor = Wu.elev1,
            text = { Text(question, color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp) },
            confirmButton = { TextButton({ confirm = null; yes() }) { Text("Oui", color = Wu.danger) } },
            dismissButton = { TextButton({ confirm = null }) { Text("Non", color = Wu.text2) } })
    }
    details?.let { d ->
        AlertDialog(onDismissRequest = { details = null }, containerColor = Wu.elev1,
            title = { Text(d.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Line("Date", SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", Locale.FRANCE).format(Date(d.at)))
                    Line("Taille", Days.size(d.size))
                    if (d.width > 0) Line("Dimensions", "${d.width} × ${d.height}")
                    if (d.video) Line("Durée", Days.length(d.duration))
                    Line("Dossier", d.path?.substringBeforeLast('/') ?: d.relPath)
                }
            },
            confirmButton = {
                Row {
                    Media.inFoldUp(context, d.path)?.let { i -> TextButton({ details = null; context.startActivity(i) }) { Text("Voir dans Fold-Up", color = Wu.teal) } }
                    TextButton({ details = null }) { Text("Fermer", color = Wu.text2) }
                }
            })
    }
}

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

// ------------------------------------------------------------------ the grid

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Grid(list: List<Item>, columns: Int, chosen: MutableList<String>, inBin: Boolean, onColumns: (Int) -> Unit, open: (Item) -> Unit) {
    val today = remember { LocalDate.now() }
    val days = remember(list) { Days.byDay(list) { it.at } }
    val choosing = chosen.isNotEmpty()
    var pinch by remember { mutableStateOf(1f) }
    LazyVerticalGrid(
        GridCells.Fixed(columns),
        Modifier.fillMaxWidth().padding(horizontal = 2.dp).pointerInput(columns) {
            // Two fingers apart: bigger pictures; together: smaller (like Android's).
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                pinch = 1f
                do {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.changes.count { it.pressed } >= 2) {
                        pinch *= e.calculateZoom()
                        e.changes.forEach { if (it.positionChanged()) it.consume() }
                        if (pinch > 1.35f && columns > 2) { onColumns(columns - 1); pinch = 1f }
                        if (pinch < 0.7f && columns < 5) { onColumns(columns + 1); pinch = 1f }
                    }
                } while (e.changes.any { it.pressed })
            }
        },
        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        days.forEach { (day, inDay) ->
            item(key = "d$day", span = { GridItemSpan(maxLineSpan) }) {
                val all = inDay.all { it.key in chosen }
                Row(Modifier.fillMaxWidth().combinedClickable(
                    onClick = { if (choosing) tickDay(chosen, inDay, all) },
                    onLongClick = { tickDay(chosen, inDay, all) },
                ).padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (choosing) { Tick(all); Spacer(Modifier.width(8.dp)) }
                    Text(Days.title(day, today), color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
            items(inDay, key = { it.key }) { item ->
                Tile(item, item.key in chosen, choosing, inBin,
                    onClick = { if (choosing || inBin) toggle(chosen, item.key) else open(item) },
                    onLong = { toggle(chosen, item.key) })
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(80.dp)) }
    }
}

private fun toggle(chosen: MutableList<String>, key: String) { if (!chosen.remove(key)) chosen.add(key) }
private fun tickDay(chosen: MutableList<String>, day: List<Item>, all: Boolean) {
    if (all) chosen.removeAll(day.map { it.key }.toSet()) else day.forEach { if (it.key !in chosen) chosen.add(it.key) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(item: Item, on: Boolean, choosing: Boolean, inBin: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val image = rememberThumb(item)
    Box(Modifier.aspectRatio(1f).background(Wu.elev2).combinedClickable(onClick = onClick, onLongClick = onLong)) {
        val shrink = if (on) 0.86f else 1f
        image?.let { Image(it, contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().scale(shrink).clip(RoundedCornerShape(if (on) 12.dp else 0.dp))) }
        if (item.video) Badge(Days.length(item.duration), Modifier.align(Alignment.BottomEnd))
        if (inBin && item.expires > 0) {
            val left = ((item.expires - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0)
            Badge("$left j", Modifier.align(Alignment.BottomStart))
        }
        if (item.favorite && !inBin) Icon(Icons.Filled.Favorite, contentDescription = "Favori", tint = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(5.dp).size(15.dp))
        if (choosing || inBin) Box(Modifier.align(Alignment.TopStart).padding(6.dp)) { Tick(on) }
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier) {
    Text(text, color = Color.White, fontFamily = Fonts.digits, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x99000000)).padding(horizontal = 5.dp, vertical = 1.dp))
}

@Composable
private fun Tick(on: Boolean) {
    Box(Modifier.size(22.dp).clip(CircleShape).background(if (on) Wu.teal else Color(0x55000000)).border(2.dp, if (on) Wu.teal else Color.White, CircleShape),
        contentAlignment = Alignment.Center) {
        if (on) Icon(Icons.Filled.Check, contentDescription = "Choisi", tint = Wu.onTeal, modifier = Modifier.size(15.dp))
    }
}

// ------------------------------------------------------------------ folders

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Albums(albums: List<Album>, all: List<Item>, binCount: Int, chosen: MutableList<Long>, open: (Show, Long) -> Unit) {
    val choosing = chosen.isNotEmpty()
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (Media.full) Chip("♥ Favoris · ${all.count { it.favorite }}") { open(Show.FAVORITES, 0) }
                Chip("▶ Vidéos · ${all.count { it.video }}") { open(Show.VIDEOS, 0) }
                if (Media.full) Chip("Corbeille · $binCount") { open(Show.BIN, 0) }
            }
        }
        items(albums, key = { it.bucket }) { a ->
            val on = a.bucket in chosen
            Column(Modifier.combinedClickable(
                onClick = { if (choosing) { if (!chosen.remove(a.bucket)) chosen.add(a.bucket) } else open(Show.ALBUM, a.bucket) },
                onLongClick = { if (!chosen.remove(a.bucket)) chosen.add(a.bucket) },
            )) {
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(Wu.elev2)) {
                    rememberThumb(a.cover, 400)?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().scale(if (on) 0.88f else 1f).clip(RoundedCornerShape(if (on) 12.dp else 0.dp))) }
                    if (choosing) Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { Tick(on) }
                }
                Text(a.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text(Days.count(a.photos, a.videos), color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp)
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(80.dp)) }
    }
}

@Composable
private fun Chip(text: String, onClick: () -> Unit) {
    Text(text, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Wu.elev2).border(1.dp, Wu.line, RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp))
}

@Composable
private fun GalleryTabs(current: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(Wu.surface).padding(4.dp)) {
        listOf("Photos", "Dossiers").forEachIndexed { i, t ->
            val on = i == current
            Text(t, color = if (on) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Color.Transparent).clickable { onSelect(i) }.padding(vertical = 9.dp))
        }
    }
}

/** Offered once: « Gestion des médias », so deleting and moving go without Android's window. */
@Composable
private fun ManagingCard(context: Context) {
    val prefs = remember { context.getSharedPreferences("gallery", Context.MODE_PRIVATE) }
    var later by remember { mutableStateOf(prefs.getBoolean("later", false)) }
    var resumed by remember { mutableStateOf(0) }
    // Given in Android's settings: the card goes on return (read again each time the screen comes back).
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { resumed++; onPauseOrDispose { } }
    val managing = remember(resumed) { Media.managing(context) }
    if (!Media.full || managing || later) return
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Wu.elev1).border(1.dp, Wu.line, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Text("Supprimer et déplacer sans la fenêtre « Autoriser ? » d'Android : active « Gestion des médias » pour WuOS, une seule fois.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Activer", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(50)).background(Wu.teal)
                .clickable { runCatching { context.startActivity(Media.askManaging(context)) } }.padding(horizontal = 16.dp, vertical = 8.dp))
            Text("Plus tard", color = Wu.text2, fontFamily = Fonts.body, modifier = Modifier.clip(RoundedCornerShape(50))
                .clickable { later = true; prefs.edit().putBoolean("later", true).apply() }.padding(horizontal = 16.dp, vertical = 8.dp))
        }
    }
}

// ------------------------------------------------------------------ one at a time

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Viewer(
    list: List<Item>, start: Int, inBin: Boolean, onClose: () -> Unit, onDelete: (Item) -> Unit, onRestore: (Item) -> Unit, onForget: (Item) -> Unit,
    onFavorite: (Item) -> Unit, onMove: (Item, Boolean) -> Unit, onDetails: (Item) -> Unit,
) {
    val context = LocalContext.current
    val pager = rememberPagerState(initialPage = start) { list.size }
    var bars by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, key = { list[it].key }) { page ->
            val item = list[page]
            if (item.video) {
                Box(Modifier.fillMaxSize().clickable { bars = !bars }, contentAlignment = Alignment.Center) {
                    rememberThumb(item, 1024)?.let { Image(it, contentDescription = item.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                    Box(Modifier.size(76.dp).clip(CircleShape).background(Color(0x99000000)).clickable { Media.play(context, item.uri, item.mime) }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Lire", tint = Color.White, modifier = Modifier.size(44.dp))
                    }
                }
            } else Zoomable(item, onTap = { bars = !bars }, onZoom = { if (page == pager.currentPage) zoomed = it })
        }
        val item = list.getOrNull(pager.currentPage) ?: return@Box
        if (bars) {
            Row(Modifier.fillMaxWidth().background(Color(0x88000000)).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRANCE).format(Date(item.at)).replaceFirstChar { it.titlecase() }, color = Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(item.at)) + " · " + item.album, color = Color(0xCCFFFFFF), fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                var menu by remember { mutableStateOf(false) }
                Box {
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable { menu = true }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.MoreVert, contentDescription = "Plus", tint = Color.White) }
                    DropdownMenu(menu, { menu = false }, containerColor = Wu.elev2) {
                        DropdownMenuItem({ Text("Détails", color = Wu.text) }, onClick = { menu = false; onDetails(item) })
                        Media.inFoldUp(context, item.path)?.let { i -> DropdownMenuItem({ Text("Voir dans Fold-Up", color = Wu.text) }, onClick = { menu = false; context.startActivity(i) }) }
                        if (Media.full && !inBin) {
                            DropdownMenuItem({ Text("Déplacer vers…", color = Wu.text) }, onClick = { menu = false; onMove(item, false) })
                            DropdownMenuItem({ Text("Copier vers…", color = Wu.text) }, onClick = { menu = false; onMove(item, true) })
                        }
                    }
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x88000000)).navigationBarsPadding().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                if (inBin) {
                    BarAction(Icons.Filled.Refresh, "Restaurer") { onRestore(item) }
                    BarAction(Icons.Filled.Delete, "Supprimer") { onForget(item) }
                } else {
                    BarAction(Icons.Filled.Share, "Partager") { Media.share(context, listOf(item)) }
                    if (Media.full) BarAction(if (item.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favori") { onFavorite(item) }
                    BarAction(Icons.Filled.Delete, "Supprimer") { onDelete(item) }
                }
            }
        }
    }
}

/** A photo: two fingers zoom, a double touch zooms in or back, a touch shows or hides the bars. */
@Composable
private fun Zoomable(item: Item, onTap: () -> Unit, onZoom: (Boolean) -> Unit) {
    val context = LocalContext.current
    val maxPx = with(LocalDensity.current) { (maxOf(LocalConfiguration.current.screenWidthDp, LocalConfiguration.current.screenHeightDp).dp.toPx() * 1.5f).toInt() }
    val image by produceState(Pictures.cached(item), item.key) { value = Pictures.full(context, item, maxPx) ?: value }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(scale > 1f) { onZoom(scale > 1f) }
    Box(Modifier.fillMaxSize()
        .pointerInput(item.key) {
            detectTapGestures(onTap = { onTap() }, onDoubleTap = { p ->
                if (scale > 1f) { scale = 1f; offset = Offset.Zero }
                else { scale = 2.5f; offset = Offset((size.width / 2f - p.x) * 1.5f, (size.height / 2f - p.y) * 1.5f) }
            })
        }
        .pointerInput(item.key) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val e = awaitPointerEvent()
                    if (e.changes.count { it.pressed } >= 2 || scale > 1f) {
                        scale = (scale * e.calculateZoom()).coerceIn(1f, 6f)
                        val maxX = size.width * (scale - 1) / 2; val maxY = size.height * (scale - 1) / 2
                        offset = if (scale == 1f) Offset.Zero else (offset + e.calculatePan()).let { Offset(it.x.coerceIn(-maxX, maxX), it.y.coerceIn(-maxY, maxY)) }
                        e.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (e.changes.any { it.pressed })
            }
        }, contentAlignment = Alignment.Center) {
        image?.let {
            Image(it, contentDescription = item.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()
                .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y })
        }
    }
}

// ------------------------------------------------------------------ small parts

@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = Wu.text2)
    }
}

@Composable
private fun Actions(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Wu.elev1).padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) { content() }
}

@Composable
private fun Action(icon: ImageVector?, label: String, tint: Color = Wu.text, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp).heightIn(min = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (icon != null) Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        else Text("⇢", color = tint, fontSize = 18.sp, lineHeight = 22.sp)
        Text(label, color = tint, fontFamily = Fonts.body, fontSize = 12.sp)
    }
}

@Composable
private fun BarAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = Color.White)
        Text(label, color = Color.White, fontFamily = Fonts.body, fontSize = 12.sp)
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
}

@Composable
internal fun Ask(text: String, button: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, textAlign = TextAlign.Center)
        Text(button, color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(50)).background(Wu.teal)
            .clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 12.dp))
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row { Text(label, color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.width(96.dp)); Text(value, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp) }
}

/** Where to move or copy: a folder of the phone, or a new one (in Pictures). */
@Composable
private fun Target(albums: List<Album>, title: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var naming by remember { mutableStateOf(false) }
    if (naming) return NameWindow("Nouveau dossier", "", onDismiss) { onPick("Pictures/$it/") }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Wu.elev1,
        title = { Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item {
                    Text("+ Nouveau dossier", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { naming = true }.padding(vertical = 12.dp, horizontal = 4.dp))
                }
                items(albums, key = { it.bucket }) { a ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(a.relPath) }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Wu.elev2)) {
                            rememberThumb(a.cover)?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        }
                        Text(a.name, color = Wu.text, fontFamily = Fonts.body, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Annuler", color = Wu.text2) } })
}

@Composable
private fun NameWindow(title: String, start: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    val name = Days.albumName(text)
    AlertDialog(onDismissRequest = onDismiss, containerColor = Wu.elev1,
        title = { Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text("Nom", color = Wu.muted) },
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Wu.text, unfocusedTextColor = Wu.text, focusedBorderColor = Wu.teal, unfocusedBorderColor = Wu.line, cursorColor = Wu.teal))
        },
        confirmButton = { TextButton({ name?.let(onDone) }, enabled = name != null && name != start) { Text("OK", color = if (name != null) Wu.teal else Wu.muted) } },
        dismissButton = { TextButton(onDismiss) { Text("Annuler", color = Wu.text2) } })
}
