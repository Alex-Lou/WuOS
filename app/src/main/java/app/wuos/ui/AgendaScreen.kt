package app.wuos.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.home.AgendaMonth
import app.wuos.home.Upcoming
import app.wuos.phone.PhoneText
import app.wuos.system.Agenda
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the form saves: the event's fields and its reminder (minutes before; null: none). */
private data class EventInput(val calendar: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean, val place: String, val reminder: Int?)

/** The form open: a new event on [day], or [details] of the one touched ([shown]: the occurrence touched). */
private data class Editing(val day: LocalDate, val details: Agenda.Details? = null, val shown: Upcoming.Event? = null)

private const val PREFS = "agenda"
private const val KEY_MONTH = "month"

/**
 * WuOS's Agenda: the month (a dot per event under each day, the day touched
 * below) or the list of the next 60 days. An event touched opens the form,
 * filled in, with its reminder; new ones go by default to « WuOS », a calendar
 * on the phone only (no account). Reminders are shown by WuOS (AgendaAlerts).
 */
@Composable
fun AgendaScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var granted by remember { mutableStateOf(Agenda.canWrite(context)) }
    var monthView by remember { mutableStateOf(runCatching { prefs.getBoolean(KEY_MONTH, true) }.getOrDefault(true)) }
    var month by remember { mutableStateOf(YearMonth.now(zone)) }
    var picked by remember { mutableStateOf(LocalDate.now(zone)) }
    var events by remember { mutableStateOf<List<Upcoming.Event>>(emptyList()) }
    var calendars by remember { mutableStateOf<List<Agenda.Calendar>>(emptyList()) }
    var version by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Editing?>(null) }
    var deleting by remember { mutableStateOf<Agenda.Details?>(null) }
    LaunchedEffect(granted, version, monthView, month) {
        if (!granted) return@LaunchedEffect
        val (e, c) = withContext(Dispatchers.IO) {
            val list = if (monthView) {
                val cells = AgendaMonth.cells(month)
                // A day around: all-day events (midnight UTC) and evenings across midnight.
                Agenda.between(context, cells.first().minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                    cells.last().plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli(), max = 600)
            } else Agenda.read(context, 60)
            list to Agenda.calendars(context)
        }
        events = e; calendars = c
    }
    fun open(e: Upcoming.Event) = scope.launch {
        val d = withContext(Dispatchers.IO) { Agenda.details(context, e.id) }
        if (d == null) { android.widget.Toast.makeText(context, "Cet évènement n'existe plus", android.widget.Toast.LENGTH_SHORT).show(); version++ }
        else editing = Editing(Upcoming.dayOf(e, zone), d, e)
    }
    fun showMonth(on: Boolean) { monthView = on; runCatching { prefs.edit().putBoolean(KEY_MONTH, on).apply() } }

    editing?.let { ed ->
        val d = ed.details
        if (d != null && !d.writable) ReadOnly(d, ed.shown, zone) { editing = null }
        else EventForm(calendars, ed, zone, onDismiss = { editing = null }, onDelete = d?.let { { editing = null; deleting = it } }) { input ->
            editing = null
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    if (d == null) Agenda.create(context, input.calendar, input.title, input.begin, input.end, input.allDay, input.place)
                        ?.also { id -> if (input.reminder != null) Agenda.setReminder(context, id, input.reminder) } != null
                    else Agenda.update(context, d, input.title, input.begin, input.end, input.allDay, input.place)
                        .also { if (it && input.reminder != d.reminder) Agenda.setReminder(context, d.id, input.reminder) }
                }
                if (!ok) android.widget.Toast.makeText(context, "Android n'a pas gardé cet évènement", android.widget.Toast.LENGTH_LONG).show()
                version++
            }
        }
    }
    deleting?.let { d ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Wu.elev2,
            title = { Text(d.title.ifBlank { "(sans titre)" }, color = Wu.text, fontFamily = Fonts.body) },
            text = { Text(if (d.repeats) "Le supprimer ? Il se répète : toutes ses dates partent." else "Le supprimer ?", color = Wu.text2, fontFamily = Fonts.body) },
            confirmButton = {
                TextButton({
                    deleting = null
                    scope.launch { withContext(Dispatchers.IO) { Agenda.delete(context, d.id) }; version++ }
                }) { Text("Supprimer", color = Wu.danger) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text("Garder", color = Wu.text2) } },
        )
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Agenda", onBack) {
            if (granted) Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Nouvel évènement") { editing = Editing(if (monthView) picked else LocalDate.now(zone)) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Add, contentDescription = "Nouvel évènement", tint = Wu.teal) }
        }
        if (!granted) {
            PermissionCard(
                "Agenda dans WuOS",
                "Pour voir et ajouter tes évènements ici, WuOS a besoin de lire et d'écrire l'agenda du téléphone. Ce que tu ajoutes reste sur le téléphone, dans l'agenda « WuOS ».",
                Agenda.BOTH,
            ) { granted = Agenda.canWrite(context) }
            return@Column
        }
        Segments(monthView) { showMonth(it) }
        val today = remember(version) { LocalDate.now(zone) }
        if (monthView) {
            BackHandler(month != YearMonth.from(today)) { month = YearMonth.from(today); picked = today }
            val byDay = remember(events) { AgendaMonth.byDay(events, zone) }
            val dayEvents = byDay[picked].orEmpty()
            LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item(key = "month") {
                    MonthGrid(month, picked, today, byDay,
                        onMonth = { m -> month = m; picked = if (YearMonth.from(today) == m) today else m.atDay(1) },
                        onPick = { day -> picked = day; if (YearMonth.from(day) != month) month = YearMonth.from(day) })
                }
                item(key = "day") {
                    Text(if (picked == today.plusDays(1)) "Demain" else PhoneText.dayTitle(picked, today),
                        color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp))
                }
                if (dayEvents.isEmpty()) item(key = "none") {
                    Text("Rien ce jour-là. Touche + pour ajouter un évènement.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(4.dp))
                }
                items(dayEvents, key = { "${it.id}-${it.begin}" }) { e -> EventRow(e, zone) { open(e) } }
            }
        } else {
            val byDay = remember(events) { events.groupBy { Upcoming.dayOf(it, zone) }.toSortedMap().filterKeys { !it.isBefore(today) } }
            if (byDay.isEmpty()) Text(
                "Rien de prévu ces 60 prochains jours. Touche + pour ajouter un évènement.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.padding(24.dp),
            )
            LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                byDay.forEach { (day, list) ->
                    item(key = "d$day") {
                        Text(
                            if (day == today.plusDays(1)) "Demain" else PhoneText.dayTitle(day, today),
                            color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                            modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                        )
                    }
                    items(list, key = { "${it.id}-${it.begin}" }) { e -> EventRow(e, zone) { open(e) } }
                }
            }
        }
    }
}

