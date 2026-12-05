package app.wuos.ui

import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.mail.Jmap
import app.wuos.mail.Mail
import app.wuos.mail.MailAccount
import app.wuos.mail.MailLine
import app.wuos.mail.MailStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What « Écrire » starts from: empty, an answer, or a mail passed on. */
private data class Draft(val to: String = "", val subject: String = "", val text: String = "", val replyTo: Mail? = null)

/**
 * WuMail, WuOS's own mail (our server, JMAP): the folders, the mails, read,
 * answer, pass on, write. No settings to speak of: an address and a password.
 * Fresh every minute while open.
 */
@Composable
fun MailScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { MailStore(context) }
    val scope = rememberCoroutineScope()
    var loggedIn by remember { mutableStateOf(store.loggedIn) }
    var draft by remember { mutableStateOf<Draft?>(null) }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        when {
            !loggedIn -> LogIn(store, onBack) { loggedIn = true }
            draft != null -> Write(store, draft!!) { draft = null }
            store.opened != null -> Reading(store, store.opened!!, onWrite = { draft = it })
            else -> Inbox(store, onBack, onWrite = { draft = it }, onLogOut = { store.logOut(); loggedIn = false })
        }
    }
    // A mail touched in its notification: opened here.
    LaunchedEffect(app.wuos.mail.MailOpen.pending, loggedIn) {
        if (loggedIn) app.wuos.mail.MailOpen.take()?.let { draft = null; store.openById(it) }
    }
    LaunchedEffect(loggedIn) {
        if (!loggedIn) return@LaunchedEffect
        // Fresh while on the list (not while writing or reading).
        while (true) {
            if (draft == null && store.opened == null) scope.launch { store.refresh() }
            delay(60_000)
        }
    }
}

// ------------------------------------------------------------------ log in

@Composable
private fun ColumnScope.LogIn(store: MailStore, onBack: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf(store.lastEmail.orEmpty()) }
    var password by rememberSaveable { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf(MailAccount.SERVER) }
    var other by rememberSaveable { mutableStateOf(false) }
    Header("Mail", onBack)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Ta boîte mail à nous", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Text("L'adresse et le mot de passe de ton compte memocat.fr. Le mot de passe reste sur le téléphone, chiffré.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
        MailField(email, "Adresse (toi@memocat.fr)", type = KeyboardType.Email) { email = it.trim() }
        MailField(password, "Mot de passe", password = true) { password = it }
        if (other) MailField(server, "Serveur (https://…)", type = KeyboardType.Uri) { server = it.trim() }
        else Text("Autre serveur…", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { other = true }.padding(4.dp))
        store.problem?.let { Text(it, color = Wu.danger, fontFamily = Fonts.body, fontSize = 14.sp) }
        MailButton(if (store.busy) "Connexion…" else "Se connecter", enabled = !store.busy && "@" in email && password.isNotEmpty()) {
            val url = server.let { if (it.startsWith("https://")) it else if (it.startsWith("http://")) "" else "https://$it" }
            if (url.isEmpty()) { store.problem = "Le serveur doit être en https"; return@MailButton }
            scope.launch { if (store.logIn(url, email, password)) { password = ""; onDone() } }
        }
    }
}

// ------------------------------------------------------------------ the list

