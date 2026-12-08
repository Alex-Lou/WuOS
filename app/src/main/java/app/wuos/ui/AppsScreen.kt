package app.wuos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.wuos.apps.AndroidPage
import app.wuos.apps.AppDetails
import app.wuos.apps.AppStop
import app.wuos.apps.OwnApp
import app.wuos.apps.Installed
import app.wuos.apps.OurSettings
import app.wuos.home.AppInfo
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * « Applications »: every app of the phone, and for each its page in WuOS
 * (version, size, use, permissions, uninstall). What only Android may do
 * (take a permission back, stop it, empty its cache) opens Android's page
 * for that app, one touch away. [start]: the app to show at once (from its menu).
 */
@Composable
fun AppsScreen(model: WuModel, start: String?, onBack: () -> Unit) {
    var shown by rememberSaveable { mutableStateOf(start) }
    val current = shown
    // Opened from an app's menu: back goes back where it came from.
    if (current != null && model.apps.none { it.pkg == current }) {
        LaunchedEffect(current) { if (start != null) onBack() else shown = null } // uninstalled meanwhile
        return
    }
    if (current != null) {
        BackHandler { if (start != null) onBack() else shown = null }
        AppPage(model, current, onBack = { if (start != null) onBack() else shown = null })
    } else {
        AppList(model, onBack, onOpen = { shown = it })
    }
}

private enum class Order(val label: String) { NAME("Nom"), SIZE("Taille"), UNUSED("Peu utilisées") }

/** Android's access to sizes and use: checked again each time WuOS comes back (after Android's page). */
@Composable
private fun rememberCanSeeUse(): Boolean {
    val context = LocalContext.current
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return remember(state) { AppDetails.canSeeUse(context) }
}

@Composable
private fun AppList(model: WuModel, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val canSee = rememberCanSeeUse()
    var query by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf(Order.NAME) }
    val apps = model.apps
    val sizes by produceState(emptyMap<String, Long>(), canSee, apps) {
        if (canSee) value = withContext(Dispatchers.IO) { apps.associate { it.pkg to (AppDetails.size(context, it.pkg)?.total ?: 0L) } }
    }
    val uses by produceState(emptyMap<String, AppDetails.Use>(), canSee) {
        if (canSee) value = withContext(Dispatchers.IO) { AppDetails.uses(context) }
    }
    val list = remember(apps, query, order, sizes, uses) {
        val q = query.trim()
        val found = apps.filter { q.isEmpty() || it.label.contains(q, ignoreCase = true) }
        when (order) {
            Order.NAME -> found.sortedBy { it.label.lowercase() }
            Order.SIZE -> found.sortedByDescending { sizes[it.pkg] ?: 0L }
            Order.UNUSED -> found.sortedBy { uses[it.pkg]?.lastAt ?: 0L }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Applications", onBack)
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            item(key = "search") { SearchField(query, { query = it }, "Chercher une app", Modifier.padding(vertical = 8.dp)) }
            item(key = "order") {
                Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Order.entries.forEach { o ->
                        val on = o == order
                        Text(
                            o.label, color = if (on) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(CircleShape).background(if (on) Wu.teal else Wu.elev2)
                                .clickable(role = Role.Button) { order = o }.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            if (!canSee) item(key = "ask") { UseAccessCard() }
            items(list, key = { it.pkg }) { app -> AppRow(app, sizes[app.pkg], uses[app.pkg], order) { onOpen(app.pkg) } }
        }
    }
}

@Composable
private fun AppRow(app: AppInfo, size: Long?, use: AppDetails.Use?, order: Order, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.pkg, 40.dp, badge = false)
        Text(app.label, color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 14.dp))
        val side = when (order) {
            Order.UNUSED -> use?.let { if (it.lastAt <= 0) "pas cette semaine" else ago(it.lastAt) } ?: ""
            else -> size?.takeIf { it > 0 }?.let(::bytes) ?: ""
        }
        Text(side, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
    }
}

