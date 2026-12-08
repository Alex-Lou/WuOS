package app.wuos.ui

import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.remote.Kde
import app.wuos.remote.Remote

private enum class RemoteTab(val title: String) { SCREEN("Écran"), MOUSE("Souris"), KEYS("Clavier"), MEDIA("Médias"), COMMANDS("Commandes") }

/**
 * Télécommande: the PC from the phone, through KDE Connect on the PC.
 * The PCs (found on the Wi-Fi, typed, paired), then for the one chosen:
 * mouse, keyboard, what plays, its commands. Like a TV's remote, ⏻ turns
 * it on and off for real; it is on only while this screen is in sight
 * (leaving it, or leaving WuOS, closes every link).
 */
@Composable
fun RemoteScreen(remote: Remote, onBack: () -> Unit) {
    val context = LocalContext.current
    androidx.lifecycle.compose.LifecycleStartEffect(remote.wanted) {
        remote.start()
        val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
        // Turning the phone rebuilds the screen: the links stay.
        onStopOrDispose { if (activity?.isChangingConfigurations != true) remote.stop() }
    }
    LaunchedEffect(remote.note) {
        remote.note?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); remote.note = null }
    }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val link = remote.links.firstOrNull { it.id == chosen && it.paired }
    var full by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(RemoteTab.SCREEN) }
    // On its side, « Écran » is the picture alone (the bars above would leave it a thumbnail).
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (!remote.wanted) {
        Off(remote, onBack)
        return
    }
    // A PC gone: not stuck in game mode for the next one.
    if (link == null && remote.game) SideEffect { remote.game(false) }
    if (link != null && (full || remote.game || (landscape && tab == RemoteTab.SCREEN && link.on != false))) {
        // ⛶ / 🎮 keep the phone on its side; otherwise ✕ or Back leave the PC, as ← does (the gamepad has its own ✕).
        RemoteFullScreen(remote, link, locked = full || remote.game, onExit = {
            when {
                full -> full = false
                !remote.game -> chosen = null
            }
        })
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Header(if (link == null) "Télécommande" else link.name, onBack = { if (link != null) chosen = null else onBack() }) {
            PowerButton(on = true) { remote.power(false) }
            if (link != null) {
                // WuLink on the PC: on or off from here (it stays so, even after a restart of the PC).
                link.on?.let { on ->
                    androidx.compose.material3.Switch(
                        on, { remote.power(link, it) },
                        colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Wu.teal),
                        modifier = Modifier.padding(end = 4.dp).semantics { contentDescription = if (on) "Éteindre WuLink sur le PC" else "Allumer WuLink sur le PC" },
                    )
                }
                if (link.on != false) TextButton(onClick = { remote.ping(link) }) { Text("Coucou", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold) }
            }
        }
        remote.problem?.let { p ->
            Text(
                p, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Wu.danger.copy(alpha = 0.18f)).clickable { remote.problem = null }.padding(12.dp),
            )
        }
        if (link == null) Computers(remote) { chosen = it } else Controls(remote, link, tab, { tab = it }) { full = true }
    }
}

// ------------------------------------------------------------ ⏻ --

