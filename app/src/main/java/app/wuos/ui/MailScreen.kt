package app.wuos.ui

import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.mail.Address
import app.wuos.mail.Flight
import app.wuos.mail.MailBody
import app.wuos.mail.MailExport
import app.wuos.mail.Jmap
import app.wuos.mail.Mail
import app.wuos.mail.MailAccount
import app.wuos.mail.MailAccounts
import app.wuos.mail.MailLine
import app.wuos.mail.MailLook
import app.wuos.mail.MailStore
import app.wuos.mail.MailThread
import app.wuos.mail.Sensitive
import app.wuos.mail.Mailbox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** A mail answered or passed on, shown under the one written (« Message d'origine ») and sent with it. */
private data class Original(val mail: Mail, val text: String)

/** What « Écrire » starts from: empty, an answer ([replyTo]), or a mail passed on ([original] without [replyTo]). */
private data class Draft(
    val to: String = "", val subject: String = "", val replyTo: Mail? = null, val original: Original? = null,
    /** A draft taken up: its id in Drafts, what it said, and its look. */
    val cc: String = "", val text: String = "", val html: String = "", val draftId: String? = null,
)

/** A mail of Drafts, back in the form to go on writing it. Its thread is kept (the mail it answers). */
private fun draftOf(m: Mail) = Draft(
    to = m.to.joinToString(", ", transform = ::written), subject = m.subject, cc = m.cc.joinToString(", ", transform = ::written),
    text = m.text, html = m.htmlText, draftId = m.id,
    replyTo = m.references.lastOrNull()?.let { id -> Mail("", "", null, emptyList(), emptyList(), "", "", false, id, m.references.dropLast(1), emptySet()) },
)

/** A short word at the bottom (« 3 mails à la corbeille »), with « Annuler » when the last move can be undone. */
private data class Note(val text: String, val undo: Boolean = false, val at: Long = System.nanoTime())

/** What waits for a « yes » before it happens (gone for good). */
private data class Ask(val title: String, val text: String, val yes: String, val run: suspend () -> Unit)

/**
 * WuMail, WuOS's own mail (our server, JMAP). A side band of folders (the
 * usual ones, then those made by hand), the mails by day, a long press to
 * pick several, a swipe to put one away; the bin and junk empty themselves.
 * Its look: WuOS's theme, or a dark or light one of its own (its settings).
 * Fresh every minute while open. Several accounts: the bubble at the top
 * right shows the one in use and switches (the admin's in its own colour).
 */
@Composable
fun MailScreen(admin: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { MailStore(context) }
    val scope = rememberCoroutineScope()
    var loggedIn by remember { mutableStateOf(store.loggedIn) }
    var draft by remember { mutableStateOf<Draft?>(null) }
    var settings by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Note?>(null) }
    var ask by remember { mutableStateOf<Ask?>(null) }
    /** The accounts' panel open. */
    var accounts by remember { mutableStateOf(false) }
    /** Adding an account: null when not, "" for a new one, else its address (ready, only its password to type). */
    var adding by remember { mutableStateOf<String?>(null) }
    /** What loads now (a mail, a folder, an account), one at a time each: see [Loads]. */
    val loads = remember { Loads(store, scope) }

    // Its look: WuOS's theme as it is now, or dark / light with WuOS's colours; WuOS's own back on leaving.
    // The admin account in its own colours, to know at a glance which one is shown.
    // WuMail has a window of its own (OwnAppActivity) that stays behind the home: WuOS's colours (one for
    // every window) are its own only while it is in front, and taken again when it comes back (Personnaliser may have changed them).
    var os by remember { mutableStateOf(Wu.palette) }
    val shown = rememberOnScreen()
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        os = Wu.palette
        onPauseOrDispose { Wu.palette = os }
    }
    val base = remember(os, store.look.mode) { mailPalette(os, store.look.mode) }
    val colours = { e: String? -> (if (MailAccounts.isAdmin(e)) adminTint(base) else base).let { it.accent to it.accent2 } }
    LaunchedEffect(shown, base, store.email) { if (shown) Wu.palette = if (MailAccounts.isAdmin(store.email)) adminTint(base) else base }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            when {
                !loggedIn || adding != null -> {
                    val start = adding
                    LogIn(store, start ?: store.lastEmail.orEmpty(), locked = MailAccounts.isAdmin(start), onBack = if (start != null && loggedIn) ({ adding = null }) else onBack) {
                        loggedIn = true; adding = null
                    }
                }
                draft != null -> Write(store, draft!!) { said -> draft = null; said?.let { note = Note(it) } }
                settings -> MailSettings(store, onBack = { settings = false }, onLogOut = { settings = false; scope.launch { store.logOut(); loggedIn = store.loggedIn } })
                // Keyed by account and mail: nothing of the mail read before (its list, its
                // scroll) is kept when another account or another mail is shown.
                store.opened != null -> key(store.email, store.opened!!.id) { Reading(store, store.opened!!, onWrite = { draft = it }, onNote = { note = it }, onAsk = { ask = it }) }
                else -> Inbox(store, loads, onBack, colours, onWrite = { draft = it }, onSettings = { settings = true }, onAccounts = { accounts = true }, onNote = { note = it }, onAsk = { ask = it })
            }
        }
        if (loggedIn) Accounts(
            store, admin, accounts, colours, onClose = { accounts = false },
            onSwitch = { e -> accounts = false; loads.switch(e) },
            onAdd = { e -> accounts = false; adding = e },
            onSettings = { accounts = false; settings = true },
        )
        note?.let { n ->
            Toast(n, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 96.dp)) {
                note = null; scope.launch { store.undo() }
            }
            LaunchedEffect(n.at) { delay(5_000); if (note == n) note = null }
        }
    }
    ask?.let { a ->
        AlertDialog(
            onDismissRequest = { ask = null }, containerColor = Wu.elev1,
            title = { Text(a.title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = { Text(a.text, color = Wu.text2, fontFamily = Fonts.body) },
            confirmButton = { Text(a.yes, color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { ask = null; scope.launch { a.run() } }.padding(12.dp)) },
            dismissButton = { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { ask = null }.padding(12.dp)) },
        )
    }
    // A mail of Drafts opened (from its folder or a search): back in the form, to go on writing it.
    LaunchedEffect(store.opened) {
        val m = store.opened ?: return@LaunchedEffect
        if (store.role("drafts")?.id in m.mailboxIds) { store.opened = null; draft = draftOf(m) }
    }
    // A mail touched in its notification: opened here.
    LaunchedEffect(app.wuos.mail.MailOpen.pending, loggedIn) {
        if (loggedIn) app.wuos.mail.MailOpen.take()?.let { t ->
            // In its own account (one still kept); then opened.
            if (t.email != null && store.accounts.none { it.equals(t.email, ignoreCase = true) }) return@let
            draft = null; settings = false; adding = null; accounts = false
            t.email?.let { loads.opening.cancel(); loads.listing.cancel(); store.switchTo(it) }
            loads.opening.run(Loads.mail(store.email, t.id)) { store.openById(t.id) }
        }
    }
    val on = rememberOnScreen()
    LaunchedEffect(loggedIn, on) {
        if (!loggedIn || !on) return@LaunchedEffect
        // Fresh while on the list (not while writing or reading), and only while WuMail is on screen.
        while (true) {
            // Never over a folder being opened by hand, nor a second time while the last one still runs.
            if (draft == null && store.opened == null && loads.listing.key == null) loads.refresh()
            delay(60_000)
        }
    }
}

/**
 * What loads, one at a time for each kind: opening a mail, a folder's list,
 * switching account. A second tap on what loads already does nothing;
 * another mail touched stops the one loading; another account stops both.
 * Each thing shows its own small loader (nothing else on the screen waits).
 */
private class Loads(private val store: MailStore, scope: kotlinx.coroutines.CoroutineScope) {
    val opening = Flight(scope)
    val listing = Flight(scope)
    val switching = Flight(scope)

    fun open(line: MailLine) = opening.run(mail(store.email, line.id)) { store.open(line) }
    fun refresh() = listing.run("refresh:${store.email}") { store.refresh() }
    fun show(m: Mailbox) = listing.run("show:${store.email}:${m.id}") { store.show(m) }
    fun switch(to: String) {
        if (switching.loading("switch:$to")) return
        // The old account's loads stop: nothing of it lands in the new one.
        opening.cancel(); listing.cancel()
        switching.run("switch:$to") { store.switchTo(to); store.problem == null }
    }

    /** Something failed (a « Réessayer » to show). */
    val failed get() = opening.failed != null || listing.failed != null || switching.failed != null
    /** The last thing that failed, once more. */
    fun retry() = listOf(switching, opening, listing).firstOrNull { it.failed != null }?.retry()

    companion object {
        /** A mail's load, by account and id. */
        fun mail(email: String?, id: String) = "open:$email:$id"
    }
}

/** The admin account's colours: turquoise and green, on a dark page or (darker) on a light one. */
private fun adminTint(p: Palette) =
    if (p.light) p.copy(accent = Color(0xFF0E7C70), accent2 = Color(0xFF2F8F57), onAccent = Color.White)
    else p.copy(accent = Color(0xFF59D2C3), accent2 = Color(0xFF8BE3A6), onAccent = Color(0xFF05201D))

/** WuMail's palette: WuOS's, or a neutral dark or light page with WuOS's two colours (made readable on it). */
private fun mailPalette(os: Palette, mode: MailLook.Mode): Palette {
    fun argb(c: Color) = c.toArgb().toLong() and 0xFFFFFFFFL
    return when (mode) {
        MailLook.Mode.OS -> os
        MailLook.Mode.DARK -> Palettes.made(0xFF111214, null, argb(os.accent), argb(os.accent2))
        // Soft, never a glaring white: a grey page, cards only a little lighter.
        MailLook.Mode.LIGHT -> Palettes.made(0xFFCDCED4, null, argb(os.accent), argb(os.accent2)).let { p ->
            p.copy(
                elev1 = androidx.compose.ui.graphics.lerp(p.bg, Color.White, 0.07f), elev2 = androidx.compose.ui.graphics.lerp(p.bg, Color.White, 0.12f),
                surface = androidx.compose.ui.graphics.lerp(p.bg, Color.White, 0.09f),
            )
        }
    }
}


