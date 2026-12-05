package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.dash.DeviceState
import app.wuos.dash.Journal
import app.wuos.dash.Logcat
import app.wuos.security.SecurityStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Dash's tabs, left to right. */
enum class DashTab(val title: String) {
    OVERVIEW("Vue générale"), MEMOCAT("MemoCat"), MEMOCHAT("MemoChat"), PHONE("Téléphone"), WUOS("Journal"), ANDROID("Android"),
}

/**
 * Dash: everything live in one place. MemoCat's console (its link, its
 * labyrinth), MemoChat (same server: its logs come with the server's next
 * step), the phone right now, the journal (WuOS and our apps), Android's logs. [tab] is kept by the
 * caller (it stays when coming back from the labyrinth or the report).
 */
@Composable
fun DashScreen(
    store: SecurityStore, tab: DashTab, onTab: (DashTab) -> Unit, onBack: () -> Unit,
    onOpenLabyrinth: () -> Unit, onOpenReport: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Journal.load(context) } }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Dash", onBack) { if (store.signedIn) LinkBadge(store.link) }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DashTab.entries.forEach { t -> Chip(t.title, t == tab) { onTab(t) } }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                DashTab.OVERVIEW -> Overview(store, onTab)
                DashTab.MEMOCAT -> { WatchSecurity(store); SecurityBody(store, onOpenLabyrinth, onOpenReport) }
                DashTab.MEMOCHAT -> MemoChat()
                DashTab.PHONE -> Phone()
                DashTab.WUOS -> WuosJournal()
                DashTab.ANDROID -> AndroidLogs()
            }
        }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, color: Color = Wu.teal, onClick: () -> Unit) {
    Text(
        text, color = if (on) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) color else Wu.surface)
            .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

// ------------------------------------------------------------ Overview --

@Composable
private fun Overview(store: SecurityStore, onTab: (DashTab) -> Unit) {
    WatchSecurity(store)
    val now = rememberNow()
    val live = rememberDevice()
    val entries by Journal.entries.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(store.waiting, key = { "entry-" + it.id }) { EntryRequestCard(store, it, now) }
        item { MonoLabel("MemoCat") }
        item { SecurityWidget(store) { onTab(DashTab.MEMOCAT) } }
        store.overview?.let { o -> item { SecurityMaze(o, store, now) } }
        item { MonoLabel("MemoChat") }
        item {
            WuCard(Modifier.fillMaxWidth(), onClick = { onTab(DashTab.MEMOCHAT) }) {
                Text("Ses connexions et ses logs arriveront ici avec la prochaine étape du serveur.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
            }
        }
        item { MonoLabel("Téléphone") }
        item {
            WuCard(Modifier.fillMaxWidth(), onClick = { onTab(DashTab.PHONE) }) {
                val d = live.state
                if (d == null) Text("…", color = Wu.text2, fontFamily = Fonts.body)
                else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Line("Batterie", (d.battery?.let { "$it %" } ?: "?") + if (d.charging) " · en charge" else "")
                    Line("Réseau", (d.network ?: "aucun") + " · ↓ ${rate(live.down)} ↑ ${rate(live.up)}")
                    Line("Mémoire libre", DeviceState.size(d.ramFree) + " / " + DeviceState.size(d.ramTotal))
                }
            }
        }
        item { MonoLabel("Journal (WuOS et nos apps)") }
        item {
            WuCard(Modifier.fillMaxWidth(), onClick = { onTab(DashTab.WUOS) }) {
                val last = entries.takeLast(6).asReversed()
                if (last.isEmpty()) Text("Rien encore.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { last.forEach { JournalRow(it, compact = true) } }
            }
        }
        item { Box(Modifier.height(16.dp)) }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row {
        Text(label, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.width(120.dp))
        Text(value, color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ------------------------------------------------------------ MemoChat --

@Composable
private fun MemoChat() {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        WuCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Bientôt en direct", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    "MemoChat est sur le même serveur que MemoCat. Ses connexions, ses tentatives et ses logs arriveront ici, " +
                        "avec le même compte console, dès que le serveur les enverra.",
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 19.sp,
                )
            }
        }
    }
}

// --------------------------------------------------------------- Phone --

/** A reading of the phone, and the network's rate (bytes per second) since the one before. */
private class Live(val state: DeviceState?, val down: Long, val up: Long)

