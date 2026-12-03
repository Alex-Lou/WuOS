package app.wuos.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.apps.Family
import app.wuos.apps.Web
import app.wuos.home.Prefs
import app.wuos.home.frequent
import app.wuos.home.reorderDock
import app.wuos.home.search
import app.wuos.system.Device
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Locale

/**
 * The living home: the time, the next alarm, storage, shortcuts to our
 * apps, the search and the dock. Swipe up (or tap the hint) for the drawers.
 */
@Composable
fun HomeScreen(
    model: WuModel,
    query: String,
    onQuery: (String) -> Unit,
    onOpenDrawers: () -> Unit,
    onSettings: () -> Unit,
    onAppMenu: (String) -> Unit,
) {
    val context = LocalContext.current
    // Alarm and storage are read again each time the home comes back.
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose { }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onVerticalDrag = { _, dy -> total += dy },
                    onDragEnd = { if (total < -60.dp.toPx()) onOpenDrawers() },
                )
            },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.Top) {
            Clock(model.prefs.clock, Modifier.weight(1f))
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Réglages", role = Role.Button, onClick = onSettings),
                contentAlignment = Alignment.Center,
            ) {
                WolfMark(Modifier.size(34.dp))
                // A small gear on the wolf: it is where the settings are.
                Icon(
                    Icons.Filled.Settings, contentDescription = null, tint = Wu.text2,
                    modifier = Modifier.align(Alignment.BottomEnd).size(16.dp).clip(CircleShape).background(Wu.bg).padding(1.dp),
                )
            }
        }
        UpdatePill(Modifier.padding(start = 20.dp, top = 8.dp))
        SearchField(
            query, onQuery, "Apps, web…",
            Modifier.padding(horizontal = 16.dp).padding(top = 14.dp),
            onGo = { search(model.apps, query).firstOrNull()?.let { model.open(context, it.pkg) } },
        )

        if (query.isNotBlank()) {
            SearchResults(model, query, onAppMenu, Modifier.weight(1f))
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 12.dp)) {
                Widgets(model, resumed)
                if (model.prefs.showFrequent) Frequent(model, onAppMenu)
            }
            Text(
                "⌃  glisse pour ouvrir les tiroirs",
                color = Wu.muted,
                fontFamily = Fonts.body,
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onOpenDrawers)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
            Dock(model, onAppMenu)
        }
    }
}

/** 24 h or 12 h, as set in the settings ("Système": as the phone). */
@Composable
private fun is24h(clock: Prefs.Clock): Boolean {
    val context = LocalContext.current
    return when (clock) {
        Prefs.Clock.SYSTEM -> DateFormat.is24HourFormat(context)
        Prefs.Clock.H24 -> true
        Prefs.Clock.H12 -> false
    }
}

private fun timeOf(millis: Long, h24: Boolean): String =
    java.text.SimpleDateFormat(if (h24) "HH:mm" else "h:mm", Locale.FRENCH).format(millis)

private fun amPm(millis: Long): String =
    if (Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"

/** Big time and the date; moves on each minute. */
@Composable
private fun Clock(clock: Prefs.Clock, modifier: Modifier) {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000 - value % 60_000 + 50)
        }
    }
    val h24 = is24h(clock)
    val date = java.text.SimpleDateFormat("EEEE d MMMM", Locale.FRENCH).format(now).replaceFirstChar { it.titlecase(Locale.FRENCH) }
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(timeOf(now, h24), color = Wu.text, fontFamily = Fonts.display, fontWeight = FontWeight.Bold, fontSize = 60.sp, letterSpacing = (-2).sp, lineHeight = 62.sp)
            if (!h24) Text(amPm(now), color = Wu.text2, fontFamily = Fonts.display, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
        }
        Text(date, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
    }
}