// ------------------------------------------------------------------ the list

@Composable
private fun ColumnScope.Inbox(
    store: MailStore, loads: Loads, onBack: () -> Unit, colours: (String?) -> Pair<Color, Color>, onWrite: (Draft) -> Unit, onSettings: () -> Unit, onAccounts: () -> Unit,
    onNote: (Note) -> Unit, onAsk: (Ask) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var drawer by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var moving by remember { mutableStateOf<Set<String>?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val box = store.current
    val bin = box != null && (box.role == "trash" || box.role == "junk")
    LaunchedEffect(box?.id) { picked = emptySet() }
    BackHandler(enabled = picked.isNotEmpty()) { picked = emptySet() }

    fun many(n: Int) = if (n > 1) "$n mails" else "1 mail"
    fun moveTo(ids: Set<String>, to: Mailbox?, said: String) {
        to ?: return
        picked = emptySet()
        scope.launch { if (store.move(ids, to)) onNote(Note("${many(ids.size)} $said", undo = true)) }
    }
    fun forGood(ids: Set<String>) = onAsk(Ask("Supprimer pour de bon ?", "${many(ids.size)} ne pourront pas être récupérés.", "Supprimer") {
        picked = emptySet()
        if (store.destroyMany(ids)) onNote(Note("${many(ids.size)} supprimés pour de bon"))
    })
    fun toBin(ids: Set<String>) = if (bin) forGood(ids) else moveTo(ids, store.role("trash"), "à la corbeille")

    Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.fillMaxSize()) {
            if (picked.isNotEmpty()) {
                Bar {
                    RoundIcon(Icons.Filled.Close, "Annuler la sélection") { picked = emptySet() }
                    BarTitle(if (picked.size > 1) "${picked.size} sélectionnés" else "1 sélectionné")
                    RoundIcon(MailIcons.all, "Tout sélectionner") { picked = store.lines.map { it.id }.toSet() }
                }
            } else {
                Bar {
                    RoundIcon(MailIcons.menu, "Dossiers") { drawer = true }
                    BarTitle(box?.let { MailStore.title(it) } ?: "Mail")
                    // While the list loads, the paw turns in place of the button (a tap more does nothing).
                    if (loads.listing.key != null) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { PawSpinner(22.dp, after = 0) }
                    else RoundIcon(Icons.Filled.Refresh, "Actualiser") { loads.refresh() }
                    AccountBubble(store, colours, switching = loads.switching.key != null, onClick = onAccounts)
                }
                SearchPill(store, searching) { searching = it }
            }
            if (box?.role == "inbox" && store.search.isBlank() && picked.isEmpty()) People(store, loads) { line -> loads.open(line) }
            if (bin && store.search.isBlank()) BinBanner(store, box!!, onAsk, onNote)
            store.problem?.let { Problem(it) { if (loads.failed) loads.retry() else loads.refresh() } }
            Box(Modifier.weight(1f)) {
                if (store.lines.isEmpty() && store.busy) PawWait(Modifier.align(Alignment.TopCenter).padding(top = 40.dp))
                if (store.lines.isEmpty() && !store.busy) Empty(if (store.search.isNotBlank()) "Aucun mail trouvé." else "Rien ici. Tout est rangé.")
                LazyColumn(contentPadding = PaddingValues(bottom = 110.dp)) {
                    var last = ""
                    store.lines.forEach { line ->
                        val day = dayOf(line.at)
                        if (day != last) { last = day; item(key = "day:$day") { DayLabel(day) } }
                        item(key = line.id) {
                            Line(
                                store, line, picked = line.id in picked, picking = picked.isNotEmpty(),
                                loading = loads.opening.loading(Loads.mail(store.email, line.id)),
                                onTap = { if (picked.isNotEmpty()) picked = picked.toggle(line.id) else loads.open(line) },
                                onPick = { picked = picked.toggle(line.id) },
                                onRight = {
                                    when (store.look.right) {
                                        MailLook.Right.ARCHIVE -> moveTo(setOf(line.id), store.role("archive"), "archivé")
                                        MailLook.Right.READ -> scope.launch { store.seenMany(listOf(line.id), true) }
                                    }
                                },
                                onLeft = {
                                    when (store.look.left) {
                                        MailLook.Left.TRASH -> toBin(setOf(line.id))
                                        MailLook.Left.JUNK -> moveTo(setOf(line.id), store.role("junk"), "en indésirables")
                                    }
                                },
                            )
                        }
                    }
                }
            }
            if (picked.isNotEmpty()) {
                val lines = store.lines.filter { it.id in picked }
                val anyUnread = lines.any { it.unread }
                val anyPlain = lines.any { !it.flagged }
                Row(Modifier.fillMaxWidth().background(Wu.elev1).padding(horizontal = 6.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceAround) {
                    Act(MailIcons.mail, if (anyUnread) "Lu" else "Non lu") { val ids = picked; picked = emptySet(); scope.launch { store.seenMany(ids, anyUnread) } }
                    Act(Icons.Filled.Star, if (anyPlain) "Favori" else "Retirer") { val ids = picked; picked = emptySet(); scope.launch { store.flagMany(ids, anyPlain) } }
                    Act(MailIcons.folder, "Déplacer") { moving = picked }
                    if (box?.role != "archive") Act(MailIcons.archive, "Archiver") { moveTo(picked, store.role("archive"), "archivés") }
                    Act(MailIcons.trash, if (bin) "Effacer" else "Supprimer", danger = bin) { toBin(picked) }
                }
            }
        }
        if (picked.isEmpty()) Row(
            Modifier.align(Alignment.BottomEnd).padding(20.dp).clip(RoundedCornerShape(8.dp)).background(Brush.horizontalGradient(listOf(Wu.teal, Wu.cyan)))
                .clickable(role = Role.Button) { onWrite(Draft()) }.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(MailIcons.draft, contentDescription = null, tint = Wu.onTeal, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Écrire", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        Drawer(store, drawer, onShow = { loads.show(it) }, onClose = { drawer = false }, onBack = onBack, onSettings = { drawer = false; onSettings() }, onAsk = onAsk, onNote = onNote)
        Sheet(moving != null, "Déplacer ${many(moving?.size ?: 0)} vers…", onClose = { moving = null }) {
            store.mailboxes.filter { it.id != box?.id && it.role !in setOf("flagged", "drafts", "sent") }.forEach { m ->
                FolderRow(m, store, on = false) { val ids = moving!!; moving = null; moveTo(ids, m, "→ " + MailStore.title(m)) }
            }
        }
    }
}

private fun Set<String>.toggle(id: String) = if (id in this) this - id else this + id

/**
 * The people who wrote lately, one round each (newest first): a touch opens
 * the conversation with them; a ring and a paw with a count when some of
 * their mails are not read yet.
 */
@Composable
private fun People(store: MailStore, loads: Loads, onOpen: (MailLine) -> Unit) {
    val people = remember(store.lines, store.email) {
        store.lines.filter { it.from != null && !store.isMe(it.from) }.groupBy { it.from!!.email.lowercase() }
            .values.map { it.first() to it.count { l -> l.unread } }.take(12)
    }
    if (people.size < 2) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        people.forEach { (line, unread) ->
            Column(Modifier.width(62.dp).clip(Frame).clickable(onClickLabel = "Conversation") { onOpen(line) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box {
                    Box(Modifier.size(52.dp).border(2.dp, if (unread > 0) Wu.teal else Color.Transparent, CircleShape).padding(4.dp)) {
                        Initial(line.from, mine = false, size = 44.dp)
                        // Their conversation opening: a paw turns over their round.
                        if (loads.opening.loading(Loads.mail(store.email, line.id))) Box(
                            Modifier.matchParentSize().clip(CircleShape).background(Wu.bg.copy(alpha = 0.55f)), contentAlignment = Alignment.Center,
                        ) { PawSpinner(22.dp, after = 0) }
                    }
                    if (unread > 0) Row(
                        Modifier.align(Alignment.BottomEnd).clip(RoundedCornerShape(6.dp)).background(Wu.elev3).padding(horizontal = 4.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WuIconImage(WuIcons.paw, 11.dp, Wu.teal, Wu.teal.copy(alpha = 0.35f))
                        Text("$unread", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 10.sp, modifier = Modifier.padding(start = 2.dp))
                    }
                }
                Text(line.from!!.shown.substringBefore(' '), color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    Rule()
}

@Composable
private fun SearchPill(store: MailStore, open: Boolean, onOpen: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf(store.search) }
    LaunchedEffect(text) { delay(400); if (text != store.search) store.find(text) }
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().clip(Frame).background(Wu.elev1).border(1.dp, Wu.line, Frame)
            .clickable(enabled = !open) { onOpen(true) }.padding(horizontal = 16.dp).heightIn(min = 46.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = Wu.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) Text("Chercher dans tous les mails", color = Wu.muted, fontFamily = Fonts.body, fontSize = 15.sp)
            if (open) BasicTextField(text, { text = it }, singleLine = true, cursorBrush = SolidColor(Wu.teal),
                textStyle = TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp), modifier = Modifier.fillMaxWidth())
        }
        if (open) Icon(Icons.Filled.Close, contentDescription = "Fermer la recherche", tint = Wu.text2,
            modifier = Modifier.size(36.dp).clip(CircleShape).clickable { text = ""; onOpen(false); scope.launch { store.find("") } }.padding(8.dp))
    }
}

@Composable
private fun BinBanner(store: MailStore, box: Mailbox, onAsk: (Ask) -> Unit, onNote: (Note) -> Unit) {
    val auto = if (box.role == "trash") store.look.cleanTrash else store.look.cleanJunk
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(Frame).background(Wu.elev1)
            .border(1.dp, Wu.line, Frame).padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (auto) "Les mails ici partent pour de bon après ${store.look.days} jours." else "Ce dossier ne se vide pas tout seul (Réglages).",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.weight(1f),
        )
        if (store.lines.isNotEmpty()) Text(
            "Vider", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(Wu.elev2).clickable {
                onAsk(Ask("Vider « ${MailStore.title(box)} » ?", "Tous ses mails partent pour de bon.", "Vider") {
                    if (store.empty(box)) onNote(Note("« ${MailStore.title(box)} » vidé"))
                })
            }.padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun DayLabel(day: String) =
    Text(day, color = Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp))

@Composable
private fun Empty(text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 70.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(MailIcons.inbox, contentDescription = null, tint = Wu.elev3, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text(text, color = Wu.muted, fontFamily = Fonts.body, fontSize = 15.sp)
    }
}

/** A mail's line: a tap opens it (or picks it, while picking), a long press picks it, a swipe puts it away. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Line(
    store: MailStore, line: MailLine, picked: Boolean, picking: Boolean, loading: Boolean,
    onTap: () -> Unit, onPick: () -> Unit, onRight: () -> Unit, onLeft: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val dx = remember(line.id) { Animatable(0f) }
    val far = 260f
    Box(Modifier.padding(horizontal = 10.dp, vertical = 3.dp).fillMaxWidth().clip(Frame).border(1.dp, Wu.line, Frame)) {
        // What a swipe does, behind the line.
        if (dx.value != 0f) {
            val right = dx.value > 0
            Row(
                Modifier.matchParentSize().background(if (right) Wu.cyan else Wu.danger).padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (right) Arrangement.Start else Arrangement.End,
            ) {
                val (icon, word) = if (right) {
                    if (store.look.right == MailLook.Right.ARCHIVE) MailIcons.archive to "Archiver" else MailIcons.mail to "Lu"
                } else if (store.look.left == MailLook.Left.TRASH) MailIcons.trash to "Corbeille" else MailIcons.junk to "Indésirable"
                val ink = if (right) Wu.onTeal else Color.White
                Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(word, color = ink, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
        Row(
            Modifier.offset { IntOffset(dx.value.roundToInt(), 0) }.fillMaxWidth()
                .background(if (picked) lerpColor(Wu.elev1, Wu.teal, 0.18f) else Wu.elev1)
                .draggable(
                    rememberDraggableState { d -> scope.launch { dx.snapTo(dx.value + d) } }, Orientation.Horizontal, enabled = !picking,
                    onDragStopped = {
                        when {
                            dx.value > far -> { dx.snapTo(0f); onRight() }
                            dx.value < -far -> { dx.snapTo(0f); onLeft() }
                            else -> dx.animateTo(0f)
                        }
                    },
                )
                .combinedClickable(onClick = onTap, onLongClick = onPick)
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (picked) Box(Modifier.size(42.dp).clip(CircleShape).background(Wu.teal), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, contentDescription = "Sélectionné", tint = Wu.onTeal)
            } else Initial(line.from, mine = store.isMe(line.from))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(line.from?.shown ?: "(sans expéditeur)", color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp,
                    fontWeight = if (line.unread) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line.subject.ifBlank { "(sans objet)" }, color = if (line.unread) Wu.text else Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp,
                    fontWeight = if (line.unread) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line.preview, color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ownFolderOf(store, line)?.let { f -> FolderTag(f) }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(when_(line.at), color = if (line.unread) Wu.teal else Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp,
                    fontWeight = if (line.unread) FontWeight.SemiBold else FontWeight.Normal)
                // Opening: a small paw turns where the dot is (shown quickly, so a tap is seen at once).
                if (loading) PawSpinner(16.dp, after = 150)
                else if (line.unread) Box(Modifier.size(9.dp).clip(CircleShape).background(Wu.teal))
                if (line.flagged) Icon(Icons.Filled.Star, contentDescription = "Favori", tint = Wu.cyan, modifier = Modifier.size(18.dp))
                store.daysLeft(line)?.let { Text("encore $it j", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }
            }
        }
    }
}

/** In the inbox or Favoris, the folder of one's own a mail is also in (its tag). */
private fun ownFolderOf(store: MailStore, line: MailLine): Mailbox? {
    val here = store.current?.role
    if (here != "inbox" && here != "flagged") return null
    return store.ownFolders.firstOrNull { it.id in line.mailboxIds }
}

@Composable
private fun FolderTag(f: Mailbox) {
    Row(Modifier.padding(top = 4.dp).clip(RoundedCornerShape(4.dp)).background(Wu.elev2).padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(Wu.drawerColor(f.name.hashCode())))
        Spacer(Modifier.width(5.dp))
        Text(f.name, color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1)
    }
}

// ------------------------------------------------------------------ the side band

@Composable
private fun BoxScope.Drawer(store: MailStore, open: Boolean, onShow: (Mailbox) -> Unit, onClose: () -> Unit, onBack: () -> Unit, onSettings: () -> Unit, onAsk: (Ask) -> Unit, onNote: (Note) -> Unit) {
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf<Mailbox?>(null) }
    var renaming by remember { mutableStateOf<Mailbox?>(null) }
    BackHandler(enabled = open) { onClose() }
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose))
    }
    AnimatedVisibility(open, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
        Column(
            Modifier.fillMaxHeight().fillMaxWidth(0.84f).clip(RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp)).background(Wu.elev1)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Quitter Mail", onClick = onBack)
                Box(Modifier.size(44.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Wu.teal, Wu.cyan))), contentAlignment = Alignment.Center) {
                    Text((store.email ?: "?").take(1).uppercase(), color = Wu.onTeal, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
                Column(Modifier.padding(start = 12.dp)) {
                    Text(store.email?.substringBefore('@')?.replaceFirstChar { it.uppercase() } ?: "Mail", color = Wu.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(store.email.orEmpty(), color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Wu.line))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp)) {
                store.mailboxes.filter { it.role != null }.forEach { m ->
                    FolderRow(m, store, on = m.id == store.current?.id) { onClose(); onShow(m) }
                }
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 6.dp)) {
                    Text("Mes dossiers", color = Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    if (store.ownFolders.isNotEmpty()) Text("appui long : modifier", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
                }
                store.ownFolders.forEach { m ->
                    FolderRow(m, store, on = m.id == store.current?.id, onLong = { menu = m }) { onClose(); onShow(m) }
                }
                if (adding) Row(Modifier.padding(start = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    MailField(name, "Nom du dossier", Modifier.weight(1f), capitalize = true) { name = it.take(40) }
                    Text("OK", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(Wu.teal).clickable {
                            val n = name.trim(); adding = false; name = ""
                            if (n.isNotEmpty()) scope.launch { if (store.newFolder(n)) onNote(Note("Dossier « $n » créé")) }
                        }.padding(horizontal = 16.dp, vertical = 12.dp))
                } else DrawerItem(Icons.Filled.Add, "Nouveau dossier") { adding = true }
                Spacer(Modifier.height(10.dp))
                DrawerItem(MailIcons.tune, "Réglages", onClick = onSettings)
            }
        }
    }
    Sheet(menu != null, menu?.name.orEmpty(), onClose = { menu = null }) {
        val m = menu ?: return@Sheet
        DrawerItem(MailIcons.draft, "Renommer") { menu = null; renaming = m }
        DrawerItem(MailIcons.trash, "Supprimer le dossier", danger = true) {
            menu = null
            onAsk(Ask("Supprimer « ${m.name} » ?", "Ses mails retournent dans Réception : rien n'est perdu.", "Supprimer") {
                if (store.deleteFolder(m)) onNote(Note("Dossier supprimé, ses mails sont en Réception"))
            })
        }
    }
    renaming?.let { m ->
        var text by remember(m.id) { mutableStateOf(m.name) }
        AlertDialog(
            onDismissRequest = { renaming = null }, containerColor = Wu.elev1,
            title = { Text("Renommer", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = { MailField(text, "Nom du dossier", capitalize = true) { text = it.take(40) } },
            confirmButton = { Text("OK", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { renaming = null; if (text.isNotBlank()) scope.launch { store.renameFolder(m, text) } }.padding(12.dp)) },
            dismissButton = { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { renaming = null }.padding(12.dp)) },
        )
    }
}

