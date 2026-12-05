package app.wuos.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.panel.NotificationStore
import app.wuos.panel.Quick
import app.wuos.panel.Torch
import app.wuos.panel.WuNotif
import app.wuos.panel.notificationAccessGranted
import app.wuos.panel.openNotificationAccess
import java.time.Instant
import kotlin.math.abs
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The WuOS panel, pulled down from the top of the home screen: our own quick
 * toggles (flashlight real, Wi-Fi / data / Bluetooth open the system panels)
 * and the phone's notifications once « accès aux notifications » is granted.
 */
@Composable
fun QuickPanel(onClose: () -> Unit, onOpenSettings: () -> Unit, bubble: Boolean, onBubble: () -> Unit, curtain: Curtain) {
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { Torch.init(context) }
    // Re-checked each time the panel opens (the user may have just granted access).
    var granted by remember { mutableStateOf(notificationAccessGranted(context)) }
    LaunchedEffect(Unit) { granted = notificationAccessGranted(context) }

    // A curtain: up anywhere closes it (once the list is at its end), following the thumb both ways.
    // Drawn over the home's root: it watches its own touches, so the panel is never left half-way.
    // A veil of water too, its edge at the panel's foot (its height is the thumb's run).
    val edge = { curtain.progress * curtain.height }
    val veil = rememberVeil(curtain, below = false, edgeY = edge)
    val corner = with(androidx.compose.ui.platform.LocalDensity.current) { 22.dp.toPx() }
    val see = if (veilBlurs(veil.lively)) 0.88f else 0.96f
    Box(Modifier.fillMaxSize().curtainTouch(curtain).verticalThumb(curtain) { curtain.drag(it) }) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = curtain.progress }.background(Color.Black.copy(alpha = 0.5f))
                .clickable(onClickLabel = "Fermer le panneau", role = Role.Button, indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { onClose() },
        )
        Box(Modifier.fillMaxSize().veilBack(veil, edge, fill = { Wu.elev1.copy(alpha = see) }, corner = corner).veilFront(veil, edge, corner = corner)) {
        Column(
            Modifier.fillMaxWidth()
                .onSizeChanged { curtain.height = it.height.toFloat() }
                .graphicsLayer {
                    translationY = -(1f - curtain.progress) * size.height
                    shape = VeilShape(veil, corner)
                    clip = true
                }
                .statusBarsPadding()
                .nestedScroll(curtain.nested)
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                Text("WuOS", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = "Réglages", role = Role.Button) { onOpenSettings() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Settings, contentDescription = null, tint = Wu.text2, modifier = Modifier.size(20.dp))
                }
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = "Fermer", role = Role.Button) { onClose() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, contentDescription = null, tint = Wu.text2, modifier = Modifier.size(20.dp))
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (Torch.available) Toggle("🔦", "Lampe", Torch.on, Modifier.weight(1f)) { Torch.toggle() }
                Toggle("📶", "Wi-Fi", false, Modifier.weight(1f)) { Quick.wifi(context) }
                Toggle("📡", "Données", false, Modifier.weight(1f)) { Quick.data(context) }
                Toggle("🔵", "Bluetooth", false, Modifier.weight(1f)) { Quick.bluetooth(context) }
            }
            // Its own row: five tiles would cut the names on a narrow phone.
            Toggle("💬", "Afficher la bulle Claude", bubble, Modifier.fillMaxWidth().padding(top = 10.dp)) { onBubble() }

            Box(Modifier.padding(vertical = 14.dp).fillMaxWidth().size(1.dp).background(Wu.line))

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                Text("Notifications", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                if (granted && NotificationStore.items.any { it.clearable }) Text(
                    "Tout effacer", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { NotificationStore.clearAll() }.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }

            if (!granted) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(14.dp)).padding(14.dp),
                ) {
                    Text("Voir tes notifications ici", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        "Autorise WuOS à lire les notifications (Android te le demande une fois). Rien ne quitte le téléphone.",
                        color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                    )
                    Text(
                        "Autoriser", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Wu.teal).clickable(role = Role.Button) { openNotificationAccess(context) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            } else if (NotificationStore.items.isEmpty()) {
                Text("Aucune notification", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
            } else {
                // By app, each its own frame: what is going on (a session, a timer, a recording) first, then the newest.
                val groups = NotificationStore.items.groupBy { it.pkg }.entries.sortedBy { (_, list) -> if (list.any { !it.clearable }) 0 else 1 }
                for ((pkg, list) in groups) key(pkg) { AppGroup(pkg, list, onOpened = onClose) }
            }
        }
        }
    }
}

@Composable
private fun Toggle(icon: String, label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp))
            .background(if (active) Wu.teal.copy(alpha = 0.18f) else Wu.surface)
            .border(1.dp, if (active) Wu.teal else Wu.line, RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(icon, fontSize = 20.sp)
        Text(label, color = if (active) Wu.teal else Wu.text2, fontFamily = Fonts.body, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
    }
}

private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