/** « Mois » or « Liste ». */
@Composable
private fun Segments(month: Boolean, onMonth: (Boolean) -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.elev1).border(1.dp, Wu.line, RoundedCornerShape(12.dp)).padding(3.dp)) {
        listOf(true to "Mois", false to "Liste").forEach { (m, label) ->
            Text(label, color = if (m == month) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (m == month) Wu.teal else Color.Transparent)
                    .clickable(enabled = m != month) { onMonth(m) }.padding(vertical = 7.dp))
        }
    }
}

/** The month: ‹ title ›, the days in weeks with a dot per event; slid sideways for the next or the previous one. */
@Composable
private fun MonthGrid(month: YearMonth, picked: LocalDate, today: LocalDate, byDay: Map<LocalDate, List<Upcoming.Event>>, onMonth: (YearMonth) -> Unit, onPick: (LocalDate) -> Unit) {
    var slide by remember { mutableStateOf(0f) }
    Column(Modifier.fillMaxWidth().pointerInput(month) {
        detectHorizontalDragGestures(
            onDragStart = { slide = 0f },
            onDragEnd = { if (slide < -80f) onMonth(month.plusMonths(1)) else if (slide > 80f) onMonth(month.minusMonths(1)); slide = 0f },
        ) { _, dx -> slide += dx }
    }) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Wu.text2, fontSize = 24.sp, textAlign = TextAlign.Center,
                modifier = Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Mois précédent") { onMonth(month.minusMonths(1)) }.padding(top = 4.dp))
            Text(AgendaMonth.title(month), color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            Text("›", color = Wu.text2, fontSize = 24.sp, textAlign = TextAlign.Center,
                modifier = Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Mois suivant") { onMonth(month.plusMonths(1)) }.padding(top = 4.dp))
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("L", "M", "M", "J", "V", "S", "D").forEach {
                Text(it, color = Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        AgendaMonth.cells(month).chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                week.forEach { day ->
                    val inMonth = YearMonth.from(day) == month
                    val sel = day == picked
                    val list = byDay[day].orEmpty()
                    Column(
                        Modifier.weight(1f).height(46.dp).padding(1.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (sel) Wu.teal else Color.Transparent)
                            .then(if (day == today && !sel) Modifier.border(1.5.dp, Wu.teal, RoundedCornerShape(12.dp)) else Modifier)
                            .clickable(onClickLabel = day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH))) { onPick(day) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        val weekend = day.dayOfWeek.value >= 6
                        Text(day.dayOfMonth.toString(), fontFamily = Fonts.body, fontSize = 14.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                            color = when { sel -> Wu.onTeal; !inMonth -> Wu.muted.copy(alpha = 0.45f); weekend -> Wu.text2; else -> Wu.text })
                        Row(Modifier.height(8.dp).padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            list.take(3).forEach { e ->
                                Box(Modifier.size(5.dp).clip(CircleShape).background(if (sel) Wu.onTeal else Color(e.color or 0xFF000000.toInt()).copy(alpha = if (inMonth) 1f else 0.4f)))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EventRow(e: Upcoming.Event, zone: ZoneId, onClick: () -> Unit) {
    val hours = DateTimeFormatter.ofPattern("HH:mm", Locale.FRENCH)
    WuCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 4.dp, height = 36.dp).clip(RoundedCornerShape(2.dp)).background(Color(e.color or 0xFF000000.toInt())))
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text((if (e.birthday) "🎂 " else "") + e.title.ifBlank { "(sans titre)" }, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(
                    if (e.allDay) "Toute la journée"
                    else Instant.ofEpochMilli(e.begin).atZone(zone).format(hours) + " – " + Instant.ofEpochMilli(e.end).atZone(zone).format(hours),
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
                )
            }
            if (e.hasAlarm) Icon(Icons.Filled.Notifications, contentDescription = "Rappel", tint = Wu.text2, modifier = Modifier.size(16.dp))
        }
    }
}

/** An event of a calendar WuOS may not change (birthdays, a shared one…): what it is, and Fermer. */
@Composable
private fun ReadOnly(d: Agenda.Details, shown: Upcoming.Event?, zone: ZoneId, onClose: () -> Unit) {
    val begin = shown?.begin ?: d.begin
    val end = shown?.end ?: d.end
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Wu.elev2,
        title = { Text(d.title.ifBlank { "(sans titre)" }, color = Wu.text, fontFamily = Fonts.body) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(AgendaMonth.alertText(begin, end, d.allDay, d.place, zone), color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp)
                Text("Agenda « ${d.calendarName} » : lecture seule, il se modifie là où il a été créé.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(onClose) { Text("Fermer", color = Wu.teal) } },
    )
}

/** A new event, or one touched (filled in): title, day, hours (or all day), place, reminder, calendar. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun EventForm(calendars: List<Agenda.Calendar>, editing: Editing, zone: ZoneId, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (EventInput) -> Unit) {
    val d = editing.details
    // A repeating event shows the date touched; its times stay those of the series.
    val shownBegin = editing.shown?.begin ?: d?.begin
    val shownEnd = editing.shown?.end ?: d?.end
    val locked = d?.repeats == true
    var title by remember { mutableStateOf(d?.title.orEmpty()) }
    var place by remember { mutableStateOf(d?.place.orEmpty()) }
    var allDay by remember { mutableStateOf(d?.allDay ?: false) }
    var day by remember { mutableStateOf(if (d != null && shownBegin != null) Upcoming.dayOf(Upcoming.Event(d.id, "", shownBegin, shownEnd ?: shownBegin, d.allDay, 0), zone) else editing.day) }
    var from by remember {
        mutableStateOf(if (d != null && !d.allDay && shownBegin != null) Instant.ofEpochMilli(shownBegin).atZone(zone).toLocalTime().withSecond(0).withNano(0)
        else LocalTime.now(zone).withMinute(0).withSecond(0).withNano(0).plusHours(1))
    }
    var to by remember {
        mutableStateOf(if (d != null && !d.allDay && shownEnd != null) Instant.ofEpochMilli(shownEnd).atZone(zone).toLocalTime().withSecond(0).withNano(0) else from.plusHours(1))
    }
    var reminder by remember { mutableStateOf(d?.reminder) }
    var calendar by remember { mutableStateOf(d?.let { x -> calendars.firstOrNull { it.id == x.calendar } } ?: calendars.firstOrNull()) }
    var pickingDay by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf<Int?>(null) } // 0: start, 1: end
    val ok = title.isNotBlank() && (d != null || calendar != null) && (locked || allDay || to.isAfter(from))

    if (pickingDay) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickingDay = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickingDay = false
                }) { Text("OK", color = Wu.teal) }
            },
            dismissButton = { TextButton({ pickingDay = false }) { Text("Annuler", color = Wu.text2) } },
        ) { DatePicker(state) }
    }
    pickingTime?.let { which ->
        val t = if (which == 0) from else to
        val state = rememberTimePickerState(t.hour, t.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickingTime = null },
            containerColor = Wu.elev2,
            text = { TimePicker(state) },
            confirmButton = {
                TextButton({
                    val picked = LocalTime.of(state.hour, state.minute)
                    if (which == 0) { val length = java.time.Duration.between(from, to); from = picked; to = picked.plus(length) } else to = picked
                    pickingTime = null
                }) { Text("OK", color = Wu.teal) }
            },
            dismissButton = { TextButton({ pickingTime = null }) { Text("Annuler", color = Wu.text2) } },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev2,
        title = { Text(if (d == null) "Nouvel évènement" else "Modifier l'évènement", color = Wu.text, fontFamily = Fonts.body) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Input(title, "Titre") { title = it }
                Choice("Jour", day.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH)), enabled = !locked) { pickingDay = true }
                if (!locked) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Toute la journée", color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(allDay, { allDay = it }, colors = SwitchDefaults.colors(checkedTrackColor = Wu.teal))
                }
                if (!allDay) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { Choice("Début", from.toString(), enabled = !locked) { pickingTime = 0 } }
                    Box(Modifier.weight(1f)) { Choice("Fin", to.toString(), enabled = !locked) { pickingTime = 1 } }
                }
                if (locked) Text("Il se répète : ses dates et heures restent celles de la série.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                else if (!allDay && !to.isAfter(from)) Text("La fin doit venir après le début.", color = Wu.danger, fontFamily = Fonts.body, fontSize = 13.sp)
                Input(place, "Lieu (facultatif)") { place = it }
                Text("Me prévenir", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AgendaMonth.reminders(reminder).forEach { m ->
                        val on = m == reminder
                        Text(AgendaMonth.reminderLabel(m), color = if (on) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Wu.surface).clickable { reminder = m }.padding(horizontal = 12.dp, vertical = 7.dp))
                    }
                }
                if (d == null && calendars.size > 1) {
                    Text("Agenda", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                    calendars.forEach { c ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { calendar = c }
                                .background(if (calendar == c) Wu.teal.copy(alpha = 0.16f) else Color.Transparent).padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(c.color or 0xFF000000.toInt())))
                            Text(c.name + if (c.local) " (sur le téléphone)" else "", color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp))
                        }
                    }
                }
                if (onDelete != null) Text("Supprimer", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onDelete).padding(vertical = 8.dp, horizontal = 4.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = {
                val cal = d?.calendar ?: calendar?.id ?: return@TextButton
                val input = if (allDay) {
                    val start = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    EventInput(cal, title.trim(), start, start + 86_400_000L, true, place.trim(), reminder)
                } else EventInput(cal, title.trim(), LocalDateTime.of(day, from).atZone(zone).toInstant().toEpochMilli(),
                    LocalDateTime.of(day, to).atZone(zone).toInstant().toEpochMilli(), false, place.trim(), reminder)
                onSave(input)
            }) { Text(if (d == null) "Ajouter" else "Enregistrer", color = if (ok) Wu.teal else Wu.muted) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Annuler", color = Wu.text2) } },
    )
}

@Composable
private fun Input(value: String, hint: String, onChange: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.surface).padding(horizontal = 14.dp, vertical = 12.dp)) {
        if (value.isEmpty()) Text(hint, color = Wu.muted, fontFamily = Fonts.body, fontSize = 15.sp)
        BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp),
            cursorBrush = SolidColor(Wu.teal), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun Choice(label: String, value: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.surface).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(label, color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
        Text(value.replaceFirstChar { it.uppercase() }, color = if (enabled) Wu.text else Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp)
    }
}
