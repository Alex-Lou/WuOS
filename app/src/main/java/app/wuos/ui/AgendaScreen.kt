package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * WuOS's Agenda: the next 60 days of the phone's calendars, and new events,
 * kept by default in « WuOS », a calendar on the phone only (no account).
 */
@Composable
fun AgendaScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(Agenda.canWrite(context)) }
    var events by remember { mutableStateOf<List<Upcoming.Event>>(emptyList()) }
    var calendars by remember { mutableStateOf<List<Agenda.Calendar>>(emptyList()) }
    var version by remember { mutableIntStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Upcoming.Event?>(null) }
    LaunchedEffect(granted, version) {
        if (!granted) return@LaunchedEffect
        val (e, c) = withContext(Dispatchers.IO) { Agenda.read(context, 60) to Agenda.calendars(context) }
        events = e; calendars = c
    }
    if (creating) NewEvent(calendars, onDismiss = { creating = false }) { calendar, title, begin, end, allDay, place ->
        creating = false
        scope.launch {
            val ok = withContext(Dispatchers.IO) { Agenda.create(context, calendar, title, begin, end, allDay, place) }
            if (!ok) android.widget.Toast.makeText(context, "Android n'a pas gardé cet évènement", android.widget.Toast.LENGTH_LONG).show()
            version++
        }
    }
    deleting?.let { e ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Wu.elev2,
            title = { Text(e.title.ifBlank { "(sans titre)" }, color = Wu.text, fontFamily = Fonts.body) },
            text = { Text("Le supprimer ? S'il se répète, toutes ses dates partent.", color = Wu.text2, fontFamily = Fonts.body) },
            confirmButton = {
                TextButton({
                    deleting = null
                    scope.launch { withContext(Dispatchers.IO) { Agenda.delete(context, e.id) }; version++ }
                }) { Text("Supprimer", color = Wu.danger) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text("Garder", color = Wu.text2) } },
        )
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Agenda", onBack) {
            if (granted) Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Nouvel évènement") { creating = true },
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
        val zone = remember { ZoneId.systemDefault() }
        val today = remember(version) { LocalDate.now(zone) }
        val byDay = remember(events) { events.groupBy { dayOf(it, zone) }.toSortedMap().filterKeys { !it.isBefore(today) } }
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
                items(list, key = { "${it.id}-${it.begin}" }) { e -> EventRow(e, zone) { deleting = e } }
            }
        }
    }
}

/** An all-day event is stored at midnight UTC: its day is read in UTC. */
private fun dayOf(e: Upcoming.Event, zone: ZoneId): LocalDate =
    Instant.ofEpochMilli(e.begin).atZone(if (e.allDay) ZoneOffset.UTC else zone).toLocalDate()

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
        }
    }
}

/** A new event: title, day, hours (or all day), place, calendar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewEvent(
    calendars: List<Agenda.Calendar>,
    onDismiss: () -> Unit,
    onSave: (calendar: Long, title: String, begin: Long, end: Long, allDay: Boolean, place: String) -> Unit,
) {
    val zone = remember { ZoneId.systemDefault() }
    var title by remember { mutableStateOf("") }
    var place by remember { mutableStateOf("") }
    var day by remember { mutableStateOf(LocalDate.now(zone)) }
    var from by remember { mutableStateOf(LocalTime.now(zone).withMinute(0).withSecond(0).withNano(0).plusHours(1)) }
    var to by remember { mutableStateOf(from.plusHours(1)) }
    var allDay by remember { mutableStateOf(false) }
    var calendar by remember { mutableStateOf(calendars.firstOrNull()) }
    var pickingDay by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf<Int?>(null) } // 0: start, 1: end
    val ok = title.isNotBlank() && calendar != null && (allDay || to.isAfter(from))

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
        title = { Text("Nouvel évènement", color = Wu.text, fontFamily = Fonts.body) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Input(title, "Titre") { title = it }
                Choice("Jour", day.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH))) { pickingDay = true }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Toute la journée", color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Switch(allDay, { allDay = it }, colors = SwitchDefaults.colors(checkedTrackColor = Wu.teal))
                }
                if (!allDay) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { Choice("Début", from.toString()) { pickingTime = 0 } }
                    Box(Modifier.weight(1f)) { Choice("Fin", to.toString()) { pickingTime = 1 } }
                }
                if (!allDay && !to.isAfter(from)) Text("La fin doit venir après le début.", color = Wu.danger, fontFamily = Fonts.body, fontSize = 13.sp)
                Input(place, "Lieu (facultatif)") { place = it }
                if (calendars.size > 1) {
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
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = {
                val c = calendar ?: return@TextButton
                if (allDay) {
                    val start = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    onSave(c.id, title.trim(), start, start + 86_400_000L, true, place.trim())
                } else {
                    onSave(c.id, title.trim(), LocalDateTime.of(day, from).atZone(zone).toInstant().toEpochMilli(),
                        LocalDateTime.of(day, to).atZone(zone).toInstant().toEpochMilli(), false, place.trim())
                }
            }) { Text("Ajouter", color = if (ok) Wu.teal else Wu.muted) }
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
private fun Choice(label: String, value: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.surface).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(label, color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
        Text(value.replaceFirstChar { it.uppercase() }, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp)
    }
}
