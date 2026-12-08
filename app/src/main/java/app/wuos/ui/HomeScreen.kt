package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import app.wuos.home.HomeFlow
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.zIndex
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.derivedStateOf
import app.wuos.home.AppInfo
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.apps.Family
import app.wuos.apps.Installed
import app.wuos.apps.Web
import app.wuos.home.Words
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import java.time.ZoneId
import app.wuos.home.Upcoming
import app.wuos.system.Agenda
import java.time.LocalDateTime
import app.wuos.home.DOCK_MAX
import app.wuos.home.FAVORITES_MAX
import app.wuos.home.FREE_COLUMNS
import app.wuos.home.dropOnFree
import app.wuos.home.rest
import app.wuos.home.shelves
import app.wuos.home.Prefs
import app.wuos.home.dismissFresh
import app.wuos.home.drawerOf
import app.wuos.home.dropOnDock
import app.wuos.home.dropOnFavorites
import app.wuos.home.favorites
import app.wuos.home.frequent
import app.wuos.home.reorderFavorites
import app.wuos.home.reorderDock
import app.wuos.home.search
import app.wuos.system.Device
import java.util.Calendar
import java.util.Locale

/**
 * The living home: the time, the search bar, the next alarm, storage,
 * shortcuts to our apps, the favourites and the dock. The search bar (or
 * a swipe up) opens all the apps, in their drawers. While an app is
 * carried ([Carry]), the favourites and the dock light up to take it.
 */
