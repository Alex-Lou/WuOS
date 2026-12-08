package app.wuos.ui

import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.apps.Family
import app.wuos.apps.FamilyApp
import app.wuos.apps.Installed
import app.wuos.apps.Web
import app.wuos.home.AppInfo
import app.wuos.home.Shelf
import app.wuos.home.search
import app.wuos.home.reorderDrawer
import app.wuos.home.rest
import app.wuos.home.everything
import app.wuos.home.shelves

internal const val OURS = "ours"
internal const val REST = "rest"

/** One drawer front of the commode, whatever its kind. */
internal data class Front(val id: String, val name: String, val color: Color, val count: Int, val editable: Boolean)

/**
 * All the apps, in the commode: "Applications", the drawers, then "Tout le
 * reste". Tap a drawer to pull it open (one at a time); long-press a
 * drawer to rename, recolour, move or remove it; long-press an app for its
 * menu, or long-press and slide it out to carry it to the home (favourites
 * or dock). The ✕ goes back to the home, and so does a swipe down (from
 * the top of the list). The small grid at the top right: every app at once,
 * by name, without the drawers; touched again, the drawers come back.
 */
@Composable
fun DrawersScreen(
    model: WuModel,
    query: String,
    onQuery: (String) -> Unit,
    onClose: () -> Unit,
    onAppMenu: (String) -> Unit,
    onEditDrawer: (String?) -> Unit,
    curtain: Curtain,
    /** Opened from the home's search bar: the cursor in the search, the keyboard up, at once ([onTyping] once done). */
    typing: Boolean = false,
    onTyping: () -> Unit = {},
) {
    var open by rememberSaveable { mutableStateOf<String?>(OURS) }
    var all by rememberSaveable { mutableStateOf(false) }
    val shelves = remember(model.layout, model.apps) { shelves(model.layout, model.apps) }
    val rest = remember(model.layout, model.apps) { rest(model.layout, model.apps, model.ourPackages) }

    val rows = drawerFronts(model, shelves, rest)

    Column(
        // A curtain: down anywhere closes it (once the list is at its top), following the thumb both ways.
        // Above the keyboard when it is up: the drawers stay there to scroll, the keyboard closes when wanted.
        Modifier.fillMaxSize().statusBarsPadding()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .nestedScroll(curtain.nested)
            .verticalThumb(curtain) { curtain.drag(it) },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (all) "Toutes les apps" else "Tiroirs", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.weight(1f))
            WordMark(16)
            // Every app at once, or the drawers again.
            Box(
                Modifier.padding(start = 6.dp).size(44.dp).clip(CircleShape)
                    .clickable(onClickLabel = if (all) "Revenir aux tiroirs" else "Voir toutes les apps", role = Role.Button) { all = !all },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(if (all) Wu.teal else Wu.elev2).border(1.dp, if (all) Wu.teal else Wu.line, CircleShape), contentAlignment = Alignment.Center) {
                    AllMark(if (all) Wu.onTeal else Wu.text)
                }
            }
            Box(
                Modifier.padding(start = 10.dp).size(48.dp).clip(CircleShape).clickable(onClickLabel = "Fermer, revenir à l'accueil", role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(Wu.elev2).border(1.dp, Wu.line, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, contentDescription = null, tint = Wu.text, modifier = Modifier.size(20.dp))
                }
            }
        }
        val context = LocalContext.current
        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        LaunchedEffect(typing) {
            if (!typing) return@LaunchedEffect
            androidx.compose.runtime.withFrameNanos { } // the field laid out first
            runCatching { focus.requestFocus() }
            keyboard?.show()
            onTyping()
        }
        SearchField(
            query, onQuery, "Chercher une app ou sur le web",
            Modifier.padding(horizontal = 16.dp).padding(top = 6.dp),
            onGo = {
                val first = search(model.apps, query).firstOrNull()
                if (first != null) model.open(context, first.pkg) else if (query.isNotBlank()) Web.search(context, query)
            },
            focus = focus,
        )

        if (query.isNotBlank()) {
            SearchResults(model, query, onAppMenu, Modifier.weight(1f))
            return@Column
        }

        if (all) {
            val list = remember(model.layout, model.apps) { everything(model.layout, model.apps) }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp)) {
                item(key = "all") {
                    Column {
                        Text("${list.size} apps, par nom", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
                        AppsGrid(model, list, onAppMenu)
                    }
                }
            }
            return@Column
        }

        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(rows, key = { it.id }) { row ->
                Drawer(
                    row,
                    isOpen = open == row.id,
                    onToggle = { open = if (open == row.id) null else row.id },
                    onLongPress = if (row.editable) ({ onEditDrawer(row.id) }) else null,
                ) {
                    when (row.id) {
                        OURS -> OurApps(model, onAppMenu)
                        REST -> AppsGrid(model, rest, onAppMenu)
                        else -> AppsGrid(
                            model, shelves.first { it.drawer.id == row.id }.apps, onAppMenu,
                            empty = "Vide pour l'instant : appui long sur une app pour la ranger ici.",
                            onReorder = { model.update(reorderDrawer(model.layout, row.id, it)) },
                        )
                    }
                }
            }
            item(key = "new") {
                Text(
                    "＋  nouveau tiroir",
                    color = Wu.text2,
                    fontFamily = Fonts.body,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .dashedBorder()
                        .clickable(role = Role.Button) { onEditDrawer(null) }
                        .padding(vertical = 14.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** The commode's fronts, in order: ours, the drawers, « Tout le reste » (the home's categories too). */
@Composable
internal fun drawerFronts(model: WuModel, shelves: List<Shelf>, rest: List<AppInfo>): List<Front> = buildList {
    add(Front(OURS, "Applications", Wu.teal, model.ours.count { model.isInstalled(it.pkg) }, editable = false))
    shelves.forEach { add(Front(it.drawer.id, it.drawer.name, Wu.drawerColor(it.drawer.color), it.apps.size, editable = true)) }
    add(Front(REST, "Tout le reste", Wu.muted, rest.size, editable = false))
}

/** A drawer front: name and count (its colour on its edge once open). Pulled open, it shows its apps. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Drawer(row: Front, isOpen: Boolean, onToggle: () -> Unit, onLongPress: (() -> Unit)?, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (isOpen) Modifier.shadow(18.dp, shape, ambientColor = row.color, spotColor = row.color) else Modifier)
            .clip(shape)
            .background(Wu.front)
            .border(1.dp, if (isOpen) row.color.copy(alpha = 0.45f) else Wu.line, shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .combinedClickable(
                    onClick = onToggle,
                    onLongClick = onLongPress,
                    onClickLabel = if (isOpen) "Fermer ${row.name}" else "Ouvrir ${row.name}",
                    onLongClickLabel = onLongPress?.let { "Modifier ${row.name}" },
                    role = Role.Button,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f).padding(start = 19.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.name,
                    color = Wu.text,
                    fontFamily = Fonts.body,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(row.count.toString(), color = Wu.muted, fontFamily = Fonts.digits, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
        AnimatedVisibility(isOpen, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 14.dp, top = 2.dp)) { content() }
        }
    }
}

/** A drawer's apps. With [onReorder], long-press and slide puts them in another order. */
@Composable
internal fun AppsGrid(
    model: WuModel,
    apps: List<AppInfo>,
    onAppMenu: (String) -> Unit,
    empty: String = "Rien ici.",
    onReorder: ((List<String>) -> Unit)? = null,
) {
    val context = LocalContext.current
    if (apps.isEmpty()) {
        Text(empty, color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(4.dp))
        return
    }
    val hand = carryFrom(null)
    ReorderTiles(
        apps, key = { it.pkg }, label = { it.label },
        onOpen = { model.open(context, it.pkg) },
        onMenu = { onAppMenu(it.pkg) },
        onReorder = onReorder,
        onCarry = { app, at, grab -> hand(app.pkg, app.label, at, grab) },
        arrange = { list, cell -> TileGrid(list) { cell(it) } },
    ) { app -> TileFace(app.label) { AppIcon(app.pkg) } }
}

/** A tile of "Applications": one of our apps, or one still to build. */
private sealed interface Ours {
    data class App(val app: FamilyApp) : Ours
    data class Own(val pkg: String, val name: String) : Ours
}

/**
 * Our apps. Installed ones open (a dot: a newer version is out). The
 * others show dimmed: a tap downloads and installs them, or opens their
 * page when no APK is published. Then what is coming.
 */
@Composable
internal fun OurApps(model: WuModel, onAppMenu: (String) -> Unit) {
    val context = LocalContext.current
    // Anya's standalone Wu Store: shown only once installed (WuOS has its own Store; a grey tile for it is useless here).
    val tiles = model.ours.filter { it.pkg != Family.WUSTORE || model.isInstalled(it.pkg) }.map { Ours.App(it) } +
        Family.own.map { (pkg, name) -> Ours.Own(pkg, name) }
    val hand = carryFrom(null)
    fun installed(t: Ours) = t is Ours.App && model.isInstalled(t.app.pkg)
    fun name(t: Ours) = when (t) {
        is Ours.App -> t.app.name
        is Ours.Own -> t.name
    }
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            MonoLabel("made by Cybwu", Modifier.offset(x = 4.dp).weight(1f))
            val updates = model.updates.filter { it !in model.installing && it !in model.waiting }
            // Ours not on the phone yet, with an APK published: installed in the same go.
            val missing = model.ours.map { it.pkg }
                .filter { it in model.releases && !model.isInstalled(it) && it !in model.installing && it !in model.waiting }
            val behind = updates + missing
            val going = updatesInProgress(model, context.packageName)
            if (going != null) {
                // Going on: where it is, breathing (no button to press twice).
                Text(
                    going,
                    color = Wu.onTeal,
                    fontFamily = Fonts.body,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .pulse(true)
                        .clip(CircleShape)
                        .background(Wu.teal)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            } else if (behind.isNotEmpty()) {
                Text(
                    when {
                        missing.isEmpty() && behind.size == 1 -> "Mettre à jour"
                        missing.isEmpty() -> "Tout mettre à jour (${behind.size})"
                        behind.size == 1 -> "Installer"
                        else -> "Tout installer (${behind.size})"
                    },
                    color = Wu.onTeal,
                    fontFamily = Fonts.body,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .press { model.installAll(context, behind.toList()) }
                        .clip(CircleShape)
                        .background(Wu.teal)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            // Ask GitHub now, whatever the last check.
            Box(
                Modifier
                    .padding(start = 6.dp)
                    .pulse(model.checking)
                    .press("Vérifier les mises à jour") {
                        if (model.checking) { toast(context, "Vérification en cours…"); return@press }
                        model.checkOurApps(force = true) { n ->
                            toast(
                                context,
                                when (n) {
                                    null -> "GitHub ne répond pas, réessaie plus tard"
                                    0 -> "Aucune application à mettre à jour"
                                    1 -> "1 mise à jour"
                                    else -> "$n mises à jour"
                                },
                            )
                        }
                    }
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Wu.elev2),
                contentAlignment = Alignment.Center,
            ) {
                if (model.checking) {
                    PawSpinner(18.dp, after = 0)
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = "Vérifier les mises à jour", tint = Wu.text2, modifier = Modifier.size(18.dp))
                }
            }
        }
        // The queue waits on an answer: said in words, with its two ways on.
        val stopped = model.stopped
        val unanswered = model.unanswered
        if (stopped != null || unanswered != null) {
            val (line, yes, no) = if (stopped != null) {
                Triple(
                    "${model.nameOf(stopped)} n'est pas installée (annulée ou refusée).",
                    "Réessayer" to { model.retryStopped() },
                    (if (model.waiting.isEmpty()) "Fermer" else "Passer") to { model.skipStopped() },
                )
            } else {
                Triple(
                    "La fenêtre d'Android pour ${model.nameOf(unanswered!!)} s'est fermée sans réponse.",
                    "Rouvrir" to { model.reopenAsk() },
                    "Annuler" to { model.cancelAsk() },
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Wu.elev2)
                    .padding(12.dp),
            ) {
                Text(line, color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(yes to true, no to false).forEach { (choice, main) ->
                        Text(
                            choice.first,
                            color = if (main) Wu.onTeal else Wu.text,
                            fontFamily = Fonts.body,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .press { choice.second() }
                                .clip(CircleShape)
                                .background(if (main) Wu.teal else Wu.elev1)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
        ReorderTiles(
            tiles, key = ::name, label = ::name,
            onOpen = { t ->
                when {
                    t is Ours.Own -> model.open(context, t.pkg)
                    t is Ours.App && installed(t) -> model.open(context, t.app.pkg)
                    t is Ours.App && (t.app.pkg in model.installing || t.app.pkg in model.waiting) -> {}
                    t is Ours.App && t.app.pkg in model.releases -> {
                        toast(context, "Téléchargement de ${t.app.name}…")
                        model.install(context, t.app.pkg)
                    }
                    t is Ours.App && model.checking -> toast(context, "Vérification en cours…")
                    // Not known yet (the hourly check may predate its APK): ask now, then install.
                    t is Ours.App -> {
                        toast(context, "Recherche de ${t.app.name}…")
                        model.checkOurApps(force = true) {
                            if (t.app.pkg in model.releases) {
                                toast(context, "Téléchargement de ${t.app.name}…")
                                model.install(context, t.app.pkg)
                            } else {
                                toast(context, "${t.app.name} introuvable : voici sa page")
                                Installed.openUrl(context, Family.releasesUrl(t.app))
                            }
                        }
                    }
                }
            },
            onMenu = { t -> if (t is Ours.App && installed(t)) onAppMenu(t.app.pkg) },
            onReorder = null,
            onCarry = { t, at, grab ->
                when (t) {
                    is Ours.Own -> hand(t.pkg, t.name, at, grab)
                    is Ours.App -> installed(t) && hand(t.app.pkg, t.app.name, at, grab)
                }
            },
            arrange = { list, cell -> TileGrid(list) { cell(it) } },
        ) { t ->
            when {
                t is Ours.Own -> TileFace(t.name) { AppIcon(t.pkg) }
                t is Ours.App -> {
                    val pkg = t.app.pkg
                    val progress = model.installing[pkg]
                    val label = when {
                        progress == null && pkg in model.waiting -> "En attente"
                        progress == null -> t.app.name
                        progress >= 100 -> "Installe…"
                        progress < 0 -> "…"
                        else -> "$progress %"
                    }
                    if (installed(t)) {
                        TileFace(label) {
                            Box {
                                AppIcon(pkg)
                                if (pkg in model.updates) UpdateDot(Modifier.align(Alignment.TopEnd))
                            }
                        }
                    } else {
                        TileFace(label, dashed = progress == null) { FamilyIcon(t.app) }
                    }
                }
            }
        }
    }
}

/** A small dot of the accent: a newer version is out. */
@Composable
private fun UpdateDot(modifier: Modifier) {
    Box(modifier.offset(x = 3.dp, y = (-3).dp).size(13.dp).clip(CircleShape).background(Wu.bg).padding(2.dp).clip(CircleShape).background(Wu.teal))
}

private fun toast(context: android.content.Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

/** The small grid of the top right: nine dots, every app. */
@Composable
private fun AllMark(ink: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
        val step = size.width / 3f
        val r = step * 0.22f
        for (i in 0 until 3) for (j in 0 until 3) drawCircle(ink, r, Offset(step * (i + 0.5f), step * (j + 0.5f)))
    }
}