@Composable
private fun Widgets(model: WuModel, resumed: Int) {
    val context = LocalContext.current
    val prefs = model.prefs
    val alarm = remember(resumed) { Device.nextAlarm(context) }
    val used = remember(resumed) { Device.storageUsed() }
    val h24 = is24h(prefs.clock)

    if (prefs.showAlarm || prefs.showStorage) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (prefs.showAlarm) WuCard(
            Modifier.weight(1f),
            onClick = {
                val show = alarm?.show
                if (show != null) runCatching { show.send() } else model.open(context, Family.CLOCK)
            },
        ) {
            Column {
                MonoLabel("Réveil")
                Text(
                    alarm?.let { timeOf(it.atMillis, h24) + if (h24) "" else " " + amPm(it.atMillis) } ?: "—",
                    color = Wu.text, fontFamily = Fonts.display, fontWeight = FontWeight.Bold, fontSize = 26.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Text(alarm?.let { dayOf(it.atMillis) } ?: "aucun réveil", color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
            }
        }
        if (prefs.showStorage) WuCard(Modifier.weight(1f), onClick = { model.open(context, Family.FILES) }) {
            Column {
                MonoLabel("Stockage")
                Text("${(used * 100).toInt()} %", color = Wu.text, fontFamily = Fonts.display, fontWeight = FontWeight.Bold, fontSize = 26.sp, modifier = Modifier.padding(top = 4.dp))
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(Wu.elev3)) {
                    Box(Modifier.fillMaxWidth(used.coerceIn(0f, 1f)).height(5.dp).clip(CircleShape).background(Wu.tealGlow))
                }
            }
        }
    }

    // Shortcuts to our apps, only those installed.
    val shortcuts = listOf(
        Triple("+  Note", Family.NOTES, "Kit-nNote"),
        Triple("Réveils", Family.CLOCK, "MemoClock"),
        Triple("Fichiers", Family.FILES, "Fold-Up"),
    ).filter { model.isInstalled(it.second) }
    if (prefs.showShortcuts && shortcuts.isNotEmpty()) {
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            shortcuts.forEach { (label, pkg, name) ->
                Text(
                    label,
                    color = Wu.text,
                    fontFamily = Fonts.body,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Wu.elev2)
                        .border(1.dp, Wu.elev3, RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = "Ouvrir $name", role = Role.Button) { model.open(context, pkg) }
                        .padding(vertical = 11.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** "aujourd'hui", "demain", or the weekday. */
private fun dayOf(millis: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = millis }
    val today = Calendar.getInstance()
    val diff = day.get(Calendar.DAY_OF_YEAR) - today.get(Calendar.DAY_OF_YEAR) +
        365 * (day.get(Calendar.YEAR) - today.get(Calendar.YEAR))
    return when (diff) {
        0 -> "aujourd'hui"
        1 -> "demain"
        else -> java.text.SimpleDateFormat("EEEE", Locale.FRENCH).format(millis)
    }
}

/** "Souvent utilisées": the apps you open most from WuOS. */
@Composable
private fun Frequent(model: WuModel, onAppMenu: (String) -> Unit) {
    val context = LocalContext.current
    val apps = remember(model.layout, model.apps) { frequent(model.layout, model.apps, 8) }
    MonoLabel("Souvent utilisées", Modifier.padding(start = 4.dp, top = 18.dp, bottom = 10.dp))
    if (apps.isEmpty()) {
        Text(
            "Les apps que tu ouvres depuis WuOS viendront se mettre ici.",
            color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp),
        )
        return
    }
    TileGrid(apps) { app ->
        Tile(app.label, onClick = { model.open(context, app.pkg) }, onLongClick = { onAppMenu(app.pkg) }) { AppIcon(app.pkg) }
    }
}

/** The apps always at hand (4 or 5). Long-press and slide to reorder, long-press alone for the menu. */
@Composable
private fun Dock(model: WuModel, onAppMenu: (String) -> Unit) {
    val context = LocalContext.current
    val apps = model.layout.dock.mapNotNull { pkg -> model.apps.firstOrNull { it.pkg == pkg } }
    if (apps.isEmpty()) {
        Spacer(Modifier.height(12.dp))
        return
    }
    ReorderTiles(
        apps, key = { it.pkg }, label = { it.label },
        onOpen = { model.open(context, it.pkg) },
        onMenu = { onAppMenu(it.pkg) },
        onReorder = { model.update(reorderDock(model.layout, it)) },
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Wu.elev2.copy(alpha = 0.92f))
            .border(1.dp, Wu.elev3, RoundedCornerShape(24.dp))
            .padding(vertical = 8.dp),
        // Equal cells: 5 tiles fit too (a cell narrower than a tile cuts the label, never overlaps).
        arrange = { list, cell ->
            Row(Modifier.fillMaxWidth()) {
                list.forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { cell(it) } }
            }
        },
    ) { app -> TileFace(app.label) { AppIcon(app.pkg) } }
}

/** Matching apps, then "search the web". Shared by the home and the drawers. */
@Composable
fun SearchResults(model: WuModel, query: String, onAppMenu: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val found = remember(query, model.apps) { search(model.apps, query) }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        if (found.isEmpty()) {
            Text("Aucune app ne s'appelle comme ça.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
        } else {
            TileGrid(found) { app ->
                Tile(app.label, onClick = { model.open(context, app.pkg) }, onLongClick = { onAppMenu(app.pkg) }) { AppIcon(app.pkg) }
            }
        }
        WuCard(Modifier.padding(top = 18.dp).fillMaxWidth(), onClick = { Web.search(context, query) }) {
            Text("Chercher « ${query.trim()} » sur le web", color = Wu.cyan, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
    }
}
