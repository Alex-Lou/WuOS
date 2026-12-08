package app.wuos.ui

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import app.wuos.tower.Progress
import app.wuos.tower.Tower
import app.wuos.tower.TowerModel
import app.wuos.tower.TowerWatch
import app.wuos.update.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    // Quarantined by the owner's Tower (only once this phone joined it): the Tower stays closed here.
    val closed = remember { !app.wuos.control.ControlDevice.towerAllowed(context) }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Wu.surface).border(1.dp, Wu.line, shape)
            .clickable(enabled = !closed, role = Role.Button, onClickLabel = "Ouvrir") {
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
                when {
                    closed -> "Fermée sur ce téléphone par la Tour"
                    refused -> "Pas déverrouillée (il faut un verrouillage d'écran)"
                    else -> "Qui reçoit quelle version de WuPad et WuOS"
                },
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
    data class Rename(val app: Tower.App, val info: Channel.Info) : TowerSheet
}

/** « à Anya », « aux PC » (WuLink), « à la famille ». */
private fun toWhom(app: Tower.App) = if (app.pc) "aux PC" else "à ${app.familyName}"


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
    /** « Prendre le contrôle » (true) or « Rendre la main » (false) of an app, to confirm. */
    var control by remember { mutableStateOf<Pair<Tower.App, Boolean>?>(null) }

    // The actions under way, kept across visits; no notification while the screen is open.
    DisposableEffect(Unit) {
        TowerWatch.screenOpen = true
        TowerWatch.resume(context)
        onDispose { TowerWatch.screenOpen = false }
    }
    // « Urgence »: the emergency control and the GitHub checklist, a page of its own.
    var urgence by remember { mutableStateOf(false) }
    if (urgence) {
        UrgenceScreen(onBack = { urgence = false })
        return
    }

    val onScreen = rememberOnScreen()
    LaunchedEffect(onScreen, model.hasToken) {
        if (!onScreen) return@LaunchedEffect
        model.refreshAll()
        while (true) {
            delay(10_000)
            if (model.refreshRuns()) model.refreshAll()
        }
    }

    // What is folded or not (remembered), and where each group sits, for the top chips.
    val fold = remember { FoldState.of(context) }
    val scroll = rememberScrollState()
    val tops = remember { HashMap<String, Int>() }
    val placed: (String, Int) -> Unit = { key, y -> tops[key] = y }
    var menu by remember { mutableStateOf(false) }

    // Sort everything into its group.
    val pending = TowerWatch.pending
    val failed = pending.filter { it.stage == Progress.Stage.FAILED }
    val calm = pending.filter { it.stage != Progress.Stage.FAILED }
    val shown = Tower.shown(model.runs, System.currentTimeMillis()).take(6)
    val activeCount = pending.count { !it.finished }
    val runningCount = activeCount + shown.count { !it.done }
    val hasRunning = calm.isNotEmpty() || shown.isNotEmpty()
    val toFix = model.marks.map { it.app to it.build }.distinct()
    val alertCount = failed.size + toFix.size + (if (model.error != null) 1 else 0)
    val phoneApps = Tower.App.entries.filter { !it.pc }
    val pcApps = Tower.App.entries.filter { it.pc }
    val controlledApps = phoneApps.filter { model.servers[it]?.controlled == true }
    val freeApps = phoneApps - controlledApps.toSet()
    fun fixOf(app: Tower.App) = toFix.count { it.first == app }
    fun open(group: TowerFold.Group) = TowerFold.defaultOpen(group, runningCount, alertCount, model.hasToken)
    val goTo: (TowerFold.Group) -> Unit = { group ->
        fold.set(group.key, true)
        scope.launch { runCatching { delay(80); tops[group.key]?.let { scroll.animateScrollTo(it) } } }
    }

    val appCard: @Composable (Tower.App) -> Unit = { app ->
        AppCard(model, fold, app, fixOf(app), onOpen = { sheet = TowerSheet.Build(app, it) }, onControl = { control = app to it })
    }
    val tokenGroup: @Composable () -> Unit = {
        FoldSection(fold, TowerFold.Group.TOKEN, if (model.hasToken) "Jeton gardé, chiffré sur ce téléphone" else "À coller une fois pour agir", 0, open(TowerFold.Group.TOKEN), placed) {
            if (!model.hasToken) TokenCard(model)
            else Column(Modifier.padding(horizontal = 4.dp)) {
                Small("Le jeton GitHub est gardé chiffré sur ce téléphone, jamais affiché.")
                Line("Oublier le jeton", color = Wu.danger) { model.forgetToken() }
            }
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Retour aux réglages", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Wu.text)
            }
            Text("Tour de contrôle", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.weight(1f))
            Box {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Plus d'actions") { menu = true }, contentAlignment = Alignment.Center) {
                    Text("⋯", color = Wu.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
                DropdownMenu(menu, { menu = false }, containerColor = Wu.elev2) {
                    val keys = TowerFold.allKeys(Tower.App.entries.map { it.key })
                    DropdownMenuItem(
                        text = { Text("Tout plier", color = Wu.text, fontFamily = Fonts.body) },
                        onClick = { menu = false; fold.setAll(keys, false) },
                    )
                    DropdownMenuItem(
                        text = { Text("Tout déplier", color = Wu.text, fontFamily = Fonts.body) },
                        onClick = { menu = false; fold.setAll(keys, true) },
                    )
                }
            }
        }
        // Sticky quick chips: tapping one unfolds its group and scrolls to it.
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("En cours ($runningCount)", false) { goTo(TowerFold.Group.RUNNING) }
            Chip("Alertes ($alertCount)", false) { goTo(TowerFold.Group.ALERTS) }
            Chip("Apps", false) { goTo(TowerFold.Group.APPS) }
            Chip("PC", false) { goTo(TowerFold.Group.PC) }
            Chip("Urgence", false) { goTo(TowerFold.Group.URGENCE) }
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            model.notice?.let { Banner(it, Wu.teal) }
            if (!model.hasToken) tokenGroup()
            if (hasRunning) FoldSection(
                fold, TowerFold.Group.RUNNING, TowerFold.runningSummary(activeCount, calm.count { it.finished }, shown.size), runningCount,
                open(TowerFold.Group.RUNNING), placed,
            ) {
                calm.asReversed().forEach { ProgressCard(model, it) }
                Runs(model.runs)
            }
            if (alertCount > 0) FoldSection(
                fold, TowerFold.Group.ALERTS, TowerFold.alertsSummary(failed.size, toFix.size, model.error != null), alertCount,
                open(TowerFold.Group.ALERTS), placed,
            ) {
                model.error?.let { Banner(it, Wu.danger) }
                failed.asReversed().forEach { ProgressCard(model, it) }
                toFix.forEach { (app, build) ->
                    val info = model.servers[app]?.builds?.firstOrNull { it.build == build }
                    val why = model.marksOf(app, build).joinToString(" · ") { it.title }
                    Banner("À réparer : ${app.label} $build" + if (why.isNotBlank()) " — $why" else "", Wu.danger, onClick = info?.let { i -> { sheet = TowerSheet.Build(app, i) } })
                }
            }
            FoldSection(
                fold, TowerFold.Group.APPS, TowerFold.appsSummary(controlledApps.size, freeApps.size, phoneApps.sumOf { fixOf(it) }), 0,
                open(TowerFold.Group.APPS), placed,
            ) {
                if (controlledApps.isNotEmpty()) {
                    SubLabel("Sous contrôle (${controlledApps.size})")
                    controlledApps.forEach { appCard(it) }
                }
                if (freeApps.isNotEmpty()) {
                    SubLabel("Libres (${freeApps.size})")
                    freeApps.forEach { appCard(it) }
                }
            }
            FoldSection(
                fold, TowerFold.Group.PC,
                pcApps.joinToString(" · ") { TowerFold.pcSummary(it.label, model.servers[it]?.controlled, fixOf(it)) }, 0,
                open(TowerFold.Group.PC), placed,
            ) {
                pcApps.forEach { appCard(it) }
                if (model.hasToken) Mirrors(model, fold)
            }
            FoldSection(fold, TowerFold.Group.URGENCE, TowerFold.URGENCE_SUMMARY, 0, open(TowerFold.Group.URGENCE), placed) {
                WuCard(Modifier.fillMaxWidth()) {
                    Column {
                        Small("Contrôle d'urgence des appareils inscrits, et que faire si un jeton GitHub fuit.")
                        Line("Ouvrir ›", color = Wu.teal) { urgence = true }
                    }
                }
            }
            if (model.hasToken) tokenGroup()
        }
    }

    when (val s = sheet) {
        is TowerSheet.Build -> BuildSheet(
            model, s.app, s.info,
            onSend = { sheet = TowerSheet.Send(s.app, s.info) },
            onReport = { sheet = TowerSheet.Report(s.app, s.info) },
            onRollBack = { sheet = null; rollback = s.app to s.info },
            onRename = { sheet = TowerSheet.Rename(s.app, s.info) },
            onDismiss = { sheet = null },
        )
        is TowerSheet.Send -> SendSheet(model, s.app, s.info) { sheet = null }
        is TowerSheet.Report -> ReportSheet(model, s.app, s.info) { sheet = null }
        is TowerSheet.Rename -> RenameSheet(model, s.app, s.info) { sheet = null }
        null -> {}
    }

    rollback?.let { (app, info) ->
        AlertDialog(
            onDismissRequest = { rollback = null },
            containerColor = Wu.elev1,
            title = { Text("Revenir à ${app.label} ${info.build} ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = {
                val server = model.servers[app]
                val gone = server?.family?.build?.let { Tower.between(server.builds, info.build, it) }.orEmpty()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Le code de « ${Tower.nameOf(app, info)} » est reconstruit sous un nouveau numéro, plus grand" +
                            (if (app.source != "WuOS CI") " (dans son dépôt, puis copié par le miroir)" else "") +
                            ", puis envoyé ${toWhom(app)}. Rien n'est désinstallé, les réglages restent. Compte 5 à 20 minutes.",
                        color = Wu.text2, fontFamily = Fonts.body,
                    )
                    if (gone.isNotEmpty()) Changes("Ce qui sera retiré", gone)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    rollback = null
                    model.act("Retour à ${app.label} ${info.build} demandé : la reconstruction commence.", model.track(Progress.Kind.ROLLBACK, app, info.build)) {
                        it.dispatch("rollback.yml", Tower.rollbackInputs(app, info.build))
                    }
                }) { Text("Revenir", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { rollback = null }) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } },
        )
    }

    control?.let { (app, take) -> ControlDialog(model, app, take) { control = null } }
}