/** A folder in the side band (or in « Déplacer vers… »): its icon or colour, its name, its count. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderRow(m: Mailbox, store: MailStore, on: Boolean, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val count = if (m.role == "trash" || m.role == "junk") m.total else m.unread
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Frame).background(if (on) Wu.teal.copy(alpha = 0.18f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (on) Wu.teal else Wu.text
        if (m.role == null) Box(Modifier.padding(horizontal = 5.dp).size(12.dp).clip(RoundedCornerShape(4.dp)).background(Wu.drawerColor(m.name.hashCode())))
        else Icon(MailIcons.of(m.role), contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Text(MailStore.title(m), color = ink, fontFamily = Fonts.body, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, fontSize = 15.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 14.dp))
        if (count > 0) Text("$count", color = if (on) Wu.teal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@Composable
private fun DrawerItem(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger) Wu.danger else Wu.text
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Frame).clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Text(label, color = ink, fontFamily = Fonts.body, fontWeight = FontWeight.Medium, fontSize = 15.sp, modifier = Modifier.padding(start = 14.dp))
    }
}

/** A panel from the bottom (« Déplacer vers… », a folder's menu). */
@Composable
private fun BoxScope.Sheet(open: Boolean, title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(enabled = open) { onClose() }
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose))
    }
    AnimatedVisibility(open, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it }, exit = slideOutVertically { it }) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 520.dp).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(Wu.elev1)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .verticalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 22.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).clip(RoundedCornerShape(4.dp)).background(Wu.elev3))
            Text(title, color = Wu.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 8.dp))
            content()
        }
    }
}

// ------------------------------------------------------------------ accounts

