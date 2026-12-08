package app.wuos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import app.wuos.control.ControlDevice
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.apps.AutoUpdate
import app.wuos.apps.InstallFlow
import app.wuos.apps.Installed
import app.wuos.apps.Installer
import app.wuos.apps.Store
import app.wuos.apps.StoreModel

/** The page shown instead of an app's: WuLink, for the PC. */
internal const val STORE_PC = "store:pc"

/** An installed app's icon, as the app showing the store draws it (WuOS: in the bubble chosen in Personnaliser). */
internal val LocalStoreIcon = staticCompositionLocalOf<@Composable (pkg: String, size: Dp) -> Unit> { { _, size -> Box(Modifier.size(size)) } }

/**
 * « Wu Store », WuOS's store of our apps, in a window of its own: the home
 * (updates, installed, to discover, and WuLink for the PC), each app's page,
 * and WuOS's install card over them while an install goes on. Wu Store on
 * its own (wustore/) shows the same screen: [appIcon] draws an installed
 * app's icon; [standalone]: no WuOS wordmark nor WuLink (the PC's is WuOS's),
 * and « Mises à jour automatiques » behind a small ⚙ in the corner.
 */
@Composable
fun StoreScreen(
    store: StoreModel,
    onBack: () -> Unit,
    appIcon: @Composable (pkg: String, size: Dp) -> Unit,
    standalone: Boolean = false,
) {
    CompositionLocalProvider(LocalStoreIcon provides appIcon) { StoreWindow(store, onBack, standalone) }
}

@Composable
private fun StoreWindow(store: StoreModel, onBack: () -> Unit, standalone: Boolean) {
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    // Back from Android's « Installer des applis inconnues », allowed: the install goes on by itself.
    LifecycleResumeEffect(store.flow?.phase) {
        if (store.flow?.phase == InstallFlow.Phase.ALLOW && Installer.allowed(context)) store.retry()
        onPauseOrDispose { }
    }
    // Quarantined by the owner's Tower (only once this phone joined it): the Store stays closed, calmly.
    if (!remember { ControlDevice.storeAllowed(context) }) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Header("Wu Store", onBack)
            TowerRestrictedBanner(Modifier.padding(16.dp))
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        when (val page = shown) {
            null -> StoreHome(store, onBack, standalone, onOpen = { shown = it })
            STORE_PC -> {
                BackHandler { shown = null }
                StorePcPage(store, onBack = { shown = null })
            }
            else -> {
                BackHandler { shown = null }
                StorePage(store, page, onBack = { shown = null })
            }
        }
        if (store.panel) StoreInstallCard(store)
    }
}

