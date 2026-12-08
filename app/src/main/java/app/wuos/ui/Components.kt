package app.wuos.ui

import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import app.wuos.panel.NotificationStore
import app.wuos.R
import app.wuos.apps.Catalog
import app.wuos.apps.Family
import app.wuos.apps.FamilyApp
import app.wuos.apps.Installed
import app.wuos.home.Prefs
import app.wuos.update.UpdateCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ------------------------------------------------------------ App tiles --

/** Set once at the top from the settings ("Icônes WuOS"). */
val LocalWuIcons = staticCompositionLocalOf { false }

/** Set once at the top: the settings, for the apps' bubbles (Personnaliser). */
val LocalLook = compositionLocalOf { Prefs() }

/**
 * An installed app's own icon: at once if already loaded, else loaded off
 * the main thread. Remembered per app, so a tile that moves never shows,
 * even for an instant, the icon of the app that was in its place.
 */
@Composable
fun AppIcon(pkg: String, size: Dp = LocalTileSizes.current.icon, bubble: Prefs.Bubble? = null, badge: Boolean = true) {
    Box(Modifier.size(size)) {
        AppIconImage(pkg, size, bubble)
        // A notification waiting (MemoChat, MemoCat, any app): a dot in the theme's colour.
        if (badge && NotificationStore.items.any { it.pkg == pkg && it.clearable }) NotificationDot(size, Modifier.align(Alignment.TopEnd))
    }
}

/** The dot of an app with a notification waiting: the theme's main colour, ringed with the background. */
@Composable
private fun NotificationDot(icon: Dp, modifier: Modifier) {
    val d = icon * 0.26f
    Box(modifier.size(d).clip(CircleShape).background(Wu.bg).padding(d * 0.14f).clip(CircleShape).background(Wu.teal))
}

@Composable
private fun AppIconImage(pkg: String, size: Dp, bubble: Prefs.Bubble?) {
    // Memo Dash is WuOS's own security console shown as an app: its bundled icon, not a package's.
    if (pkg == Family.DASH) {
        Box(Modifier.size(size).clip(iconShape)) {
            Image(painterResource(R.drawable.memo_dash), contentDescription = null, modifier = Modifier.size(size))
        }
        return
    }
    // Contacts is WuOS's own contacts app shown as an app: its bundled icon, not a package's.
    if (pkg == Family.CONTACTS) {
        Box(Modifier.size(size).clip(iconShape)) {
            Image(painterResource(R.drawable.ic_contacts), contentDescription = null, modifier = Modifier.size(size))
        }
        return
    }
    if (pkg == Family.AGENDA) {
        Box(Modifier.size(size).clip(iconShape)) {
            Image(painterResource(R.drawable.ic_agenda), contentDescription = null, modifier = Modifier.size(size))
        }
        return
    }
    if (pkg == Family.PHONE || pkg == Family.MESSAGES) {
        Box(Modifier.size(size).clip(iconShape)) {
            Image(painterResource(if (pkg == Family.PHONE) R.drawable.ic_phone_app else R.drawable.ic_messages), contentDescription = null, modifier = Modifier.size(size))
        }
        return
    }
    // WuMail: drawn in the theme's colours.
    if (pkg == Family.MAIL) {
        // Its dot only while a new mail waits (its notification is there; it goes once seen in WuMail).
        val own = LocalContext.current.packageName
        val fresh = NotificationStore.items.any { it.pkg == own && it.channel == app.wuos.mail.MailWatch.CHANNEL }
        Box(Modifier.size(size).clip(iconShape)) { MailIcon(size, fresh) }
        return
    }
    if (pkg == Family.DRAWINGS) {
        Box(Modifier.size(size).clip(iconShape)) { DrawingsIcon(size) }
        return
    }
    if (pkg == Family.CALC || pkg == Family.VOICE || pkg == Family.GALLERY || pkg == Family.CAMERA || pkg == Family.PASSWORDS || pkg == Family.STORE) {
        Box(Modifier.size(size).clip(iconShape)) {
            Image(painterResource(when (pkg) { Family.CALC -> R.drawable.ic_calc; Family.VOICE -> R.drawable.ic_voice; Family.PASSWORDS -> R.drawable.ic_passwords; Family.CAMERA -> R.drawable.ic_camera; Family.STORE -> R.drawable.ic_store; else -> R.drawable.ic_gallery }), contentDescription = null, modifier = Modifier.size(size))
        }
        return
    }
    if (pkg == Family.REMOTE) {
        Box(Modifier.size(size).clip(iconShape)) {
            Image(painterResource(R.drawable.ic_remote), contentDescription = null, modifier = Modifier.size(size))
        }
        return
    }
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val wuStyle = LocalWuIcons.current
    val tile = Wu.elev2.toArgb()
    val accent = Wu.teal.toArgb()
    val look = bubble ?: LocalLook.current.bubbleOf(pkg)
    if (look.shape != Prefs.Shape.NATURAL) {
        var drawn by remember(pkg, px, look, wuStyle, tile, accent) {
            mutableStateOf(Installed.cachedBubble(pkg, px, look.shape, look.color, wuStyle, tile, accent))
        }
        LaunchedEffect(pkg, px, look, wuStyle, tile, accent) {
            if (drawn == null) drawn = withContext(Dispatchers.IO) { Installed.bubble(context, pkg, px, look.shape, look.color, wuStyle, tile, accent) }
        }
        Box(Modifier.size(size)) { drawn?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) } }
        return
    }
    var icon by remember(pkg, px, wuStyle, tile, accent) { mutableStateOf(Installed.cachedIcon(pkg, px, wuStyle, tile, accent)) }
    LaunchedEffect(pkg, px, wuStyle, tile, accent) {
        if (icon == null) icon = withContext(Dispatchers.IO) { Installed.icon(context, pkg, px, wuStyle, tile, accent) }
    }
    Box(Modifier.size(size).clip(iconShape)) {
        icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) }
    }
}