/** Dark or light ink, whichever reads on [c]. */
private fun inkOn(c: Color) = if (c.luminance() > 0.45f) Color(0xFF14161A) else Color.White

/** An account's round badge: its initial on its two colours. */
@Composable
private fun Initial(email: String?, colours: Pair<Color, Color>, size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Brush.linearGradient(listOf(colours.first, colours.second))), contentAlignment = Alignment.Center) {
        Text(MailAccounts.initial(email), color = inkOn(colours.first), fontFamily = Fonts.body, fontWeight = FontWeight.ExtraBold, fontSize = (size * 0.42f).sp)
    }
}

/** The bubble at the top right: the account in use; its dot counts the others' new mails. */
@Composable
private fun AccountBubble(store: MailStore, colours: (String?) -> Pair<Color, Color>, switching: Boolean, onClick: () -> Unit) {
    val waiting = store.others.values.sum()
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Comptes", onClick = onClick), contentAlignment = Alignment.Center) {
        Initial(store.email, colours(store.email), 36)
        // Another account on its way: a paw turns over the bubble.
        if (switching) Box(Modifier.size(36.dp).clip(CircleShape).background(Wu.bg.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            PawSpinner(20.dp, after = 0)
        }
        if (waiting > 0) {
            val c = colours(store.others.entries.first { it.value > 0 }.key).first
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 1.dp).heightIn(min = 18.dp).widthIn(min = 18.dp)
                    .clip(RoundedCornerShape(50)).background(c).border(2.dp, Wu.bg, RoundedCornerShape(50)).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) { Text(if (waiting > 99) "99+" else "$waiting", color = inkOn(c), fontFamily = Fonts.body, fontWeight = FontWeight.ExtraBold, fontSize = 10.sp) }
        }
    }
}

/**
 * The accounts, under the bubble: the one in use in large, the others (a
 * touch switches), the admin's ready on the admin's phone (only its password
 * to type), « Ajouter un compte », WuMail's settings.
 */
@Composable
private fun BoxScope.Accounts(
    store: MailStore, admin: Boolean, open: Boolean, colours: (String?) -> Pair<Color, Color>,
    onClose: () -> Unit, onSwitch: (String) -> Unit, onAdd: (String) -> Unit, onSettings: () -> Unit,
) {
    BackHandler(enabled = open) { onClose() }
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose))
    }
    val shape = RoundedCornerShape(26.dp)
    AnimatedVisibility(
        open, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(start = 10.dp, end = 10.dp, top = 54.dp),
        enter = fadeIn() + slideInVertically { -it / 10 }, exit = fadeOut(),
    ) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(Wu.elev1).border(1.dp, Wu.line, shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .verticalScroll(rememberScrollState()).padding(vertical = 10.dp),
        ) {
            Box(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Initial(store.email, colours(store.email), 58)
                    Text(MailAccounts.name(store.email, store.accounts), color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                        modifier = Modifier.padding(top = 6.dp))
                    Text(store.email.orEmpty(), color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.align(Alignment.TopEnd).padding(end = 6.dp)) { RoundIcon(Icons.Filled.Close, "Fermer", onClick = onClose) }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Wu.line))
            store.accounts.filterNot { it.equals(store.email, ignoreCase = true) }.forEach { e ->
                AccountRow(e, MailAccounts.name(e, store.accounts), colours(e), count = store.others[e] ?: 0) { onSwitch(e) }
            }
            if (admin && store.accounts.none { MailAccounts.isAdmin(it) }) {
                AccountRow(MailAccounts.ADMIN, "Mot de passe à ajouter", colours(MailAccounts.ADMIN), count = 0, waiting = true) { onAdd(MailAccounts.ADMIN) }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { onAdd("") }.padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(34.dp).clip(CircleShape).border(1.5.dp, Wu.muted, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = Wu.text2, modifier = Modifier.size(20.dp))
                }
                Text("Ajouter un compte", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
            }
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Wu.line))
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onSettings).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) { Icon(MailIcons.tune, contentDescription = null, tint = Wu.text2, modifier = Modifier.size(22.dp)) }
                Text("Réglages de WuMail", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
            }
            Text("Mots de passe chiffrés sur ce téléphone seulement.", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
        }
    }
}

