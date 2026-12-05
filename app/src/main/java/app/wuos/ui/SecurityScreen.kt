package app.wuos.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.wuos.apps.Installed
import app.wuos.security.Ban
import app.wuos.security.Event
import app.wuos.security.Feed
import app.wuos.security.Gate
import app.wuos.security.SecurityStore
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** The amber of « vigilance » and of warnings (the same in every theme). */
internal val Amber = Color(0xFFF5B84C)

/** The green of « réussi » (the same value as the labyrinth's « us » dot, in every theme). */
internal val SuccessGreen = Color(0xFF4EE08F)

/** The colour of a state (calm, watch, alert), a severity or a door's status. */
private fun stateColor(state: String?) = when (state) {
    "alert", "critical", "off" -> Wu.danger
    "watch", "warning", "warn" -> Amber
    "calm" -> SuccessGreen
    else -> Wu.teal
}

/** The console's link opens while this is on screen (and the app in front). */
@Composable
fun WatchSecurity(store: SecurityStore) {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val on = state.isAtLeast(Lifecycle.State.RESUMED)
    DisposableEffect(on, store.signedIn) {
        val stop = if (on && store.signedIn) store.watch() else null
        onDispose { stop?.invoke() }
    }
}

/** Now, renewed every 20 s (for « il y a 3 min »). */
@Composable
internal fun rememberNow(): Instant {
    val on = rememberOnScreen()
    val now by produceState(Instant.now(), on) { value = Instant.now(); while (on) { delay(20_000); value = Instant.now() } }
    return now
}

/**
 * MemoCat's security console, for its first account only: who gets in,
 * who tries, live. The state at the top (a shield: calm, vigilance, alert),
 * the counts, the doors of the labyrinth, the journal, the banned addresses.
 */
@Composable
fun SecurityScreen(store: SecurityStore, onBack: () -> Unit, onOpenLabyrinth: () -> Unit = {}, onOpenReport: () -> Unit = {}) {
    WatchSecurity(store)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Retour", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Wu.text)
            }
            Text("Sécurité MemoCat", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.weight(1f).semantics { heading() })
            if (store.signedIn) LinkBadge(store.link)
        }
        SecurityBody(store, onOpenLabyrinth, onOpenReport)
    }
}

/** The console without its title: sign in, or the console (also Dash's « MemoCat » tab). */
@Composable
fun SecurityBody(store: SecurityStore, onOpenLabyrinth: () -> Unit = {}, onOpenReport: () -> Unit = {}) {
    if (!store.signedIn) SignIn(store) else Console(store, onOpenLabyrinth, onOpenReport)
}

/** Live (a beating dot), every 10 s, connecting, or not linked. */
@Composable
internal fun LinkBadge(link: SecurityStore.Link) {
    val (text, color) = when (link) {
        SecurityStore.Link.LIVE -> "En direct" to Wu.teal
        SecurityStore.Link.POLLING -> "Toutes les 10 s" to Amber
        SecurityStore.Link.CONNECTING -> "Connexion…" to Wu.text2
        SecurityStore.Link.OFF -> "Hors ligne" to Wu.muted
    }
    val beat by rememberInfiniteTransition(label = "beat").animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "dot")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color.copy(alpha = if (link == SecurityStore.Link.LIVE) beat else 0.9f)))
        Text(text, color = color, fontFamily = Fonts.body, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
    }
}

// ------------------------------------------------------------------ signing in