// ------------------------------------------------------------- Cards --

/** « Prendre le contrôle » / « Rendre la main »: what it changes, said before. */
@Composable
private fun ControlDialog(model: TowerModel, app: Tower.App, take: Boolean, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev1,
        title = { Text(if (take) "Mettre ${app.label} sous contrôle ?" else "Rendre ${app.label} libre ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                if (take) "Les nouvelles versions de ${app.label} n'iront plus d'elles-mêmes ${toWhom(app)} : elles s'arrêtent en « test », " +
                    "et c'est toi qui les envoies d'ici. Ce qu'ils ont aujourd'hui ne change pas." +
                    (if (app == Tower.App.FOLDUP) " (Le bouton « Nouvelle version » de Fold-Up lit encore GitHub.)" else "")
                else "Comme avant : chaque nouvelle version de ${app.label} part d'elle-même ${toWhom(app)}. Ce qu'ils ont aujourd'hui ne change pas.",
                color = Wu.text2, fontFamily = Fonts.body,
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                model.act(
                    if (take) "${app.label} passe sous contrôle." else "${app.label} redevient libre.",
                    model.track(if (take) Progress.Kind.TAKE else Progress.Kind.GIVE, app),
                ) { it.dispatch("promote.yml", Tower.controlInputs(app, take)) }
            }) { Text(if (take) "Prendre le contrôle" else "Rendre la main", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } },
    )
}

