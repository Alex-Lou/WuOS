package app.wuos.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.passwords.UnlockActivity
import app.wuos.tower.Tower
import app.wuos.tower.TowerModel
import app.wuos.update.Channel
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * « Tour de contrôle »'s line in Réglages: opens the screen behind the
 * fingerprint or the phone's code (never without: it can send an app to
 * someone's phone). Without a lock screen, it says so.
 */
@Composable
internal fun TowerEntry(onOpen: () -> Unit) {
    val context = LocalContext.current
    var refused by remember { mutableStateOf(false) }
    val unlock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) onOpen() else refused = true
    }
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Wu.surface).border(1.dp, Wu.line, shape)
            .clickable(role = Role.Button, onClickLabel = "Ouvrir") {
                refused = false
                runCatching {
                    unlock.launch(
                        Intent(context, UnlockActivity::class.java)
                            .putExtra(UnlockActivity.EXTRA_ALWAYS, true)
                            .putExtra(UnlockActivity.EXTRA_WHY, "Ouvrir la Tour de contrôle"),
                    )
                }.onFailure { refused = true }
            }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(WuIcons.flag)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("Tour de contrôle", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text(
                if (refused) "Pas déverrouillée (il faut un verrouillage d'écran)" else "Qui reçoit quelle version de WuPad et WuOS",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text("›", color = Wu.teal, fontSize = 22.sp)
    }
}

/** Which sheet is open over the screen. */
private sealed interface TowerSheet {
    data class Build(val app: Tower.App, val info: Channel.Info) : TowerSheet
    data class Send(val app: Tower.App, val info: Channel.Info) : TowerSheet
    data class Report(val app: Tower.App, val info: Channel.Info) : TowerSheet
}

/**
 * The owner's control of who gets which build: for each app, what « famille »
 * (Anya's WuPad) and « test » have now, the recent builds with their marks, and
 * the actions (send, come back to a version, report, mark fixed, mirror now).
 * While it is on screen, GitHub's runs are read every 10 seconds; never otherwise.
 */
@Composable
fun TowerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = remember { TowerModel(context, scope) }
    var sheet by remember { mutableStateOf<TowerSheet?>(null) }
    var rollback by remember { mutableStateOf<Pair<Tower.App, Channel.Info>?>(null) }

    val onScreen = rememberOnScreen()
    LaunchedEffect(onScreen, model.hasToken) {
        if (!onScreen) return@LaunchedEffect
        model.refreshAll()
        while (true) {
            delay(10_000)
            if (model.refreshRuns()) model.refreshAll()
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Retour aux réglages", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Wu.text)
            }
            Text("Tour de contrôle", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.weight(1f))
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            model.error?.let { Banner(it, Wu.danger) }
            model.notice?.let { Banner(it, Wu.teal) }
            if (!model.hasToken) TokenCard(model)
            Runs(model.runs)
            for (app in Tower.App.entries) AppCard(model, app, onOpen = { sheet = TowerSheet.Build(app, it) })
            if (model.hasToken) {
                Mirrors(model)
                Box(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 4.dp)) {
                        Small("Le jeton GitHub est gardé chiffré sur ce téléphone, jamais affiché.")
                        Line("Oublier le jeton", color = Wu.danger) { model.forgetToken() }
                    }
                }
            }
        }
    }

    when (val s = sheet) {
        is TowerSheet.Build -> BuildSheet(
            model, s.app, s.info,
            onSend = { sheet = TowerSheet.Send(s.app, s.info) },
            onReport = { sheet = TowerSheet.Report(s.app, s.info) },
            onRollBack = { sheet = null; rollback = s.app to s.info },
            onDismiss = { sheet = null },
        )
        is TowerSheet.Send -> SendSheet(model, s.app, s.info) { sheet = null }
        is TowerSheet.Report -> ReportSheet(model, s.app, s.info) { sheet = null }
        null -> {}
    }

    rollback?.let { (app, info) ->
        AlertDialog(
            onDismissRequest = { rollback = null },
            containerColor = Wu.elev1,
            title = { Text("Revenir à ${app.label} ${info.build} ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Le code de la build ${info.build} est reconstruit sous un nouveau numéro, plus grand, puis envoyé à ${app.familyName}. " +
                        "Rien n'est désinstallé, les réglages restent. Compte 5 à 10 minutes.",
                    color = Wu.text2, fontFamily = Fonts.body,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    rollback = null
                    model.act("Retour à ${app.label} ${info.build} demandé : la reconstruction commence.") { it.dispatch("rollback.yml", Tower.rollbackInputs(app, info.build)) }
                }) { Text("Revenir", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { rollback = null }) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } },
        )
    }
}

