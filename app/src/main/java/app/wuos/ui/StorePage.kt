package app.wuos.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.apps.AndroidPage
import app.wuos.apps.AppStop
import app.wuos.apps.InstallFlow
import app.wuos.apps.Installed
import app.wuos.apps.OwnerTools
import app.wuos.apps.PastVersion
import app.wuos.apps.Store
import app.wuos.apps.StoreModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * An app's page in Wu Store: its big icon, name and what it is; the version
 * on the phone against the newest one; what can be done with it; and the
 * builds kept on our server (« Versions précédentes »), when there are some.
 */
@Composable
internal fun StorePage(store: StoreModel, pkg: String, onBack: () -> Unit) {
    val item = store.item(pkg)
    if (item == null) {
        LaunchedEffect(pkg) { onBack() }
        return
    }
    LaunchedEffect(pkg) { store.loadVersions(pkg) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        val latest = store.releases[pkg]?.let { OwnerTools.forRelease(item.app.name, it) }
        Header(item.app.name, onBack) { if (latest != null) OwnerMenu(store, pkg, latest) }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PageTop(store, item)
            VersionsCard(store, item)
            GrabCard(store)
            Actions(store, item)
            store.rollbackWaiting?.takeIf { it.first == pkg }?.let { (_, v) ->
                StoreNote("Confirme la désinstallation dans la fenêtre d'Android : ${v.label} s'installera ensuite toute seule.")
            }
            if (item.kind != StoreModel.Kind.SELF) store.versions[pkg]?.takeIf { it.isNotEmpty() }?.let { PastVersions(store, item, it) }
        }
    }
}

/** The big icon, the name, its state and the one line on what it is. */
@Composable
private fun PageTop(store: StoreModel, item: StoreModel.Item) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StoreIcon(store, item, 96.dp)
        Text(item.app.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 24.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            StateChip(store.chip(item.pkg))
            item.app.badge?.let { Badge(it) }
        }
        item.app.desc?.let { Text(it, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, textAlign = TextAlign.Center) }
        item.app.note?.let { StoreNote(it) }
    }
}

/** On the phone, and the newest out (version and build, size, date when known). */
@Composable
private fun VersionsCard(store: StoreModel, item: StoreModel.Item) {
    val phone = store.onPhone[item.pkg]
    val release = store.releases[item.pkg]
    StoreBox {
        KeyValue("Sur le téléphone", phone?.let { Store.versionLine(it.version, it.code) } ?: "Pas installée")
        KeyValue("Dernière version", release?.let { Store.tagLine(it.tag) } ?: if (store.refreshing) "Recherche…" else "Inconnue pour l'instant")
        release?.size?.let { KeyValue("Taille", InstallFlow.bytes(it)) }
        release?.let { r -> day(r.publishedAt)?.let { KeyValue("Publiée le", it) } }
        if (release?.remembered == true) StoreNote("D'après la dernière vérification (pas de réponse en ligne).")
    }
}

/** What can be done: install or update, open, stop, Android's page, uninstall. */
@Composable
private fun Actions(store: StoreModel, item: StoreModel.Item) {
    val context = LocalContext.current
    val pkg = item.pkg
    val installed = store.installed(pkg)
    val self = item.kind == StoreModel.Kind.SELF
    val androidPage = rememberStoreAndroidPage(store, pkg, item.app.name)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            store.busy(pkg) -> WideButton("Voir l'installation") { store.showPanel() }
            store.hasUpdate(pkg) -> WideButton(if (self) "Mettre à jour ${item.app.name} (il redémarre)" else "Mettre à jour") { store.install(pkg) }
            !installed && store.releases[pkg] != null -> WideButton("Installer") { store.install(pkg) }
            !installed -> WideButton("Chercher à nouveau", quiet = true) { store.refresh() }
        }
        if (installed && !self) WideButton("Ouvrir", quiet = true) { if (!Installed.launch(context, pkg)) store.say("${item.app.name} ne s'ouvre pas.") }
        if (installed) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (AppStop.canStop(pkg, context.packageName, installed = true, persistent = false)) {
                WideButton("Arrêter", Modifier.weight(1f), quiet = true) { store.say(AppStop.said(AppStop.stop(context, pkg), item.app.name)) }
            }
            WideButton("Page Android", Modifier.weight(1f), quiet = true, onClick = androidPage)
        }
        if (installed && !self) WideButton("Désinstaller", quiet = true) { store.uninstall(context, pkg) }
    }
}