/**
 * An action under way, honestly: each stage with its time, the one in progress
 * with the paws and « encore ~N min » (the workflow's usual duration); « Vérifié
 * en ligne » only once our server shows it. A failure: why, GitHub, try again, WuShell.
 */
@Composable
private fun ProgressCard(model: TowerModel, p: Progress.Pending) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(p.finished) { while (!p.finished) { now = System.currentTimeMillis(); delay(1000) } }
    WuCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Title(Progress.what(p))
            val stages = Progress.stagesOf(p.kind)
            val at = if (p.stage == Progress.Stage.FAILED) -1 else stages.indexOf(p.stage)
            stages.forEachIndexed { i, stage ->
                val current = i == at && !p.finished
                val passed = i < at || p.stage == Progress.Stage.DONE
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                        when {
                            current -> PawSpinner(14.dp)
                            passed -> Box(Modifier.size(8.dp).clip(CircleShape).background(Wu.teal))
                            else -> Box(Modifier.size(8.dp).clip(CircleShape).background(Wu.elev2))
                        }
                    }
                    Text(stage.words, color = if (passed || current) Wu.text else Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                    if (current) Text(
                        listOfNotNull(Progress.elapsed(now - p.stageAt), Progress.eta(TowerWatch.medians[Progress.workflowOf(p.kind)], now - p.askedAt)).joinToString(" · "),
                        color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp,
                    )
                }
                if (current && p.step != null) Small("Étape : ${p.step}")
            }
            if (p.stage == Progress.Stage.FAILED) {
                Banner(p.failure ?: "Échec.", Wu.danger)
                p.runUrl?.let { url ->
                    Line("Voir sur GitHub", color = Wu.teal) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                }
                Line("Réessayer", enabled = model.hasToken && !model.busy, color = Wu.teal) { model.again(p) }
                Line("Agir depuis WuShell") { openWuShell(context, Progress.shellBlock(p)) }
            }
            if (p.finished) Line("Fermer", color = Wu.text2) { TowerWatch.dismiss(context, p.id) }
        }
    }
}