/** Another account in the panel: its initial, its address, what it is (or that its password is to add), its new mails. */
@Composable
private fun AccountRow(email: String, hint: String, colours: Pair<Color, Color>, count: Int, waiting: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Initial(email, colours, 34)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(email, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(hint, color = if (waiting) Wu.cyan else Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 1)
        }
        if (count > 0) Text(if (count > 99) "99+" else "$count", color = colours.first, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

@Composable
private fun Toast(note: Note, modifier: Modifier, onUndo: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(Frame).background(Wu.elev3).padding(start = 16.dp, end = 6.dp).heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(note.text, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (note.undo) Text("Annuler", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onUndo).padding(horizontal = 12.dp, vertical = 10.dp))
    }
}

// ------------------------------------------------------------------ a mail

@Composable
private fun ColumnScope.Reading(store: MailStore, mail: Mail, onWrite: (Draft) -> Unit, onNote: (Note) -> Unit, onAsk: (Ask) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var more by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    // One mail open at a time: the one touched, at first.
    var openId by remember(mail.id) { mutableStateOf<String?>(mail.id) }
    // The data blocks shown open (folded at first).
    var unfolded by remember(mail.id) { mutableStateOf<Set<String>>(emptySet()) }
    // Sensitive data (codes, passwords…): the ones the reader agreed to see, and the one being asked. Memory only: gone on leaving the mail.
    var shownSens by remember(mail.id) { mutableStateOf<Set<String>>(emptySet()) }
    var askingSens by remember(mail.id) { mutableStateOf<String?>(null) }
    var askingAll by remember(mail.id) { mutableStateOf(false) }
    // The conversation, and a mail kept whole to open elsewhere: each one load at a time, stopped on leaving.
    val threading = remember { Flight(scope) }
    val exporting = remember { Flight(scope) }
    BackHandler { store.opened = null }
    LaunchedEffect(mail.id) { threading.run("thread:${mail.id}") { store.loadThread(mail) } }
    // The conversation once read (it holds the mail touched), else that mail alone; oldest first, so n°1 is the first.
    val letters = store.thread.takeIf { t -> t.any { it.id == mail.id } } ?: listOf(mail)
    val texts = remember(letters) { letters.map(::plainOf) }
    val answered = remember(letters) { MailThread.answered(letters) }
    // What each one says itself: the mail it quotes is in the thread already.
    val own = remember(letters) { letters.indices.map { i -> if (answered[i] != null) MailThread.ownText(texts[i]) else texts[i] } }
    val topic = MailThread.topic(mail.subject)
    val numbered = letters.size > 1
    val shown = letters.indices.reversed().toList() // The newest on top.
    val person = store.personOf(mail)
    // The rows of the list: each letter folded in one, or open in several (its head, its text in small
    // pieces, its buttons), so no row is ever huge, however long the mail.
    val rows = remember(letters, own, openId, unfolded) {
        shown.flatMap { i ->
            val m = letters[i]
            if (m.id != openId) listOf<Bit>(Bit.Folded(i, m.id))
            else {
                val pieces = MailBody.pieces(own[i])
                buildList<Bit> {
                    add(Bit.Head(i, m.id))
                    add(Bit.Intro(i, "${m.id}:intro"))
                    pieces.forEachIndexed { k, p ->
                        add(Bit.Body(i, "${m.id}:${p.key}", p, first = k == 0, end = k == pieces.lastIndex))
                        if (p is MailBody.Data && p.key in unfolded) MailBody.slices(p.text).forEachIndexed { s, slice ->
                            add(Bit.Slice(i, "${m.id}:${p.key}:$s", slice))
                        }
                    }
                    add(Bit.Foot(i, "${m.id}:end"))
                }
            }
        }
    }
    // The sensitive parts of each text piece of the open letters, by row key (empty when the setting is off).
    val hideSens = store.look.hideSensitive
    val sens = remember(rows, hideSens) {
        if (!hideSens) emptyMap() else runCatching {
            rows.filterIsInstance<Bit.Body>().mapNotNull { b ->
                (b.piece as? MailBody.Words)?.let { w -> Sensitive.find(w.text).takeIf { it.isNotEmpty() }?.let { b.key to it } }
            }.toMap()
        }.getOrDefault(emptyMap())
    }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    fun rowOf(i: Int) = rows.indexOfFirst { it.i == i && (it is Bit.Folded || it is Bit.Head) }.coerceAtLeast(0)
    fun go(i: Int) {
        openId = letters[i].id
        scope.launch { list.animateScrollToItem(rowOf(i)) }
    }
    LaunchedEffect(letters.size) { list.scrollToItem(rowOf(letters.indexOfFirst { it.id == mail.id })) }
    fun moveTo(to: Mailbox?, said: String) {
        to ?: return
        scope.launch { if (store.move(listOf(mail.id), to)) onNote(Note("1 mail $said", undo = true)) }
    }
    fun copy(text: String, sensitive: Boolean = false) {
        // The clipboard goes through Android in one message: a huge block would not pass (and could crash).
        if (text.length > COPY_MAX) { onNote(Note("Trop long pour copier : « Ouvrir en entier » le garde dans un fichier")); return }
        val ok = runCatching {
            context.getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText("WuMail", text).also { clip ->
                    // A secret: keep it out of the clipboard previews (Android 13+).
                    if (sensitive && android.os.Build.VERSION.SDK_INT >= 33) clip.description.extras =
                        android.os.PersistableBundle().apply { putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true) }
                }) ?: error("no clipboard")
        }.isSuccess
        onNote(Note(if (ok) "Copié" else "Pas pu copier"))
    }
    fun export(m: Mail, text: String) = exporting.run("export:${m.id}") {
        val (uri, where) = runCatching { withContext(Dispatchers.IO) { MailExport.save(context, m.subject, text) } }
            .getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; onNote(Note("Pas pu garder le mail dans un fichier")); return@run false }
        onNote(Note("Gardé dans $where"))
        uri?.let { MailExport.share(context, it) }
        true
    }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.fillMaxSize()) {
            Bar {
                RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") { store.opened = null }
                Initial(person, mine = false, size = 36.dp)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(person?.shown.orEmpty(), color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(person?.email.orEmpty() + if (letters.size > 1) " · ${letters.size} mails" else "", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RoundIcon(MailIcons.folder, "Déplacer") { moving = true }
                if (store.role("archive")?.id !in mail.mailboxIds) RoundIcon(MailIcons.archive, "Archiver") { moveTo(store.role("archive"), "archivé") }
                Box {
                    RoundIcon(Icons.Filled.MoreVert, "Plus") { more = true }
                    DropdownMenu(more, { more = false }, containerColor = Wu.elev2) {
                        DropdownMenuItem({ Text("Marquer non lu", color = Wu.text) }, onClick = { more = false; scope.launch { store.markUnread(mail.id) } })
                    }
                }
            }
            Rule()
            // The subject once, for the whole thread.
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(topic.ifBlank { "(sans objet)" }, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 23.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (numbered) Text("${letters.size} mails dans ce fil · le dernier en haut", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
            }
            Rule()
            LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(12.dp)) {
                items(rows, key = { it.key }) { row ->
                    val i = row.i
                    val m = letters[i]
                    val mine = store.isMe(m.from)
                    val to = answered[i]
                    val onFold = { openId = if (openId == m.id) null else m.id }
                    val edge = when (row) { is Bit.Folded -> Edge.WHOLE; is Bit.Head -> Edge.TOP; is Bit.Foot -> Edge.BOTTOM; else -> Edge.MIDDLE }
                    Part(edge, mine, n = if (numbered) i + 1 else null, last = i == 0, open = m.id == openId, ink = inkOf(m.from, mine), onFold = onFold) {
                        val answers = to?.let { it + 1 to own[it].lineSequence().firstOrNull { l -> l.isNotBlank() }.orEmpty().take(60) }
                        val subject = m.subject.takeIf { MailThread.topic(it) != topic }
                        when (row) {
                            is Bit.Folded -> {
                                LetterHead(m, mine, onFold)
                                Rule()
                                answers?.let { (k, words) -> Answers(k, words) { to?.let(::go) } }
                                Column(Modifier.fillMaxWidth().clickable(onClick = onFold).padding(12.dp)) {
                                    subject?.let { Text(it.ifBlank { "(sans objet)" }, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                    // One line only: the start of the text, never the whole of a long one.
                                    Text(own[i].take(300), color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            is Bit.Head -> LetterHead(m, mine, onFold)
                            is Bit.Intro -> {
                                answers?.let { (k, words) -> Answers(k, words) { to?.let(::go) } }
                                Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp)) {
                                    subject?.let { Text(it.ifBlank { "(sans objet)" }, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 21.sp) }
                                    if (m.cc.isNotEmpty()) Text("Cc " + m.cc.joinToString(", ") { it.shown }, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                                    store.ownFolders.firstOrNull { it.id in m.mailboxIds }?.let { FolderTag(it) }
                                }
                                run {
                                    val here = sens.filterKeys { it.startsWith("${m.id}:") }
                                    val total = here.values.sumOf { it.size }
                                    val keys = here.flatMap { (rk, hs) -> hs.map { sensitiveKey(rk, it) } }
                                    SensitiveBar(keys.count { it !in shownSens }, total, askingAll,
                                        onAsk = { askingAll = it; askingSens = null },
                                        onShowAll = { shownSens = shownSens + keys },
                                        onHideAll = { shownSens = shownSens - keys.toSet() })
                                }
                            }
                            is Bit.Body -> Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = if (row.first) 2.dp else 0.dp, bottom = if (row.end) 12.dp else 0.dp)) {
                                when (val p = row.piece) {
                                    is MailBody.Words -> if (sens[row.key] != null) SensitiveText(p.text, sens.getValue(row.key), row.key, shownSens, askingSens,
                                        onAsk = { askingSens = it; askingAll = false },
                                        onShow = { shownSens = shownSens + it },
                                        onHide = { shownSens = shownSens - it },
                                        onCopy = { copy(it, sensitive = true) })
                                    else SelectionContainer { Text(p.text, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 23.sp) }
                                    is MailBody.Data -> DataBlock(p, p.key in unfolded,
                                        onShow = { unfolded = if (p.key in unfolded) unfolded - p.key else unfolded + p.key }, onCopy = { copy(p.text) })
                                    is MailBody.Rest -> RestBlock(p.left, exporting.key != null) { export(m, own[i]) }
                                }
                            }
                            is Bit.Slice -> SelectionContainer {
                                Text(row.text, color = Wu.text2, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp))
                            }
                            is Bit.Foot -> LetterActs(store, m, texts[i], onWrite, onNote, onAsk)
                        }
                    }
                }
                // The rest of the conversation on its way: the paws, under the mail already shown.
                if (threading.key != null) item(key = "wait") { PawWait(Modifier.padding(top = 8.dp), after = 400) }
                else if (threading.failed != null) item(key = "retry") { Problem(store.problem ?: "Le fil n'a pas pu être lu") { threading.retry() } }
                else store.problem?.let { p -> item(key = "problem") { Text(p, color = Wu.danger, fontFamily = Fonts.body, fontSize = 13.sp) } }
            }
            Rule()
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val last = letters.last()
                Pill(if (numbered) "Répondre au n°${letters.size}" else "Répondre", MailIcons.reply, Modifier.weight(1f), lit = true) { onWrite(answer(last, texts.last())) }
                Pill("Nouveau mail", MailIcons.draft, Modifier.weight(1f)) { onWrite(Draft(person?.let(::written).orEmpty())) }
            }
        }
        Sheet(moving, "Déplacer le mail vers…", onClose = { moving = false }) {
            store.mailboxes.filter { it.id !in mail.mailboxIds && it.role !in setOf("flagged", "drafts", "sent") }.forEach { m ->
                FolderRow(m, store, on = false) { moving = false; moveTo(m, "→ " + MailStore.title(m)) }
            }
        }
    }
}

/** More than this many characters are not put in the clipboard (Android passes it in one message). */
private const val COPY_MAX = 300_000

/** A row (a bit) of a conversation's list: a part of the letter n°[i] (oldest first). [key]: unique in the list. */
private sealed interface Bit {
    val i: Int
    val key: String
    data class Folded(override val i: Int, override val key: String) : Bit
    data class Head(override val i: Int, override val key: String) : Bit
    data class Intro(override val i: Int, override val key: String) : Bit
    data class Body(override val i: Int, override val key: String, val piece: MailBody.Piece, val first: Boolean, val end: Boolean) : Bit
    data class Slice(override val i: Int, override val key: String, val text: String) : Bit
    data class Foot(override val i: Int, override val key: String) : Bit
}

/** Which part of a letter's frame a row is: all of it (folded), its top, its middle, its bottom. */
private enum class Edge { WHOLE, TOP, MIDDLE, BOTTOM }

/** An HTML mail shown as its text: no pictures fetched (nobody knows it was read), nothing run. */
private fun plainOf(mail: Mail) =
    if (mail.html) Html.fromHtml(mail.text, Html.FROM_HTML_MODE_COMPACT).toString().replace(Regex("\n{3,}"), "\n\n").trim() else mail.text.trim()

/**
 * One row of a letter of the conversation, in its part of the letter's frame
 * ([edge]): the frame's top corners on its first row, its bottom ones on its
 * last, its sides between. In a thread, the letter's number [n] on a rail at
 * its left (on its first row), the rail going down to the one before, unless [last].
 * Each row its own height: nothing measures the whole letter (a very long mail
 * measured whole made a height Compose cannot hold, and the launcher crashed).
 */
@Composable
private fun Part(edge: Edge, mine: Boolean, n: Int?, last: Boolean, open: Boolean, ink: Color, onFold: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val top = edge == Edge.WHOLE || edge == Edge.TOP
    val bottom = edge == Edge.WHOLE || edge == Edge.BOTTOM
    val line = Wu.line
    val teal = Wu.teal
    val shape = when (edge) {
        Edge.WHOLE -> Frame
        Edge.TOP -> RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
        Edge.BOTTOM -> RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp)
        Edge.MIDDLE -> androidx.compose.ui.graphics.RectangleShape
    }
    val card = @Composable {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(Wu.elev1)
                .drawBehind {
                    // One's own mails: a teal stripe at the left. The middle rows: the frame's two sides.
                    if (mine) drawRect(teal, size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height))
                    if (edge == Edge.MIDDLE) {
                        val w = 1.dp.toPx()
                        drawRect(line, size = androidx.compose.ui.geometry.Size(w, size.height))
                        drawRect(line, androidx.compose.ui.geometry.Offset(size.width - w, 0f), androidx.compose.ui.geometry.Size(w, size.height))
                    }
                }
                .then(if (edge == Edge.MIDDLE) Modifier else Modifier.border(1.dp, line, shape))
                .padding(start = if (mine) 3.dp else 0.dp),
            content = content,
        )
    }
    if (n == null) { Box(Modifier.padding(bottom = if (bottom) 10.dp else 0.dp)) { card() }; return }
    Row(Modifier.fillMaxWidth().drawBehind {
        val x = 19.dp.toPx()
        if (!last) drawLine(line, androidx.compose.ui.geometry.Offset(x, if (top) 30.dp.toPx() else 0f), androidx.compose.ui.geometry.Offset(x, size.height), 2.dp.toPx())
    }) {
        Box(Modifier.width(38.dp), contentAlignment = Alignment.TopCenter) {
            if (top) Box(
                Modifier.padding(top = 2.dp).size(28.dp).clip(CircleShape).background(Wu.elev2).border(1.5.dp, if (open) ink else Wu.line, CircleShape)
                    .clickable(onClickLabel = "Mail n°$n", onClick = onFold),
                contentAlignment = Alignment.Center,
            ) { Text("$n", color = ink, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1) }
        }
        Box(Modifier.weight(1f).padding(start = 4.dp, bottom = if (bottom) 10.dp else 0.dp)) { card() }
    }
}