/** One app's notifications in one frame: its icon and name, then each of them; past three, the others fold. */
@Composable
private fun AppGroup(pkg: String, list: List<WuNotif>, onOpened: () -> Unit) {
    var open by remember(pkg) { mutableStateOf(false) }
    val shown = if (open || list.size <= 3) list else list.take(2)
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(14.dp))) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(pkg, 22.dp, badge = false)
            Text(list.first().app + if (list.size > 1) "  ·  ${list.size}" else "", color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp))
            if (list.size > 1 && list.any { it.clearable }) Text(
                "Effacer", color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { list.forEach { NotificationStore.dismiss(it.key) } }.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        shown.forEachIndexed { i, n ->
            if (i > 0) Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().size(1.dp).background(Wu.line))
            key(n.key) { NotifRow(n, onOpened) }
        }
        if (shown.size < list.size) Text(
            "+ ${list.size - shown.size} autre${if (list.size - shown.size > 1) "s" else ""}", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { open = true }.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

/**
 * Touched: opens what the notification points to, then closes the panel.
 * Swiped sideways: cleared, or hidden in WuOS if Android keeps it. Under it,
 * its buttons, and « Répondre » to answer from here.
 */
@Composable
private fun NotifRow(n: WuNotif, onOpened: () -> Unit) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(1) }
    var replying by remember(n.key) { mutableStateOf(false) }
    var answer by remember(n.key) { mutableStateOf("") }
    fun say(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
    Column(
        Modifier.fillMaxWidth()
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .graphicsLayer {
                translationX = offset.value
                alpha = 1f - (abs(offset.value) / width).coerceIn(0f, 1f) * 0.7f
            }
            .draggable(
                orientation = Orientation.Horizontal,
                enabled = !replying,
                state = rememberDraggableState { d -> scope.launch { offset.snapTo(offset.value + d) } },
                onDragStopped = { velocity ->
                    val gone = abs(offset.value) > width * 0.35f || abs(velocity) > 1500f
                    if (gone) {
                        offset.animateTo(if (offset.value + velocity * 0.1f < 0) -width.toFloat() else width.toFloat(), tween(150))
                        NotificationStore.dismiss(n.key)
                    } else {
                        offset.animateTo(0f)
                    }
                },
            ),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Ouvrir") {
                if (NotificationStore.open(context, n)) onOpened() else say("${n.app} ne s'ouvre pas")
            }.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (n.title.isNotEmpty()) Text(n.title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    val t = runCatching { Instant.ofEpochMilli(n.whenMs).atZone(zone).format(hhmm) }.getOrDefault("")
                    if (t.isNotEmpty()) Text((if (n.title.isNotEmpty()) "  ·  " else "") + t, color = Wu.muted, fontFamily = Fonts.body, fontSize = 11.sp)
                }
                if (n.messages.size > 1) {
                    // A conversation: who wrote what, the last few.
                    n.messages.forEach { (who, what) ->
                        Text(
                            androidx.compose.ui.text.buildAnnotatedString {
                                withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold, color = Wu.text)) { append(who) }
                                append("  ")
                                append(what)
                            },
                            color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                } else if (n.text.isNotEmpty()) Text(n.text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.size(32.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = if (n.clearable) "Effacer" else "Masquer") { NotificationStore.dismiss(n.key) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Close, contentDescription = null, tint = Wu.muted, modifier = Modifier.size(16.dp))
            }
        }
        // Its buttons, then « Répondre ».
        if (!replying && (n.reply != null || n.actions.isNotEmpty())) Row(
            Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (n.reply != null) Chip(n.reply.title?.toString()?.ifBlank { null } ?: "Répondre", lit = true) { replying = true }
            n.actions.forEach { a -> Chip(a.title.toString()) { if (!NotificationStore.act(context, n, a)) say("${n.app} n'a pas répondu") } }
        }
        if (replying) Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Wu.elev1).border(1.dp, Wu.teal, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (answer.isEmpty()) Text("Ta réponse à ${n.title.ifEmpty { n.app }}", color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp, maxLines = 1)
                androidx.compose.foundation.text.BasicTextField(
                    answer, { answer = it }, cursorBrush = androidx.compose.ui.graphics.SolidColor(Wu.teal), maxLines = 4,
                    textStyle = androidx.compose.ui.text.TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            Chip("Envoyer", lit = true, modifier = Modifier.padding(start = 8.dp)) {
                val text = answer.trim()
                if (text.isNotEmpty()) {
                    if (NotificationStore.reply(context, n, text)) { say("Envoyé"); answer = ""; replying = false } else say("Pas envoyé : ${n.app} n'a pas répondu")
                }
            }
            Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Annuler") { replying = false }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Close, contentDescription = null, tint = Wu.text2, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** A small button under a notification; [lit]: the main one. */
@Composable
private fun Chip(word: String, lit: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        word, color = if (lit) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(if (lit) Wu.teal else Wu.elev1).border(1.dp, if (lit) Wu.teal else Wu.line, RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    )
}