@Composable
fun HomeScreen(
    model: WuModel,
    onOpenDrawers: () -> Unit,
    onSettings: () -> Unit,
    onCustomize: () -> Unit,
    onAppMenu: (String) -> Unit,
    onBecomeHome: (() -> Unit)? = null,
    onLater: () -> Unit = {},
    onSecurity: () -> Unit = {},
    onPullDown: () -> Unit = {},
    curtains: HomeCurtains? = null,
    /** The search bar: the drawers open with the keyboard up, to type at once. */
    onSearch: () -> Unit = onOpenDrawers,
) {
    val context = LocalContext.current
    // The category opened as a drop of water (see ShelfDrop).
    val shelfDrop = remember { ShelfDrop() }
    // The discreet cross to leave WuOS, for a few seconds after three quick taps just under the wolf (top right).
    var showQuit by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val taps = remember { QuitTaps() }
    LaunchedEffect(showQuit) {
        if (showQuit) {
            delay(4000)
            showQuit = false
        }
    }
    // Alarm and storage are read again each time the home comes back.
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose { }
    }

    // Miko: as her companion (Personnaliser), or waiting for her passwords (« plus tard » in the guide).
    // He lives behind everything of the home: under it here, his marks on the apps over it.
    // With a scene that has its own companion (the jellyfish, Pip…), he lives in the scene (SceneCompanion) instead of Miko.
    val sceneOn = remember(resumed, model.prefs.companion, model.prefs.liveScene) { app.wuos.ui.companion.SceneCompanion.wanted(model.prefs, context) }
    val mikoOn = remember(resumed, model.prefs.companion, sceneOn) { (model.prefs.companion != null && !sceneOn) || Guide.pwPending(context) }
    val miko = remember { app.wuos.ui.companion.CompanionState() }
    val where = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(3) } // his layer, the home's content, the whole home
    val homeCarry = LocalCarry.current
    val iconPx = with(androidx.compose.ui.platform.LocalDensity.current) { LocalTileSizes.current.icon.toPx() to 4.dp.toPx() }
    val mikoApps = { mikoApps(homeCarry, where[0], iconPx) }
    var askPasswords by remember { mutableStateOf(false) }
    // The widget being arranged (its handle and its ×), until a tap elsewhere.
    var editWidget by remember { mutableStateOf<String?>(null) }
    val editNow by androidx.compose.runtime.rememberUpdatedState(editWidget)
    val mikoNow by androidx.compose.runtime.rememberUpdatedState(mikoOn)
    val sceneNow by androidx.compose.runtime.rememberUpdatedState(sceneOn)
    // The scene sees nothing of the home: where its apps and its dock are (sent when they move), and where he is, ten times a second.
    // Only while the home is really seen (the app in front): nothing runs for him elsewhere.
    val homeLife = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    if (sceneOn) LaunchedEffect(Unit) {
        // A new SMS (its notification, by the SMS app): the companion goes to the Messages app's row, as in MemoChat.
        val smsApp = app.wuos.system.Device.defaultSms(context)
        val newsSeen = HashSet<String>()
        var newsReady = false
        homeLife.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { while (true) {
            val c = where[1]
            if (c != null && c.isAttached) {
                val o = c.localToWindow(androidx.compose.ui.geometry.Offset.Zero)
                val apps = mikoApps(homeCarry, c, iconPx).map { it.copy(left = it.left + o.x, top = it.top + o.y, right = it.right + o.x, bottom = it.bottom + o.y) }
                val d = homeCarry.zones[Zone.DOCK]
                val dock = if (d != null && d.isAttached) c.localBoundingBoxOf(d, false).top + o.y else null
                app.wuos.ui.companion.SceneCompanion.home(apps, dock)
                val fresh = app.wuos.panel.NotificationStore.items.filter { it.pkg == smsApp && it.clearable && "${it.key}@${it.whenMs}" !in newsSeen }
                if (fresh.isNotEmpty()) {
                    fresh.forEach { newsSeen += "${it.key}@${it.whenMs}" }
                    if (newsReady) apps.firstOrNull { it.key == smsApp }?.let { a -> app.wuos.ui.companion.SceneCompanion.news(androidx.compose.ui.geometry.Offset(a.centerX, (a.top + a.bottom) / 2)) }
                }
                newsReady = true
            }
            kotlinx.coroutines.delay(100)
        } }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { where[2] = it }
            // A finger down on the scene's companion (not on an app): he's taken, follows it, and stays where let go.
            // A touch without moving is a tap on him. Nothing under gets that touch (no scroll, no drawers).
            .then(if (!sceneOn) Modifier else Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val box = where[2]?.takeIf { it.isAttached } ?: return@awaitEachGesture
                    val at = box.localToWindow(down.position)
                    if (!app.wuos.ui.companion.SceneCompanion.isOn(at, 34.dp.toPx())) return@awaitEachGesture
                    val p = down.position
                    if (mikoApps(homeCarry, box, iconPx).any { p.x >= it.left && p.x <= it.right && p.y >= it.top && p.y <= it.bottom }) return@awaitEachGesture
                    down.consume()
                    var moved = false
                    try {
                        app.wuos.ui.companion.SceneCompanion.grab(at)
                        while (true) {
                            val c = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            if ((c.position - p).getDistance() > viewConfiguration.touchSlop) moved = true
                            if (moved) app.wuos.ui.companion.SceneCompanion.drag(box.localToWindow(c.position))
                        }
                    } finally {
                        app.wuos.ui.companion.SceneCompanion.drop()
                    }
                    if (!moved) app.wuos.ui.companion.SceneCompanion.tap(at)
                }
            }),
    ) {
    if (mikoOn) app.wuos.ui.companion.CompanionLayer(
        miko, mikoApps,
        floor = { val l = where[0]; val d = homeCarry.zones[Zone.DOCK]; if (l != null && d != null && l.isAttached && d.isAttached) l.localBoundingBoxOf(d, false).top else null },
        back = Wu.bg, modifier = Modifier.matchParentSize().onGloballyPositioned { where[0] = it },
    )
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            // Up raises the drawers, down pulls the panel, following the thumb both ways (from anywhere, past the list's ends).
            .then(if (curtains == null) Modifier else Modifier.nestedScroll(curtains.nested).verticalThumb(curtains) { curtains.move(it) })
            // A double tap on the background: the camera. Just under the wolf (top right): three quick
            // taps show the cross to leave WuOS (two there do nothing: no camera opened by mistake).
            .onGloballyPositioned { where[1] = it }
            .pointerInput(Unit) {
                fun corner(at: androidx.compose.ui.geometry.Offset) = at.x > size.width * 0.6f && at.y < 170.dp.toPx()
                // A touch on Miko (between the apps): a hop and hearts; waiting for the passwords, he asks for them again.
                fun onMiko(at: androidx.compose.ui.geometry.Offset): Boolean {
                    val l = where[0]; val c = where[1]
                    if (!mikoNow || l == null || c == null || !l.isAttached || !c.isAttached) return false
                    if (!miko.tap(l.localPositionOf(c, at))) return false
                    if (Guide.pwPending(context)) askPasswords = true
                    return true
                }
                detectTapGestures(
                    onTap = { at ->
                        if (editNow != null) { editWidget = null; return@detectTapGestures }
                        // The scene's companion hears the tap (he reacts if it was on him); the rest goes on as before.
                        if (sceneNow) where[1]?.takeIf { it.isAttached }?.localToWindow(at)?.let { app.wuos.ui.companion.SceneCompanion.tap(it) }
                        if (!onMiko(at) && corner(at) && taps.add(1, android.os.SystemClock.uptimeMillis())) showQuit = true
                    },
                    onDoubleTap = { at ->
                        if (corner(at)) { if (taps.add(2, android.os.SystemClock.uptimeMillis())) showQuit = true } else openCamera(context)
                    },
                )
            },
    ) {
        PanelHint(onPullDown)
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.Top) {
            Clock(model, Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                // The paintbrush: Personnaliser (colours, fonts, the apps' shapes).
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Personnaliser", role = Role.Button, onClick = onCustomize),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(BrushIcon, contentDescription = null, tint = Wu.text2, modifier = Modifier.size(22.dp))
                }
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
                    // A new crash in the health journal (Réglages › Journal de santé): a small red dot.
                    app.wuos.system.HealthDot(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp))
                }
              }
                if (showQuit) {
                    Box(
                        Modifier
                            .padding(top = 6.dp, end = 6.dp)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Wu.elev2)
                            .border(1.dp, Wu.line, CircleShape)
                            .clickable(onClickLabel = "Quitter WuOS", role = Role.Button) { showQuit = false; asking = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Quitter WuOS", tint = Wu.text2, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        if (asking) QuitDialog(
            onBack = { asking = false; model.leave(context) },
            onCancel = { asking = false },
        )
        UpdatePill(model, resumed, Modifier.padding(start = 20.dp, top = 8.dp))
        val behind = model.updates.count { it !in model.installing && it !in model.waiting }
        // Updates going on: said here too, breathing, until the last one is in.
        val going = updatesInProgress(model, LocalContext.current.packageName)
        if (behind > 0 || going != null) {
            val n = behind
            Text(
                going ?: ("↓  " + if (n == 1) "Mise à jour d'une application" else "Mise à jour de $n applications"),
                color = Wu.teal,
                fontFamily = Fonts.body,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                modifier = Modifier
                    .padding(start = 20.dp, top = 8.dp)
                    .pulse(going != null)
                    .press(onClick = onOpenDrawers)
                    .clip(CircleShape)
                    .border(1.dp, Wu.teal.copy(alpha = 0.5f), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        SearchButton("Apps, web…", Modifier.padding(horizontal = 16.dp).padding(top = 14.dp), onClick = onSearch)

        val scroll = rememberScrollState()
        val edges = remember { ScrollEdges() }
        AutoScroll(scroll, edges)
        Column(Modifier.weight(1f).onGloballyPositioned { edges.rect = it.boundsInRoot() }.verticalScroll(scroll).padding(horizontal = 16.dp).padding(top = 12.dp)) {
            if (onBecomeHome != null) BecomeHome(onBecomeHome, onLater)
            FreshApp(model, onAppMenu)
            // Widgets and sections in her order; a widget is lifted with a long press, moved, resized, hidden.
            androidx.compose.runtime.CompositionLocalProvider(LocalShelfDrop provides shelfDrop) {
                Flow(model, resumed, onSecurity, onAppMenu, editWidget) { editWidget = it }
            }
            Spacer(Modifier.height(12.dp))
        }
        val carry = LocalCarry.current
        val carrying = carry.active
        Text(
            "Lâche-la où tu veux la mettre",
            color = Wu.teal,
            fontFamily = Fonts.body,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.5.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).alpha(if (carrying) 1f else 0f),
        )
        if (carrying) Pockets(carry.from)
        Dock(model, onAppMenu)
    }
    if (mikoOn) app.wuos.ui.companion.CompanionWear(miko, mikoApps, Modifier.matchParentSize())
    // A category opened as a drop, over all the home.
    ShelfDropFor(model, onAppMenu, shelfDrop)
    }
    if (askPasswords) androidx.compose.material3.AlertDialog(
        onDismissRequest = { askPasswords = false },
        containerColor = Wu.elev1,
        icon = { Miko(MikoMood.HELLO, Modifier.size(72.dp)) },
        title = { Text("Coucou !", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { Text("On ramène tes mots de passe maintenant ? Je te montre où toucher, je fais le reste.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { askPasswords = false; Guide.openPasswords(context) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("On y va", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { askPasswords = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Plus tard", color = Wu.text2, fontFamily = Fonts.body)
            }
        },
    )
}

/**
 * The home's app icons for Miko, in his layer's coordinates (where he perches, hangs and nibbles):
 * the favourites, the frequent ones and the free zone, only those on screen (not the dock: he walks
 * on it). The icon itself (its tile also holds the name): [icon] its size and its top padding, px.
 */
private fun mikoApps(carry: Carry, layer: androidx.compose.ui.layout.LayoutCoordinates?, icon: Pair<Float, Float>): List<app.wuos.ui.companion.CompanionApp> {
    val l = layer?.takeIf { it.isAttached } ?: return emptyList()
    val out = ArrayList<app.wuos.ui.companion.CompanionApp>()
    for ((zone, cells) in carry.cells) {
        if (zone == Zone.DOCK) continue
        for ((key, c) in cells) {
            if (!c.isAttached || key.startsWith("\u0000")) continue
            val r = l.localBoundingBoxOf(c, true)
            if (r.width < 4f || r.height < icon.first * .9f) continue // scrolled away, or cut
            val cx = r.center.x; val top = r.top + icon.second
            out += app.wuos.ui.companion.CompanionApp(key, cx - icon.first / 2, top, cx + icon.first / 2, top + icon.first)
        }
    }
    return out
}

/** Looks like a search field; a tap opens the drawers with their search ready and the keyboard up. */
@Composable
private fun SearchButton(placeholder: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(shape)
            .background(Wu.elev2)
            .border(1.dp, Wu.line, shape)
            .clickable(onClickLabel = "Toutes les apps", role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = Wu.muted, modifier = Modifier.size(18.dp))
        Text(placeholder, color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(start = 10.dp))
    }
}

