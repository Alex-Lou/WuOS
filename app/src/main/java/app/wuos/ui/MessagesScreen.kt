package app.wuos.ui

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.wuos.phone.Conversation
import app.wuos.phone.Message
import app.wuos.phone.PhoneData
import app.wuos.phone.PhoneStore
import app.wuos.phone.PhoneText
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * WuOS's messages: the phone's conversations (SMS, and MMS with their
 * pictures), and one conversation in bubbles. Text is sent from here, on the
 * SIM chosen when there are two; a photo is sent from Android's SMS app.
 */
@Composable
fun MessagesScreen(store: PhoneStore, onBack: () -> Unit) {
    WatchPhone(store)
    val context = LocalContext.current
    var granted by remember { mutableStateOf(PhoneData.hasAll(context, PhoneData.MESSAGES)) }
    val ask = remember { SimAsk() }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        if (!granted) {
            Header("Messages", onBack)
            PermissionCard(
                "Messages dans WuOS",
                "Pour afficher tes conversations et envoyer des SMS d'ici, WuOS a besoin de les lire. Tout reste sur le téléphone.",
                PhoneData.MESSAGES,
            ) { granted = PhoneData.hasAll(context, PhoneData.MESSAGES); store.reload() }
            return@Column
        }
        val role = rememberSmsRole()
        if (store.threadWith.isEmpty()) Conversations(store, role, onBack) else Thread(store, role, ask)
    }
    SimDialog(ask, store.sims, "Envoyer avec")
}

// ------------------------------------------------------------------ the list