// ------------------------------------------------------------- Cards --

/** Paste once: checked with GitHub, kept encrypted, never shown again. */
@Composable
private fun TokenCard(model: TowerModel) {
    var pasted by remember { mutableStateOf("") }
    WuCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Title("Jeton GitHub")
            Small(
                "Une seule fois : un jeton « fine-grained » limité au dépôt Alex-Lou/WuOS, avec Actions (lecture et écriture), " +
                    "Issues (lecture et écriture) et Contents (lecture). Il est chiffré sur ce téléphone et n'est plus jamais affiché.",
            )
            BasicTextField(
                value = pasted,
                onValueChange = { pasted = it },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                textStyle = androidx.compose.ui.text.TextStyle(color = Wu.text, fontFamily = Fonts.mono, fontSize = 14.sp),
                cursorBrush = SolidColor(Wu.teal),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.elev2).padding(12.dp),
                decorationBox = { field -> if (pasted.isEmpty()) Text("github_pat_…", color = Wu.muted, fontFamily = Fonts.mono, fontSize = 14.sp); field() },
            )
            Button(if (model.busy) "Vérification…" else "Garder le jeton", enabled = !model.busy && pasted.isNotBlank()) {
                model.saveToken(pasted)
                pasted = ""
            }
        }
    }
}

/** The runs started lately (or still going): building, sending, coming back, copying. */
@Composable
private fun Runs(runs: List<Tower.Run>) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(runs) { now = System.currentTimeMillis() }
    val shown = Tower.shown(runs, now).take(6)
    if (shown.isEmpty()) return
    WuCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Title("En ce moment")
            shown.forEach { run ->
                val state = Tower.stateOf(run)
                val color = when (state) {
                    "Terminé" -> Wu.teal
                    "Échec" -> Wu.danger
                    else -> Wu.text2
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(Tower.whatRuns(run.workflow), color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(run.title, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val minutes = ((if (run.done) run.updatedAt else now) - run.startedAt).coerceAtLeast(0) / 60_000
                    Text("$state · ${minutes} min", color = color, fontFamily = Fonts.body, fontSize = 12.sp)
                }
            }
        }
    }
}

/** One app: what its two channels hold, then its recent builds. */
@Composable
private fun AppCard(model: TowerModel, app: Tower.App, onOpen: (Channel.Info) -> Unit) {
    val server = model.servers[app]
    WuCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Title(app.label)
            if (server == null) {
                Small(if (model.servers.isEmpty()) "Lecture du serveur…" else "Le serveur ne répond pas pour ${app.label}.")
                return@Column
            }
            ChannelLine(if (app == Tower.App.WUPAD) "Chez Anya" else "Famille", server.family)
            ChannelLine("Test", server.test)
            if (server.builds.isNotEmpty()) {
                Small("Versions récentes")
                server.builds.forEach { info -> BuildLine(model, app, info, server.family?.build, server.test?.build) { onOpen(info) } }
            }
        }
    }
}