/** A tile: an icon and its name under it. [dashed]: an app not there yet. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tile(
    label: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    dashed: Boolean = false,
    icon: @Composable () -> Unit,
) {
    TileFace(
        label,
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick, onClickLabel = label, role = Role.Button),
        dashed,
        icon,
    )
}

/** What a tile looks like, without its gestures ([modifier] adds them). */
@Composable
fun TileFace(label: String, modifier: Modifier = Modifier, dashed: Boolean = false, icon: @Composable () -> Unit) {
    Column(
        Modifier
            .width(LocalTileSizes.current.tile)
            .clip(RoundedCornerShape(12.dp))
            .then(modifier)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.alpha(if (dashed) 0.55f else 1f).then(if (dashed) Modifier.dashedBorder() else Modifier)) { icon() }
        Text(
            label,
            color = if (dashed) Wu.muted else Wu.text,
            fontFamily = Fonts.body,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

/** An empty dashed square with an icon: an app still to build. */
@Composable
fun UpcomingIcon(icon: ImageVector, size: Dp = LocalTileSizes.current.icon) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = Wu.muted, modifier = Modifier.size(22.dp))
    }
}

fun Modifier.dashedBorder(): Modifier = drawBehind {
    drawRoundRect(
        Wu.muted,
        cornerRadius = CornerRadius(14.dp.toPx()),
        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
    )
}

/** Tiles four per row, rows spaced evenly. */
@Composable
fun <T> TileGrid(items: List<T>, modifier: Modifier = Modifier, tile: @Composable (T) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { tile(it) }
                repeat(4 - row.size) { Spacer(Modifier.width(LocalTileSizes.current.tile)) }
            }
        }
    }
}

// --------------------------------------------------------------- Search --