/** Sizes and use need Android's « accès aux données d'utilisation », given once. */
@Composable
private fun UseAccessCard() {
    val context = LocalContext.current
    Card {
        Text("Voir la place et l'utilisation", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text("Android demande d'abord ton accord : dans la liste qui s'ouvre, active WuOS. Rien ne quitte le téléphone.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        WideButton("Autoriser") { AppDetails.askUse(context) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppPage(model: WuModel, pkg: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = model.apps.first { it.pkg == pkg }
    val canSee = rememberCanSeeUse()
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    // Read again when WuOS comes back (a permission changed on Android's page).
    val info by produceState<AppDetails.Info?>(null, pkg, state) { value = withContext(Dispatchers.IO) { AppDetails.info(context, pkg) } }
    val size by produceState<AppDetails.Size?>(null, pkg, canSee, state) {
        if (canSee) value = withContext(Dispatchers.IO) { AppDetails.size(context, pkg) }
    }
    val use by produceState<AppDetails.Use?>(null, pkg, canSee) {
        if (canSee) value = withContext(Dispatchers.IO) { AppDetails.uses(context)[pkg] }
    }
    val android = rememberAndroidPage(model, pkg, app.label)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header(app.label, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                AppIcon(pkg, 64.dp, badge = false)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(app.label, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    info?.version?.takeIf { it.isNotBlank() }?.let { Text("Version $it", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pkg != context.packageName) WideButton("Ouvrir", Modifier.weight(1f)) { model.open(context, pkg) }
                WideButton("Page Android", Modifier.weight(1f), quiet = true) { android() }
            }
            val installed = info != null
            if (AppStop.canStop(pkg, context.packageName, installed, info?.persistent == true)) StopRow(pkg, app.label, android)
            if (pkg in model.ourPackages) OurSettingsCard(pkg)

            if (!canSee) UseAccessCard() else Card {
                Label("Place occupée")
                val s = size
                if (s == null) Line2("…", "") else {
                    Line2("L'app", bytes(s.app))
                    Line2("Ses données", bytes(s.data))
                    Line2("Son cache", bytes(s.cache))
                    Line2("En tout", bytes(s.total), bold = true)
                }
                Label("Cette semaine", Modifier.padding(top = 12.dp))
                val u = use
                Line2("Temps passé", u?.let { duration(it.weekMs) } ?: "jamais")
                Line2("Dernière fois", u?.lastAt?.takeIf { it > 0 }?.let(::ago) ?: "pas cette semaine")
                Note("Vider le cache ou les données : seul Android le peut → « Page Android ».")
            }

            info?.let { i ->
                Card(onClick = android) {
                    Label("Autorisations")
                    if (i.permissions.isEmpty()) Text("Aucune autorisation sensible demandée.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        i.permissions.forEach { g ->
                            Text(
                                (if (g.granted) "✓ " else "") + g.label,
                                color = if (g.granted) Wu.teal else Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(CircleShape).background(if (g.granted) Wu.teal.copy(alpha = 0.14f) else Wu.elev2)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                    Note("✓ : permis. Pour en retirer ou couper ses notifications, touche ici (Android le fait).")
                }
                // One of ours: WuOS updates it (with no question once it is its updater).
                if (pkg in model.ourPackages) Card {
                    Label("Mises à jour")
                    Text(
                        if (i.source == "WuOS") "Par WuOS, sans confirmation d'Android."
                        else "Par WuOS. Android demandera une fois de confier les suivantes à WuOS, puis plus rien.",
                        color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp,
                    )
                    if (pkg in model.updates) {
                        val progress = model.installing[pkg]
                        WideButton(
                            when {
                                progress == null -> "Mettre à jour"
                                progress >= 100 -> "Installation…"
                                else -> "Téléchargement… ${progress.coerceAtLeast(0)} %"
                            },
                            Modifier.padding(top = 10.dp),
                        ) { if (progress == null) model.install(context, pkg) }
                    } else Text("À jour.", color = Wu.teal, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Card {
                    Label("Infos")
                    Line2("Installée le", day(i.installedAt))
                    if (i.updatedAt > i.installedAt) Line2("Mise à jour le", day(i.updatedAt))
                    Line2("Venue de", i.source)
                    Line2("Nom technique", pkg)
                }
                when {
                    pkg == context.packageName -> {}
                    i.system -> Note("App du téléphone : elle ne peut pas être désinstallée (seulement désactivée, depuis la page Android).")
                    else -> WideButton("Désinstaller", quiet = true) { Installed.uninstall(context, pkg) }
                }
            }
        }
    }
}

/**
 * « Page Android »: Android's page for the app, else its list of apps, else
 * its settings ([AndroidPage]); a page counts once WuOS has left the screen
 * (some phones drop the request without a word). Where it landed, said in one line.
 */
@Composable
private fun rememberAndroidPage(model: WuModel, pkg: String, label: String): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    return {
        if (!busy) scope.launch {
            busy = true
            val way = AndroidPage.show(context, pkg) { withTimeoutOrNull(2_500) { model.front.first { !it } } != null }
            busy = false
            AndroidPage.note(way, label)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }
    }
}

/**
 * « Arrêter »: what WuOS may do ([AppStop]), then one line on what it was,
 * and Android's own « Forcer l'arrêt » one touch away for a real app.
 */
@Composable
private fun StopRow(pkg: String, label: String, openAndroid: () -> Unit) {
    val context = LocalContext.current
    var said by remember(pkg) { mutableStateOf<String?>(null) }
    val window = OwnApp.ofPkg(pkg) != null
    Card {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton(if (window) "Fermer sa fenêtre" else "Arrêter", Modifier.weight(1f), quiet = true) {
                said = AppStop.said(AppStop.stop(context, pkg), label)
            }
            if (!window) WideButton("Forcer l'arrêt (Android)", Modifier.weight(1f), quiet = true) { openAndroid() }
        }
        said?.let { Note(it) }
    }
}

/** One of our apps' own settings, as it tells them (none shown if it has none for WuOS). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OurSettingsCard(pkg: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reads by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<OurSettings.Row?>(null) }
    val rows by produceState<List<OurSettings.Row>?>(null, pkg, reads) { value = withContext(Dispatchers.IO) { OurSettings.list(context, pkg) } }
    val list = rows?.takeIf { it.isNotEmpty() } ?: return
    fun send(work: () -> Boolean) = scope.launch {
        failed = !withContext(Dispatchers.IO) { work() }
        reads++
    }
    Card {
        Label("Réglages de l'app")
        list.forEach { r ->
            when (r.kind) {
                "switch" -> Toggle(r.label, r.value == "true") { on -> send { OurSettings.set(context, pkg, r.key, on.toString()) } }
                "choice" -> {
                    Text(r.label, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 6.dp))
                    FlowRow(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        r.choices.forEachIndexed { i, key ->
                            val on = key == r.value
                            Text(
                                r.labels.getOrElse(i) { key },
                                color = if (on) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(CircleShape).background(if (on) Wu.teal else Wu.elev2)
                                    .clickable(role = Role.RadioButton) { if (!on) send { OurSettings.set(context, pkg, r.key, key) } }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                "action" -> WideButton(r.label, Modifier.padding(top = 10.dp), quiet = true) {
                    if (r.confirm.isNotBlank()) asking = r else send { OurSettings.run(context, pkg, r.key) }
                }
            }
            if (r.note.isNotBlank()) Text(r.note, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp, top = 4.dp))
        }
        if (failed) Note("L'app n'a pas accepté ce changement.")
    }
    asking?.let { r ->
        AlertDialog(
            onDismissRequest = { asking = null },
            containerColor = Wu.elev1,
            text = { Text(r.confirm, color = Wu.text, fontFamily = Fonts.body) },
            confirmButton = {
                TextButton(onClick = { asking = null; send { OurSettings.run(context, pkg, r.key) } }) {
                    Text(r.label, color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Annuler", color = Wu.text, fontFamily = Fonts.body) } },
        )
    }
}

@Composable
private fun Card(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Wu.surface).border(1.dp, Wu.line, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp),
        content = content,
    )
}

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) = MonoLabel(text, modifier.padding(bottom = 6.dp))

@Composable
private fun Line2(left: String, right: String, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(left, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(right, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Note(text: String) = Text(text, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))

private fun bytes(b: Long): String = when {
    b >= 1L shl 30 -> String.format("%.1f Go", b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> String.format("%.0f Mo", b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> String.format("%.0f Ko", b / (1L shl 10).toDouble())
    else -> "$b o"
}

private fun duration(ms: Long): String {
    val min = ms / 60_000
    return when {
        min < 1 -> "moins d'une minute"
        min < 60 -> "$min min"
        else -> "${min / 60} h ${"%02d".format(min % 60)}"
    }
}

private fun day(at: Long): String = DateFormat.getDateInstance(DateFormat.LONG).format(Date(at))

private fun ago(at: Long): String {
    val days = (System.currentTimeMillis() - at) / (24 * 3600 * 1000)
    return when (days) {
        0L -> "aujourd'hui"
        1L -> "hier"
        else -> "il y a $days jours"
    }
}