/**
 * WuShell (the owner's terminal) with a diagnosis block: put on the clipboard, and
 * handed to WuShell as text when it takes some, else WuShell simply opened.
 */
private fun openWuShell(context: android.content.Context, block: String) {
    val clip = context.getSystemService(android.content.ClipboardManager::class.java)
    runCatching { clip?.setPrimaryClip(android.content.ClipData.newPlainText("WuShell", block)) }
    val send = Intent(Intent.ACTION_SEND).setPackage("app.wushell").setType("text/plain").putExtra(Intent.EXTRA_TEXT, block)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val opened = context.packageManager.resolveActivity(send, 0) != null && app.wuos.apps.Installed.start(context, send)
    if (!opened && !app.wuos.apps.Installed.launch(context, "app.wushell")) {
        android.widget.Toast.makeText(context, "WuShell n'est pas installé. Le bloc est copié.", android.widget.Toast.LENGTH_LONG).show()
    } else if (!opened) {
        android.widget.Toast.makeText(context, "Bloc copié : colle-le dans WuShell.", android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** A titled list of plain lines (what a build brings or takes away). */
@Composable
private fun Changes(title: String, lines: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Small(title)
        lines.forEach { Text("• $it", color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp) }
    }
}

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

/**
 * One app: « Sous contrôle » or « Libre » (the switch), where it is built, then
 * what its two channels hold and its recent builds (their actions only under control).
 */
@Composable
private fun AppCard(model: TowerModel, fold: FoldState, app: Tower.App, toFix: Int, onOpen: (Channel.Info) -> Unit, onControl: (Boolean) -> Unit) {
    val server = model.servers[app]
    val who = if (app == Tower.App.WUPAD) "chez Anya" else if (app.pc) "PC" else "famille"
    FoldCard(
        fold, TowerFold.appKey(app.key), TowerFold.appDefaultOpen(toFix),
        foldedLine = TowerFold.appLine(app.label, who, server != null, server?.family?.build, server?.test?.build) + if (toFix > 0) " · à réparer" else "",
        header = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Title(app.label)
                    Small(app.source)
                }
                if (server != null) {
                    Badge(if (server.controlled) "Sous contrôle" else "Libre", if (server.controlled) Wu.teal else Wu.text2)
                }
            }
        },
    ) {
        if (server == null) {
            Small(if (model.servers.isEmpty()) "Lecture du serveur…" else "Le serveur ne répond pas pour ${app.label}.")
            return@FoldCard
        }
        when {
            app.always -> Small("Toujours sous contrôle : rien ne part ${toWhom(app)} sans toi.")
            !model.hasToken -> {}
            server.controlled -> Line("Rendre la main…", enabled = !model.busy, color = Wu.text2) { onControl(false) }
            else -> Line("Prendre le contrôle…", enabled = !model.busy, color = Wu.teal) { onControl(true) }
        }
        val nameIn = { info: Channel.Info? -> info?.let { i -> server.builds.firstOrNull { it.build == i.build } ?: i } }
        ChannelLine(if (app == Tower.App.WUPAD) "Chez Anya" else if (app.pc) "Les PC" else "Famille", app, nameIn(server.family))
        ChannelLine("Test", app, nameIn(server.test))
        if (!server.controlled) {
            Small("Libre : chaque nouvelle version part d'elle-même ${toWhom(app)}, comme toujours.")
            return@FoldCard
        }
        if (server.builds.isNotEmpty()) {
            Small("Versions récentes")
            server.builds.forEach { info -> BuildLine(model, app, info, server.family?.build, server.test?.build) { onOpen(info) } }
        }
    }
}

