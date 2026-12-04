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
fun QuickPanel(onClose: () -> Unit, onOpenSettings: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { Torch.init(context) }
    // Re-checked each time the panel opens (the user may have just granted access).
    var granted by remember { mutableStateOf(notificationAccessGranted(context)) }
    LaunchedEffect(Unit) { granted = notificationAccessGranted(context) }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
                .clickable(onClickLabel = "Fermer le panneau", role = Role.Button, indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { onClose() },
        )
        Column(
            Modifier.fillMaxWidth().statusBarsPadding()
                .clip(RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp))
                .background(Wu.elev1)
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
                for (n in NotificationStore.items) key(n.key) { NotifRow(n, onOpened = onClose) }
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

/** Touched: opens what the notification points to, then closes the panel. Swiped sideways: cleared, or hidden in WuOS if Android keeps it. */
@Composable
private fun NotifRow(n: WuNotif, onOpened: () -> Unit) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(1) }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp)
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .graphicsLayer {
                translationX = offset.value
                alpha = 1f - (abs(offset.value) / width).coerceIn(0f, 1f) * 0.7f
            }
            .draggable(
                orientation = Orientation.Horizontal,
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
            )
            .clip(RoundedCornerShape(14.dp)).background(Wu.surface)
            .clickable(role = Role.Button, onClickLabel = "Ouvrir") {
                if (NotificationStore.open(context, n)) onOpened() else android.widget.Toast.makeText(context, "${n.app} ne s'ouvre pas", android.widget.Toast.LENGTH_SHORT).show()
            }
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 2.dp)) {
                Text(n.app, color = Wu.text2, fontFamily = Fonts.body, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val t = runCatching { Instant.ofEpochMilli(n.whenMs).atZone(zone).format(hhmm) }.getOrDefault("")
                if (t.isNotEmpty()) Text(" · $t", color = Wu.muted, fontFamily = Fonts.body, fontSize = 11.sp)
            }
            if (n.title.isNotEmpty()) Text(n.title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (n.text.isNotEmpty()) Text(n.text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.size(32.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = if (n.clearable) "Effacer" else "Masquer") { NotificationStore.dismiss(n.key) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Close, contentDescription = null, tint = Wu.muted, modifier = Modifier.size(16.dp))
        }
    }
}