@Composable
private fun ChannelLine(name: String, info: Channel.Info?) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.elev1).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(info?.let { "build ${it.build}" } ?: "rien encore", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        if (info != null) {
            Text(listOfNotNull(info.version, whenOf(info.date)).joinToString(" · "), color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
            info.notes?.let { Text(it, color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            val how = listOfNotNull(
                info.notBefore?.takeIf { it > System.currentTimeMillis() }?.let { "pas avant ${hourOf(it)}" },
                if (info.mode == Channel.Mode.SILENT) "silencieux" else null,
            )
            if (how.isNotEmpty()) Text(how.joinToString(" · "), color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BuildLine(model: TowerModel, app: Tower.App, info: Channel.Info, family: Int?, test: Int?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "Que faire de cette version", onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${info.build}", color = Wu.text, fontFamily = Fonts.mono, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(info.notes ?: info.version ?: "", color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                whenOf(info.date)?.let { Text(it, color = Wu.muted, fontFamily = Fonts.body, fontSize = 11.sp) }
                if (info.build == family) Badge(if (app == Tower.App.WUPAD) "chez Anya" else "famille", Wu.teal)
                if (info.build == test) Badge("test", Wu.text2)
                info.rollbackOf?.let { Badge("retour à $it", Wu.text2) }
                if (model.marksOf(app, info.build).isNotEmpty()) Badge("à réparer", Wu.danger)
            }
        }
    }
}

/** « Copier vers le serveur maintenant »: the mirrors, without waiting for their quarter of an hour. */
@Composable
private fun Mirrors(model: TowerModel) {
    WuCard(Modifier.fillMaxWidth()) {
        Column {
            Title("Copier vers le serveur maintenant")
            Small("Les copies passent d'elles-mêmes tous les quarts d'heure, souvent en retard.")
            Line("WuLink", enabled = !model.busy) { model.act("Copie de WuLink demandée.") { it.dispatch("mirror-wulink.yml") } }
            Line("WuTorrent et WuCiné", enabled = !model.busy) { model.act("Copie de WuTorrent et WuCiné demandée.") { it.dispatch("mirror-apks.yml") } }
        }
    }
}

// ------------------------------------------------------------- Sheets --

/** A build: what it is, and what can be done with it. */
@Composable
private fun BuildSheet(model: TowerModel, app: Tower.App, info: Channel.Info, onSend: () -> Unit, onReport: () -> Unit, onRollBack: () -> Unit, onDismiss: () -> Unit) {
    val server = model.servers[app]
    val family = server?.family?.build
    val marks = model.marksOf(app, info.build)
    Sheet(onDismiss) {
        Title("${app.label} ${info.build}")
        Small(listOfNotNull(info.version, whenOf(info.date), info.commit?.take(7)).joinToString(" · "))
        info.notes?.let { Text(it, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp)) }
        if (marks.isNotEmpty()) {
            Banner("À réparer : " + marks.joinToString(" · ") { it.title }, Wu.danger)
            Line("Marquer réparé", enabled = model.hasToken && !model.busy, color = Wu.teal) {
                onDismiss()
                model.act("${app.label} ${info.build} marquée réparée.") { gh -> marks.map { it.number }.distinct().forEach { gh.close(it) } }
            }
        }
        if (!model.hasToken) { Small("Colle d'abord un jeton GitHub pour agir."); return@Sheet }
        when {
            Tower.canSend(info.build, family) -> Line("Envoyer à ${app.familyName}…", enabled = !model.busy, onClick = onSend)
            info.build == family -> Small("C'est déjà la version de ${app.familyName}.")
        }
        if (Tower.canRollBack(info.build, family)) Line("Revenir à cette version…", enabled = !model.busy, onClick = onRollBack)
        Line("Signaler un problème…", enabled = !model.busy, color = Wu.danger, onClick = onReport)
    }
}

/** « Envoyer à Anya »: now or tonight, quietly or with a notification. */
@Composable
private fun SendSheet(model: TowerModel, app: Tower.App, info: Channel.Info, onDismiss: () -> Unit) {
    /** null: now; else tonight at that hour. */
    var hour by remember { mutableStateOf<Int?>(null) }
    var silent by remember { mutableStateOf(false) }
    var force by remember { mutableStateOf(false) }
    val marked = model.marksOf(app, info.build).isNotEmpty()
    Sheet(onDismiss) {
        Title("Envoyer ${app.label} ${info.build} à ${app.familyName}")
        Small("Quand")
        Chips(listOf<Int?>(null, 19, 20, 21, 22, 23), hour, { if (it == null) "Maintenant" else "Ce soir à $it h" }) { hour = it }
        Small("Comment")
        Chips(listOf(false, true), silent, { if (it) "Silencieux" else "Notifié" }) { silent = it }
        Small(
            if (silent) "Installée sans bruit pendant que l'écran est éteint, si Android le permet ; sinon la notification habituelle."
            else "Une notification « Nouvelle version », un toucher pour l'installer.",
        )
        if (marked) Toggle("Marquée « à réparer » : envoyer quand même", force) { force = it }
        Button("Envoyer", enabled = !model.busy && (!marked || force)) {
            val at = hour?.let { Tower.tonight(ZonedDateTime.now(), it) }
            onDismiss()
            val word = (if (at == null) "dès maintenant" else "à partir de ${at.hour} h") + if (silent) ", sans bruit" else ""
            model.act("${app.label} ${info.build} part chez ${app.familyName} $word.") {
                it.dispatch("promote.yml", Tower.promoteInputs(app, info.build, at, silent, force))
            }
        }
    }
}

/** « Signaler »: what is wrong (several), a note, then an issue on GitHub; the build is « à réparer » until it is closed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportSheet(model: TowerModel, app: Tower.App, info: Channel.Info, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf(setOf<String>()) }
    var note by remember { mutableStateOf("") }
    Sheet(onDismiss) {
        Title("Signaler ${app.label} ${info.build}")
        Small("Ce qui ne va pas")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Tower.AREAS.forEach { area ->
                Chip(area, area in picked) { picked = if (area in picked) picked - area else picked + area }
            }
        }
        Small("Une note (facultatif)")
        BasicTextField(
            value = note,
            onValueChange = { note = it.take(2000) },
            textStyle = androidx.compose.ui.text.TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp),
            cursorBrush = SolidColor(Wu.teal),
            modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp).clip(RoundedCornerShape(12.dp)).background(Wu.elev2).padding(12.dp),
        )
        Small("Titre : " + Tower.issueTitle(app, info.build, picked))
        Button("Signaler", enabled = !model.busy) {
            val areas = picked
            val text = note
            onDismiss()
            model.act("${app.label} ${info.build} marquée « à réparer ».") { it.report(app, info.build, info.version, areas, text) }
        }
    }
}

// ------------------------------------------------------------- Pieces --

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Wu.elev1,
        contentColor = Wu.text,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) { content() }
    }
}

@Composable
private fun Title(text: String) = Text(text, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp)

@Composable
private fun Banner(text: String, color: Color) {
    Text(
        text, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(12.dp)).padding(12.dp),
    )
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text, color = color, fontFamily = Fonts.body, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun Line(text: String, enabled: Boolean = true, color: Color = Wu.text, onClick: () -> Unit) {
    Text(
        text, color = if (enabled) color else Wu.muted, fontFamily = Fonts.body, fontSize = 15.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp),
    )
}

@Composable
private fun Button(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        text, color = if (enabled) Wu.onTeal else Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp,
        modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (enabled) Wu.teal else Wu.elev2)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text, color = if (on) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontSize = 14.sp,
        modifier = Modifier.clip(CircleShape).background(if (on) Wu.teal else Wu.elev2)
            .clickable(role = Role.Checkbox, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(items: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item -> Chip(label(item), item == selected) { onPick(item) } }
    }
}

private val DAY = DateTimeFormatter.ofPattern("d MMM · HH:mm", Locale.FRENCH)
private val HOUR = DateTimeFormatter.ofPattern("EEEE HH:mm", Locale.FRENCH)

/** A build's date (ISO), in local time: « 8 déc. · 14:02 ». */
private fun whenOf(iso: String?): String? = Channel.time(iso)?.let { DAY.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) }

private fun hourOf(millis: Long): String = HOUR.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