/**
 * "Nouvelle app": an app installed since last time, and where it was put.
 * Pin it, put it in the dock, put it in another drawer, or just OK.
 */
@Composable
private fun FreshApp(model: WuModel, onAppMenu: (String) -> Unit) {
    val layout = model.layout
    val app = layout.fresh.firstNotNullOfOrNull { pkg -> model.apps.firstOrNull { it.pkg == pkg } } ?: return
    val pkg = app.pkg
    val done = { model.update(dismissFresh(model.layout, pkg)) }
    val where = when {
        pkg in model.ourPackages -> "rangée dans Applications"
        else -> drawerOf(layout, pkg)?.let { "rangée dans ${it.name}" } ?: "rangée dans Tout le reste"
    }
    val more = layout.fresh.count { p -> p != pkg && model.isInstalled(p) }
    WuCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column {
            MonoLabel(if (more > 0) "Nouvelle app · encore $more" else "Nouvelle app")
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg, 44.dp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(app.label, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                    Text(where, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1)
                }
            }
            Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // Favourites full: on the home all the same, in the free zone.
                val favFull = layout.favorites.size >= FAVORITES_MAX && pkg !in layout.favorites
                FreshChoice(if (favFull) "Accueil" else "Favoris", Modifier.weight(1f)) {
                    val l = model.layout
                    model.update(dismissFresh(if (favFull) dropOnFree(l, pkg, null) else dropOnFavorites(l, pkg, l.favorites.size), pkg))
                }
                FreshChoice("Barre du bas", Modifier.weight(1.3f)) {
                    model.update(dismissFresh(dropOnDock(model.layout, pkg, model.layout.dock.size, DOCK_MAX), pkg))
                }
                FreshChoice("Ranger…", Modifier.weight(1f)) { done(); onAppMenu(pkg) }
                FreshChoice("OK", Modifier.weight(0.7f), accent = true) { done() }
            }
        }
    }
}

/** While WuOS is not the phone's home screen: a card to make it so (Android asks to confirm). */
@Composable
private fun BecomeHome(onBecomeHome: () -> Unit, onLater: () -> Unit) {
    WuCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column {
            MonoLabel("Écran d'accueil")
            Text(
                "WuOS n'est pas encore l'écran d'accueil du téléphone : le bouton Accueil et la sortie de veille ramènent ailleurs.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp),
            )
            Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FreshChoice("Plus tard", Modifier.weight(1f), onClick = onLater)
                FreshChoice("En faire l'accueil", Modifier.weight(1.6f), accent = true, onClick = onBecomeHome)
            }
        }
    }
}

@Composable
private fun FreshChoice(text: String, modifier: Modifier, enabled: Boolean = true, accent: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        text,
        color = when {
            !enabled -> Wu.muted
            accent -> Wu.onTeal
            else -> Wu.text
        },
        fontFamily = Fonts.body,
        fontWeight = FontWeight.Medium,
        fontSize = 12.5.sp,
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = modifier
            .clip(shape)
            .background(if (accent) Wu.teal else Wu.elev2)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 9.dp),
    )
}

/** A zone that lights up while an app is carried, a little more when the finger is over it. */
@Composable
private fun Modifier.dropZone(zone: Zone, shape: RoundedCornerShape): Modifier = dropArea(zone).dropLight(zone, shape)

/** Where an app can be let go on [zone] (its title included, for a section). */
@Composable
private fun Modifier.dropArea(zone: Zone): Modifier {
    val carry = LocalCarry.current
    return onGloballyPositioned { carry.zones[zone] = it }
}

/** The finger over [zone] while carrying. Through derivedStateOf: what reads it changes when the finger comes in or goes out, not at each move. */
@Composable
private fun overZone(zone: Zone): Boolean {
    val carry = LocalCarry.current
    val over by remember(carry, zone) { derivedStateOf { carry.active && carry.zoneAt(carry.pointer) == zone } }
    return over
}

/** The zone's light while an app is carried, brighter under the finger. */
@Composable
private fun Modifier.dropLight(zone: Zone, shape: RoundedCornerShape): Modifier {
    val carry = LocalCarry.current
    val over = overZone(zone)
    return then(
        when {
            over -> Modifier.background(Wu.teal.copy(alpha = 0.13f), shape).border(2.dp, Wu.teal, shape)
            carry.active -> Modifier.background(Wu.teal.copy(alpha = 0.06f), shape).border(1.5.dp, Wu.teal.copy(alpha = 0.4f), shape)
            else -> Modifier
        },
    )
}

/** The empty place shown where a carried app would land. */
private val GAP = AppInfo("\u0000gap", "")

/** [apps] with the place opened at [gap] (the carried one taken out), or as they are. */
private fun withGap(apps: List<AppInfo>, carried: String?, gap: Int?): List<AppInfo> =
    if (gap == null) apps else apps.filter { it.pkg != carried }.toMutableList().apply { add(gap.coerceIn(0, size), GAP) }

/** The place opened for a carried app: an empty dashed tile. */
@Composable
private fun GapFace(bare: Boolean = false) {
    val icon = LocalTileSizes.current.icon
    if (bare) Box(Modifier.padding(vertical = 8.dp)) { Box(Modifier.size(icon * 0.88f).dashedBorder()) }
    else TileFace("", dashed = true) { Box(Modifier.size(icon)) }
}

/**
 * A section's title, and at its right a small arrow to fold it on one line
 * (its number of apps and their little icons then) or open it again.
 * Remembered in [Prefs.folded]; open by default.
 */
