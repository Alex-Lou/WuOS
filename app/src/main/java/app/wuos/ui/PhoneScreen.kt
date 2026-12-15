package app.wuos.ui

import androidx.compose.foundation.layout.heightIn
import android.media.RingtoneManager
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import app.wuos.apps.FoldUp
import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.call.Paw
import app.wuos.call.pawAnswer
import app.wuos.phone.BlockSheet
import app.wuos.phone.CallGroup
import app.wuos.phone.ContactWrite
import app.wuos.phone.Person
import app.wuos.phone.PhoneData
import app.wuos.phone.PhoneStore
import app.wuos.phone.PhoneText
import app.wuos.phone.Numbers
import app.wuos.phone.Sim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Green, the colour of « call » in every theme. */
private val CallGreen = Color(0xFF34C759)

private enum class Tab(val title: String) { FAVORITES("Favoris"), RECENT("Récents"), CONTACTS("Contacts"), PAD("Clavier") }

/** Who to show in the sheet: a contact, or a number alone (unknown). */
private data class Who(val person: Person?, val number: String)

/**
 * WuOS's phone: favourites, recent calls, contacts, keypad. Calls go through
 * Android (its own call screen), on the SIM chosen when there are two.
 */
@Composable
fun PhoneScreen(store: PhoneStore, onBack: () -> Unit, onMessage: (String) -> Unit) {
    WatchPhone(store)
    val context = LocalContext.current
    var granted by remember { mutableStateOf(PhoneData.hasAll(context, PhoneData.CALLS)) }
    var tab by rememberSaveable { mutableStateOf(Tab.RECENT) }
    var shown by remember { mutableStateOf<Who?>(null) }
    val ask = remember { SimAsk() }
    // « + Créer le contact » from the keypad: WuOS's editor, with the number.
    var creating by remember { mutableStateOf<String?>(null) }
    creating?.let { n -> ContactEditor(null, n) { creating = null } }
    LaunchedEffect(store.dialing) { if (store.dialing != null) tab = Tab.PAD }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Téléphone", onBack) { PhoneMenu() }
        if (!granted) {
            PermissionCard(
                "Téléphone dans WuOS",
                "Pour afficher tes contacts et tes appels récents, et appeler d'ici, WuOS a besoin de les lire. Tout reste sur le téléphone ; l'appel lui-même passe par l'écran d'appel d'Android.",
                PhoneData.CALLS,
            ) { granted = PhoneData.hasAll(context, PhoneData.CALLS); store.reload() }
            return@Column
        }
        Tabs(tab) { tab = it }
        Box(Modifier.weight(1f)) {
            when (tab) {
                Tab.FAVORITES -> Favorites(store, onOpen = { p -> shown = Who(p, p.numbers.firstOrNull()?.number.orEmpty()) }) { p ->
                    p.numbers.singleOrNull()?.let { store.callWith(ask, it.number) } ?: run { shown = Who(p, p.numbers.firstOrNull()?.number.orEmpty()) }
                }
                Tab.RECENT -> Recents(store, onCall = { store.callWith(ask, it) }) { g ->
                    shown = Who(store.directory[PhoneText.key(g.first.number)], g.first.number)
                }
                Tab.CONTACTS -> Contacts(store) { p -> shown = Who(p, p.numbers.firstOrNull()?.number.orEmpty()) }
                Tab.PAD -> Pad(
                    store,
                    onCall = { n, sim -> if (sim != null) store.call(n, sim) else store.callWith(ask, n) },
                    onCreate = { creating = it },
                    onMessage = onMessage,
                )
            }
        }
    }

    shown?.let { who ->
        ContactSheet(
            who, store.calls, onDismiss = { shown = null },
            onCall = { shown = null; store.callWith(ask, it) },
            onMessage = { shown = null; onMessage(it) },
        )
    }
    SimDialog(ask, store.sims, "Appeler avec")
}

/**
 * ⋮ of the phone: the blocked numbers (WuOS's list when it is the phone app,
 * else Android's), and back to Android's own phone app.
 */