/** The phone, read every 2 s while on screen. */
@Composable
private fun rememberDevice(): Live {
    val context = LocalContext.current
    val on = rememberOnScreen()
    val live by produceState(Live(null, 0, 0), on) {
        var before: DeviceState? = null
        while (on) {
            val d = withContext(Dispatchers.IO) { DeviceState.read(context) }
            val b = before
            val secs = if (b != null) ((d.at - b.at) / 1000.0).coerceAtLeast(0.5) else 1.0
            value = Live(d, if (b != null) ((d.rx - b.rx).coerceAtLeast(0) / secs).toLong() else 0, if (b != null) ((d.tx - b.tx).coerceAtLeast(0) / secs).toLong() else 0)
            before = d
            delay(2000)
        }
    }
    return live
}

private fun rate(bytesPerSecond: Long) = DeviceState.size(bytesPerSecond) + "/s"

@Composable
private fun Phone() {
    val live = rememberDevice()
    val d = live.state
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (d == null) { item { Text("…", color = Wu.text2, fontFamily = Fonts.body) }; return@LazyColumn }
        item {
            Gauge("Batterie", (d.battery?.let { "$it %" } ?: "?") + (if (d.charging) " · en charge" else "") + (d.temperature?.let { " · %.1f °C".format(it).replace('.', ',') } ?: ""),
                (d.battery ?: 0) / 100f, if ((d.battery ?: 100) <= 15 && !d.charging) Wu.danger else Wu.teal)
        }
        item {
            val used = d.ramTotal - d.ramFree
            Gauge("Mémoire", DeviceState.size(used) + " utilisés sur " + DeviceState.size(d.ramTotal), if (d.ramTotal > 0) used.toFloat() / d.ramTotal else 0f)
        }
        item {
            val used = d.storageTotal - d.storageFree
            Gauge("Stockage", DeviceState.size(d.storageFree) + " libres sur " + DeviceState.size(d.storageTotal), if (d.storageTotal > 0) used.toFloat() / d.storageTotal else 0f,
                if (d.storageTotal > 0 && d.storageFree < d.storageTotal / 20) Wu.danger else Wu.teal)
        }
        item {
            WuCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Réseau", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Line("Connexion", d.network ?: "aucune")
                    Line("Reçu", rate(live.down))
                    Line("Envoyé", rate(live.up))
                    Line("Depuis le démarrage", "↓ " + DeviceState.size(d.rx) + " · ↑ " + DeviceState.size(d.tx))
                }
            }
        }
        item {
            val h = d.uptime / 3_600_000
            val m = d.uptime / 60_000 % 60
            WuCard(Modifier.fillMaxWidth()) { Line("Allumé depuis", if (h >= 24) "${h / 24} j ${h % 24} h" else "$h h $m min") }
        }
        item { Box(Modifier.height(16.dp)) }
    }
}

@Composable
private fun Gauge(title: String, value: String, fraction: Float, color: Color = Wu.teal) {
    WuCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(value, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(Wu.elev2)) {
                Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).clip(RoundedCornerShape(50)).background(color))
            }
        }
    }
}

// ---------------------------------------------------------------- WuOS --

private val clock = DateTimeFormatter.ofPattern("HH:mm:ss")
private val day = DateTimeFormatter.ofPattern("dd/MM HH:mm:ss")

private fun levelColor(level: Journal.Level) = when (level) {
    Journal.Level.ERROR -> Wu.danger
    Journal.Level.WARN -> Amber
    Journal.Level.INFO -> Wu.teal
}