@Composable
private fun Conversations(store: PhoneStore, role: SmsRole, onBack: () -> Unit) {
    var writing by remember { mutableStateOf(false) }
    val now = remember(store.conversations) { Instant.now() }
    Header("Messages", onBack) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Wu.teal).clickable(role = Role.Button, onClickLabel = "Nouveau message") { writing = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Add, contentDescription = null, tint = Wu.onTeal) }
    }
    SmsRoleCard(role)
    var query by rememberSaveable { mutableStateOf("") }
    // The archived ones apart: « Archivées (n) » opens them, back returns.
    var archivedView by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = archivedView) { archivedView = false }
    val archivedCount = remember(store.conversations, store.choices) { store.choices.shown(store.conversations, true).size }
    val found = remember(store.conversations, store.directory, store.choices, query, archivedView) {
        store.choices.shown(store.conversations, archivedView).filter { c -> PhoneText.matches(PhoneText.title(c.addresses, store.directory), c.addresses, query) }
    }
    if (store.conversations.isNotEmpty()) SearchField(query, { query = it }, "Chercher un nom ou un numéro", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    if (found.isEmpty()) {
        if (store.loaded) Text(if (query.isBlank()) "Aucune conversation" else "Aucune conversation avec « ${query.trim()} »", color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(32.dp))
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        if (archivedView || archivedCount > 0) item(key = "archived") {
            Text(
                if (archivedView) "←  Toutes les conversations" else "Archivées ($archivedCount)",
                color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { archivedView = !archivedView }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
        items(found, key = { it.threadId }) { c -> ConversationRow(store, role, c, now) { store.open(c) } }
    }
    if (writing) NewMessage(store, onDismiss = { writing = false }) { writing = false; store.openWith(it) }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(store: PhoneStore, role: SmsRole, c: Conversation, now: Instant, onClick: () -> Unit) {
    val title = PhoneText.title(c.addresses, store.directory)
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    if (deleting) DeleteThread(store, c.threadId, title) { deleting = false }
    // Held down: what can be done with it, without opening it.
    DropdownMenu(menu, onDismissRequest = { menu = false }, containerColor = Wu.elev1) {
        if (c.unread && role.ours) MenuLine("Marquer comme lu") { menu = false; store.markRead(c.threadId) }
        val archived = store.choices.archived.containsKey(c.threadId)
        MenuLine(if (archived) "Désarchiver" else "Archiver") { menu = false; store.archive(c.threadId, !archived) }
        MenuLine("Supprimer la conversation", Wu.danger) { menu = false; if (role.ours) deleting = true else role.ask() }
    }
    val person = c.addresses.singleOrNull()?.let { store.directory[PhoneText.key(it)] }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).combinedClickable(onClickLabel = "Ouvrir la conversation avec $title", onLongClickLabel = "Options", onLongClick = { menu = true }, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(if (c.addresses.size > 1) GROUP else title, person?.photo, 50.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = if (c.unread) FontWeight.Bold else FontWeight.SemiBold, fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(PhoneText.day(c.at, now), color = if (c.unread) Wu.teal else Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.snippet.ifBlank { "📷 Photo" }, color = if (c.unread) Wu.text else Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (c.unread) Box(Modifier.padding(start = 8.dp).size(9.dp).clip(CircleShape).background(Wu.teal))
            }
        }
    }
}

/** A new message: to a contact (search) or to a number typed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewMessage(store: PhoneStore, onDismiss: () -> Unit, onTo: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember(store.people, query) { PhoneText.search(store.people, query).take(40) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Wu.elev1, contentColor = Wu.text) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).navigationBarsPadding().imePadding()) {
            Text("Nouveau message", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
            SearchField(query, { query = it }, "Nom ou numéro")
            val typed = query.filter { it.isDigit() || it == '+' }
            if (typed.length >= 3 && query.all { it.isDigit() || it in "+ ." }) {
                Text("Écrire au $typed", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).clickable { onTo(typed) }.padding(12.dp))
            }
            LazyColumn(Modifier.heightIn(max = 420.dp).padding(top = 6.dp)) {
                found.forEach { p ->
                    items(p.numbers, key = { p.id.toString() + it.number }) { n ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onTo(n.number) }.padding(horizontal = 6.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(p.name, p.photo, 36.dp)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(p.name, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp)
                                Text(listOf(n.label, n.number).filter { it.isNotBlank() }.joinToString(" · "), color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ one conversation

@Composable
private fun ColumnScope.Thread(store: PhoneStore, role: SmsRole, ask: SimAsk) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler { store.close() }
    val with = store.threadWith
    val group = with.size > 1
    val title = PhoneText.title(with, store.directory)
    var draft by rememberSaveable(with) { mutableStateOf("") }
    LaunchedEffect(store.draft) { store.draft?.let { draft = it; store.draft = null } }
    var problem by remember { mutableStateOf<String?>(null) }
    var zoom by remember { mutableStateOf<String?>(null) }
    zoom?.let { PictureFull(it) { zoom = null } }
    // A photo to send (MMS): chosen in Fold-Up, sent with what is written.
    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        val photo = app.wuos.apps.FoldUp.picked(result) ?: return@rememberLauncherForActivityResult
        val text = draft
        withSim(store, ask) { sim ->
            scope.launch {
                problem = null
                if (store.sendPhoto(photo, text, sim)) draft = "" else problem = "La photo n'est pas partie : il faut les données mobiles (même en Wi-Fi)"
            }
        }
    }

    Header(title, onBack = { store.close() }) {
        if (!group) Box(
            Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF34C759).copy(alpha = 0.16f))
                .clickable(role = Role.Button, onClickLabel = "Appeler $title") { store.callWith(ask, with[0]) },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Call, contentDescription = null, tint = Color(0xFF34C759), modifier = Modifier.size(22.dp)) }
        ThreadMenu(store, role, ask, title)
    }

    val zone = remember { ZoneId.systemDefault() }
    val today = remember(store.messages) { java.time.LocalDate.now(zone) }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        val list = store.messages
        for (i in list.indices.reversed()) {
            val m = list[i]
            item(key = m.id) {
                // With two SIMs, which one each message used.
                val sim = if (store.sims.size < 2) null else store.sims.firstOrNull { it.subId == m.subId }?.label?.substringBefore(" ·")
                Bubble(m, if (group && !m.mine) m.address?.let { PhoneText.title(listOf(it), store.directory) } else null, sim, store, role) { zoom = it }
            }
            val day = Instant.ofEpochMilli(m.at).atZone(zone).toLocalDate()
            val before = list.getOrNull(i - 1)?.let { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }
            if (before != day) item(key = "day-${m.id}") {
                Text(PhoneText.dayTitle(day, today), color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
            }
        }
    }

    problem?.let { Text(it, color = Wu.danger, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(Wu.surface).clickable(role = Role.Button, onClickLabel = "Envoyer une photo") {
                // WuOS is the SMS app: it sends the MMS itself; else Android's SMS app does.
                if (role.ours) pickPhoto.launch(app.wuos.apps.FoldUp.pick(context, "image/*"))
                else PhoneData.openInSmsApp(context, with)
            },
            contentAlignment = Alignment.Center,
        ) { WuIconImage(WuIcons.camera, 22.dp, Wu.teal, Wu.teal.copy(alpha = 0.20f)) }
        Box(
            Modifier.weight(1f).padding(horizontal = 8.dp).heightIn(min = 46.dp).clip(RoundedCornerShape(23.dp)).background(Wu.surface).padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val chosen = store.threadSim
            if (draft.isEmpty()) Text(
                when {
                    chosen != null && store.sims.size > 1 -> "Message · " + chosen.label.substringBefore(" ·")
                    store.sims.size > 1 -> "Message (la SIM sera demandée)"
                    else -> "Message"
                },
                color = Wu.muted, fontFamily = Fonts.body, fontSize = 15.sp,
            )
            BasicTextField(
                draft, { draft = it }, maxLines = 6,
                textStyle = TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp),
                cursorBrush = SolidColor(Wu.teal),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val canSend = draft.isNotBlank()
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(if (canSend) Wu.teal else Wu.elev2)
                .clickable(enabled = canSend, role = Role.Button, onClickLabel = "Envoyer") {
                    val text = draft
                    withSim(store, ask) { sim ->
                        scope.launch {
                            problem = null
                            if (store.send(text, sim)) draft = "" else problem = "Le SMS n'est pas parti : réessaie, ou vérifie le réseau"
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = if (canSend) Wu.onTeal else Wu.muted, modifier = Modifier.size(20.dp)) }
    }
}

/** The conversation's SIM if one is chosen (⋮ → SIM d'envoi), else asked as usual. */
private fun withSim(store: PhoneStore, ask: SimAsk, then: (app.wuos.phone.Sim?) -> Unit) {
    val chosen = store.threadSim
    if (chosen != null) then(chosen) else ask.then(store.sims, then)
}

/**
 * ⋮ of a conversation: call, the contact (or create it), copy the number,
 * block it, the SIM its messages go out with, archive, delete (asked first).
 */
@Composable
private fun ThreadMenu(store: PhoneStore, role: SmsRole, ask: SimAsk, title: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var choosingSim by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val with = store.threadWith
    val number = with.firstOrNull().orEmpty()
    val single = with.size == 1
    val person = if (single) store.directory[PhoneText.key(number)] else null
    fun say(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
    if (editing) ContactEditor(person?.id, if (person == null) number else null) { editing = false }
    // Blocked or not, read again each time the menu opens.
    var blockState by rememberBlockState(if (single) number else "", refresh = open)

    Box {
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Options") { open = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.MoreVert, contentDescription = "Options", tint = Wu.text) }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = Wu.elev1) {
            @Composable
            fun item(text: String, color: Color = Wu.text, action: () -> Unit) = DropdownMenuItem(
                text = { Text(text, color = color, fontFamily = Fonts.body, fontSize = 15.sp) },
                onClick = { open = false; action() },
            )
            if (single) {
                item("Appeler") { store.callWith(ask, number) }
                item(if (person != null) "Modifier le contact" else "Créer le contact") { editing = true }
                item("Copier le numéro") {
                    context.getSystemService(android.content.ClipboardManager::class.java)
                        ?.setPrimaryClip(android.content.ClipData.newPlainText("Numéro", number))
                    say("Numéro copié")
                }
                val before = blockState
                item(app.wuos.phone.BlockSheet.label(before, long = true)) {
                    if (before != null) scope.launch { blockState = toggleBlockAndSay(context, number, before) }
                }
            }
            if (store.sims.size > 1) item("SIM d'envoi · " + (store.threadSim?.label?.substringBefore(" ·") ?: "demander")) { choosingSim = true }
            store.thread?.let { id ->
                val archived = store.choices.archived.containsKey(id)
                item(if (archived) "Désarchiver" else "Archiver") {
                    store.archive(id, !archived)
                    if (!archived) store.close()
                }
                item("Supprimer la conversation", Wu.danger) { if (role.ours) deleting = true else role.ask() }
            }
        }
    }

    if (choosingSim) AlertDialog(
        onDismissRequest = { choosingSim = false },
        containerColor = Wu.elev1,
        title = { Text("Envoyer avec", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                val current = store.threadSim
                @Composable
                fun choice(on: Boolean, sim: app.wuos.phone.Sim?) = Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton) { store.setThreadSim(sim); choosingSim = false }
                        .padding(vertical = 10.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(18.dp).clip(CircleShape).background(if (on) Wu.teal else Wu.elev2))
                    Spacer(Modifier.width(12.dp))
                    if (sim == null) Text("Demander à chaque fois", color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp)
                    else {
                        SimChip(sim.label.substringBefore(" ·"))
                        sim.label.substringAfter(" · ", "").takeIf { it.isNotBlank() }?.let {
                            Text("  $it", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
                        }
                    }
                }
                choice(current == null, null)
                store.sims.forEach { choice(current?.subId == it.subId, it) }
            }
        },
        confirmButton = { TextButton(onClick = { choosingSim = false }) { Text("Fermer", color = Wu.text, fontFamily = Fonts.body) } },
    )

    if (deleting) store.thread?.let { DeleteThread(store, it, title) { deleting = false } }
}

@Composable
private fun MenuLine(text: String, color: Color = Wu.text, action: () -> Unit) =
    DropdownMenuItem(text = { Text(text, color = color, fontFamily = Fonts.body, fontSize = 15.sp) }, onClick = action)

/** Erasing a conversation, asked first. */
@Composable
private fun DeleteThread(store: PhoneStore, thread: Long, title: String, onClose: () -> Unit) {
    val context = LocalContext.current
    // Not the screen's own scope: the conversation erased leaves the screen, its answer is still to say.
    val scope = remember { kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Wu.elev1,
        title = { Text("Supprimer la conversation avec $title ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { Text("Tous les messages et photos de cette conversation sont effacés du téléphone. On ne peut pas revenir en arrière.", color = Wu.text2, fontFamily = Fonts.body) },
        confirmButton = {
            TextButton(onClick = {
                onClose()
                scope.launch {
                    if (!store.deleteThread(thread)) android.widget.Toast.makeText(context, "Android n'a pas effacé cette conversation", android.widget.Toast.LENGTH_LONG).show()
                }
            }) { Text("Supprimer", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler", color = Wu.text, fontFamily = Fonts.body) } },
    )
}

/** A photo of a message, the whole screen on black; a tap (or back) closes it. */
@Composable
private fun PictureFull(uri: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).clickable(onClickLabel = "Fermer la photo", onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            val picture = rememberPicture(uri, 2048)
            if (picture != null) Image(picture, contentDescription = "Photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            else PawWait(ink = Color.White.copy(alpha = 0.7f))
        }
    }
}

/** What can be done with one message (held down): copied, sent again when it did not leave, erased (asked first). */
@Composable
private fun MessageMenu(m: Message, open: Boolean, store: PhoneStore, role: SmsRole, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf(false) }
    fun say(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
    DropdownMenu(open, onDismissRequest = onClose, containerColor = Wu.elev1) {
        if (m.text.isNotBlank()) MenuLine("Copier") {
            onClose()
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Message", m.text))
        }
        if (m.failed && m.images.isEmpty() && m.id.startsWith("s")) MenuLine("Renvoyer", Wu.teal) {
            onClose()
            scope.launch { if (!store.sendAgain(m)) say("Le SMS n'est pas parti : vérifie le réseau") }
        }
        MenuLine("Supprimer", Wu.danger) { onClose(); if (role.ours) deleting = true else role.ask() }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        containerColor = Wu.elev1,
        title = { Text("Supprimer ce message ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { Text("Il est effacé du téléphone, pour toutes les applis. On ne peut pas revenir en arrière.", color = Wu.text2, fontFamily = Fonts.body) },
        confirmButton = {
            TextButton(onClick = { deleting = false; scope.launch { if (!store.delete(m)) say("Android n'a pas effacé ce message") } }) {
                Text("Supprimer", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Annuler", color = Wu.text, fontFamily = Fonts.body) } },
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Bubble(m: Message, from: String?, sim: String?, store: PhoneStore, role: SmsRole, onPicture: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val time = remember(m.at) { Instant.ofEpochMilli(m.at).atZone(ZoneId.systemDefault()).toLocalTime().let { "%d:%02d".format(it.hour, it.minute) } }
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
        if (from != null) Text(from, color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, bottom = 2.dp))
        val shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = if (m.mine) 20.dp else 6.dp, bottomEnd = if (m.mine) 6.dp else 20.dp)
        Column(
            Modifier.widthIn(max = 300.dp).clip(shape).background(if (m.mine) Wu.teal else Wu.surface)
                .combinedClickable(onLongClickLabel = "Options du message", onLongClick = { menu = true }) { if (m.failed) menu = true },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            m.images.forEach { uri ->
                val picture = rememberPicture(uri, 720)
                if (picture != null) Image(picture, contentDescription = "Photo", contentScale = ContentScale.FillWidth, modifier = Modifier.padding(4.dp).widthIn(max = 292.dp).clip(RoundedCornerShape(16.dp))
                    .combinedClickable(onClickLabel = "Voir la photo en grand", onLongClickLabel = "Options du message", onLongClick = { menu = true }) { onPicture(uri) })
                else Box(Modifier.padding(4.dp).size(200.dp).clip(RoundedCornerShape(16.dp)).background(Wu.elev2))
            }
            if (m.text.isNotBlank()) Text(
                m.text, color = if (m.mine) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontSize = 16.sp, lineHeight = 21.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            )
        }
        MessageMenu(m, menu, store, role) { menu = false }
        val status = when { m.failed -> "Non envoyé · touche pour renvoyer"; m.pending -> "Envoi…"; else -> null }
        Row(Modifier.padding(horizontal = 10.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(listOfNotNull(time, status).joinToString(" · "), color = if (m.failed) Wu.danger else Wu.muted, fontFamily = Fonts.body, fontSize = 11.sp)
            sim?.let { Spacer(Modifier.width(6.dp)); SimChip(it) }
        }
    }
}