@Composable
private fun PhoneMenu() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var showBlocked by remember { mutableStateOf(false) }
    val ours = remember(open) { open && runCatching { app.wuos.system.Device.defaultDialer(context) == context.packageName }.getOrDefault(false) }
    Box {
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Options") { open = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.MoreVert, contentDescription = "Options", tint = Wu.text) }
        DropdownMenu(open, onDismissRequest = { open = false }, containerColor = Wu.elev1) {
            @Composable
            fun item(text: String, action: () -> Unit) = DropdownMenuItem(
                text = { Text(text, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp) },
                onClick = { open = false; action() },
            )
            item("Numéros bloqués") { scope.launch { openBlockedNumbers(context) { showBlocked = true } } }
            if (ours) item("Revenir à l'app de téléphone d'Android") {
                val opened = app.wuos.system.Device.openDefaultApps(context)
                Toast.makeText(context, (if (opened) "" else "Impossible d'ouvrir les réglages. ") + app.wuos.system.Device.DEFAULT_PHONE_PATH, Toast.LENGTH_LONG).show()
            }
        }
    }
    if (showBlocked) BlockedNumbersDialog { showBlocked = false }
}

/**
 * WuOS's Contacts: the searchable A→Z list, with « + » to create a contact
 * (WuOS's own editor), a tap to open a person (call / message / modifier).
 * Reuses the phone's list and sheet.
 */
@Composable
fun ContactsScreen(store: PhoneStore, onBack: () -> Unit, onMessage: (String) -> Unit) {
    WatchPhone(store)
    val context = LocalContext.current
    var granted by remember { mutableStateOf(PhoneData.hasAll(context, PhoneData.CONTACTS)) }
    var shown by remember { mutableStateOf<Who?>(null) }
    val ask = remember { SimAsk() }
    var creating by remember { mutableStateOf(false) }
    if (creating) ContactEditor(null) { creating = false }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Contacts", onBack) {
            if (granted) Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Nouveau contact") { creating = true },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Add, contentDescription = "Nouveau contact", tint = Wu.teal) }
        }
        if (!granted) {
            PermissionCard(
                "Contacts dans WuOS",
                "Pour afficher et ouvrir tes contacts d'ici, WuOS a besoin de les lire. Tout reste sur le téléphone ; tu crées et modifies tes contacts ici aussi.",
                PhoneData.CONTACTS,
            ) { granted = PhoneData.hasAll(context, PhoneData.CONTACTS); store.reload() }
            return@Column
        }
        Box(Modifier.weight(1f)) {
            Contacts(store) { p -> shown = Who(p, p.numbers.firstOrNull()?.number.orEmpty()) }
        }
    }

    shown?.let { who ->
        ContactSheet(
            who, store.calls, onDismiss = { shown = null },
            onCall = { shown = null; store.callWith(ask, it) },
            onMessage = { shown = null; onMessage(it) },
        )
    }
    SimDialog(ask, store.sims, "Appeler avec")
}

@Composable
private fun Tabs(current: Tab, onSelect: (Tab) -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(Wu.surface).padding(4.dp),
    ) {
        Tab.entries.forEach { t ->
            val on = t == current
            Text(
                t.title, color = if (on) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                textAlign = TextAlign.Center, maxLines = 1,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(t) }.padding(vertical = 9.dp),
            )
        }
    }
}

@Composable
private fun Empty(text: String) {
    Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
}