/** A letter's head: who and when; a touch folds or opens it. */
@Composable
private fun LetterHead(mail: Mail, mine: Boolean, onFold: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onFold).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Initial(mail.from, mine = mine, size = 36.dp)
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(if (mine) "Moi" else mail.from?.shown.orEmpty(), color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (mine) "à " + mail.to.joinToString(", ") { it.shown } else mail.from?.email.orEmpty(), color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(when_(mail.at, long = true) + if (mail.flagged) " ★" else "", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
    }
}

/** What to do with a letter open: answer, pass on, star, delete. */
@Composable
private fun LetterActs(store: MailStore, mail: Mail, text: String, onWrite: (Draft) -> Unit, onNote: (Note) -> Unit, onAsk: (Ask) -> Unit) {
    val scope = rememberCoroutineScope()
    val inBin = setOfNotNull(store.role("trash")?.id, store.role("junk")?.id).any { it in mail.mailboxIds }
    // A small row of four buttons: measuring its height is cheap (never the mail's text).
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        LetterAct(MailIcons.reply, "Répondre") { onWrite(answer(mail, text)) }
        Cut()
        LetterAct(MailIcons.forward, "Transférer") { onWrite(Draft("", reSubject("Tr", mail.subject), original = Original(mail, text))) }
        Cut()
        LetterAct(Icons.Filled.Star, if (mail.flagged) "Retirer" else "Favori", tint = if (mail.flagged) Wu.cyan else Wu.text2) {
            scope.launch { store.flagMany(listOf(mail.id), !mail.flagged) }
        }
        Cut()
        LetterAct(MailIcons.trash, "Supprimer") {
            if (inBin) onAsk(Ask("Supprimer pour de bon ?", "Ce mail ne pourra pas être récupéré.", "Supprimer") {
                if (store.destroyMany(listOf(mail.id))) onNote(Note("Supprimé pour de bon"))
            }) else store.role("trash")?.let { t -> scope.launch { if (store.move(listOf(mail.id), t)) onNote(Note("1 mail à la corbeille", undo = true)) } }
        }
    }
}

/**
 * A block of data in a mail (no spaces: a sealed copy, a file written as
 * text), folded in a tidy card: what it is and how big; « Afficher » shows it
 * (in small rows under the card), « Copier » copies it whole.
 */
@Composable
private fun DataBlock(data: MailBody.Data, open: Boolean, onShow: () -> Unit, onCopy: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(shape).background(Wu.elev2).border(1.dp, Wu.line, shape).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Wu.teal.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                if (data.vault) Icon(Icons.Filled.Lock, contentDescription = null, tint = Wu.teal, modifier = Modifier.size(18.dp))
                else WuIconImage(WuIcons.paw, 18.dp, Wu.teal, Wu.teal.copy(alpha = 0.35f))
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(if (data.vault) "Sauvegarde chiffrée du coffre — s'ouvre dans Mots de passe › Restaurer" else "Bloc de données (${MailBody.size(data.text.length)})",
                    color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp)
                Text(if (data.vault) "Illisible sans ton code de secours · ${MailBody.size(data.text.length)}" else "Du texte sans espaces : une clé, un fichier écrit en lettres…",
                    color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MailAction(if (open) "Masquer" else "Afficher", Modifier.weight(1f), onClick = onShow)
            MailAction("Copier", Modifier.weight(1f), onClick = onCopy)
        }
    }
}

/** The end of a mail too long to show whole: how much is left, and « Ouvrir en entier » (a .txt, then the share sheet). */
@Composable
private fun RestBlock(left: Int, busy: Boolean, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(shape).background(Wu.elev2).border(1.dp, Wu.line, shape).padding(12.dp)) {
        Text("Ce mail est très long : la suite (${MailBody.size(left)}) n'est pas affichée ici.", color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp)
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) PawSpinner(18.dp, after = 0)
            else MailAction("Ouvrir en entier", Modifier.weight(1f), onClick = onOpen)
        }
    }
}

/** What went wrong, in words, and « Réessayer ». */
@Composable
private fun Problem(text: String, onRetry: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().clip(Frame).background(Wu.danger.copy(alpha = 0.10f))
            .padding(start = 14.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Wu.danger, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text("Réessayer", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onRetry).padding(horizontal = 12.dp, vertical = 10.dp))
    }
}

/** « ↳ répond au n°1 « Check » »: a touch opens that one. */
@Composable
private fun Answers(n: Int, words: String, onGo: () -> Unit) {
    Row(
        Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp).clip(RoundedCornerShape(50)).background(Wu.elev2)
            .clickable(onClickLabel = "Voir le mail n°$n", onClick = onGo).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("↳ répond au ", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 1)
        Text("n°$n", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1)
        if (words.isNotBlank()) Text(" « $words »", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
    }
}

// ------------------------------------------------------------------ settings

@Composable
private fun ColumnScope.MailSettings(store: MailStore, onBack: () -> Unit, onLogOut: () -> Unit) {
    val look = store.look
    BackHandler { onBack() }
    Header("Réglages", onBack)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Card("Apparence") {
            Text("Suivre WuOS reprend le thème choisi dans Personnaliser.", color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
            Choice(listOf(MailLook.Mode.OS to "Suivre WuOS", MailLook.Mode.DARK to "Sombre", MailLook.Mode.LIGHT to "Clair"), look.mode, Modifier.fillMaxWidth()) { look.mode(it) }
        }
        Card("Confidentialité") {
            Toggle("Masquer les données sensibles", "Codes, mots de passe, IBAN, cartes, clés : floutés jusqu'à ton accord", look.hideSensitive) { look.hideSensitive(it) }
        }
        Card("Rangement automatique") {
            Toggle("Vider la corbeille seule", "Après ${look.days} jours", look.cleanTrash) { look.cleanTrash(it) }
            Toggle("Vider les indésirables seuls", "Après ${look.days} jours", look.cleanJunk) { look.cleanJunk(it) }
            Setting("Délai") { Choice(MailLook.DAYS.map { it to "$it j" }, look.days) { look.days(it) } }
        }
        Card("Glisser un mail") {
            Setting("Vers la droite") { Choice(listOf(MailLook.Right.ARCHIVE to "Archiver", MailLook.Right.READ to "Lu"), look.right) { look.right(it) } }
            Setting("Vers la gauche") { Choice(listOf(MailLook.Left.TRASH to "Corbeille", MailLook.Left.JUNK to "Indésirable"), look.left) { look.left(it) } }
        }
        Card("Compte") {
            val several = store.accounts.size > 1
            Text(store.email.orEmpty(), color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp)
            Text(if (several) "Mot de passe chiffré sur le téléphone. Les autres comptes restent si tu te déconnectes de celui-ci."
                else "Mot de passe chiffré sur le téléphone", color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp)
            Text(if (several) "Se déconnecter de ce compte" else "Se déconnecter", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).clickable(onClick = onLogOut).padding(vertical = 10.dp, horizontal = 4.dp))
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(Frame).background(Wu.elev1).border(1.dp, Wu.line, Frame).padding(14.dp)) {
        Text(title, color = Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
        content()
    }
}

@Composable
private fun Setting(label: String, end: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f))
        end()
    }
}

@Composable
private fun Toggle(label: String, hint: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!on) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp)
            Text(hint, color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp)
        }
        Box(Modifier.size(48.dp, 28.dp).clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Wu.elev3).padding(4.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(if (on) Wu.onTeal else Wu.text2))
        }
    }
}

@Composable
private fun <T> Choice(options: List<Pair<T, String>>, value: T, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    Row(modifier.clip(RoundedCornerShape(50)).background(Wu.elev2).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        options.forEach { (v, label) ->
            val on = v == value
            Text(label, color = if (on) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = (if (modifier == Modifier) Modifier else Modifier.weight(1f)).clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Color.Transparent)
                    .clickable(role = Role.RadioButton) { onPick(v) }.padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
}

// ------------------------------------------------------------------ small parts

@Composable
private fun Bar(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 6.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, content = content)

@Composable
private fun androidx.compose.foundation.layout.RowScope.BarTitle(text: String) =
    Text(text, color = Wu.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f).padding(horizontal = 4.dp))

@Composable
private fun RoundIcon(icon: ImageVector, label: String, tint: Color = Wu.text2, onClick: () -> Unit) =
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
    }

@Composable
private fun Act(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger) Wu.danger else Wu.text2
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Text(label, color = ink, fontFamily = Fonts.body, fontWeight = FontWeight.Medium, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun Pill(label: String, icon: ImageVector, modifier: Modifier = Modifier, lit: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier.clip(Frame).background(if (lit) Brush.horizontalGradient(listOf(Wu.teal, Wu.cyan)) else SolidColor(Wu.elev2))
            .clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        val ink = if (lit) Wu.onTeal else Wu.text
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = ink, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

/** WuMail's frames: small corners, a thin line round each mail and each field. */
private val Frame = RoundedCornerShape(6.dp)

/** A thin line across a frame, between its parts. */
@Composable
private fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(Wu.line))

/** A thin line up, between two buttons of a row. */
@Composable
private fun Cut() = Box(Modifier.fillMaxHeight().width(1.dp).background(Wu.line))

/** One of the buttons under a letter. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.LetterAct(icon: ImageVector, label: String, tint: Color = Wu.text2, onClick: () -> Unit) {
    Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick).padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1)
    }
}

/**
 * Someone's round: the first letter of their name on their colour (the same
 * name, the same colour); one's own on the accent.
 */
@Composable
private fun Initial(who: Address?, mine: Boolean, size: Dp = 42.dp) {
    val name = who?.shown ?: "?"
    val letter = name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    val c = inkOf(who, mine = false)
    val fill = if (mine) Brush.linearGradient(listOf(Wu.teal, Wu.cyan)) else Brush.linearGradient(listOf(c, lerpColor(c, Wu.bg, 0.35f)))
    Box(Modifier.size(size).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
        Text(letter, color = if (mine) Wu.onTeal else Wu.bg, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
    }
}

/** Someone's colour (the same name, the same colour); one's own is the accent. */
private fun inkOf(who: Address?, mine: Boolean): Color =
    if (mine) Wu.teal else Wu.drawerColor((who?.email ?: who?.shown ?: "?").lowercase().hashCode())

/** How an address is written in « À » (« Nom <a@b> »). */
private fun written(a: Address) = if (a.name.isBlank()) a.email else "${a.name} <${a.email}>"

/** An answer to [mail]: to its sender, « Re: », the mail quoted. */
private fun answer(mail: Mail, text: String) = Draft(mail.from?.let(::written).orEmpty(), reSubject("Re", mail.subject), mail, Original(mail, text))

/** « Aujourd'hui », « Hier », « 3 décembre », « 3 décembre 2025 »: the lines are grouped by these. */
private fun dayOf(iso: String): String {
    val d = runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull() ?: return ""
    val today = LocalDate.now()
    return when (d) {
        today -> "Aujourd'hui"
        today.minusDays(1) -> "Hier"
        else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "d MMMM" else "d MMMM yyyy", Locale.FRENCH))
    }
}