/** The remote off: nothing linked, nothing listening; one big button to turn it on. */
@Composable
private fun Off(remote: Remote, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Télécommande", onBack)
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(
                Modifier.size(132.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Wu.elev1)
                    .border(2.dp, Wu.line, androidx.compose.foundation.shape.CircleShape)
                    .clickable(onClickLabel = "Allumer la télécommande", role = Role.Button) { remote.power(true) },
                contentAlignment = Alignment.Center,
            ) { PowerMark(Wu.text2, Modifier.size(56.dp)) }
            Text("Éteinte", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(top = 18.dp))
            Text(
                "Aucun lien avec le PC : rien n'écoute, rien n'est envoyé. Touche le bouton pour l'allumer.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** ⏻ in the header: lit while on; a touch turns it off. */
@Composable
private fun PowerButton(on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .clickable(onClickLabel = if (on) "Éteindre la télécommande" else "Allumer la télécommande", role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { PowerMark(if (on) Wu.teal else Wu.text2, Modifier.size(24.dp)) }
}

/** The power sign: a ring open at the top, a bar through the gap. */
@Composable
private fun PowerMark(color: Color, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.minDimension * 0.11f
        val inset = w + size.minDimension * 0.08f
        drawArc(color, -60f, 300f, false, topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
            size = androidx.compose.ui.geometry.Size(size.width - 2 * inset, size.height - 2 * inset),
            style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        drawLine(color, androidx.compose.ui.geometry.Offset(size.width / 2, size.height * 0.08f), androidx.compose.ui.geometry.Offset(size.width / 2, size.height * 0.48f), w,
            cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

// ------------------------------------------------------------ The PCs --

@Composable
private fun Computers(remote: Remote, onChoose: (String) -> Unit) {
    var typing by remember { mutableStateOf(false) }
    val linked = remote.links
    val away = remote.known.filter { k -> linked.none { it.id == k.id } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action(if (remote.searching) "Recherche…" else "Chercher", Wu.teal, Modifier.weight(1f), enabled = !remote.searching) { remote.search() }
            Action("Adresse IP…", Wu.surface, Modifier.weight(1f), dark = false) { typing = true }
        }
        if (linked.isEmpty() && away.isEmpty()) Text(
            "Aucun PC trouvé pour l'instant.\n\nSur le PC : installe KDE Connect (Windows : kdeconnect.kde.org ou le Microsoft Store), " +
                "laisse-le ouvert, sur le même Wi-Fi que ce téléphone. Puis « Chercher ».",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 12.dp),
        )
        linked.forEach { l ->
            WuCard(Modifier.fillMaxWidth(), onClick = if (l.paired) ({ onChoose(l.id) }) else null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(l.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        l.host + " · " + when {
                            l.paired -> "jumelé, touche pour commander"
                            l.asking -> "demande à se jumeler"
                            l.asked -> "en attente d'un oui sur le PC…"
                            else -> "pas jumelé"
                        },
                        color = if (l.paired) Wu.teal else Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
                    )
                    if (l.asking || l.asked) {
                        val code = remember(l.fingerprint) { remote.code(l) }
                        if (code != null) Text("Code : $code — il doit être le même sur le PC.", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    when {
                        l.asking -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Action("Accepter", SuccessGreen, Modifier.weight(1f)) { remote.answer(l, true) }
                            Action("Refuser", Wu.danger, Modifier.weight(1f)) { remote.answer(l, false) }
                        }
                        l.paired -> TextButton(onClick = { remote.forget(l.id) }) { Text("Oublier ce PC", color = Wu.text2, fontFamily = Fonts.body) }
                        !l.asked -> Action("Jumeler", Wu.teal, Modifier.fillMaxWidth()) { remote.pair(l) }
                    }
                }
            }
        }
        if (away.isNotEmpty()) Text("Jumelés, pas là", color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        away.forEach { k ->
            WuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(k.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(k.host ?: "adresse inconnue", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                    }
                    k.host?.let { h -> TextButton(onClick = { remote.call(h) }) { Text("Appeler", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold) } }
                    TextButton(onClick = { remote.forget(k.id) }) { Text("Oublier", color = Wu.text2, fontFamily = Fonts.body) }
                }
            }
        }
        Text(
            "Sur le PC : WuLink (écran, souris, clavier) ou KDE Connect (sans l'écran). Tout passe chiffré, et seulement entre ce téléphone et un PC que tu as jumelé.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 10.dp, bottom = 16.dp),
        )
    }
    if (typing) {
        var host by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { typing = false },
            containerColor = Wu.elev1,
            title = { Text("Adresse du PC", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    host, { host = it }, singleLine = true, placeholder = { Text("192.168.1.20") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { typing = false; remote.call(host) }),
                    colors = fieldColors(),
                )
            },
            confirmButton = { TextButton(onClick = { typing = false; remote.call(host) }, enabled = host.isNotBlank()) { Text("Appeler", color = Wu.teal, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { typing = false }) { Text("Annuler", color = Wu.text2) } },
        )
    }
}

// ------------------------------------------------------------ Controls --

@Composable
private fun Controls(remote: Remote, link: Remote.Link, tab: RemoteTab, onTab: (RemoteTab) -> Unit, onFull: () -> Unit) {
    if (link.on == false) { Off(remote, link); return }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(Wu.surface).padding(4.dp),
    ) {
        RemoteTab.entries.forEach { t ->
            val on = t == tab
            Text(
                t.title, color = if (on) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                textAlign = TextAlign.Center, maxLines = 1,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Color.Transparent)
                    .clickable(role = Role.Tab) { onTab(t) }.padding(vertical = 9.dp),
            )
        }
    }
    when (tab) {
        RemoteTab.SCREEN -> RemoteScreenView(remote, link, onFull)
        RemoteTab.MOUSE -> Mouse(remote, link)
        RemoteTab.KEYS -> Keyboard(remote, link)
        RemoteTab.MEDIA -> Media(remote, link)
        RemoteTab.COMMANDS -> Commands(remote, link)
    }
}

/** WuLink is off on the PC: it refuses everything until it is turned on again from here. */
@Composable
private fun Off(remote: Remote, link: Remote.Link) {
    Column(
        Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("WuLink est éteint sur ${link.name}", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, textAlign = TextAlign.Center)
        Text(
            "Le PC refuse l'écran, la souris et le clavier, même après un redémarrage. Seul ce téléphone peut le rallumer.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
        )
        Text(
            "Allumer", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Wu.teal).clickable(role = Role.Button) { remote.power(link, true) }
                .padding(horizontal = 28.dp, vertical = 12.dp),
        )
    }
}

/** A touchpad: slide to move, touch to click, hold for the right click; the strip on the right scrolls. */
@Composable
private fun Mouse(remote: Remote, link: Remote.Link) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(22.dp)).background(Wu.surface)
                    .border(1.dp, Wu.teal.copy(alpha = 0.3f), RoundedCornerShape(22.dp))
                    .pointerInput(link) {
                        detectTapGestures(
                            onTap = { remote.click(link, "singleclick") },
                            onDoubleTap = { remote.click(link, "doubleclick") },
                            onLongPress = { remote.click(link, "rightclick") },
                        )
                    }
                    .pointerInput(link) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            remote.move(link, drag.x * SPEED, drag.y * SPEED)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("Glisse pour bouger\nTouche : clic · Appui long : clic droit", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            Box(
                Modifier.width(54.dp).fillMaxHeight().clip(RoundedCornerShape(22.dp)).background(Wu.elev2)
                    .pointerInput(link) {
                        detectVerticalDragGestures { change, dy ->
                            change.consume()
                            remote.scroll(link, -dy / 6f)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Text("⇕", color = Wu.text2, fontSize = 22.sp) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Clic", Wu.elev2, Modifier.weight(2f), dark = false) { remote.click(link, "singleclick") }
            Action("Milieu", Wu.elev2, Modifier.weight(1f), dark = false) { remote.click(link, "middleclick") }
            Action("Droit", Wu.elev2, Modifier.weight(2f), dark = false) { remote.click(link, "rightclick") }
        }
    }
}

/** Text typed here goes to the PC; and the keys that are not letters. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Keyboard(remote: Remote, link: Remote.Link) {
    var text by remember { mutableStateOf("") }
    fun send() { if (text.isNotEmpty()) { remote.type(link, text); text = "" } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                text, { text = it }, modifier = Modifier.weight(1f), placeholder = { Text("Écrire sur le PC") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                colors = fieldColors(),
            )
            Action("Envoyer", Wu.teal, Modifier.width(110.dp), enabled = text.isNotEmpty()) { send() }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "Entrée" to Kde.Key.ENTER, "⌫" to Kde.Key.BACKSPACE, "Suppr" to Kde.Key.DELETE, "Échap" to Kde.Key.ESCAPE, "Tab" to Kde.Key.TAB,
                "←" to Kde.Key.LEFT, "↑" to Kde.Key.UP, "↓" to Kde.Key.DOWN, "→" to Kde.Key.RIGHT,
                "Début" to Kde.Key.HOME, "Fin" to Kde.Key.END, "Page ↑" to Kde.Key.PAGE_UP, "Page ↓" to Kde.Key.PAGE_DOWN,
            ).forEach { (label, key) ->
                Action(label, Wu.elev2, Modifier.width(if (label.length > 2) 92.dp else 64.dp), dark = false) { remote.key(link, key) }
            }
        }
    }
}

/** What plays on the PC: the players, the title, play/pause, next, previous, the volume. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Media(remote: Remote, link: Remote.Link) {
    val now = link.playing
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (link.players.isEmpty()) {
            Text("Rien ne joue sur le PC (ou son lecteur ne se laisse pas commander).", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
            return@Column
        }
        if (link.players.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            link.players.forEach { p ->
                val on = p == link.player
                Text(
                    p, color = if (on) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Wu.surface)
                        .clickable(role = Role.Tab) { remote.choose(link, p) }.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        WuCard(Modifier.fillMaxWidth()) {
            Column {
                Text(now?.title?.ifBlank { null } ?: link.player.orEmpty(), color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!now?.artist.isNullOrBlank()) Text(now!!.artist, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("⏮", Wu.elev2, Modifier.weight(1f), dark = false) { remote.media(link, "Previous") }
            Action(if (now?.playing == true) "⏸" else "▶", Wu.teal, Modifier.weight(1.4f)) { remote.media(link, "PlayPause") }
            Action("⏭", Wu.elev2, Modifier.weight(1f), dark = false) { remote.media(link, "Next") }
        }
        now?.volume?.let { v ->
            var level by remember(link.player) { mutableFloatStateOf(v.toFloat()) }
            LaunchedEffect(v) { level = v.toFloat() }
            Text("Volume du lecteur : ${level.toInt()}", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
            Slider(
                level, { level = it }, valueRange = 0f..100f, onValueChangeFinished = { remote.volume(link, level.toInt()) },
                colors = SliderDefaults.colors(thumbColor = Wu.teal, activeTrackColor = Wu.teal),
            )
        }
    }
}

/** The commands set on the PC (KDE Connect → « Exécuter des commandes »): one touch runs one. */
@Composable
private fun Commands(remote: Remote, link: Remote.Link) {
    val list = link.commands
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            list == null -> PawWait()
            list.isEmpty() -> Text(
                "Aucune commande. Sur le PC, dans KDE Connect, ce téléphone → « Exécuter des commandes » : ajoute par exemple « Verrouiller » ou « Éteindre ».",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 20.sp,
            )
            else -> list.forEach { (key, name) ->
                WuCard(Modifier.fillMaxWidth(), onClick = { remote.run(link, key) }) {
                    Text(name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                }
            }
        }
        TextButton(onClick = { remote.refreshCommands(link) }) { Text("Relire la liste", color = Wu.teal, fontFamily = Fonts.body) }
    }
}

// ------------------------------------------------------------ Parts --

/** How far the pointer goes for a finger's move (the phone's pixels are small). */
private const val SPEED = 1.4f

@Composable
private fun Action(text: String, color: Color, modifier: Modifier, enabled: Boolean = true, dark: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.height(52.dp).clip(RoundedCornerShape(16.dp)).background(if (enabled) color else color.copy(alpha = 0.4f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (dark) Color.Black else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Wu.text, unfocusedTextColor = Wu.text, cursorColor = Wu.teal,
    focusedBorderColor = Wu.teal, unfocusedBorderColor = Wu.text2.copy(alpha = 0.4f),
)