@Composable
private fun ChannelLine(name: String, app: Tower.App, info: Channel.Info?) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.elev1).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(info?.let { "build ${it.build}" } ?: "rien encore", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        if (info != null) {
            Text(Tower.nameOf(app, info), color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(info.version, agoOf(info.date)).joinToString(" · "), color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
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
            Text(Tower.nameOf(app, info), color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                agoOf(info.date)?.let { Text(it, color = Wu.muted, fontFamily = Fonts.body, fontSize = 11.sp) }
                if (info.build == family) Badge(if (app == Tower.App.WUPAD) "chez Anya" else if (app.pc) "PC" else "famille", Wu.teal)
                if (info.build == test) Badge("test", Wu.text2)
                info.rollbackOf?.let { Badge("retour à $it", Wu.text2) }
                if (model.marksOf(app, info.build).isNotEmpty()) Badge("à réparer", Wu.danger)
            }
        }
    }
}

/** « Copier vers le serveur maintenant »: the mirrors, without waiting for their quarter of an hour. */
@Composable
private fun Mirrors(model: TowerModel, fold: FoldState) {
    FoldCard(fold, TowerFold.MIRRORS, false, "Copier vers le serveur maintenant", gap = 0.dp, header = { Title("Copier vers le serveur maintenant") }) {
        Small("Les copies passent d'elles-mêmes tous les quarts d'heure, souvent en retard.")
        Line("WuLink", enabled = !model.busy) { model.act("Copie de WuLink demandée.") { it.dispatch("mirror-wulink.yml") } }
        Line("WuTorrent, WuCiné et Fold-Up", enabled = !model.busy) { model.act("Copie de WuTorrent, WuCiné et Fold-Up demandée.") { it.dispatch("mirror-apks.yml") } }
    }
}