@Composable
fun SearchField(
    value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, onGo: () -> Unit = {},
    /** To put the cursor in it from outside (the home's search bar: type at once). */
    focus: androidx.compose.ui.focus.FocusRequester? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Wu.elev2)
            .border(1.dp, Wu.line, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = Wu.muted, modifier = Modifier.size(18.dp))
        Box(Modifier.weight(1f).padding(start = 10.dp)) {
            if (value.isEmpty()) Text(placeholder, color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp, maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp),
                cursorBrush = SolidColor(Wu.teal),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onGo() }),
                modifier = Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier),
            )
        }
        if (value.isNotEmpty()) {
            Icon(
                Icons.Filled.Close, contentDescription = "Effacer", tint = Wu.text2,
                modifier = Modifier.size(20.dp).clip(CircleShape).clickable { onChange("") },
            )
        }
    }
}

// ---------------------------------------------------------------- Bits --

/** "Nouvelle version disponible": WuOS downloads its new APK and installs it over itself. */
@Composable
fun UpdatePill(model: WuModel, resumed: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Shown as soon as any look finds a newer WuOS (here, Réglages, or the background one).
    val found by UpdateCheck.found.collectAsState()
    // Asked each time the home comes back, and every 2 minutes while it stays on screen (our server's latest.json: a few bytes).
    LaunchedEffect(resumed) {
        while (true) {
            UpdateCheck.isUpdateAvailable(context)
            kotlinx.coroutines.delay(2 * 60_000L)
        }
    }
    if (!UpdateCheck.isNewer(found)) return
    // Downloading WuOS itself: the pill says how far, and breathes.
    val progress = model.installing[context.packageName]
    Text(
        when {
            progress == null -> "↓  Nouvelle version disponible"
            progress >= 100 -> "Installation…"
            progress < 0 -> "Téléchargement…"
            else -> "Téléchargement… $progress %"
        },
        color = Wu.onTeal,
        fontFamily = Fonts.body,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        modifier = modifier
            .pulse(progress != null)
            .press { if (progress == null) model.install(context, context.packageName, UpdateCheck.apkUrl) }
            .clip(CircleShape)
            .background(Wu.teal)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/**
 * Our apps' updates going on (« Tout mettre à jour »): « Mise à jour… 42 % ·
 * 2 en attente », or null when nothing is going on. WuOS's own download apart.
 */
fun updatesInProgress(model: WuModel, own: String): String? {
    val going = model.installing.filterKeys { it != own }
    val stopped = model.stopped
    val scanning = model.scanning
    if (going.isEmpty() && model.waiting.isEmpty() && stopped == null && scanning == null) return null
    val p = going.values.firstOrNull()
    val away = !model.inFront
    val now = when {
        stopped != null -> "${model.nameOf(stopped)} pas installée · Réessayer ?"
        model.unanswered != null -> "Fenêtre d'Android fermée · Rouvrir ?"
        model.asking != null -> "${model.nameOf(model.asking!!)} · ${model.askStep}"
        scanning != null -> "${model.nameOf(scanning)} · ${model.askStep}"
        model.holding != null -> if (away) "En pause : reviens sur WuOS" else "Ouverture de la fenêtre d'Android…"
        p == null && model.settling -> if (away) "En pause : reviens sur WuOS" else "Android termine son analyse…"
        p == null -> "Mise à jour…"
        p >= 100 -> "Installation…"
        p < 0 -> "Téléchargement…"
        else -> "Téléchargement… $p %"
    }
    val left = model.waiting.size
    return if (left == 0) now else "$now · $left en attente"
}


/** A paintbrush (Material's "brush", not in the core icons): the way to Personnaliser. */
val BrushIcon: ImageVector by lazy {
    ImageVector.Builder("Brush", 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(
            "M7,14c-1.66,0 -3,1.34 -3,3 0,1.31 -1.16,2 -2,2 0.92,1.22 2.49,2 4,2 2.21,0 4,-1.79 4,-4 0,-1.66 -1.34,-3 -3,-3z" +
                "M20.71,4.63l-1.34,-1.34c-0.39,-0.39 -1.02,-0.39 -1.41,0L9,12.25 11.75,15l8.96,-8.96c0.39,-0.39 0.39,-1.02 0,-1.41z",
        ),
        fill = SolidColor(Color.Black),
    ).build()
}

/**
 * Whether this screen is really in use (WuOS in front, resumed). Every loop
 * that reads or refreshes something waits on it: nothing runs for a screen
 * left behind, in the background, or with the phone's screen off.
 */
@androidx.compose.runtime.Composable
fun rememberOnScreen(): Boolean {
    val state by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
}

/**
 * « Mise à jour de N applications »: touched, it updates them all one after
 * the other; the « ▸ » at its end (own 40 dp target) opens the chooser. One
 * update only: no arrow, the pill opens Applications as before.
 */
@Composable
fun UpdatesPill(model: WuModel, going: String?, behind: Int, onOpenDrawers: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    val pending = model.ours.map { it.pkg }.filter { it in model.updates && it !in model.installing && it !in model.waiting }
    val several = going == null && pending.size > 1
    val shape = CircleShape
    Row(
        modifier
            .pulse(going != null)
            .clip(shape)
            .border(1.dp, Wu.teal.copy(alpha = 0.5f), shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            going ?: ("↓  " + if (behind == 1) "Mise à jour d'une application" else "Mise à jour de $behind applications"),
            color = Wu.teal,
            fontFamily = Fonts.body,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            modifier = Modifier
                .press { if (several) model.installAll(context, pending, skipFailures = true) else onOpenDrawers() }
                .padding(start = 12.dp, end = if (several) 4.dp else 12.dp, top = 12.dp, bottom = 12.dp),
        )
        if (several) {
            Box(
                Modifier
                    .size(40.dp)
                    .clickable(onClickLabel = "Choisir les applications à mettre à jour", role = Role.Button) { choosing = true },
                contentAlignment = Alignment.Center,
            ) {
                Text("▸", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
    if (choosing && several) UpdatesChooser(model, pending, onClose = { choosing = false })
    else if (choosing) choosing = false
}

/** The compact chooser: each app with an update, ticked by default; « Mettre à jour la sélection » or one row's « Mettre à jour ». */
@Composable
private fun UpdatesChooser(model: WuModel, pending: List<String>, onClose: () -> Unit) {
    val context = LocalContext.current
    var off by remember { mutableStateOf(setOf<String>()) }
    val picked = pending.filter { it !in off }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Wu.elev1)
                .border(1.dp, Wu.line, RoundedCornerShape(20.dp))
                .padding(vertical = 12.dp),
        ) {
            Text("Mises à jour", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                pending.forEach { pkg ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(
                            checked = pkg !in off,
                            onCheckedChange = { off = if (it) off - pkg else off + pkg },
                            colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = Wu.teal, checkmarkColor = Wu.onTeal, uncheckedColor = Wu.text2),
                        )
                        model.ours.firstOrNull { it.pkg == pkg }?.let { FamilyIcon(it, 30.dp) }
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(model.nameOf(pkg), color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1)
                            Text(model.updateLine(pkg), color = Wu.muted, fontFamily = Fonts.body, fontSize = 11.sp, maxLines = 1)
                        }
                        Text(
                            "Mettre à jour", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                            modifier = Modifier
                                .press { onClose(); model.installAll(context, listOf(pkg), skipFailures = true) }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Text("Fermer", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.press(onClick = onClose).padding(horizontal = 12.dp, vertical = 12.dp))
                Text(
                    "Mettre à jour la sélection", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                    modifier = Modifier
                        .alpha(if (picked.isEmpty()) 0.4f else 1f)
                        .press { if (picked.isNotEmpty()) { onClose(); model.installAll(context, picked, skipFailures = true) } }
                        .clip(CircleShape).background(Wu.teal)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }
}