/** The icons Compose does not bring (Material's shapes, as paths). */
private object MailIcons {
    private fun icon(name: String, d: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString(d).toNodes(), fill = SolidColor(Color.Black)).build()

    val menu = icon("menu", "M3 6h18v2H3zm0 5h18v2H3zm0 5h18v2H3z")
    val inbox = icon("inbox", "M19 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2zm0 12h-4a3 3 0 0 1-6 0H5V5h14v10z")
    val star = icon("star", "M12 17.27L18.18 21l-1.64-7.03L22 9.24l-7.19-.61L12 2 9.19 8.63 2 9.24l5.46 4.73L5.82 21z")
    val send = icon("send", "M2.01 21L23 12 2.01 3 2 10l15 2-15 2z")
    val draft = icon("draft", "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a1 1 0 0 0 0-1.41l-2.34-2.34a1 1 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z")
    val archive = icon("archive", "M20.54 5.23l-1.39-1.68C18.88 3.21 18.47 3 18 3H6c-.47 0-.88.21-1.16.55L3.46 5.23C3.17 5.57 3 6.02 3 6.5V19a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6.5c0-.48-.17-.93-.46-1.27zM12 17.5L6.5 12H10v-2h4v2h3.5L12 17.5zM5.12 5l.81-1h12l.94 1H5.12z")
    val junk = icon("junk", "M15.73 3H8.27L3 8.27v7.46L8.27 21h7.46L21 15.73V8.27L15.73 3zM12 17.3a1.3 1.3 0 1 1 0-2.6 1.3 1.3 0 0 1 0 2.6zm1-4.3h-2V7h2v6z")
    val trash = icon("trash", "M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z")
    val folder = icon("folder", "M10 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z")
    val reply = icon("reply", "M10 9V5l-7 7 7 7v-4.1c5 0 8.5 1.6 11 5.1-1-5-4-10-11-11z")
    val forward = icon("forward", "M14 9V5l7 7-7 7v-4.1c-5 0-8.5 1.6-11 5.1 1-5 4-10 11-11z")
    val tune = icon("tune", "M3 17v2h6v-2H3zM3 5v2h10V5H3zm10 16v-2h8v-2h-8v-2h-2v6h2zM7 9v2H3v2h4v2h2V9H7zm14 4v-2H11v2h10zm-6-4h2V7h4V5h-4V3h-2v6z")
    val mail = icon("mail", "M20 4H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2zm0 4l-8 5-8-5V6l8 5 8-5v2z")
    val all = icon("all", "M3 5h2V3a2 2 0 0 0-2 2zm0 8h2v-2H3v2zm4 8h2v-2H7v2zM3 9h2V7H3v2zm10-6h-2v2h2V3zm6 0v2h2a2 2 0 0 0-2-2zM5 21v-2H3a2 2 0 0 0 2 2zm-2-4h2v-2H3v2zM9 3H7v2h2V3zm2 18h2v-2h-2v2zm8-8h2v-2h-2v2zm0 8a2 2 0 0 0 2-2h-2v2zm0-12h2V7h-2v2zm0 8h2v-2h-2v2zm-4 4h2v-2h-2v2zm0-16h2V3h-2v2zM7 17h10V7H7v10zm2-8h6v6H9V9z")

    fun of(role: String?) = when (role) {
        "inbox" -> inbox; "flagged" -> star; "sent" -> send; "drafts" -> draft
        "archive" -> archive; "junk" -> junk; "trash" -> trash; else -> folder
    }
}

// ------------------------------------------------------------------ log in

@Composable
private fun ColumnScope.LogIn(store: MailStore, start: String, locked: Boolean, onBack: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var email by rememberSaveable(start) { mutableStateOf(start) }
    var password by rememberSaveable(start) { mutableStateOf("") }
    var server by rememberSaveable(start) { mutableStateOf(MailAccount.SERVER) }
    var other by rememberSaveable(start) { mutableStateOf(false) }
    val adding = store.loggedIn
    // Adding an account from the list: back goes back to the list; what went wrong there is not this form's.
    BackHandler(enabled = adding) { onBack() }
    LaunchedEffect(start) { if (adding) store.problem = null }
    Header(if (locked) "Compte admin" else if (adding) "Ajouter un compte" else "Mail", onBack)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (locked) "Il ne manque que le mot de passe" else "Ta boîte mail à nous", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Text(if (locked) "Le serveur et l'adresse sont prêts. Le mot de passe reste chiffré sur ce téléphone, envoyé seulement au serveur mail."
            else "L'adresse et le mot de passe de ton compte memocat.fr. Le mot de passe reste sur le téléphone, chiffré.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
        if (locked) {
            LockedField(MailAccount.SERVER.removePrefix("https://"))
            LockedField(email)
        } else MailField(email, "Adresse (toi@memocat.fr)", type = KeyboardType.Email) { email = it.trim() }
        MailField(password, "Mot de passe", password = true) { password = it }
        if (!locked && other) MailField(server, "Serveur (https://…)", type = KeyboardType.Uri) { server = it.trim() }
        else if (!locked) Text("Autre serveur…", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { other = true }.padding(4.dp))
        store.problem?.let { Text(it, color = Wu.danger, fontFamily = Fonts.body, fontSize = 14.sp) }
        MailButton(if (store.busy) "Connexion…" else if (locked) "Enregistrer et ouvrir" else "Se connecter", enabled = !store.busy && "@" in email && password.isNotEmpty()) {
            val url = server.let { if (it.startsWith("https://")) it else if (it.startsWith("http://")) "" else "https://$it" }
            if (url.isEmpty()) { store.problem = "Le serveur doit être en https"; return@MailButton }
            scope.launch { if (store.logIn(url, email, password)) { password = ""; onDone() } }
        }
    }
}