@Composable
private fun SignIn(store: SecurityStore) {
    // Kept by « Retenir mon mot de passe MemoCat »: filled in, still editable, nothing sent by itself.
    val saved = remember { store.savedLogin() }
    var user by rememberSaveable { mutableStateOf(saved?.first ?: store.username.orEmpty()) }
    var password by remember { mutableStateOf(saved?.second.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val go = {
        if (!busy && user.isNotBlank() && password.isNotEmpty()) {
            busy = true
            scope.launch {
                if (store.signIn(user, password)) password = ""
                busy = false
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(20.dp)) {
        Shield("calm", Modifier.size(72.dp).align(Alignment.CenterHorizontally))
        Text(
            "Connecte-toi avec le compte MemoCat qui a la console.",
            color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp, modifier = Modifier.padding(top = 16.dp, bottom = 12.dp),
        )
        val colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Wu.teal, unfocusedBorderColor = Wu.muted, focusedTextColor = Wu.text, unfocusedTextColor = Wu.text,
            focusedLabelColor = Wu.teal, unfocusedLabelColor = Wu.text2, cursorColor = Wu.teal,
        )
        OutlinedTextField(
            user, { user = it }, label = { Text("Nom d'utilisateur") }, singleLine = true, colors = colors,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            password, { password = it }, label = { Text("Mot de passe") }, singleLine = true, colors = colors,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { go() }),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        store.problem?.let { Text(it, color = Wu.danger, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
        // This phone not trusted yet: one yes from a trusted device, once, and it stays trusted.
        store.awaitingYes?.let { a ->
            Text(
                "Premier passage de ce téléphone : en attente d'un oui" + (a.approver?.let { " de ${app.wuos.security.shownName(it)}" } ?: " (MemoCat, sur un appareil de confiance)") +
                    (a.code?.let { ". Numéro à vérifier : $it" } ?: "") + ". Une fois accordé, il ne sera plus demandé.",
                color = Amber, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp),
            )
        }
        Box(
            Modifier.padding(top = 16.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp))
                .background(if (busy) Wu.elev2 else Wu.teal)
                .clickable(enabled = !busy, role = Role.Button, onClickLabel = "Se connecter") { go() },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (busy) { PawSpinner(18.dp, Wu.teal); Spacer(Modifier.width(8.dp)) }
                Text(if (busy) "Connexion…" else "Se connecter", color = if (busy) Wu.text2 else Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
        Text(
            if (store.rememberLogin) "Le mot de passe est retenu sur ce téléphone, chiffré (Réglages › MemoCat). La connexion dure 24 h."
            else "Le mot de passe n'est pas gardé sur le téléphone. La connexion dure 24 h, puis il faut le retaper.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp),
        )
    }
}

// ------------------------------------------------------------------ the console

@Composable
private fun Console(store: SecurityStore, onOpenLabyrinth: () -> Unit = {}, onOpenReport: () -> Unit = {}) {
    val now = rememberNow()
    val zone = remember { ZoneId.systemDefault() }
    var confirm by remember { mutableStateOf<Ban?>(null) }
    var showOld by rememberSaveable { mutableStateOf(false) }
    var showSuccesses by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val overview = store.overview

    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        store.problem?.let { p ->
            item { Banner(p) }
        }
        items(store.waiting, key = { "entry-" + it.id }) { EntryRequestCard(store, it, now) }
        item { Hero(store, now, zone) }
        if (overview != null) {
            item { Counts(overview) { showSuccesses = true } }
            item { Heading("Le labyrinthe") }
            item { SecurityMaze(overview, store, now) }
            item { OpenLabyrinth(onOpenLabyrinth) }
            item { OpenReport(onOpenReport) }
            item { WhatHappens(store.events, store.stuck, zone) }
            store.stops?.let { st -> item { WhereTheyStop(st, store.stopsPeriod) { store.showStops(it) } } }
            item { Heading("Les portes") }
            itemsIndexed(overview.gates, key = { _, g -> "gate-" + g.id }) { i, g -> GateRow(i + 1, g) }
        }
        item { Heading("Journal") }
        item { Filters(store.severity) { store.filter(it) } }
        if (store.events.isEmpty()) item { if (overview == null) PawWait() else Quiet("Rien dans le journal") }
        items(store.events, key = { "e-" + it.id }) { EventRow(it, now, zone, it.id == store.fresh) }
        if (store.nextBefore != null) item {
            TextButton(onClick = { store.loadMore() }, modifier = Modifier.fillMaxWidth()) {
                Text(if (store.loadingMore) "Chargement…" else "Plus ancien", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
            }
        }
        val active = store.bans.filter { it.active }
        val over = store.bans.filter { !it.active }
        item { Heading("Adresses bannies" + if (active.isEmpty()) "" else " · ${active.size}") }
        if (active.isEmpty()) item { Quiet("Aucune adresse bannie en ce moment") }
        items(active, key = { "b-" + it.ip }) { BanRow(it, zone) { confirm = it } }
        if (over.isNotEmpty()) item {
            TextButton(onClick = { showOld = !showOld }) {
                Text((if (showOld) "Cacher" else "Voir") + " les bannissements terminés (${over.size})", color = Wu.text2, fontFamily = Fonts.body)
            }
        }
        if (showOld) items(over, key = { "o-" + it.ip }) { BanRow(it, zone, null) }
        item { DbIpCredit(Modifier.padding(top = 18.dp)) }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Connecté : ${app.wuos.security.shownName(store.username.orEmpty())}", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { store.signOut() }) { Text("Se déconnecter", color = Wu.text2, fontFamily = Fonts.body) }
            }
        }
    }

    confirm?.let { ban ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = Wu.elev1,
            title = { Text("Lever le bannissement ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = { Text("${ban.ip} pourra de nouveau essayer de se connecter à MemoCat.", color = Wu.text2, fontFamily = Fonts.body) },
            confirmButton = {
                TextButton(onClick = { confirm = null; scope.launch { store.unban(ban.ip) } }) { Text("Lever", color = Wu.danger, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Annuler", color = Wu.text2) } },
        )
    }

    if (showSuccesses) SuccessesDialog(store.events, now, zone) { showSuccesses = false }
}

/** « Connexions réussies » : who got in (you or a trusted device), from where, flagging an unusual place. */
@Composable
private fun SuccessesDialog(events: List<Event>, now: Instant, zone: ZoneId, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Wu.elev1,
        title = { Text("Connexions réussies", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { SuccessesList(events, now, zone) },
        confirmButton = { TextButton(onClick = onClose) { Text("Fermer", color = Wu.teal, fontWeight = FontWeight.Bold) } },
    )
}

/** The list inside [SuccessesDialog] (its own composable so it can be shown and shot on its own). */
@Composable
fun SuccessesList(events: List<Event>, now: Instant, zone: ZoneId) {
    val list = events.filter { it.kind == "LOGIN_OK" }
    if (list.isEmpty()) {
        Text("Aucune connexion réussie récente.", color = Wu.text2, fontFamily = Fonts.body)
        return
    }
    Column {
        Text("Qui est entré, et d'où. Une réussite, c'est toujours toi (ou un appareil de confiance).", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
        LazyColumn {
            itemsIndexed(list, key = { _, e -> "ok-" + e.id }) { i, e ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Wu.line))
                Column(Modifier.padding(vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("💚 " + app.wuos.security.shownName(e.account ?: e.username ?: "?"), color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text(Feed.ago(e.at, now, zone), color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
                    }
                    e.device?.let { Text(it, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp) }
                    val place = listOfNotNull(e.ip, e.location?.takeIf { it.isNotBlank() }?.let { "📍 $it" }).joinToString(" · ")
                    if (place.isNotBlank()) Text(place, color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
                    if (e.unusual) Text(
                        "⚠️ Lieu inhabituel — c'était bien toi ?", color = Amber, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(50)).background(Amber.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
        DbIpCredit(Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Banner(text: String) {
    Text(
        text, color = Wu.danger, fontFamily = Fonts.body, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp)).background(Wu.danger.copy(alpha = 0.12f)).padding(12.dp),
    )
}

@Composable
private fun Quiet(text: String) {
    Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
}

/**
 * The DB-IP attribution (its data is under CC BY): required wherever a
 * location is shown. A tap opens db-ip.com.
 */
@Composable
fun DbIpCredit(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Text(
        "IP Geolocation by DB-IP", color = Wu.muted, fontFamily = Fonts.body, fontSize = 11.sp,
        modifier = modifier.clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClickLabel = "Ouvrir db-ip.com") { Installed.openUrl(context, "https://db-ip.com") }
            .padding(vertical = 4.dp),
    )
}

/**
 * The big shield, the state's name and its sentence, the last event. In
 * alert, a touch opens the answer: « C'était moi », « Ce n'était pas moi »
 * (what to do then), « Ignorer »; each puts the alert away on this phone.
 */
@Composable
private fun Hero(store: SecurityStore, now: Instant, zone: ZoneId) {
    val o = store.overview
    val color by animateColorAsState(stateColor(o?.state), label = "state")
    val alert = o?.state == "alert"
    var open by remember(o?.summary) { mutableStateOf(false) }
    var advice by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(color.copy(alpha = 0.22f), Wu.surface)))
            .border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(22.dp))
            .clickable(enabled = alert, role = Role.Button) { open = !open }
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Shield(o?.state ?: "calm", Modifier.size(76.dp))
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Text(if (o == null) "…" else Feed.stateName(o.state), color = color, fontFamily = Fonts.body, fontWeight = FontWeight.Black, fontSize = 28.sp)
                if (o != null && o.summary.isNotBlank()) Text(o.summary, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 20.sp)
                o?.lastEventAt?.let { Text("Dernier événement " + Feed.ago(it, now, zone), color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
                if (alert && !open) Text("Touche pour répondre", color = color, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
        if (alert && open) {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DecideButton("C'était moi", SuccessGreen, Modifier.weight(1f), enabled = true) { store.putAlertAway() }
                DecideButton("Pas moi", Wu.danger, Modifier.weight(1f), enabled = true) { advice = true }
            }
            Text(
                "Ignorer", color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) { store.putAlertAway() }.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
    if (advice) AlertDialog(
        onDismissRequest = { advice = false },
        containerColor = Wu.elev1,
        title = { Text("Ce n'était pas toi", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                "Quelqu'un connaît sans doute le mot de passe de ce compte. Dans MemoCat, change-le tout de suite, " +
                    "puis « Déconnecter tous les appareils » : l'appareil en trop sera dehors.",
                color = Wu.text2, fontFamily = Fonts.body,
            )
        },
        confirmButton = { TextButton(onClick = { advice = false; store.putAlertAway() }) { Text("Compris", color = Wu.teal, fontWeight = FontWeight.Bold) } },
    )
}

/** A shield in the state's colour; in alert, a halo beats around it. */
@Composable
fun Shield(state: String, modifier: Modifier) {
    val color = stateColor(state)
    val beat by rememberInfiniteTransition(label = "halo").animateFloat(0f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Restart), label = "halo")
    val bg = Wu.bg
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (state == "alert") {
            val r = w * (0.45f + 0.25f * beat)
            drawCircle(color.copy(alpha = 0.35f * (1 - beat)), r, center)
        }
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent), center, w * 0.6f), w * 0.6f, center)
        val shield = shieldPath(w * 0.18f, h * 0.12f, w * 0.64f, h * 0.76f)
        drawPath(shield, Brush.verticalGradient(listOf(color, color.copy(alpha = 0.65f)), 0f, h))
        drawPath(shield, Color.White.copy(alpha = 0.35f), style = Stroke(1.dp.toPx()))
        // Inside: a tick when calm, an exclamation mark otherwise.
        val stroke = Stroke(w * 0.07f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        if (state == "calm") {
            drawPath(Path().apply { moveTo(w * 0.36f, h * 0.48f); lineTo(w * 0.47f, h * 0.6f); lineTo(w * 0.66f, h * 0.38f) }, bg, style = stroke)
        } else {
            drawLine(bg, Offset(w / 2, h * 0.32f), Offset(w / 2, h * 0.52f), w * 0.08f, androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(bg, w * 0.05f, Offset(w / 2, h * 0.66f))
        }
    }
}

private fun DrawScope.shieldPath(x: Float, y: Float, w: Float, h: Float) = Path().apply {
    moveTo(x + w / 2, y)
    cubicTo(x + w * 0.7f, y + h * 0.08f, x + w * 0.85f, y + h * 0.1f, x + w, y + h * 0.1f)
    cubicTo(x + w, y + h * 0.55f, x + w * 0.8f, y + h * 0.85f, x + w / 2, y + h)
    cubicTo(x + w * 0.2f, y + h * 0.85f, x, y + h * 0.55f, x, y + h * 0.1f)
    cubicTo(x + w * 0.15f, y + h * 0.1f, x + w * 0.3f, y + h * 0.08f, x + w / 2, y)
    close()
}

@Composable
private fun Counts(o: app.wuos.security.Overview, onSuccesses: () -> Unit) {
    Column(Modifier.padding(top = 12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Count("Réussies", o.last24h.success, SuccessGreen, Modifier.weight(1f), onClick = onSuccesses)
            Count("Refusées", o.last24h.refused, Amber, Modifier.weight(1f))
            Count("Bloquées", o.last24h.blocked, Wu.danger, Modifier.weight(1f))
        }
        Text("Ces 24 dernières heures", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, start = 4.dp))
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Count("Repoussés\nen 30 jours", o.repelled30d, Wu.text, Modifier.weight(1f))
            Count("Adresses\nbannies", o.now.bannedIps, Wu.text, Modifier.weight(1f))
            Count("Noms\nverrouillés", o.now.lockedNames, Wu.text, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Count(label: String, value: Int, color: Color, modifier: Modifier, onClick: (() -> Unit)? = null) {
    val box = modifier.clip(RoundedCornerShape(16.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(16.dp))
    val clickable = if (onClick != null) box.clickable(role = Role.Button, onClickLabel = "Voir le détail", onClick = onClick) else box
    Column(clickable.padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value.toString(), color = color, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 26.sp, modifier = Modifier.weight(1f, fill = false))
            if (onClick != null) Text(" ›", color = Wu.text2, fontFamily = Fonts.body, fontSize = 18.sp)
        }
        Text(label, color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GateRow(number: Int, g: Gate) {
    val color = stateColor(g.status)
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(14.dp)).background(Wu.surface).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Its number, as on the drawing above, in its state's colour.
        Box(Modifier.size(20.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Text("$number", color = Wu.bg, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(g.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (g.detail.isNotBlank()) Text(g.detail, color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
            // Under the text, not beside it: a long figure would squeeze the text into a thin column.
            if (g.figure.isNotBlank()) Text(
                g.figure, color = color, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun Filters(selected: String?, onSelect: (String?) -> Unit) {
    Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((key, name) in listOf(null to "Tout", "info" to "Info", "warning" to "Attention", "critical" to "Critique")) {
            val on = key == selected
            val color = if (key == null) Wu.teal else stateColor(key)
            Text(
                name, color = if (on) Wu.bg else color, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) color else color.copy(alpha = 0.12f))
                    .clickable(role = Role.Tab) { onSelect(key) }.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
}

/** One line of the journal: its colour bar, what happened, who typed what, from where. */
@Composable
private fun EventRow(e: Event, now: Instant, zone: ZoneId, fresh: Boolean) {
    val color = stateColor(e.severity)
    val glow by animateColorAsState(if (fresh) color.copy(alpha = 0.18f) else Wu.surface, tween(1200), label = "fresh")
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 6.dp).clip(RoundedCornerShape(14.dp)).background(glow)) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(color))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Feed.kindName(e), color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Feed.ago(e.at, now, zone), color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
            }
            val who = listOfNotNull(
                e.username?.let { "« ${app.wuos.security.shownName(it)} »" },
                e.account?.let { "compte ${app.wuos.security.shownName(it)}" },
                Feed.resultName(e.result),
            ).joinToString(" · ")
            Text(who, color = color, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val from = listOfNotNull(e.ip, e.device, Feed.doorName(e.door)?.let { "porte : $it" }).joinToString(" · ")
            if (from.isNotBlank()) Text(from, color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            e.detail?.let { Text(it, color = Wu.muted, fontFamily = Fonts.mono, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun BanRow(b: Ban, zone: ZoneId, onLift: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(14.dp)).background(Wu.surface)
            .border(1.dp, if (b.active) Wu.danger.copy(alpha = 0.35f) else Wu.line, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(b.ip, color = if (b.active) Wu.text else Wu.text2, fontFamily = Fonts.mono, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (b.reason.isNotBlank()) Text(b.reason, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(
                if (b.active) Feed.until(b, zone) else "terminé",
                if (b.strikes > 1) "${b.strikes}ᵉ bannissement" else null,
                if (b.attempts > 0) "${b.attempts} essai${if (b.attempts > 1) "s" else ""} depuis" else null,
                b.reportedAt?.let { "signalé le " + Feed.ago(it, Instant.now(), zone) },
            ).joinToString(" · ")
            Text(facts, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
        }
        if (onLift != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                "Lever", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Wu.danger.copy(alpha = 0.12f))
                    .clickable(role = Role.Button, onClickLabel = "Lever le bannissement de ${b.ip}", onClick = onLift).padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/** The home widget: the shield, the state and its sentence, live; a touch opens the console. */
@Composable
fun SecurityWidget(store: SecurityStore, onOpen: () -> Unit) {
    WatchSecurity(store)
    val now = rememberNow()
    val zone = remember { ZoneId.systemDefault() }
    val o = store.overview
    WuCard(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Shield(o?.state ?: "calm", Modifier.size(46.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                if (!store.signedIn) {
                    Text("Sécurité MemoCat", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("Touche pour te connecter", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (o == null) "Sécurité MemoCat" else Feed.stateName(o.state), color = stateColor(o?.state), fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                        if (store.link == SecurityStore.Link.LIVE) Box(Modifier.size(7.dp).clip(CircleShape).background(Wu.teal))
                    }
                    val last = store.events.firstOrNull()
                    Text(
                        o?.summary?.takeIf { it.isNotBlank() } ?: "…",
                        color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (last != null) Text(
                        Feed.kindName(last) + " · " + Feed.ago(last.at, now, zone),
                        color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp,
        modifier = Modifier.padding(top = 22.dp, bottom = 10.dp).semantics { heading() },
    )
}

/** « Voir le labyrinthe en grand » : opens the dedicated full-screen view. */
@Composable
private fun OpenLabyrinth(onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(14.dp))
            .background(Wu.teal.copy(alpha = 0.12f)).border(1.dp, Wu.teal.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClickLabel = "Ouvrir le labyrinthe en grand", onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("🌀", fontSize = 18.sp)
        Text(
            "Voir le labyrinthe en grand", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.weight(1f).padding(start = 10.dp),
        )
        Text("→", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

/** « Lire le rapport » : opens the dedicated report screen (morning / week). */
@Composable
private fun OpenReport(onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(14.dp))
            .background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClickLabel = "Lire le rapport", onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("📋", fontSize = 18.sp)
        Text(
            "Lire le rapport", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.weight(1f).padding(start = 10.dp),
        )
        Text("→", color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

/**
 * Someone waits to come in, shown big: who, from which device and where,
 * and three buttons: Oui (lets in), Non (refuses, the address banned 7 days),
 * Ignorer (hides it here, nothing decided; it expires by itself).
 */
@Composable
fun EntryRequestCard(store: SecurityStore, r: app.wuos.security.EntryRequest, now: Instant) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val busy = store.deciding == r.id
    // « Non » bans the address 7 days: a second touch confirms (« Sûr ? »), back after 4 s.
    var sure by remember(r.id) { mutableStateOf(false) }
    LaunchedEffect(sure) { if (sure) { delay(4000); sure = false } }
    val left = runCatching { java.time.Duration.between(now, Instant.parse(r.expiresAt)).toMinutes() }.getOrNull()
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Amber.copy(alpha = 0.22f), Wu.surface)))
            .border(2.dp, Amber.copy(alpha = 0.7f), RoundedCornerShape(22.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            (app.wuos.security.shownName(r.account).ifBlank { "Quelqu'un" }) + " veut entrer", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Black, fontSize = 24.sp,
            modifier = Modifier.semantics { heading() },
        )
        if (r.label.isNotBlank()) Text(r.label, color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp)
        Text(
            listOfNotNull(
                if (r.newDevice) "Appareil inconnu" else null,
                r.reason,
                if (r.passwordOk) "bon mot de passe" else null,
            ).joinToString(" · ").ifBlank { "Demande d'entrée" },
            color = Amber, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        )
        Text(
            listOfNotNull(r.location, r.ip).joinToString(" · ") + (left?.let { if (it > 0) " · encore $it min" else " · expire" } ?: ""),
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
        )
        r.check?.let { Text("Son écran montre le nombre $it : vérifie avec elle si tu veux.", color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            fun send(yes: Boolean) = scope.launch {
                if (!store.decide(r.id, yes)) android.widget.Toast.makeText(context, store.problem ?: "Le serveur n'a pas pris la réponse", android.widget.Toast.LENGTH_LONG).show()
            }
            DecideButton("Oui", SuccessGreen, Modifier.weight(1f), enabled = !busy) { send(true) }
            DecideButton(if (sure) "Sûr ?" else "Non", Wu.danger, Modifier.weight(1f), enabled = !busy) { if (sure) { sure = false; send(false) } else sure = true }
        }
        Text(
            "Ignorer", color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, enabled = !busy) { store.ignore(r.id) }.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun DecideButton(text: String, color: Color, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier.height(56.dp).clip(RoundedCornerShape(16.dp)).background(if (enabled) color else color.copy(alpha = 0.4f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (enabled) text else "…", color = Color.Black, fontFamily = Fonts.body, fontWeight = FontWeight.Black, fontSize = 20.sp)
    }
}