@Composable
private fun SectionHead(model: WuModel, title: String, key: String, apps: List<String> = emptyList()) {
    val folded = key in model.prefs.folded
    val turn by animateFloatAsState(if (folded) 180f else 0f, label = "fold")
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, top = 11.dp, bottom = if (folded) 0.dp else 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonoLabel(title)
        if (folded && apps.isNotEmpty()) {
            Text(apps.size.toString(), color = Wu.muted, fontFamily = Fonts.digits, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
            Row(Modifier.padding(start = 8.dp).weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                apps.take(6).forEach { AppIcon(it, 18.dp, badge = false) }
            }
        }
        Spacer(Modifier.weight(1f))
        val ink = Wu.muted
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClickLabel = if (folded) "Déplier $title" else "Replier $title", role = Role.Button) { model.updatePrefs(model.prefs.fold(key)) },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(12.dp).graphicsLayer { rotationZ = turn }) {
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(size.width * 0.1f, size.height * 0.7f)
                    lineTo(size.width * 0.5f, size.height * 0.3f)
                    lineTo(size.width * 0.9f, size.height * 0.7f)
                }
                drawPath(path, ink, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
        }
    }
}

/** Folded, but open for now while an app is carried over it (to let it go among the others). */
@Composable
private fun shut(model: WuModel, key: String, zone: Zone?): Boolean {
    if (key !in model.prefs.folded) return false
    return zone == null || !overZone(zone)
}

/** Hands a tile of [from] over to the carry (null: from a drawer). */
@Composable
fun carryFrom(from: Zone?): (pkg: String, label: String, at: Offset, grab: Offset) -> Boolean {
    val carry = LocalCarry.current
    return { pkg, label, at, grab -> carry.start(pkg, label, at, grab, from); true }
}

/**
 * The next 3 events of the phone's agenda (read again each time the home
 * comes back). Touch: WuOS's Agenda opens. Permission
 * taken back in Android: a line to give it again.
 */