/** The home: a note when offline, the three sections, then WuLink. Pull down to look again. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoreHome(store: StoreModel, onBack: () -> Unit, standalone: Boolean, onOpen: (String) -> Unit) {
    // On its own: the automatic updates' card opens from the ⚙ (kept open while the phone turns).
    var settings by rememberSaveable { mutableStateOf(false) }
    // Hidden: a long press on the automatic updates' small print opens « Rejoindre la Tour » (only the owner shows it).
    var join by rememberSaveable { mutableStateOf(false) }
    if (join) JoinTowerDialog { join = false }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Wu Store", onBack) { if (standalone) Gear(settings) { settings = !settings } else WordMark(16) }
        PullToRefreshBox(isRefreshing = store.refreshing, onRefresh = store::refresh, modifier = Modifier.weight(1f)) {
            val sections = Store.sections(store.items) { store.chip(it.pkg) }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "tower") { TowerRestrictedBanner() }
                if (store.cached || store.offline) item(key = "offline") { OfflineNote(store.cached) }
                if (!standalone || settings) item(key = "auto") { AutoCard(store, onJoin = { join = true }) }
                sections.forEach { (section, list) ->
                    item(key = section.name) { SectionTitle(store, section, list.size) }
                    items(list, key = { it.pkg }) { StoreCard(store, it) { onOpen(it.pkg) } }
                }
                if (!standalone) item(key = "pc") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        MonoLabel("Sur le PC", Modifier.padding(start = 4.dp, top = 8.dp))
                        PcCard { onOpen(STORE_PC) }
                    }
                }
            }
        }
    }
}

/** The small ⚙ of Wu Store on its own: shows or hides « Mises à jour automatiques ». */
@Composable
private fun Gear(open: Boolean, onClick: () -> Unit) {
    Text(
        "⚙", color = if (open) Wu.onTeal else Wu.text, fontSize = 20.sp,
        modifier = Modifier.press("Réglages") { onClick() }.clip(CircleShape).background(if (open) Wu.teal else Wu.elev2)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

/**
 * « Mises à jour automatiques »: the switch, its conditions (said, never
 * changed), « Mettre à jour maintenant », and the last results (the morning's
 * notification opens here).
 */
@Composable
private fun AutoCard(store: StoreModel, onJoin: () -> Unit) {
    WuCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Switch) { store.setAuto(!store.autoOn) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Mises à jour automatiques", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(
                        if (store.autoOn) "Nos applis se mettent à jour toutes seules, la nuit." else "Coupées : les mises à jour se font à la main.",
                        color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
                    )
                }
                Switch(
                    checked = store.autoOn,
                    onCheckedChange = null,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Wu.onTeal, checkedTrackColor = Wu.teal,
                        uncheckedThumbColor = Wu.text2, uncheckedTrackColor = Wu.elev2, uncheckedBorderColor = Wu.elev3,
                    ),
                )
            }
            Text(
                "Seulement en Wi-Fi et en charge, téléphone au repos. Jamais une appli ouverte à ce moment-là.",
                color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp,
                modifier = Modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { onJoin() }) },
            )
            WideButton(if (store.autoGoing) "Mise à jour en cours…" else "Mettre à jour maintenant", quiet = true) {
                if (!store.autoGoing) store.updateNow()
            }
            if (store.autoLog.isNotEmpty()) {
                MonoLabel("Dernières mises à jour")
                store.autoLog.take(6).forEach { l ->
                    Text(
                        AutoUpdate.lineText(l),
                        color = when (l.outcome) {
                            AutoUpdate.Outcome.UPDATED -> Wu.text
                            AutoUpdate.Outcome.FAILED -> Wu.danger
                            else -> Wu.text2
                        },
                        fontFamily = Fonts.body, fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

/** No network: what is shown was kept on the phone. */
@Composable
private fun OfflineNote(cached: Boolean) {
    Text(
        if (cached) "Hors ligne : voici le catalogue gardé sur le téléphone. Tire vers le bas pour réessayer."
        else "Le serveur ne répond pas : les versions sont celles de la dernière vérification.",
        color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.elev2).padding(12.dp),
    )
}

/** A section's title; « Mises à jour » carries « Tout mettre à jour ». */
@Composable
private fun SectionTitle(store: StoreModel, section: Store.Section, count: Int) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        MonoLabel("${section.title} · $count", Modifier.weight(1f))
        if (section == Store.Section.UPDATES) {
            val going = store.queue.isNotEmpty()
            Text(
                if (going) "En cours…" else "Tout mettre à jour",
                color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                modifier = Modifier.pulse(going).press { if (!going) store.updateAll() }
                    .clip(CircleShape).background(Wu.teal).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** One app: its icon, name, one line on what it is, and its state. */
@Composable
private fun StoreCard(store: StoreModel, item: StoreModel.Item, onClick: () -> Unit) {
    WuCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StoreIcon(store, item, 52.dp)
            Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.app.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    item.app.badge?.let { Badge(it) }
                }
                item.app.desc?.let {
                    Text(it, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (store.busy(item.pkg)) Text("Installation en cours…", color = Wu.teal, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.pulse(true))
                else StateChip(store.chip(item.pkg))
            }
        }
    }
}

/** Its own icon once installed; else the one we ship or download (dimmed). */
@Composable
internal fun StoreIcon(store: StoreModel, item: StoreModel.Item, size: Dp) {
    if (store.installed(item.pkg)) LocalStoreIcon.current(item.pkg, size) else FamilyIcon(item.app, size)
}

/** A small word beside an app's name (« En test »). */
@Composable
internal fun Badge(text: String) {
    Text(
        text, color = Wu.cyan, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 11.sp,
        modifier = Modifier.clip(CircleShape).border(1.dp, Wu.cyan, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** « Installée », « Mise à jour dispo », « Pas installée ». */
@Composable
internal fun StateChip(chip: Store.Chip) {
    val shape = CircleShape
    val (fill, ink) = when (chip) {
        Store.Chip.UPDATE -> Wu.teal to Wu.onTeal
        Store.Chip.INSTALLED -> Wu.elev2 to Wu.text2
        Store.Chip.MISSING -> Wu.surface to Wu.muted
    }
    Text(
        chip.label, color = ink, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 11.sp,
        modifier = Modifier.clip(shape).background(fill).border(1.dp, if (chip == Store.Chip.MISSING) Wu.line else fill, shape)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** WuOS's install card ([InstallPanel]), over the store while an install goes on. */
@Composable
private fun StoreInstallCard(store: StoreModel) {
    val flow = store.flow ?: return
    val context = LocalContext.current
    BackHandler { store.hidePanel() }
    InstallPanel(
        flow = flow,
        icon = { store.item(flow.pkg)?.let { StoreIcon(store, it, 56.dp) } },
        step = store.step,
        onAllow = { Installed.start(context, Installer.allowIntent(context)) },
        onOpen = { Installed.launch(context, flow.pkg); store.hidePanel() },
        onRetry = { store.retry() },
        onClose = { store.hidePanel() },
    )
}