/** Android's page for the app ([AndroidPage]); it counts once the store has left the screen. */
@Composable
private fun rememberStoreAndroidPage(store: StoreModel, pkg: String, label: String): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    return {
        if (!busy) scope.launch {
            busy = true
            val way = AndroidPage.show(context, pkg) { withTimeoutOrNull(2_500) { store.front.first { !it } } != null }
            busy = false
            AndroidPage.note(way, label)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }
    }
}

/**
 * « Versions précédentes »: each build kept on our server. Going back to an
 * older one needs the app uninstalled first: said plainly, then confirmed.
 */
@Composable
private fun PastVersions(store: StoreModel, item: StoreModel.Item, list: List<PastVersion>) {
    val context = LocalContext.current
    var asking by remember { mutableStateOf<PastVersion?>(null) }
    MonoLabel("Versions précédentes", Modifier.padding(start = 4.dp))
    StoreBox {
        list.forEachIndexed { i, v ->
            if (i > 0) Separator()
            PastRow(store, item.pkg, item.app.name, item.folder, v, Store.rollback(v, store.onPhone[item.pkg]?.code, self = false)) { plan ->
                if (plan == Store.Rollback.UNINSTALL_FIRST) asking = v else store.installPast(context, item.pkg, v)
            }
        }
    }
    asking?.let { v ->
        AlertDialog(
            onDismissRequest = { asking = null },
            containerColor = Wu.elev1,
            title = { Text("Revenir à ${v.label} ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    Store.ROLLBACK_WARNING + " Android demande d'abord de désinstaller ${item.app.name}, puis cette version s'installe ici, vérifiée.",
                    color = Wu.text2, fontFamily = Fonts.body,
                )
            },
            confirmButton = {
                TextButton(onClick = { asking = null; store.installPast(context, item.pkg, v) }) {
                    Text("Désinstaller puis installer", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Annuler", color = Wu.text, fontFamily = Fonts.body) } },
        )
    }
}

/** One build: its version, size and date, and what touching it does. */
@Composable
private fun PastRow(store: StoreModel, pkg: String, app: String, folder: String, v: PastVersion, plan: Store.Rollback, onPick: (Store.Rollback) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(v.label, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(listOfNotNull(InstallFlow.bytes(v.size), day(v.date)).joinToString(" · "), color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
        }
        val label = when (plan) {
            Store.Rollback.INSTALL -> "Installer"
            Store.Rollback.UPDATE -> "Mettre à jour"
            Store.Rollback.UNINSTALL_FIRST -> "Revenir"
            Store.Rollback.CURRENT -> null
            Store.Rollback.REFUSED -> null
        }
        if (store.ownerTools) Box(Modifier.padding(end = 8.dp)) { OwnerMenu(store, pkg, OwnerTools.forPast(app, folder, v)) }
        if (label != null) Text(
            label, color = if (plan == Store.Rollback.UNINSTALL_FIRST) Wu.text else Wu.onTeal,
            fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
            modifier = Modifier.press { onPick(plan) }.clip(RoundedCornerShape(50))
                .background(if (plan == Store.Rollback.UNINSTALL_FIRST) Wu.elev2 else Wu.teal).padding(horizontal = 12.dp, vertical = 6.dp),
        ) else if (plan == Store.Rollback.CURRENT) StateChip(Store.Chip.INSTALLED)
    }
}

// ------------------------------------------------------------ bits shared by the store's pages

/** A rounded box of the store's pages. */
@Composable
internal fun StoreBox(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Wu.surface).border(1.dp, Wu.line, shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
internal fun KeyValue(key: String, value: String) {
    Row {
        Text(key, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(value, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, textAlign = TextAlign.End)
    }
}

@Composable
internal fun StoreNote(text: String) = Text(text, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)

@Composable
private fun Separator() = Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).height(1.dp).background(Wu.line))

/** « 8 déc. 2026 », or null when the date is not known. */
internal fun day(at: Long?): String? =
    at?.takeIf { it > 0 }?.let { DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.FRANCE).format(Date(it)) }