@Composable
private fun JournalRow(e: Journal.Entry, compact: Boolean = false) {
    val at = Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault())
    val today = at.toLocalDate() == java.time.LocalDate.now()
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 6.dp).size(7.dp).clip(CircleShape).background(levelColor(e.level)))
        Text((if (today) clock else day).format(at), color = Wu.muted, fontFamily = Fonts.mono, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
        Text(e.source, color = levelColor(e.level), fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
        Text(
            e.text, color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp).weight(1f),
            maxLines = if (compact) 1 else 6, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WuosJournal() {
    val context = LocalContext.current
    val entries by Journal.entries.collectAsState()
    var level by rememberSaveable { mutableStateOf<Journal.Level?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val shown = remember(entries, level) { entries.filter { level == null || it.level == level }.asReversed() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip("Tout", level == null) { level = null }
            Chip("Attention", level == Journal.Level.WARN, Amber) { level = Journal.Level.WARN }
            Chip("Erreurs", level == Journal.Level.ERROR, Wu.danger) { level = Journal.Level.ERROR }
            Box(Modifier.weight(1f))
            Text(
                if (confirm) "Sûr ?" else "Vider", color = if (confirm) Wu.danger else Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                    if (confirm) { Journal.clear(context); confirm = false } else confirm = true
                }.padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }
        if (shown.isEmpty()) {
            Text("Rien ici pour l'instant. Les appels, les SMS, les mises à jour, la console, les plantages de WuOS et ce que nos apps envoient s'écrivent ici, en direct.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { "${it.at}-${it.source}-${it.text.hashCode()}" }) { JournalRow(it) }
        }
    }
}

// ------------------------------------------------------------- Android --

private fun logColor(level: Char) = when (level) {
    'E', 'F' -> Wu.danger
    'W' -> Amber
    'I' -> Wu.teal
    else -> Wu.muted
}

/** Android's logs, live while on screen (the last 1 000 lines). */
@Composable
private fun AndroidLogs() {
    val context = LocalContext.current
    val granted = remember { context.checkSelfPermission(android.Manifest.permission.READ_LOGS) == android.content.pm.PackageManager.PERMISSION_GRANTED }
    var min by rememberSaveable { mutableStateOf('I') }
    var search by rememberSaveable { mutableStateOf("") }
    var paused by remember { mutableStateOf(false) }
    val pausedNow = androidx.compose.runtime.rememberUpdatedState(paused)
    val on = rememberOnScreen()
    val lines by produceState(emptyList<Logcat.Line>(), on) {
        if (!on) return@produceState // left: the reading stops (its process ends)
        val process = withContext(Dispatchers.IO) { runCatching { ProcessBuilder(*Logcat.command()).redirectErrorStream(true).start() }.getOrNull() } ?: return@produceState
        val lock = Any()
        val incoming = ArrayList<Logcat.Line>()
        Thread {
            runCatching { process.inputStream.bufferedReader().forEachLine { l -> Logcat.parse(l)?.let { synchronized(lock) { incoming += it; if (incoming.size > 2000) incoming.subList(0, incoming.size - 1000).clear() } } } }
        }.apply { isDaemon = true; start() }
        try {
            while (true) {
                delay(300)
                if (pausedNow.value) continue
                val add = synchronized(lock) { if (incoming.isEmpty()) null else ArrayList(incoming).also { incoming.clear() } }
                if (add != null) value = (value + add).takeLast(1000)
            }
        } finally {
            process.destroy()
        }
    }
    val shown = remember(lines, min, search) {
        val q = search.trim()
        lines.filter { Logcat.rank(it.level) >= Logcat.rank(min) && (q.isEmpty() || it.tag.contains(q, true) || it.message.contains(q, true)) }.asReversed()
    }
    Column(Modifier.fillMaxSize()) {
        if (!granted) WuCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Seulement les logs de WuOS", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text("Pour tout voir, une fois, depuis un ordinateur relié en USB (débogage activé) :", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(Logcat.GRANT, color = Wu.teal, fontFamily = Fonts.mono, fontSize = 12.sp)
                }
                Text("Puis rouvre cet onglet.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Chip("Tout", min == 'V') { min = 'V' }
            Chip("Info", min == 'I') { min = 'I' }
            Chip("Attention", min == 'W', Amber) { min = 'W' }
            Chip("Erreurs", min == 'E', Wu.danger) { min = 'E' }
            Chip(if (paused) "Reprendre" else "Pause", paused) { paused = !paused }
        }
        Box(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            if (search.isEmpty()) Text("Chercher (tag ou texte)", color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp)
            androidx.compose.foundation.text.BasicTextField(
                search, { search = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = androidx.compose.ui.text.TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Wu.teal),
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (shown.isEmpty()) item { Text(if (lines.isEmpty()) "…" else "Rien avec ce filtre.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp) }
            items(shown) { l ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(clock.format(Instant.ofEpochMilli(l.at).atZone(ZoneId.systemDefault())), color = Wu.muted, fontFamily = Fonts.mono, fontSize = 11.sp)
                        Text(" ${l.level} ", color = logColor(l.level), fontFamily = Fonts.mono, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        Text(l.tag, color = logColor(l.level), fontFamily = Fonts.mono, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(l.message, color = Wu.text, fontFamily = Fonts.mono, fontSize = 12.sp, maxLines = 8, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