// ------------------------------------------------------------- Sheets --

/** A build: what it is, and what can be done with it. */
@Composable
private fun BuildSheet(model: TowerModel, app: Tower.App, info: Channel.Info, onSend: () -> Unit, onReport: () -> Unit, onRollBack: () -> Unit, onRename: () -> Unit, onDismiss: () -> Unit) {
    val server = model.servers[app]
    val family = server?.family?.build
    val marks = model.marksOf(app, info.build)
    Sheet(onDismiss) {
        Title(Tower.nameOf(app, info))
        Small(listOfNotNull("build ${info.build}", info.version, agoOf(info.date)).joinToString(" · "))
        Changes("Ce qu'elle apporte", Tower.changesOf(info))
        if (marks.isNotEmpty()) {
            Banner("À réparer : " + marks.joinToString(" · ") { it.title }, Wu.danger)
            Line("Marquer réparé", enabled = model.hasToken && !model.busy, color = Wu.teal) {
                onDismiss()
                model.act("${app.label} ${info.build} marquée réparée.") { gh -> marks.map { it.number }.distinct().forEach { gh.close(it) } }
            }
        }
        if (!model.hasToken) { Small("Colle d'abord un jeton GitHub pour agir."); return@Sheet }
        when {
            Tower.canSend(info.build, family) -> Line("Envoyer ${toWhom(app)}…", enabled = !model.busy, onClick = onSend)
            info.build == family -> Small("C'est déjà la version de ${app.familyName}.")
        }
        if (Tower.canRollBack(info.build, family)) Line(if (app.pc) "Revenir à cette version sur les PC…" else "Revenir à cette version…", enabled = !model.busy, onClick = onRollBack)
        Line("Renommer…", enabled = !model.busy, onClick = onRename)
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
        Title("Envoyer « ${Tower.nameOf(app, info)} » ${toWhom(app)}")
        model.servers[app]?.let { server ->
            Changes("Ce ${if (app == Tower.App.WUPAD) "qu'Anya va" else "qu'ils vont"} recevoir", Tower.between(server.builds, server.family?.build, info.build).ifEmpty { Tower.changesOf(info) })
        }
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
            model.act("${app.label} ${info.build} part ${toWhom(app)} $word.", model.track(Progress.Kind.SEND, app, info.build)) {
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

/** « Renommer »: the owner's plain name for a build (it wins over the automatic one). */
@Composable
private fun RenameSheet(model: TowerModel, app: Tower.App, info: Channel.Info, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(info.title.orEmpty()) }
    Sheet(onDismiss) {
        Title("Renommer ${app.label} ${info.build}")
        Small("Un nom court, que tu reconnaîtras (« Clavier plus précis »).")
        BasicTextField(
            value = name,
            onValueChange = { name = it.replace("\n", " ").take(60) },
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp),
            cursorBrush = SolidColor(Wu.teal),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.elev2).padding(12.dp),
        )
        Button("Renommer", enabled = !model.busy && name.isNotBlank()) {
            val title = name.trim()
            onDismiss()
            model.act("${app.label} ${info.build} s'appellera « $title ».", model.track(Progress.Kind.RENAME, app, info.build, title = title)) {
                it.dispatch("promote.yml", Tower.renameInputs(app, info.build, title))
            }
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
private fun Banner(text: String, color: Color, onClick: (() -> Unit)? = null) {
    Text(
        text, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(12.dp),
    )
}

/** A small heading inside a group (« Sous contrôle », « Libres »). */
@Composable
private fun SubLabel(text: String) {
    Text(text, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(start = 4.dp))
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

private val HOUR = DateTimeFormatter.ofPattern("EEEE HH:mm", Locale.FRENCH)


/** « il y a 2 h ». */
private fun agoOf(iso: String?): String? = Channel.time(iso)?.let { Tower.ago(System.currentTimeMillis(), it) }

private fun hourOf(millis: Long): String = HOUR.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