@Composable
private fun AgendaCard(resumed: Int, onOpen: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(Agenda.allowed(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val events by produceState(emptyList<Upcoming.Event>(), resumed, allowed) {
        allowed = Agenda.allowed(context)
        value = withContext(Dispatchers.IO) { Agenda.read(context) }
    }
    val now = remember(resumed) { LocalDateTime.now() }
    val zone = remember { ZoneId.systemDefault() }
    val next = remember(events, now) { Upcoming.next(events, now, zone) }

    WuCard(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = onOpen) {
        Column {
            MonoLabel("Agenda")
            when {
                !allowed -> Text(
                    "Toucher ici pour autoriser WuOS à lire l'agenda",
                    color = Wu.teal, fontFamily = Fonts.body, fontSize = 15.sp,
                    modifier = Modifier.padding(top = 6.dp).clickable { ask.launch(Agenda.PERMISSION) },
                )
                next.isEmpty() -> Text("Rien de prévu, profite 🌿", color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp, modifier = Modifier.padding(top = 4.dp))
                else -> next.forEach { e ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpen),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // The calendar's colour; a full dot for a whole day, a ring for an hour.
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .then(if (e.allDay) Modifier.background(Color(e.color)) else Modifier.border(2.dp, Color(e.color), CircleShape)),
                        )
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(
                                (if (e.birthday) "🎂 " else "") + e.title,
                                color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(Upcoming.whenOf(e, now, zone), color = Wu.text2, fontFamily = Fonts.digits, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Flow(model: WuModel, resumed: Int, onSecurity: () -> Unit, onAppMenu: (String) -> Unit, editing: String?, onEdit: (String?) -> Unit) {
    val context = LocalContext.current
    val prefs = model.prefs
    val alarm = remember(resumed) { Device.nextAlarm(context) }
    // MemoClock's snooze, if one runs: the alarm card counts it down.
    var snooze by remember { mutableStateOf<Device.Snooze?>(null) }
    LaunchedEffect(resumed) { snooze = withContext(Dispatchers.IO) { Device.snooze(context) } }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(snooze) { while ((snooze?.untilMillis ?: 0) > System.currentTimeMillis()) { now = System.currentTimeMillis(); delay(1_000) }; now = System.currentTimeMillis() }
    val snoozing = snooze?.takeIf { it.untilMillis > now }
    val used = remember(resumed) { Device.storageUsed() }
    val h24 = is24h()
    // No alarm set: no alarm card (nothing to show).
    val showAlarm = prefs.showAlarm && (alarm != null || snoozing != null)
    val shown = { id: String ->
        when (id) {
            HomeFlow.WORD -> prefs.showWord
            HomeFlow.AGENDA -> prefs.showAgenda
            HomeFlow.SECURITY -> prefs.showSecurity && model.security.admin
            HomeFlow.ALARM -> showAlarm
            HomeFlow.STORAGE -> prefs.showStorage
            HomeFlow.FREQUENT -> prefs.showFrequent
            else -> true
        }
    }
    val sizeOf = { id: String -> HomeFlow.sizeOf(prefs.widgetSizes, id) }
    // Moving one: the order lives here while the finger moves, saved when it lets go.
    var order by remember(prefs.homeOrder) { mutableStateOf(HomeFlow.order(prefs.homeOrder)) }
    var lifted by remember { mutableStateOf<String?>(null) }
    var dy by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val bounds = remember { mutableMapOf<String, androidx.compose.ui.geometry.Rect>() }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    fun drag(id: String, by: Float) {
        dy += by
        val me = bounds[id] ?: return
        val visible = order.filter(shown)
        val i = visible.indexOf(id)
        val next = visible.getOrNull(i + 1)?.let { n -> bounds[n]?.let { n to it } }
        val prev = visible.getOrNull(i - 1)?.let { p -> bounds[p]?.let { p to it } }
        val center = me.center.y + dy
        if (next != null && center > next.second.center.y) { order = HomeFlow.move(order, id, order.indexOf(next.first)); dy -= next.second.center.y - me.center.y; bounds[id] = me.translate(0f, next.second.center.y - me.center.y) }
        else if (prev != null && center < prev.second.center.y) { order = HomeFlow.move(order, id, order.indexOf(prev.first)); dy += me.center.y - prev.second.center.y; bounds[id] = me.translate(0f, prev.second.center.y - me.center.y) }
    }
    fun drop() { lifted = null; dy = 0f; if (order != HomeFlow.order(prefs.homeOrder)) model.updatePrefs(model.prefs.copy(homeOrder = order)) }
    fun resize(id: String, step: Int) { val next = HomeFlow.resized(id, sizeOf(id), step); if (next != sizeOf(id)) { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); model.updatePrefs(model.prefs.copy(widgetSizes = model.prefs.widgetSizes + (id to next.name))) } }
    fun hide(id: String) {
        val p = model.prefs
        onEdit(null)
        model.updatePrefs(when (id) {
            HomeFlow.WORD -> p.copy(showWord = false)
            HomeFlow.AGENDA -> p.copy(showAgenda = false)
            HomeFlow.SECURITY -> p.copy(showSecurity = false)
            HomeFlow.ALARM -> p.copy(showAlarm = false)
            HomeFlow.STORAGE -> p.copy(showStorage = false)
            else -> p
        })
    }

    @Composable
    fun Widget(id: String, modifier: Modifier) {
        val size = sizeOf(id)
        WidgetFrame(
            id, editing == id, lifted == id, if (lifted == id) dy else 0f, HomeFlow.sizes(id).size > 1,
            onLift = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onEdit(id); lifted = id },
            onDrag = { drag(id, it) }, onDrop = { drop() }, onResize = { resize(id, it) }, onHide = { hide(id) },
            modifier = modifier.onGloballyPositioned { bounds[id] = it.boundsInRoot() },
        ) {
            when (id) {
                // The word of the day: read again each time the home comes back (it changes with the moment of the day).
                HomeFlow.WORD -> {
                    val word = remember(resumed) { Words.of(LocalDateTime.now()) }
                    WuCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                        Column {
                            MonoLabel("Mot du jour")
                            Text(word, color = Wu.text, fontFamily = Fonts.body, fontSize = 17.sp, lineHeight = 23.sp, modifier = Modifier.padding(top = 4.dp), maxLines = if (size == HomeFlow.Size.SMALL) 4 else Int.MAX_VALUE)
                        }
                    }
                }
                HomeFlow.AGENDA -> AgendaCard(resumed) { model.open(context, Family.AGENDA) }
                HomeFlow.SECURITY -> SecurityWidget(model.security, onSecurity)
                HomeFlow.ALARM -> WuCard(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    onClick = {
                        val show = alarm?.show
                        if (show != null) runCatching { show.send() } else model.open(context, Family.CLOCK)
                    },
                ) {
                    if (snoozing != null) SnoozeCard(snoozing, now, h24) else Column {
                        MonoLabel("Prochain réveil")
                        Text(
                            alarm?.let { timeOf(it.atMillis, h24) + if (h24) "" else " " + amPm(it.atMillis) } ?: "—",
                            color = Wu.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 26.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Text(alarm?.let { dayOf(it.atMillis) } ?: "aucun réveil", color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
                    }
                }
                HomeFlow.STORAGE -> WuCard(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = { model.open(context, Family.FILES) }) {
                    Column {
                        MonoLabel("Stockage")
                        Text("${(used * 100).toInt()} %", color = Wu.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 26.sp, modifier = Modifier.padding(top = 4.dp))
                        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(Wu.elev3)) {
                            Box(Modifier.fillMaxWidth(used.coerceIn(0f, 1f)).height(5.dp).clip(CircleShape).background(Wu.tealGlow))
                        }
                    }
                }
            }
        }
    }

    for (row in HomeFlow.rows(order, shown, sizeOf)) {
        val first = row.first()
        // A Column, not a Box: a section may give its title and its tiles as separate pieces (« Souvent utilisées »), one under the other.
        if (!HomeFlow.isWidget(first)) Column(Modifier.fillMaxWidth().onGloballyPositioned { bounds[first] = it.boundsInRoot() }) {
            when (first) {
                HomeFlow.FAVORITES -> Favorites(model, onAppMenu)
                HomeFlow.FREQUENT -> Frequent(model, onAppMenu)
                HomeFlow.FREE -> FreeZone(model, onAppMenu)
                HomeFlow.SHELVES -> Categories(model, onAppMenu)
            }
        } else if (row.size == 1 && sizeOf(first) != HomeFlow.Size.SMALL) Widget(first, Modifier.fillMaxWidth())
        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (id in row) Widget(id, Modifier.weight(1f))
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/**
 * A widget on the home, as she arranges it: a long press lifts it (it follows the finger, the others make
 * room); once set down it shows its outline, a handle at its corner (drag it: one size bigger or smaller,
 * snapped) and a × (hide it); a tap elsewhere ends it.
 */
@Composable
private fun WidgetFrame(
    id: String, editing: Boolean, lifted: Boolean, dy: Float, resizable: Boolean,
    onLift: () -> Unit, onDrag: (Float) -> Unit, onDrop: () -> Unit, onResize: (Int) -> Unit, onHide: () -> Unit,
    modifier: Modifier, content: @Composable () -> Unit,
) {
    val lift by androidx.compose.runtime.rememberUpdatedState(onLift)
    val move by androidx.compose.runtime.rememberUpdatedState(onDrag)
    val drop by androidx.compose.runtime.rememberUpdatedState(onDrop)
    Box(
        modifier
            .zIndex(if (lifted) 2f else 0f)
            .graphicsLayer { translationY = dy; val s = if (lifted) 1.03f else 1f; scaleX = s; scaleY = s; shadowElevation = if (lifted) 18f else 0f }
            .pointerInput(id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    // A long press, still: it's hers to move (a tap, or a scroll, goes on to what's under)
                    val notLong = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val c = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                            if (!c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
                        }
                        @Suppress("UNREACHABLE_CODE") true
                    }
                    if (notLong != null) return@awaitEachGesture
                    lift()
                    try {
                        while (true) {
                            val c = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            move(c.position.y - c.previousPosition.y)
                        }
                    } finally { drop() }
                }
            },
    ) {
        content()
        if (editing && !lifted) {
            Box(Modifier.matchParentSize().padding(bottom = 10.dp).border(2.dp, Wu.teal, RoundedCornerShape(18.dp)))
            Box(
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(34.dp).clip(CircleShape).background(Wu.elev3).border(1.dp, Wu.teal, CircleShape)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onHide).semantics { contentDescription = "Masquer ce widget" },
                contentAlignment = Alignment.Center,
            ) { Text("×", color = Wu.text, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            if (resizable) {
                val step = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(bottom = 14.dp, end = 4.dp).size(34.dp).clip(CircleShape).background(Wu.teal)
                        .semantics { contentDescription = "Changer la taille : tire vers le bas à droite pour l'agrandir" }
                        .pointerInput(id) {
                            var acc = 0f
                            detectDragGestures(onDragStart = { acc = 0f }) { change, d ->
                                change.consume(); acc += d.x + d.y
                                if (acc > step) { onResize(+1); acc = 0f } else if (acc < -step) { onResize(-1); acc = 0f }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { Text("⤡", color = Wu.onTeal, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** A snooze running in MemoClock: when it rings, and a ring emptying over its length. */
@Composable
private fun SnoozeCard(snooze: Device.Snooze, now: Long, h24: Boolean) {
    val left = snooze.untilMillis - now
    val part = if (snooze.lengthMillis > 0) (left.toFloat() / snooze.lengthMillis).coerceIn(0f, 1f) else 0f
    val minutes = ((left + 59_999) / 60_000).coerceAtLeast(1)
    Column {
        MonoLabel("Rappel en cours")
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                timeOf(snooze.untilMillis, h24) + if (h24) "" else " " + amPm(snooze.untilMillis),
                color = Wu.teal, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 26.sp,
                modifier = Modifier.weight(1f, fill = false),
            )
            Box(Modifier.padding(start = 8.dp).size(28.dp), contentAlignment = Alignment.Center) {
                val track = Wu.elev3
                val arc = Wu.teal
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    val inset = stroke.width / 2
                    val box = androidx.compose.ui.geometry.Size(size.width - stroke.width, size.height - stroke.width)
                    drawArc(track, 0f, 360f, false, Offset(inset, inset), box, style = stroke)
                    drawArc(arc, -90f, 360f * part, false, Offset(inset, inset), box, style = stroke)
                }
                Text("$minutes", color = Wu.teal, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
        }
        Text("dans $minutes min", color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
    }
}

/** The phone's camera, ready to take a photo; its app if that fails. */
private fun openCamera(context: android.content.Context) {
    if (!Installed.start(context, Device.cameraIntent)) Device.camera(context)?.let { Installed.launch(context, it) }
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

/** "Favoris": the apps you pinned (long-press an app → Favori). Long-press and slide to reorder. */
@Composable
private fun Favorites(model: WuModel, onAppMenu: (String) -> Unit) {
    val context = LocalContext.current
    val carry = LocalCarry.current
    val apps = remember(model.layout, model.apps) { favorites(model.layout, model.apps) }
    val hand = carryFrom(Zone.FAVORITES)
    // The place opened under the finger (not when full: the app would go in the free zone).
    val gap by remember(carry, model) {
        derivedStateOf {
            val l = model.layout
            if (carry.pkg in l.favorites || l.favorites.size < FAVORITES_MAX) carry.gapIndex(Zone.FAVORITES, l.favorites) else null
        }
    }
    Column(Modifier.fillMaxWidth().dropArea(Zone.FAVORITES)) {
        SectionHead(model, "Favoris", Prefs.Folds.FAVORITES, apps.map { it.pkg })
        if (shut(model, Prefs.Folds.FAVORITES, Zone.FAVORITES)) return@Column
        Spacer(Modifier.height(7.dp))
        val shape = RoundedCornerShape(18.dp)
        Box(Modifier.fillMaxWidth().dropLight(Zone.FAVORITES, shape).padding(vertical = 2.dp)) {
            if (apps.isEmpty()) {
                Text(
                    "Glisse une app ici, ou appui long puis « Ajouter aux favoris » : elle restera à portée de main.",
                    color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
                )
                return@Box
            }
            ReorderTiles(
                withGap(apps, carry.pkg, gap), key = { it.pkg }, label = { it.label },
                onOpen = { if (it !== GAP) model.open(context, it.pkg) },
                onMenu = { if (it !== GAP) onAppMenu(it.pkg) },
                onReorder = { model.update(reorderFavorites(model.layout, it)) },
                onCarry = { app, at, grab -> app !== GAP && hand(app.pkg, app.label, at, grab) },
                register = carry.cells.getOrPut(Zone.FAVORITES) { mutableMapOf() },
                arrange = { list, cell -> TileGrid(list) { cell(it) } },
            ) { app -> if (app === GAP) GapFace() else TileFace(app.label, Modifier.alpha(if (carry.pkg == app.pkg) 0f else 1f)) { AppIcon(app.pkg) } }
        }
    }
}

/**
 * While an app is carried: « Ranger » (back to a drawer, off the home) and,
 * for one of the home, « Retirer » (off the home) or « Ne plus proposer »
 * (one of « Souvent utilisées »).
 */
@Composable
private fun Pockets(from: Zone?) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pocket(Zone.STORE, WuIcons.box, "Ranger", Modifier.weight(1f))
        if (from != null) Pocket(Zone.REMOVE, WuIcons.hidden, if (from == Zone.FREQUENT) "Ne plus proposer" else "Retirer de l'accueil", Modifier.weight(1f))
    }
}

@Composable
private fun Pocket(zone: Zone, icon: WuIcon, word: String, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.height(60.dp).clip(shape).background(Wu.elev1.copy(alpha = 0.92f)).border(1.dp, Wu.line, shape).dropZone(zone, shape).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        WuIconImage(icon, 22.dp, Wu.text2, Wu.teal.copy(alpha = 0.35f))
        Text(word, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
    }
}

/** "Souvent utilisées": the apps you open most from WuOS (those not already in the favourites or the dock). Long-press and slide to carry one. */
@Composable
private fun Frequent(model: WuModel, onAppMenu: (String) -> Unit) {
    val context = LocalContext.current
    val carry = LocalCarry.current
    val hand = carryFrom(Zone.FREQUENT)
    val apps = remember(model.layout, model.apps) { frequent(model.layout, model.apps, 8) }
    SectionHead(model, "Souvent utilisées", Prefs.Folds.FREQUENT, apps.map { it.pkg })
    // Never a place to drop on: folded stays folded.
    if (shut(model, Prefs.Folds.FREQUENT, null)) return
    Spacer(Modifier.height(7.dp))
    if (apps.isEmpty()) {
        Text(
            "Les apps que tu ouvres depuis WuOS viendront se mettre ici.",
            color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp),
        )
        return
    }
    ReorderTiles(
        apps, key = { it.pkg }, label = { it.label },
        onOpen = { model.open(context, it.pkg) },
        onMenu = { onAppMenu(it.pkg) },
        onReorder = null, // Their order is how often they are opened.
        onCarry = { app, at, grab -> hand(app.pkg, app.label, at, grab) },
        register = carry.cells.getOrPut(Zone.FREQUENT) { mutableMapOf() },
        arrange = { list, cell -> TileGrid(list) { cell(it) } },
    ) { app -> TileFace(app.label, Modifier.alpha(if (carry.pkg == app.pkg) 0f else 1f)) { AppIcon(app.pkg) } }
}

/** Where the home's scrolling part is on screen (not a state: read while carrying only). */
private class ScrollEdges { var rect: androidx.compose.ui.geometry.Rect? = null }

/**
 * While an app is carried, the finger held near the top or the bottom of
 * the home scrolls it, so the free zone and the categories below can be
 * reached (the finger is the carry's then, it cannot scroll by itself).
 */
@Composable
private fun AutoScroll(scroll: androidx.compose.foundation.ScrollState, edges: ScrollEdges) {
    val carry = LocalCarry.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(carry.active) {
        if (!carry.active) return@LaunchedEffect
        val edge = with(density) { 64.dp.toPx() }
        val fastest = with(density) { 14.dp.toPx() }
        while (carry.active) {
            androidx.compose.runtime.withFrameNanos { }
            val r = edges.rect ?: continue
            val y = carry.pointer.y
            val by = when {
                y > r.bottom - edge && y < r.bottom -> fastest * (1f - (r.bottom - y) / edge)
                y < r.top + edge && y > r.top -> -fastest * (1f - (y - r.top) / edge)
                else -> 0f
            }
            if (by != 0f) scroll.scrollBy(by)
        }
    }
}

/**
 * The home's free zone: an app stays in the cell it was put in, the empty
 * cells too, and there is always an empty row under the last one. Long-press
 * and slide carries an app (to another cell, or anywhere else).
 */
@Composable
private fun FreeZone(model: WuModel, onAppMenu: (String) -> Unit) {
    val context = LocalContext.current
    val carry = LocalCarry.current
    val hand = carryFrom(Zone.FREE)
    val free = model.layout.free
    val byPkg = remember(model.apps) { model.apps.associateBy { it.pkg } }
    val apps = remember(free, byPkg) { free.mapNotNull { p -> p?.let(byPkg::get) } }
    val cells = (free.size / FREE_COLUMNS + 1) * FREE_COLUMNS
    val tile = LocalTileSizes.current.tile
    Column(Modifier.fillMaxWidth().dropArea(Zone.FREE)) {
        SectionHead(model, "Zone libre", Prefs.Folds.FREE, apps.map { it.pkg })
        if (shut(model, Prefs.Folds.FREE, Zone.FREE)) return@Column
        Spacer(Modifier.height(7.dp))
        if (apps.isEmpty() && !carry.active) {
            Text(
                "Glisse une app ici : elle reste à la place où tu la poses.",
                color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
            )
        }
        val shape = RoundedCornerShape(18.dp)
        // The cell under the finger: read through derivedStateOf, the zone redraws when it changes, not at each move.
        val target by remember(carry) { derivedStateOf { if (carry.active && carry.zoneAt(carry.pointer) == Zone.FREE) carry.freeCellAt(carry.pointer) else null } }
        Box(Modifier.fillMaxWidth().dropLight(Zone.FREE, shape).padding(vertical = 6.dp)) {
            ReorderTiles(
                apps, key = { it.pkg }, label = { it.label },
                onOpen = { model.open(context, it.pkg) },
                onMenu = { onAppMenu(it.pkg) },
                onReorder = null, // A slide carries it: to another cell, or elsewhere.
                onCarry = { app, at, grab -> hand(app.pkg, app.label, at, grab) },
                register = carry.cells.getOrPut(Zone.FREE) { mutableMapOf() },
                arrange = { list, cell ->
                    val shown = list.associateBy { it.pkg }
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        (0 until cells).chunked(FREE_COLUMNS).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                row.forEach { i ->
                                    val app = free.getOrNull(i)?.let { shown[it] }
                                    Box(
                                        Modifier.width(tile).onGloballyPositioned { carry.freeCells[i] = it }
                                            .then(if (i == target) Modifier.background(Wu.teal.copy(alpha = 0.16f), RoundedCornerShape(12.dp)) else Modifier),
                                        contentAlignment = Alignment.TopCenter,
                                    ) {
                                        if (app != null) cell(app) else TileFace("", dashed = true) { Box(Modifier.size(LocalTileSizes.current.icon)) }
                                    }
                                }
                            }
                        }
                    }
                },
            ) { app -> TileFace(app.label, Modifier.alpha(if (carry.pkg == app.pkg) 0f else 1f)) { AppIcon(app.pkg) } }
        }
    }
}

/**
 * Every drawer at the bottom of the home, as cards (four of its icons,
 * its name, how many): a touch opens it under the cards, one at a time.
 * An app let go on a card is put away in it (off the home).
 */
@Composable
private fun Categories(model: WuModel, onAppMenu: (String) -> Unit) {
    val carry = LocalCarry.current
    val shelves = remember(model.layout, model.apps) { shelves(model.layout, model.apps) }
    val rest = remember(model.layout, model.apps) { rest(model.layout, model.apps, model.ourPackages) }
    val fronts = drawerFronts(model, shelves, rest)
    val drop = LocalShelfDrop.current
    val open = drop.opened?.id
    // Where each card is: the drop swells from it.
    val cards = remember { mutableMapOf<String, androidx.compose.ui.geometry.Rect>() }
    fun appsOf(id: String): List<String> = when (id) {
        OURS -> model.ours.map { it.pkg }.filter { model.isInstalled(it) }
        REST -> rest.map { it.pkg }
        else -> shelves.firstOrNull { it.drawer.id == id }?.apps.orEmpty().map { it.pkg }
    }
    // The card under the finger: read through derivedStateOf, the cards redraw when it changes, not at each move.
    val over by remember(carry) { derivedStateOf { if (carry.active && carry.zoneAt(carry.pointer) == Zone.SHELF) carry.shelfAt(carry.pointer) else null } }
    Column(Modifier.fillMaxWidth().dropArea(Zone.SHELF)) {
        SectionHead(model, "Catégories", Prefs.Folds.SHELVES)
        if (shut(model, Prefs.Folds.SHELVES, Zone.SHELF)) return@Column
        Spacer(Modifier.height(7.dp))
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            fronts.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { f ->
                        val shape = RoundedCornerShape(18.dp)
                        val lit = open == f.id || over == f.id
                        Column(
                            Modifier.weight(1f).clip(shape).background(Wu.front)
                                .border(if (over == f.id) 2.dp else 1.dp, if (lit) f.color else Wu.line, shape)
                                // A place to put an app away (not « Applications »: ours stay there).
                                .then(if (f.id != OURS) Modifier.onGloballyPositioned { carry.shelves[f.id] = it } else Modifier)
                                .onGloballyPositioned { cards[f.id] = it.boundsInRoot() }
                                .clickable(onClickLabel = "Ouvrir ${f.name}", role = Role.Button) {
                                    cards[f.id]?.let { drop.open(f.id, it) }
                                }
                                .padding(10.dp),
                        ) {
                            val first = appsOf(f.id).take(4)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                (0 until 4).chunked(2).forEach { r ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        r.forEach { j ->
                                            val p = first.getOrNull(j)
                                            if (p != null) AppIcon(p, 22.dp, badge = false)
                                            else Box(Modifier.size(22.dp).clip(RoundedCornerShape(7.dp)).background(Wu.elev2))
                                        }
                                    }
                                }
                            }
                            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(f.color))
                                Text(f.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp).weight(1f))
                                Text(f.count.toString(), color = Wu.muted, fontFamily = Fonts.digits, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** The category open as a drop (ShelfDrop): its apps in full size, as in the drawers. */
@Composable
private fun ShelfDropFor(model: WuModel, onAppMenu: (String) -> Unit, drop: ShelfDrop) {
    if (drop.opened == null) return
    val shelves = remember(model.layout, model.apps) { shelves(model.layout, model.apps) }
    val rest = remember(model.layout, model.apps) { rest(model.layout, model.apps, model.ourPackages) }
    val fronts = drawerFronts(model, shelves, rest)
    ShelfDropLayer(drop, front = { id -> fronts.firstOrNull { it.id == id } }) { o ->
        when (o.id) {
            OURS -> OurApps(model, onAppMenu)
            REST -> AppsGrid(model, rest, onAppMenu)
            else -> AppsGrid(
                model, shelves.firstOrNull { it.drawer.id == o.id }?.apps.orEmpty(), onAppMenu,
                empty = "Vide pour l'instant : glisse une app sur sa carte pour la ranger ici.",
                onReorder = { model.update(app.wuos.home.reorderDrawer(model.layout, o.id, it)) },
            )
        }
    }
}

/**
 * The apps always at hand: the dock grows with what is put in it, up to
 * [DOCK_MAX]; at its fullest, icons alone (the names would be cut).
 * Long-press and slide to reorder, long-press alone for the menu.
 */
@Composable
private fun Dock(model: WuModel, onAppMenu: (String) -> Unit) {
    val context = LocalContext.current
    val carry = LocalCarry.current
    val apps = model.layout.dock.mapNotNull { pkg -> model.apps.firstOrNull { it.pkg == pkg } }
    val hand = carryFrom(Zone.DOCK)
    val shape = RoundedCornerShape(24.dp)
    val zone = Modifier
        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
        .fillMaxWidth()
        .clip(shape)
        .background(Wu.elev2.copy(alpha = 0.92f))
        .border(1.dp, Wu.line, shape)
        .dropZone(Zone.DOCK, shape)
    if (apps.isEmpty()) {
        Box(zone.height(76.dp), contentAlignment = Alignment.Center) {
            Text("Glisse ici les apps de tous les jours", color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp)
        }
        return
    }
    // A full dock: the tile under the carried app steps back (they will swap). Room left: a place opens under the finger.
    // Both read through derivedStateOf: the dock redraws when they change, not at each move of the finger.
    val full = model.layout.dock.size >= DOCK_MAX && carry.pkg !in model.layout.dock
    val target by remember(carry, model) {
        derivedStateOf {
            val dock = model.layout.dock
            if (carry.active && dock.size >= DOCK_MAX && carry.pkg !in dock && carry.zoneAt(carry.pointer) == Zone.DOCK) carry.nearest(Zone.DOCK, dock, carry.pointer) else null
        }
    }
    val gap by remember(carry, model) {
        derivedStateOf {
            val dock = model.layout.dock
            if (dock.size < DOCK_MAX || carry.pkg in dock) carry.gapIndex(Zone.DOCK, dock) else null
        }
    }
    val shown = withGap(apps, carry.pkg, if (full) null else gap)
    val bare = shown.size >= DOCK_MAX
    ReorderTiles(
        shown, key = { it.pkg }, label = { it.label },
        onOpen = { if (it !== GAP) model.open(context, it.pkg) },
        onMenu = { if (it !== GAP) onAppMenu(it.pkg) },
        onReorder = { model.update(reorderDock(model.layout, it)) },
        onCarry = { app, at, grab -> app !== GAP && hand(app.pkg, app.label, at, grab) },
        register = carry.cells.getOrPut(Zone.DOCK) { mutableMapOf() },
        modifier = zone.padding(vertical = 8.dp),
        // Equal cells: 5 tiles fit too (a cell narrower than a tile cuts the label, never overlaps).
        arrange = { list, cell ->
            Row(Modifier.fillMaxWidth()) {
                list.forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { cell(it) } }
            }
        },
    ) { app ->
        if (app === GAP) { GapFace(bare); return@ReorderTiles }
        val bump = app.pkg == target
        val look = Modifier.graphicsLayer {
            val s = if (bump) 0.84f else 1f
            scaleX = s; scaleY = s
            alpha = if (bump) 0.3f else if (carry.pkg == app.pkg) 0f else 1f
        }
        // Full: a little smaller, without names (TalkBack still says them).
        if (bare) Box(look.padding(vertical = 8.dp)) { AppIcon(app.pkg, LocalTileSizes.current.icon * 0.88f) }
        else TileFace(app.label, look) { AppIcon(app.pkg) }
    }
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

/**
 * The tip of an arrow pointing down, at the top of the home, in the theme's
 * colour and see-through: touched (or pulled down), the WuOS panel comes,
 * not Android's (which a pull from the very top of the screen brings).
 * Something waiting there (a message, a mail: not a player): it pulses
 * gently three times, then stays brighter (at once, without animations or
 * on battery saving); a new one pulses again. Never a pulse without end:
 * the home would redraw at every screen refresh.
 */
@Composable
private fun PanelHint(onOpen: () -> Unit) {
    val count = app.wuos.panel.NotificationStore.items.count { it.clearable }
    val waiting = count > 0
    val lively = rememberLively()
    val pulse = remember { androidx.compose.animation.core.Animatable(if (waiting) 1f else 0f) }
    LaunchedEffect(count, lively) {
        if (!waiting) { pulse.snapTo(0f); return@LaunchedEffect }
        if (!lively) { pulse.snapTo(1f); return@LaunchedEffect }
        val ease = androidx.compose.animation.core.tween<Float>(1100, easing = androidx.compose.animation.core.FastOutSlowInEasing)
        pulse.snapTo(0f)
        repeat(3) { i -> pulse.animateTo(1f, ease); if (i < 2) pulse.animateTo(0f, ease) }
    }
    // Read while drawing only: the pulse redraws the arrow, nothing else.
    val beat: () -> Float = { pulse.value }
    val teal = Wu.teal
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(width = 72.dp, height = 24.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = if (waiting) "Ouvrir le panneau WuOS (notifications)" else "Ouvrir le panneau WuOS", role = Role.Button, onClick = onOpen),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(width = 22.dp, height = 8.dp).graphicsLayer { val k = 1f + 0.15f * beat(); scaleX = k; scaleY = k; translationY = 2.dp.toPx() * beat() }) {
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width / 2, size.height)
                    lineTo(size.width, 0f)
                }
                drawPath(path, teal.copy(alpha = 0.55f + 0.45f * beat()), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
        }
    }
}

/** Three quick taps (within 900 ms of each other), counted from single and double taps alike. */
internal class QuitTaps {
    private var count = 0
    private var last = 0L

    /** [n] taps at [now]; true when they make three. */
    fun add(n: Int, now: Long): Boolean {
        count = if (now - last <= 900) count + n else n
        last = now
        if (count >= 3) { count = 0; return true }
        return false
    }
}

/** The cross touched: back to her Android (Android's list of home screens, where she touches her old one), or stay. */
@Composable
private fun QuitDialog(onBack: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val other = remember { runCatching { Device.otherHomeName(context) }.getOrNull() }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Wu.elev1,
        title = { Text("Revenir à ton Android ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            QuitChoice(
                "Revenir à mon Android",
                "Android te montre la liste des accueils : touche " + (other?.let { "« $it »" } ?: "ton ancien") + ". WuOS reste installé, rien n'est effacé.",
                main = true, onClick = onBack,
            )
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Rester sur WuOS", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

/** The way out: what it is, and what happens then. */
@Composable
private fun QuitChoice(title: String, what: String, main: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Wu.elev2)
            .border(1.dp, if (main) Wu.teal else Wu.line, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(title, color = if (main) Wu.teal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text(what, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.5.sp, lineHeight = 19.sp)
    }
}