// ------------------------------------------------------------------ favourites

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Favorites(store: PhoneStore, onOpen: (Person) -> Unit, onCall: (Person) -> Unit) {
    val favorites = store.people.filter { it.starred }
    if (favorites.isEmpty()) {
        if (store.loaded) Empty("Pas encore de favoris. Ce sont les contacts marqués ★ dans Android : ouvre une personne, puis « Modifier dans Contacts ».")
        return
    }
    LazyVerticalGrid(GridCells.Fixed(3), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        items(favorites, key = { it.id }) { p ->
            Column(
                Modifier.clip(RoundedCornerShape(18.dp)).combinedClickable(onClick = { onCall(p) }, onLongClick = { onOpen(p) }, onClickLabel = "Appeler ${p.name}")
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Avatar(p.name, p.photo, 76.dp)
                Text(p.name.substringBefore(' '), color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

// ------------------------------------------------------------------ recent calls

@Composable
private fun Recents(store: PhoneStore, onCall: (String) -> Unit, onInfo: (CallGroup) -> Unit) {
    if (store.calls.isEmpty()) {
        if (store.loaded) Empty("Aucun appel pour l'instant")
        return
    }
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember(store.calls, store.directory, query) {
        store.calls.filter { g ->
            val c = g.first
            PhoneText.matches(store.directory[PhoneText.key(c.number)]?.name ?: c.name.orEmpty(), listOf(c.number), query)
        }
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        item(key = "search") { SearchField(query, { query = it }, "Chercher un nom ou un numéro", Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) }
        if (found.isEmpty()) item(key = "none") { Empty("Aucun appel avec « ${query.trim()} »") }
        items(found, key = { it.first.id }) { g ->
            val c = g.first
            val person = store.directory[PhoneText.key(c.number)]
            val name = person?.name ?: c.name ?: c.number.ifBlank { "Numéro masqué" }
            val kind = PhoneText.kind(c.type)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled = c.number.isNotBlank(), onClickLabel = "Rappeler $name") { onCall(c.number) }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(name, person?.photo)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        name + if (g.count > 1) "  (${g.count})" else "",
                        color = if (kind == PhoneText.Kind.MISSED) Wu.danger else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val bits = listOfNotNull(arrowOf(kind), PhoneText.duration(c.duration).ifBlank { null })
                        Text(bits.joinToString(" · "), color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1)
                        simShort(store.sims, c.account)?.let { Spacer(Modifier.width(6.dp)); SimChip(it) }
                    }
                }
                Text(PhoneText.day(c.at), color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Détails de $name") { onInfo(g) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = Wu.teal, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

private fun arrowOf(kind: PhoneText.Kind) = when (kind) { PhoneText.Kind.OUT -> "↗ Sortant"; PhoneText.Kind.IN -> "↙ Entrant"; PhoneText.Kind.MISSED -> "↙ Manqué" }

// ------------------------------------------------------------------ contacts

@Composable
private fun Contacts(store: PhoneStore, onOpen: (Person) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember(store.people, query) { PhoneText.search(store.people, query) }
    Column {
        SearchField(query, { query = it }, "Chercher un nom ou un numéro", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        if (found.isEmpty() && store.loaded) Empty(if (query.isBlank()) "Aucun contact" else "Personne ne s'appelle comme ça")
        LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            var letter = ""
            for (p in found) {
                val first = PhoneText.fold(p.name).firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() }?.toString() ?: "#"
                if (first != letter && query.isBlank()) {
                    letter = first
                    item(key = "letter-$first") { MonoLabel(first, Modifier.padding(start = 10.dp, top = 14.dp, bottom = 4.dp)) }
                }
                item(key = p.id) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Ouvrir ${p.name}") { onOpen(p) }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(p.name, p.photo, 40.dp)
                        Text(p.name, color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 12.dp))
                        if (p.starred) Text("★", color = Wu.teal, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ keypad

private val keys = listOf("1" to "", "2" to "ABC", "3" to "DEF", "4" to "GHI", "5" to "JKL", "6" to "MNO", "7" to "PQRS", "8" to "TUV", "9" to "WXYZ", "*" to "", "0" to "+", "#" to "")

/** The dark ink on a green call button. */
private val CallIcon = Color(0xFF0E2A22)

/**
 * The keypad: the number in pairs (⌫ beside it), its country and kind of line
 * (a warning for the telemarketing ranges), the contacts it matches, « + Créer
 * le contact » and « Message ». With two SIMs, one call button per SIM.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Pad(store: PhoneStore, onCall: (String, Sim?) -> Unit, onCreate: (String) -> Unit, onMessage: (String) -> Unit) {
    var number by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(store.dialing) { store.dialing?.let { number = it; store.dialing = null } }
    val digits = number.filter(Char::isDigit)
    val matches = remember(store.people, digits) {
        if (digits.length < 3) emptyList() else store.people.filter { p -> p.numbers.any { it.number.filter(Char::isDigit).contains(digits) } }.take(3)
    }
    val info = remember(number) { Numbers.read(number) }
    val sims = store.sims
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        // The number, ⌫ right beside it (long press: all of it).
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(48.dp))
            val shown = Numbers.format(number)
            Text(
                shown.ifEmpty { " " }, color = Wu.text, fontFamily = Fonts.digits, fontSize = if (shown.length > 14) 26.sp else 34.sp,
                maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
            )
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .combinedClickable(enabled = number.isNotEmpty(), onClick = { number = number.dropLast(1) }, onLongClick = { number = "" }, onClickLabel = "Effacer"),
                contentAlignment = Alignment.Center,
            ) { if (number.isNotEmpty()) Text("⌫", color = Wu.text2, fontSize = 24.sp) }
        }
        // What the number says: country, kind of line; the telemarketing ranges in red. Always the same height (nothing jumps).
        Row(Modifier.height(28.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            val country = info.country
            if (country != null) {
                Text(
                    country.flag + "  " + country.name + (info.kind?.let { " · $it" } ?: ""),
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (info.telemarketing) Text(
                    "Démarchage", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 11.sp,
                    modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(Wu.danger.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        // The contacts it matches (a tap takes their number).
        Column(Modifier.height(90.dp).padding(horizontal = 24.dp)) {
            matches.forEach { p ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable { number = p.numbers.first { it.number.filter(Char::isDigit).contains(digits) }.number.filter { it.isDigit() || it == '+' } }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(p.name, p.photo, 22.dp)
                    Text(p.name, color = Wu.teal, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp), maxLines = 1)
                }
            }
        }
        // A number typed and nobody has it: save it, or write to it.
        Row(Modifier.height(44.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (digits.length >= 3) {
                if (matches.isEmpty()) PadAction("+  Créer le contact") { onCreate(number) }
                PadAction("Message") { onMessage(number) }
            }
        }
        keys.chunked(3).forEach { row ->
            Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                row.forEach { (digit, letters) ->
                    Column(
                        Modifier.size(74.dp).clip(CircleShape)
                            .background(Brush.verticalGradient(listOf(lerp(Wu.surface, Wu.text, 0.05f), Wu.surface)))
                            .border(1.dp, Wu.line, CircleShape)
                            .combinedClickable(
                                onClick = { if (number.length < 25) number += digit },
                                onLongClick = { if (digit == "0") number += "+" else if (number.length < 25) number += digit },
                                onClickLabel = digit,
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text(digit, color = Wu.text, fontFamily = Fonts.digits, fontSize = 29.sp)
                        if (letters.isNotEmpty()) Text(letters, color = Wu.text2, fontFamily = Fonts.body, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                    }
                }
            }
        }
        val ready = number.isNotBlank()
        if (sims.size >= 2) {
            // Two SIMs: one paw each, SIM 1 on the left, SIM 2 on the right, its chip below.
            Row(Modifier.padding(top = 8.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                sims.take(2).forEach { sim ->
                    val label = sim.label.substringBefore(" ·")
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Paw("Appeler avec ${sim.label}", pawAnswer, hangUp = false, pulse = ready, size = 88.dp, enabled = ready, showLabel = false, sim = label) { onCall(number, sim) }
                        SimChip(label)
                    }
                }
            }
        } else {
            Box(Modifier.padding(top = 8.dp, bottom = 16.dp)) {
                Paw("Appeler", pawAnswer, hangUp = false, pulse = ready, size = 88.dp, enabled = ready, showLabel = false) { onCall(number, null) }
            }
        }
    }
}

@Composable
private fun PadAction(text: String, onClick: () -> Unit) {
    Text(
        text, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Wu.teal.copy(alpha = 0.12f)).border(1.dp, Wu.teal.copy(alpha = 0.25f), RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** SIM 1 blue, SIM 2 amber: the same colour in the lists and on the call buttons. */
internal fun simColor(label: String): Color = if (label.startsWith("SIM 2")) Color(0xFFF6B566) else Color(0xFF9FB4FF)

/** A small pill « SIM 1 » / « SIM 2 », in the SIM's colour ([onGreen]: on the call button, dark). */
@Composable
internal fun SimChip(label: String, onGreen: Boolean = false) {
    val c = if (onGreen) CallIcon else simColor(label)
    Text(
        label, color = c, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (onGreen) simColor(label) else c.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

// ------------------------------------------------------------------ a contact, or a number

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContactSheet(who: Who, calls: List<CallGroup>, onDismiss: () -> Unit, onCall: (String) -> Unit, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val p = who.person
    val name = p?.name ?: who.number
    var photo by remember(p) { mutableStateOf(p?.photo) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Wu.elev1, contentColor = Wu.text) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(name, photo, 88.dp)
            Text(name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp, bottom = 14.dp))
            val numbers = p?.numbers?.takeIf { it.isNotEmpty() } ?: listOf(app.wuos.phone.Number(who.number))
            numbers.forEach { n ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(16.dp))
                        .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        if (n.label.isNotBlank()) Text(n.label, color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
                        Text(n.number, color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp)
                    }
                    RoundAction(WuIcons.mail, Wu.teal, "Message à ${n.number}") { onMessage(n.number) }
                    RoundAction(null, CallGreen, "Appeler ${n.number}") { onCall(n.number) }
                }
            }
            val history = remember(calls, numbers) { PhoneText.callsWith(calls, numbers.map { it.number }) }
            if (history.isNotEmpty()) {
                MonoLabel("Appels récents", Modifier.fillMaxWidth().padding(start = 4.dp, top = 14.dp, bottom = 4.dp))
                history.forEach { g ->
                    val kind = PhoneText.kind(g.first.type)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        val bits = listOfNotNull(arrowOf(kind) + if (g.count > 1) " (${g.count})" else "", PhoneText.duration(g.first.duration).ifBlank { null })
                        Text(bits.joinToString(" · "), color = if (kind == PhoneText.Kind.MISSED) Wu.danger else Wu.text, fontFamily = Fonts.body, fontSize = 14.sp,
                            modifier = Modifier.weight(1f))
                        Text(PhoneText.day(g.first.at), color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            ContactActions(who, numbers.first().number, onPhoto = { photo = it }, onDeleted = onDismiss)
        }
    }
}

/**
 * What can be done with a contact from its sheet: change it (WuOS's
 * editor), its photo, its ringtone, block it, delete it. Writing in the
 * contacts asks Android's permission the first time.
 */
@Composable
private fun ContactActions(who: Who, number: String, onPhoto: (String) -> Unit, onDeleted: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = who.person
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    // Write in the contacts: the permission first, if not given yet.
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val then = afterPermission
        afterPermission = null
        if (ok) then?.invoke() else say("Sans l'autorisation, WuOS ne peut pas modifier les contacts")
    }
    fun withWrite(action: () -> Unit) {
        if (PhoneData.has(context, ContactWrite.PERMISSION)) action()
        else { afterPermission = action; permission.launch(ContactWrite.PERMISSION) }
    }

    var ringtone by remember(p) { mutableStateOf<String?>(null) }
    var current by remember(p) { mutableStateOf<Uri?>(null) }
    LaunchedEffect(p) {
        if (p != null) {
            val uri = withContext(Dispatchers.IO) { ContactWrite.ringtone(context, p.id) }
            current = uri
            ringtone = withContext(Dispatchers.IO) { ContactWrite.ringtoneName(context, uri) }
        }
    }
    // The photo: chosen in Fold-Up (Android's picker only without it).
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val image = FoldUp.picked(result)
        if (image != null && p != null) scope.launch {
            if (withContext(Dispatchers.IO) { ContactWrite.setPhoto(context, p.id, image) }) {
                forgetPictures()
                onPhoto(ContactWrite.photoUri(p.id))
            } else say("Android n'a pas accepté cette photo")
        }
    }
    // The ringtone: WuOS's own list (each one heard when touched).
    var choosingRingtone by remember { mutableStateOf(false) }
    fun setRingtone(uri: Uri?) {
        if (p != null) scope.launch {
            if (withContext(Dispatchers.IO) { ContactWrite.setRingtone(context, p.id, uri) }) {
                current = uri
                ringtone = withContext(Dispatchers.IO) { ContactWrite.ringtoneName(context, uri) }
            } else say("Android n'a pas accepté cette sonnerie")
        }
    }
    if (choosingRingtone && p != null) RingtoneDialog("Sonnerie de ${p.name}", current, onDismiss = { choosingRingtone = false }) {
        choosingRingtone = false
        setRingtone(it)
    }
    var deleting by remember { mutableStateOf(false) }
    // WuOS's editor: this contact (Modifier) or a new one with this number (Ajouter aux contacts).
    var editing by remember { mutableStateOf<Long?>(null) }
    var adding by remember { mutableStateOf(false) }
    if (editing != null || adding) ContactEditor(editing, if (adding) who.number else null) { saved ->
        editing = null
        adding = false
        if (saved) onDeleted() // the sheet closes; the list shows the new name
    }

    // Blocked or not, as Android says (not known when WuOS is not the phone app: its list is opened).
    var blockState by rememberBlockState(number)
    var blocking by remember { mutableStateOf(false) }
    fun block() {
        val before = blockState ?: return
        if (blocking) return
        blocking = true
        scope.launch {
            blockState = toggleBlockAndSay(context, number, before)
            blocking = false
        }
    }
    val blockLabel = BlockSheet.label(if (blocking) null else blockState)

    if (p != null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton("Modifier", Modifier.weight(1f), quiet = true) { editing = p.id }
            WideButton("Photo", Modifier.weight(1f), quiet = true) {
                withWrite { pickPhoto.launch(FoldUp.pick(context, "image/*")) }
            }
        }
        Spacer(Modifier.height(8.dp))
        WideButton("Sonnerie · " + (ringtone ?: "…"), quiet = true) {
            withWrite { choosingRingtone = true }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton(blockLabel, Modifier.weight(1f), quiet = true) { block() }
            WideButton("Supprimer", Modifier.weight(1f), quiet = true) { deleting = true }
        }
    } else if (who.number.isNotBlank()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton("Ajouter aux contacts", Modifier.weight(1f), quiet = true) { adding = true }
            WideButton(blockLabel, Modifier.weight(1f), quiet = true) { block() }
        }
    }

    if (deleting && p != null) AlertDialog(
        onDismissRequest = { deleting = false },
        containerColor = Wu.elev1,
        title = { Text("Supprimer ${p.name} ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Text("Le contact est effacé du téléphone, et aussi du compte où il est enregistré (Google…). Ses appels et messages restent.",
                color = Wu.text2, fontFamily = Fonts.body)
        },
        confirmButton = {
            TextButton(onClick = {
                deleting = false
                withWrite {
                    scope.launch {
                        if (withContext(Dispatchers.IO) { ContactWrite.delete(context, p.id) }) onDeleted()
                        else say("Android n'a pas supprimé ce contact")
                    }
                }
            }) { Text("Supprimer", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = { deleting = false }) { Text("Annuler", color = Wu.text, fontFamily = Fonts.body) }
        },
    )
}

@Composable
private fun RoundAction(icon: WuIcon?, color: Color, label: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(start = 6.dp).size(44.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)).clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (icon == null) Icon(Icons.Filled.Call, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        else WuIconImage(icon, 22.dp, color, color.copy(alpha = 0.20f))
    }
}

/**
 * WuOS's list of the phone's ringtones: touching one plays it (once more stops
 * it), « Choisir » keeps it. [current]: the one now (null: the phone's own).
 */
@Composable
private fun RingtoneDialog(title: String, current: Uri?, onDismiss: () -> Unit, onChoose: (Uri?) -> Unit) {
    val context = LocalContext.current
    val tones by produceState<List<Pair<String, Uri>>?>(null) { value = withContext(Dispatchers.IO) { ContactWrite.ringtones(context) } }
    var chosen by remember { mutableStateOf(current) }
    var playing by remember { mutableStateOf<android.media.Ringtone?>(null) }
    fun stop() { playing?.stop(); playing = null }
    fun hear(uri: Uri?) {
        stop()
        val tone = runCatching { RingtoneManager.getRingtone(context, uri ?: android.provider.Settings.System.DEFAULT_RINGTONE_URI) }.getOrNull()
        tone?.play()
        playing = tone
    }
    DisposableEffect(Unit) { onDispose { stop() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev1,
        title = { Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            val list = tones
            if (list == null) Text("…", color = Wu.text2, fontFamily = Fonts.body)
            else LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item { ToneRow("Celle du téléphone", chosen == null) { chosen = null; hear(null) } }
                items(list, key = { it.second.toString() }) { (name, uri) ->
                    ToneRow(name, chosen == uri) { chosen = uri; hear(uri) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { stop(); onChoose(chosen) }) { Text("Choisir", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { stop(); onDismiss() }) { Text("Annuler", color = Wu.text, fontFamily = Fonts.body) } },
    )
}

@Composable
private fun ToneRow(name: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton, onClick = onClick).padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp).clip(CircleShape).background(if (on) Wu.teal else Wu.elev2))
        Text(name, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp))
    }
}