@Composable
private fun ColumnScope.Inbox(store: MailStore, onBack: () -> Unit, onWrite: (Draft) -> Unit, onLogOut: () -> Unit) {
    val scope = rememberCoroutineScope()
    var searching by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    Header(store.current?.let { MailStore.title(it) } ?: "Mail", onBack) {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Chercher") { searching = !searching; if (!searching) scope.launch { store.find("") } },
            contentAlignment = Alignment.Center) { Icon(Icons.Filled.Search, contentDescription = "Chercher", tint = Wu.text2) }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Actualiser") { scope.launch { store.refresh() } },
            contentAlignment = Alignment.Center) { Icon(Icons.Filled.Refresh, contentDescription = "Actualiser", tint = if (store.busy) Wu.teal else Wu.text2) }
        Box {
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Plus") { menu = true }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Plus", tint = Wu.text2)
            }
            DropdownMenu(menu, { menu = false }, containerColor = Wu.elev2) {
                DropdownMenuItem({ Text(store.email.orEmpty(), color = Wu.text2, fontSize = 13.sp) }, onClick = { menu = false }, enabled = false)
                DropdownMenuItem({ Text("Se déconnecter", color = Wu.danger) }, onClick = { menu = false; onLogOut() })
            }
        }
    }
    if (searching) {
        var text by rememberSaveable { mutableStateOf(store.search) }
        LaunchedEffect(text) { delay(400); if (text != store.search) store.find(text) }
        MailField(text, "Chercher dans tous les mails", Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { text = it }
    }
    // The folders, the unread ones counted.
    if (!searching) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        store.mailboxes.forEach { m ->
            val on = m.id == store.current?.id
            Text(
                MailStore.title(m) + if (m.unread > 0 && m.role != "trash" && m.role != "junk") "  ${m.unread}" else "",
                color = if (on) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Brush.horizontalGradient(listOf(Wu.teal, Wu.cyan)) else SolidColor(Wu.elev2))
                    .clickable(role = Role.Tab) { scope.launch { store.show(m) } }.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
    store.problem?.let { Text(it, color = Wu.danger, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
    Box(Modifier.weight(1f)) {
        if (store.lines.isEmpty() && !store.busy) Text(
            if (store.search.isNotBlank()) "Aucun mail trouvé." else "Aucun mail ici.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.padding(24.dp),
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
            items(store.lines, key = { it.id }) { line -> Line(store, line) }
        }
        Row(
            Modifier.align(Alignment.BottomEnd).padding(20.dp).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Wu.teal, Wu.cyan)))
                .clickable(role = Role.Button) { onWrite(Draft()) }.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = Wu.onTeal)
            Spacer(Modifier.width(6.dp))
            Text("Écrire", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Line(store: MailStore, line: MailLine) {
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = { scope.launch { store.open(line) } }, onLongClick = { menu = true })
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Avatar(line.from?.shown ?: "?", null, 40.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (line.unread) Box(Modifier.padding(end = 6.dp).size(8.dp).clip(CircleShape).background(Wu.teal))
                    Text(line.from?.shown ?: "(sans expéditeur)", color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp,
                        fontWeight = if (line.unread) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (line.flagged) Icon(Icons.Filled.Star, contentDescription = "Suivi", tint = Wu.cyan, modifier = Modifier.padding(start = 4.dp).size(16.dp))
                    Text(when_(line.at), color = if (line.unread) Wu.teal else Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
                }
                Text(line.subject.ifBlank { "(sans objet)" }, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp,
                    fontWeight = if (line.unread) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line.preview, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        DropdownMenu(menu, { menu = false }, containerColor = Wu.elev2) {
            DropdownMenuItem({ Text(if (line.flagged) "Ne plus suivre" else "Suivre ★", color = Wu.text) }, onClick = { menu = false; scope.launch { store.flag(line) } })
            if (store.role("archive") != null) DropdownMenuItem({ Text("Archiver", color = Wu.text) }, onClick = { menu = false; scope.launch { store.archive(line.id) } })
            DropdownMenuItem({ Text("Supprimer", color = Wu.danger) }, onClick = { menu = false; scope.launch { store.delete(line.id) } })
        }
    }
}

// ------------------------------------------------------------------ a mail

@Composable
private fun ColumnScope.Reading(store: MailStore, mail: Mail, onWrite: (Draft) -> Unit) {
    val scope = rememberCoroutineScope()
    BackHandler { store.opened = null }
    Header("", { store.opened = null })
    // An HTML mail is shown as its text: no pictures fetched (nobody knows it was read), nothing run.
    val text = remember(mail.id) {
        if (mail.html) Html.fromHtml(mail.text, Html.FROM_HTML_MODE_COMPACT).toString().replace(Regex("\n{3,}"), "\n\n").trim() else mail.text.trim()
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        SelectionContainer { Text(mail.subject.ifBlank { "(sans objet)" }, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp) }
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(mail.from?.shown ?: "?", null, 40.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(mail.from?.shown ?: "", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(mail.from?.email.orEmpty(), color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
                if (mail.to.isNotEmpty()) Text("À " + (mail.to + mail.cc).joinToString(", ") { it.shown }, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(when_(mail.at, long = true), color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
        }
        SelectionContainer { Text(text, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.padding(vertical = 20.dp)) }
    }
    store.problem?.let { Text(it, color = Wu.danger, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp)) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MailAction("Répondre", Modifier.weight(1f)) {
            onWrite(Draft(mail.from?.let { if (it.name.isBlank()) it.email else "${it.name} <${it.email}>" }.orEmpty(), reSubject("Re", mail.subject), quote(mail, text), mail))
        }
        MailAction("Transférer", Modifier.weight(1f)) { onWrite(Draft("", reSubject("Tr", mail.subject), quote(mail, text))) }
        MailAction("Non lu") { scope.launch { store.markUnread(mail.id) } }
        MailAction("Suppr.", danger = true) { scope.launch { store.delete(mail.id) } }
    }
}

private fun reSubject(prefix: String, subject: String) =
    if (subject.startsWith("$prefix:", ignoreCase = true)) subject else "$prefix: $subject"

private fun quote(mail: Mail, text: String) =
    "\n\nLe ${when_(mail.at, long = true)}, ${mail.from?.shown ?: ""} a écrit :\n" + text.lines().joinToString("\n") { "> $it" }

// ------------------------------------------------------------------ write

@Composable
private fun ColumnScope.Write(store: MailStore, start: Draft, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var to by rememberSaveable { mutableStateOf(start.to) }
    var cc by rememberSaveable { mutableStateOf("") }
    var withCc by rememberSaveable { mutableStateOf(false) }
    var subject by rememberSaveable { mutableStateOf(start.subject) }
    var text by rememberSaveable { mutableStateOf(start.text) }
    var problem by remember { mutableStateOf<String?>(null) }
    BackHandler { onDone() }
    Header(if (start.replyTo != null) "Réponse" else "Nouveau mail", onDone) {
        Text(
            if (store.busy) "Envoi…" else "Envoyer", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Wu.teal, Wu.cyan)))
                .clickable(enabled = !store.busy, role = Role.Button) {
                    val toList = Jmap.parseAddresses(to)
                    val ccList = Jmap.parseAddresses(cc)
                    problem = when {
                        toList.isNullOrEmpty() -> "Une adresse au moins dans « À », sous la forme nom@domaine.fr"
                        ccList == null -> "Une adresse en « Cc » n'en est pas une"
                        else -> null
                    }
                    if (problem == null) scope.launch {
                        problem = store.send(toList!!, ccList!!, subject.trim(), text, start.replyTo)
                        if (problem == null) onDone()
                    }
                }.padding(horizontal = 16.dp, vertical = 9.dp),
        )
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MailField(to, "À", Modifier.weight(1f), type = KeyboardType.Email) { to = it }
            if (!withCc) Text("Cc", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(8.dp)).clickable { withCc = true }.padding(8.dp))
        }
        if (withCc) MailField(cc, "Cc", type = KeyboardType.Email) { cc = it }
        MailField(subject, "Objet", capitalize = true) { subject = it }
        MailField(text, "Message", Modifier.heightIn(min = 240.dp), single = false, capitalize = true) { text = it }
        problem?.let { Text(it, color = Wu.danger, fontFamily = Fonts.body, fontSize = 14.sp) }
        Spacer(Modifier.height(12.dp))
    }
}

// ------------------------------------------------------------------ small parts

@Composable
private fun MailField(
    value: String, placeholder: String, modifier: Modifier = Modifier, single: Boolean = true, capitalize: Boolean = false,
    password: Boolean = false, type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit,
) {
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.elev2).border(1.dp, Wu.line, RoundedCornerShape(14.dp))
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
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(50))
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