/** A field already set, that cannot be changed (the admin's server and address). */
@Composable
private fun LockedField(value: String) {
    Row(
        Modifier.fillMaxWidth().clip(Frame).background(Wu.elev2).border(1.dp, Wu.line, Frame).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(value, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(Icons.Filled.Lock, contentDescription = "Verrouillé", tint = Wu.muted, modifier = Modifier.size(18.dp))
    }
}

private fun reSubject(prefix: String, subject: String) =
    if (subject.startsWith("$prefix:", ignoreCase = true)) subject else "$prefix: $subject"

/** The line above a mail quoted (« Le 4 déc. à 10:42, Anya a écrit : »). */
private fun quoteHead(mail: Mail) = "Le ${when_(mail.at, long = true)}, ${mail.from?.shown ?: ""} a écrit :"

/** The mail quoted, as plain text (« > » before each line). */
private fun quotePlain(o: Original) = "\n\n" + quoteHead(o.mail) + "\n" + o.text.lines().joinToString("\n") { "> $it" }

/** The mail quoted, as HTML (a thin line at its left, as mail apps show it). */
private fun quoteHtml(o: Original) = "<p>" + Html.escapeHtml(quoteHead(o.mail)) + "</p>" +
    "<blockquote style=\"margin:0 0 0 .8ex;border-left:2px solid #ccc;padding-left:1ex\">" +
    o.text.lines().joinToString("<br>") { Html.escapeHtml(it) } + "</blockquote>"

// ------------------------------------------------------------------ write

/**
 * Writing, as a form: a frame with « À », « Cc » and « Objet », one field a
 * row; under it the message in its own frame, a small bar of tools always
 * above it (bold, italic, underlined, struck, three highlighters, lists);
 * the mail answered or passed on in a last frame. Sent as text and HTML.
 */
@Composable
private fun ColumnScope.Write(store: MailStore, start: Draft, onDone: (said: String?) -> Unit) {
    val scope = rememberCoroutineScope()
    var to by rememberSaveable { mutableStateOf(start.to) }
    var cc by rememberSaveable { mutableStateOf(start.cc) }
    var withCc by rememberSaveable { mutableStateOf(start.cc.isNotEmpty()) }
    var subject by rememberSaveable { mutableStateOf(start.subject) }
    var problem by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val editor = remember { RichEditor().apply { load(start.text, start.html) } }
    // Sending: once at a time (a tap more while it goes does nothing).
    val sending = remember { Flight(scope) }
    val going = sending.key != null
    // Leaving with something written (or changed in a draft): asked whether to keep it.
    fun leave() {
        val changed = to != start.to || cc != start.cc || subject != start.subject || editor.text() != start.text.trimEnd()
        if (changed) leaving = true else onDone(null)
    }
    BackHandler { leave() }
    val title = when { start.draftId != null -> "Brouillon"; start.replyTo != null -> "Répondre"; start.original != null -> "Transférer"; else -> "Nouveau mail" }
    if (leaving) KeepDraft(
        taken = start.draftId != null, busy = store.busy,
        onKeep = {
            scope.launch {
                val o = start.original
                val err = store.saveDraft(to, cc, subject.trim(), editor.text() + (o?.let(::quotePlain) ?: ""), editor.html() + (o?.let(::quoteHtml) ?: ""), start.replyTo, start.draftId)
                leaving = false
                if (err == null) onDone("Gardé dans Brouillons") else problem = err
            }
        },
        onThrow = {
            leaving = false
            if (start.draftId != null) scope.launch { store.destroyMany(listOf(start.draftId)); onDone("Brouillon supprimé") } else onDone(null)
        },
        onStay = { leaving = false },
    )
    Bar {
        RoundIcon(Icons.Filled.Close, "Fermer") { leave() }
        BarTitle(title)
        Row(
            Modifier.padding(end = 4.dp).clip(RoundedCornerShape(8.dp)).background(Brush.horizontalGradient(listOf(Wu.teal, Wu.cyan)), alpha = if (going) 0.5f else 1f)
                .clickable(enabled = !going, role = Role.Button) {
                    val toList = Jmap.parseAddresses(to)
                    val ccList = Jmap.parseAddresses(cc)
                    problem = when {
                        toList.isNullOrEmpty() -> "Une adresse au moins dans « À », sous la forme nom@domaine.fr"
                        ccList == null -> "Une adresse en « Cc » n'en est pas une"
                        else -> null
                    }
                    if (problem == null) sending.run("send") {
                        val o = start.original
                        val text = editor.text() + (o?.let(::quotePlain) ?: "")
                        val html = editor.html() + (o?.let(::quoteHtml) ?: "")
                        problem = store.send(toList!!, ccList!!, subject.trim(), text, html, start.replyTo, start.draftId)
                        if (problem == null) onDone("Envoyé")
                        // A failure is said under the message (« problem »); the button is ready again to try once more.
                        true
                    }
                }.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (going) PawSpinner(16.dp, Wu.onTeal, after = 0) else WuIconImage(WuIcons.paw, 16.dp, Wu.onTeal, Wu.onTeal.copy(alpha = 0.35f))
            Spacer(Modifier.width(6.dp))
            Text(if (going) "Envoi…" else "Envoyer", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        // Who to, and what about: one frame, a row each.
        Column(Modifier.fillMaxWidth().clip(Frame).background(Wu.elev1).border(1.dp, Wu.line, Frame)) {
            FormRow("À") {
                FormField(to, "nom@domaine.fr", Modifier.weight(1f), type = KeyboardType.Email) { to = it }
                if (!withCc) Text("Cc", color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).border(1.dp, Wu.line, RoundedCornerShape(4.dp)).clickable { withCc = true }.padding(horizontal = 10.dp, vertical = 5.dp))
            }
            if (withCc) { Rule(); FormRow("Cc") { FormField(cc, "nom@domaine.fr", Modifier.weight(1f), type = KeyboardType.Email) { cc = it } } }
            Rule()
            FormRow("Objet") { FormField(subject, "De quoi parle ce mail", Modifier.weight(1f), capitalize = true) { subject = it } }
        }
        Label("Message")
        // The message: its tools always shown above it, in the same frame (lit while writing).
        Column(Modifier.fillMaxWidth().clip(Frame).background(Wu.elev1).border(1.dp, if (editor.focused) Wu.teal else Wu.line, Frame)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Tool("B", "Gras", weight = FontWeight.Black) { editor.bold() }
                Tool("I", "Italique", italic = true) { editor.italic() }
                Tool("U", "Souligné", underline = true) { editor.underline() }
                Tool("S", "Barré", strike = true) { editor.strike() }
                Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 20.dp).background(Wu.line))
                RichEditor.MARKERS.forEach { (c, name) -> Tool("A", "Surligner en $name", mark = Color(c)) { editor.mark(c) } }
                Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 20.dp).background(Wu.line))
                Tool("•", "Liste à puces") { editor.list(numbered = false) }
                Tool("1.", "Liste numérotée") { editor.list(numbered = true) }
            }
            Rule()
            editor.View(Modifier.fillMaxWidth().heightIn(min = 220.dp))
        }
        editor.notice?.let { Text(it, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
        problem?.let { Text(it, color = Wu.danger, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
        start.original?.let { o ->
            Label("Message d'origine")
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(Frame).background(Wu.elev1).border(1.dp, Wu.line, Frame)) {
                Box(Modifier.fillMaxHeight().width(3.dp).background(Wu.cyan))
                Column(Modifier.weight(1f).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Initial(o.mail.from, mine = store.isMe(o.mail.from), size = 26.dp)
                        Text(o.mail.from?.shown.orEmpty(), color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        Text(when_(o.mail.at, long = true), color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
                    }
                    Text(o.mail.subject.ifBlank { "(sans objet)" }, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                    Text(o.text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 12, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Asked on leaving a mail written: keep it in Drafts, throw it away, or go back to it. [taken]: a draft taken up. */
@Composable
private fun KeepDraft(taken: Boolean, busy: Boolean, onKeep: () -> Unit, onThrow: () -> Unit, onStay: () -> Unit) {
    AlertDialog(
        onDismissRequest = onStay, containerColor = Wu.elev1,
        title = { Text(if (taken) "Garder les changements ?" else "Garder ce mail ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { Text("Il t'attendra dans Brouillons : touche-le pour reprendre l'écriture.", color = Wu.text2, fontFamily = Fonts.body) },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (busy) "Je le garde…" else "Garder en brouillon", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Brush.horizontalGradient(listOf(Wu.teal, Wu.cyan)))
                        .clickable(enabled = !busy, role = Role.Button, onClick = onKeep).padding(12.dp))
                Text(if (taken) "Supprimer le brouillon" else "Jeter", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(1.dp, Wu.line, RoundedCornerShape(8.dp))
                        .clickable(enabled = !busy, role = Role.Button, onClick = onThrow).padding(12.dp))
                Text("Continuer d'écrire", color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onStay).padding(12.dp))
            }
        },
    )
}

/** A small title over a frame (« MESSAGE »). */
@Composable
private fun Label(text: String) = Text(text.uppercase(), color = Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 11.sp,
    letterSpacing = 0.8.sp, modifier = Modifier.padding(start = 2.dp, top = 14.dp, bottom = 6.dp))

/** A row of the form: its name on the left, its field after. */
@Composable
private fun FormRow(label: String, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label.uppercase(), color = Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, letterSpacing = 0.6.sp, modifier = Modifier.width(58.dp))
        content()
    }
}

/** A field of the form, bare: its row is its frame. */
@Composable
private fun FormField(value: String, placeholder: String, modifier: Modifier, capitalize: Boolean = false, type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    Box(modifier.padding(vertical = 10.dp)) {
        if (value.isEmpty()) Text(placeholder, color = Wu.muted, fontFamily = Fonts.body, fontSize = 15.sp, maxLines = 1)
        BasicTextField(
            value, onChange, singleLine = true, cursorBrush = SolidColor(Wu.teal),
            textStyle = TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp),
            keyboardOptions = KeyboardOptions(capitalization = if (capitalize) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, keyboardType = type),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A tool of the bar above the message: its letter drawn as it makes the text look. */
@Composable
private fun Tool(
    letter: String, label: String, weight: FontWeight = FontWeight.SemiBold, italic: Boolean = false, underline: Boolean = false,
    strike: Boolean = false, mark: Color? = null, onClick: () -> Unit,
) {
    Column(
        Modifier.size(38.dp).clip(RoundedCornerShape(4.dp)).clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(
            letter, color = Wu.text, fontFamily = Fonts.body, fontWeight = weight, fontSize = 15.sp,
            fontStyle = if (italic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
            textDecoration = when { underline -> androidx.compose.ui.text.style.TextDecoration.Underline; strike -> androidx.compose.ui.text.style.TextDecoration.LineThrough; else -> null },
        )
        if (mark != null) Box(Modifier.size(16.dp, 3.dp).clip(RoundedCornerShape(1.dp)).background(mark))
    }
}

// ------------------------------------------------------------------ small parts

@Composable
private fun MailField(
    value: String, placeholder: String, modifier: Modifier = Modifier, single: Boolean = true, capitalize: Boolean = false,
    password: Boolean = false, type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit,
) {
    Box(
        modifier.fillMaxWidth().clip(Frame).background(Wu.elev2).border(1.dp, Wu.line, Frame)
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        if (value.isEmpty()) Text(placeholder, color = Wu.muted, fontFamily = Fonts.body, fontSize = 15.sp)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = single,
            textStyle = TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 21.sp),
            cursorBrush = SolidColor(Wu.teal),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                capitalization = if (capitalize) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
                keyboardType = if (password) KeyboardType.Password else type, autoCorrectEnabled = !password && type == KeyboardType.Text,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun MailButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        label, color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(Frame)
            .background(Brush.horizontalGradient(listOf(Wu.teal, Wu.cyan)), alpha = if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(vertical = 14.dp),
    )
}

@Composable
private fun MailAction(label: String, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val c = if (danger) Wu.danger else Wu.teal
    Text(
        label, color = c, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.12f)).border(1.dp, c.copy(alpha = 0.25f), RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
    )
}

/** « 14:05 » today, « 4 déc. » this year, « 4 déc. 2025 » before; [long]: with the hour. */
private fun when_(iso: String, long: Boolean = false): String {
    val t = runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()) }.getOrNull() ?: return ""
    val today = LocalDate.now()
    val hour = DateTimeFormatter.ofPattern("HH:mm", Locale.FRENCH)
    val day = DateTimeFormatter.ofPattern(if (t.year == today.year) "d MMM" else "d MMM yyyy", Locale.FRENCH)
    return when {
        t.toLocalDate() == today -> t.format(hour)
        long -> t.format(day) + " à " + t.format(hour)
        else -> t.format(day)
    }
}

