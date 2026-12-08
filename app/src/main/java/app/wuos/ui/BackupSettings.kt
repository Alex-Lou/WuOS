package app.wuos.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.apps.Family
import app.wuos.backup.BackupFile
import app.wuos.backup.Bundle
import app.wuos.backup.PcBackup
import app.wuos.backup.PcBackupRun
import app.wuos.backup.PcPassword
import app.wuos.backup.Summary
import app.wuos.backup.Transfer
import app.wuos.passwords.Keychain
import app.wuos.passwords.UnlockActivity
import app.wuos.remote.Remote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Where « Sauvegarde et transfert » is: one dialog at a time. */
private sealed interface Step {
    /** The vault couldn't be opened: export without the passwords? */
    data class WithoutPasswords(val why: String) : Step
    data class ExportPassword(val uri: Uri, val withPasswords: Boolean) : Step
    data class ImportPassword(val file: ByteArray) : Step
    data class Confirm(val bundle: Bundle, val summary: Summary) : Step
    data class Done(val text: String) : Step
    data class Working(val text: String) : Step
    data class Message(val text: String) : Step
}

/**
 * « Sauvegarde et transfert » in Réglages: one encrypted file with WuOS's
 * state (home, Personnaliser, tools, Bouclier, keyboard, passwords), to put
 * back after a reset or on another phone. The file and its crypto: [BackupFile];
 * reading and writing WuOS's files: [Transfer].
 */
@Composable
internal fun BackupSettings(model: WuModel, open: Boolean, onToggle: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keychain = remember { Keychain(context.applicationContext) }
    var step by remember { mutableStateOf<Step?>(null) }
    // Asked for before the file is chosen; kept only until the password dialog.
    var withPasswords by remember { mutableStateOf(false) }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) step = Step.ExportPassword(uri, withPasswords)
    }
    fun chooseDestination(passwords: Boolean) {
        withPasswords = passwords
        val name = "WuOS-sauvegarde-" + SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date()) + ".wuos"
        runCatching { create.launch(name) }.onFailure { step = Step.Message("Aucune app de fichiers ne permet de choisir où enregistrer.") }
    }

    // The vault's own unlock, exactly as « Mots de passe » asks it (the fingerprint or the phone's code).
    val unlocker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) chooseDestination(true)
        else step = Step.WithoutPasswords("Le coffre des mots de passe n'a pas été déverrouillé.")
    }

    /** « Exporter »: the passwords too when there are some and the vault opens; else the person chooses. */
    fun export() = scope.launch {
        val state = withContext(Dispatchers.IO) {
            runCatching {
                val count = if (keychain.deviceSecure()) keychain.logins().size else 0
                count to (count > 0 && keychain.isUnlocked())
            }
        }
        val (count, unlocked) = state.getOrElse {
            step = Step.WithoutPasswords("Le coffre des mots de passe ne s'ouvre pas en ce moment.")
            return@launch
        }
        when {
            count == 0 -> chooseDestination(false)
            unlocked -> chooseDestination(true)
            else -> runCatching { unlocker.launch(Intent(context, UnlockActivity::class.java)) }
                .onFailure { step = Step.WithoutPasswords("Le coffre des mots de passe ne s'ouvre pas en ce moment.") }
        }
    }

    /** The file chosen at export but not written (cancelled): not left empty in the person's files. */
    fun dropEmpty(uri: Uri) = scope.launch(Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) } }

    fun write(uri: Uri, passwords: Boolean, password: CharArray) {
        step = Step.Working("Chiffrement de la sauvegarde…")
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // Read now, within the unlock's 5 minutes; past them the person is told, nothing half-written.
                    val logins = if (passwords) keychain.all() else null
                    val labels = model.apps.associate { it.pkg to it.label }
                    Transfer.export(context, uri, Transfer.collect(context, logins, labels), password)
                    logins?.size
                }
            }
            password.fill(' ')
            step = result.fold(
                onSuccess = { n ->
                    Step.Message(
                        "Sauvegarde enregistrée" + (if (n != null) ", avec ${plural(n, "mot de passe", "mots de passe")}" else ", sans les mots de passe") +
                            ". Garde-la hors du téléphone (ordinateur, clé USB), et garde son mot de passe : sans lui, la sauvegarde est illisible.",
                    )
                },
                onFailure = {
                    dropEmpty(uri)
                    Step.Message(
                        if (it is Keychain.Locked) "Le déverrouillage du coffre a expiré. Recommence « Exporter »."
                        else "La sauvegarde n'a pas pu être écrite. Rien n'a été enregistré.",
                    )
                },
            )
        }
    }

    /** A backup file's bytes (chosen, or brought back from the PC): its password asked, or why not. */
    fun stepFor(bytes: ByteArray?): Step {
        val header = bytes?.let { BackupFile.header(it) }
        return when {
            bytes == null || header == null -> Step.Message("Ce fichier n'est pas une sauvegarde WuOS.")
            header.version > BackupFile.VERSION -> Step.Message("Cette sauvegarde vient d'un WuOS plus récent. Mets WuOS à jour, puis importe-la.")
            else -> Step.ImportPassword(bytes)
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { Transfer.read(context, uri) }.getOrNull() }
            step = stepFor(bytes)
        }
    }

    fun open(file: ByteArray, password: CharArray) {
        step = Step.Working("Ouverture de la sauvegarde…")
        scope.launch {
            val opened = withContext(Dispatchers.IO) {
                try { BackupFile.open(file, password) } finally { password.fill(' ') }
            }
            step = when (opened) {
                BackupFile.Opened.NotBackup -> Step.Message("Ce fichier n'est pas une sauvegarde WuOS.")
                BackupFile.Opened.Newer -> Step.Message("Cette sauvegarde vient d'un WuOS plus récent. Mets WuOS à jour, puis importe-la.")
                BackupFile.Opened.WrongPassword -> Step.Message("Mot de passe incorrect, ou fichier abîmé. Rien n'a été changé.")
                is BackupFile.Opened.Ok -> {
                    val bundle = BackupFile.decode(opened.plain).also { opened.plain.fill(0) }
                    if (bundle == null) Step.Message("Cette sauvegarde est illisible. Rien n'a été changé.")
                    else Step.Confirm(bundle, BackupFile.summary(bundle, model.apps.map { it.pkg }.toSet()))
                }
            }
        }
    }

    fun replace(bundle: Bundle, summary: Summary) {
        step = Step.Working("Restauration…")
        scope.launch {
            val applied = withContext(Dispatchers.IO) { runCatching { Transfer.apply(context, bundle) } }
            step = applied.fold(
                onSuccess = { a ->
                    val pw = when {
                        a.passwordsTrouble != null -> "\n\nMots de passe : " + a.passwordsTrouble
                        a.passwords == null -> ""
                        else -> "\n\n" + plural(a.passwords, "mot de passe ajouté ou mis à jour", "mots de passe ajoutés ou mis à jour") + " dans le coffre."
                    }
                    val missing = if (summary.missing.isEmpty()) "" else
                        "\n\nÀ installer : " + names(summary.missing, bundle) + ". Elles reprendront leur place dès qu'elles seront installées (les nôtres : Wu Store)."
                    Step.Done((pw + missing + "\n\nWuOS redémarre pour tout prendre en compte.").trim())
                },
                onFailure = { Step.Message("La restauration n'a pas pu se faire. Rien n'a été changé.") },
            )
        }
    }

    Category(WuIcons.box, "Sauvegarde et transfert", "Un fichier chiffré, pour un nouveau téléphone", open, onToggle) {
        Say("Un seul fichier, chiffré avec un mot de passe que tu choisis : ton accueil, Personnaliser, les outils, le Bouclier, le clavier (mots appris, frappe) et tes mots de passe. Pour tout retrouver après une remise à zéro, ou sur un autre téléphone.")
        Act("Exporter", enabled = step == null) { export() }
        Act("Importer", enabled = step == null) { runCatching { pick.launch(arrayOf("*/*")) }.onFailure { step = Step.Message("Aucune app de fichiers ne permet d'ouvrir une sauvegarde.") } }
        Say("Garde ce mot de passe : sans lui, la sauvegarde est illisible. Ni les mails, ni les photos, ni les apps elles-mêmes ne sont dedans.")
        PcBackupCard(busy = step != null, onRestore = { step = stepFor(it) })
    }

    when (val s = step) {
        null -> {}
        is Step.WithoutPasswords -> Ask(
            "Sans les mots de passe ?", s.why + " La sauvegarde peut être faite sans eux : tout le reste y sera.",
            confirm = "Exporter sans", onConfirm = { step = null; chooseDestination(false) }, onDismiss = { step = null },
        )
        is Step.ExportPassword -> PasswordDialog(
            "Mot de passe de la sauvegarde",
            "Choisis-le bien et note-le : sans lui, la sauvegarde est illisible, même pour WuOS." +
                if (s.withPasswords) " Elle contient tes mots de passe." else " Elle ne contient pas tes mots de passe.",
            twice = true,
            onDismiss = { dropEmpty(s.uri); step = null },
        ) { write(s.uri, s.withPasswords, it) }
        is Step.ImportPassword -> PasswordDialog(
            "Ouvrir la sauvegarde", "Le mot de passe choisi quand elle a été faite.", twice = false, onDismiss = { step = null },
        ) { open(s.file, it) }
        is Step.Confirm -> Ask(
            "Remplacer par cette sauvegarde ?",
            describe(s.summary, s.bundle) +
                "\n\nAttention : l'accueil, Personnaliser, les outils, le Bouclier et le clavier de ce téléphone seront remplacés par ceux de la sauvegarde. " +
                "Les mots de passe, eux, s'ajoutent au coffre (un même compte prend celui de la sauvegarde) : rien n'y est effacé. WuOS redémarrera ensuite.",
            confirm = "Remplacer", danger = true, onConfirm = { replace(s.bundle, s.summary) }, onDismiss = { step = null },
        )
        is Step.Done -> Ask("WuOS est restauré", s.text, confirm = "Redémarrer WuOS", onConfirm = { Transfer.restart(context) }, onDismiss = {})
        is Step.Working -> AlertDialog(
            onDismissRequest = {},
            containerColor = Wu.elev2,
            text = { Text(s.text, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp) },
            confirmButton = {},
        )
        is Step.Message -> Ask("Sauvegarde et transfert", s.text, confirm = "OK", onConfirm = { step = null }, onDismiss = { step = null })
    }
}

/** Where « Sauvegarde vers le PC » is: one dialog at a time. */
private sealed interface PcStep {
    /** « Automatique » switched on: the password to keep. */
    data object AutoPassword : PcStep
    /** « Sauvegarder maintenant » without a kept password: asked for this once. */
    data object NowPassword : PcStep
    data class Files(val pc: Remote.Known, val files: List<PcBackup.PcFile>) : PcStep
    data class Working(val text: String) : PcStep
    data class Message(val text: String) : PcStep
}

/**
 * « Sauvegarde vers le PC »: the same encrypted file, sent to the paired PC
 * (WuLink keeps the newest 10, it can't read them). By hand, or each night
 * on the home Wi-Fi while charging, with the password kept encrypted here.
 * [onRestore]: a backup brought back, to open as a chosen file.
 */
@Composable
private fun PcBackupCard(busy: Boolean, onRestore: (ByteArray) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val pcs = remember { Remote.known(app) }
    var chosen by remember { mutableStateOf(PcBackupRun.pc(app) ?: pcs.singleOrNull()?.also { PcBackupRun.choose(app, it.id) }) }
    var auto by remember { mutableStateOf(PcBackupRun.auto(app)) }
    var last by remember { mutableStateOf(PcBackupRun.last(app)) }
    var lost by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf<PcStep?>(null) }
    val keychain = remember { Keychain(app) }

    // The kept password's state (the Keystore: off the main thread). Gone with the lock screen: said, switch off.
    LaunchedEffect(Unit) {
        val state = withContext(Dispatchers.IO) { runCatching { PcPassword.state(app) to PcPassword.wasLost(app) }.getOrNull() }
        if (state != null && auto && state.first != PcPassword.State.Ready) {
            withContext(Dispatchers.IO) { PcBackupRun.setAuto(app, false) }
            auto = false
            lost = true
        } else if (state?.second == true && !auto) lost = true
    }

    fun send(pc: Remote.Known, password: CharArray?) {
        step = PcStep.Working("Envoi de la sauvegarde à « ${pc.name} »…")
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val pw = password ?: PcPassword.load(app)
                if (pw == null) null else PcBackupRun.backup(app, pc, pw)
            }
            last = result ?: PcBackupRun.last(app)
            step = if (result == null) PcStep.NowPassword else PcStep.Message(if (result.ok) "Sauvegarde envoyée à « ${pc.name} »." else result.text)
        }
    }

    fun restore(pc: Remote.Known) {
        step = PcStep.Working("Recherche des sauvegardes sur « ${pc.name} »…")
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { PcBackupRun.list(app, pc) } }
            step = r.fold(
                onSuccess = { if (it.isEmpty()) PcStep.Message("Aucune sauvegarde de ce téléphone sur « ${pc.name} ».") else PcStep.Files(pc, it) },
                onFailure = { PcStep.Message(it.message ?: "Le PC ne répond pas.") },
            )
        }
    }

    fun fetch(pc: Remote.Known, file: PcBackup.PcFile) {
        step = PcStep.Working("Téléchargement de la sauvegarde…")
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { PcBackupRun.fetch(app, pc, file.name) } }
            r.fold(
                onSuccess = { step = null; onRestore(it) },
                onFailure = { step = PcStep.Message(it.message ?: "Le PC ne répond pas.") },
            )
        }
    }

    Text(
        "Sauvegarde vers le PC", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp,
        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 14.dp),
    )
    if (pcs.isEmpty()) {
        Say("Le même fichier chiffré, envoyé à ton PC par WuLink. Jumelle d'abord ton PC dans Télécommande (WuLink lancé sur le PC).")
        return
    }
    Say("Le même fichier chiffré, envoyé à ton PC par WuLink (Documents › WuOS Sauvegardes ; les 10 dernières). Le PC ne peut pas la lire. Sans les mots de passe du coffre : ceux-là partent avec « Exporter ».")
    pcs.forEach { pc ->
        val on = chosen?.id == pc.id
        Text(
            (if (on) "◉  " else "○  ") + pc.name,
            color = if (on) Wu.teal else Wu.text, fontFamily = Fonts.body, fontSize = 15.sp,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.RadioButton) { chosen = pc; PcBackupRun.choose(app, pc.id) }
                .padding(horizontal = 8.dp, vertical = 10.dp),
        )
    }
    val pc = chosen
    Toggle("Automatique (chaque nuit, Wi-Fi maison + en charge)", auto) { on ->
        when {
            busy || step != null -> {}
            !on -> { auto = false; scope.launch(Dispatchers.IO) { PcBackupRun.setAuto(app, false) } }
            pc == null -> step = PcStep.Message("Choisis d'abord le PC.")
            !keychain.deviceSecure() -> step = PcStep.Message("Il faut un code de verrouillage sur ce téléphone : c'est lui qui protège le mot de passe gardé pour la nuit.")
            else -> step = PcStep.AutoPassword
        }
    }
    if (lost) Say("Le code de verrouillage a été retiré (ou le mot de passe gardé s'est perdu) : l'automatique s'est arrêté. Rallume-le pour redonner le mot de passe.")
    last?.let { l ->
        val date = SimpleDateFormat("d MMMM 'à' HH:mm", Locale.FRANCE).format(Date(l.at))
        Text(
            "Dernière : $date · " + l.text,
            color = if (l.ok) Wu.text2 else Wu.danger, fontFamily = Fonts.body, fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
    Act("Sauvegarder maintenant", enabled = !busy && step == null && pc != null) {
        if (pc != null) { if (auto) send(pc, null) else step = PcStep.NowPassword }
    }
    Act("Restaurer depuis le PC", enabled = !busy && step == null && pc != null) { if (pc != null) restore(pc) }

    when (val s = step) {
        null -> {}
        PcStep.AutoPassword -> PasswordDialog(
            "Mot de passe des sauvegardes",
            "Le mot de passe reste chiffré dans ton téléphone ; il te sera demandé pour restaurer. Note-le : sans lui, les sauvegardes sont illisibles.",
            twice = true, onDismiss = { step = null },
        ) { pw ->
            step = PcStep.Working("Mise en place…")
            scope.launch {
                val ok = withContext(Dispatchers.IO) { PcPassword.save(app, pw).also { if (it) PcBackupRun.setAuto(app, true) } }
                auto = ok
                if (ok) lost = false
                step = if (ok) PcStep.Message("Chaque nuit, en charge sur le Wi-Fi de la maison, une sauvegarde partira vers « ${pc?.name} » s'il est allumé.")
                else PcStep.Message("Le mot de passe n'a pas pu être gardé (code de verrouillage ?). L'automatique reste éteint.")
            }
        }
        PcStep.NowPassword -> PasswordDialog(
            "Mot de passe de la sauvegarde",
            "Choisis-le bien et note-le : sans lui, la sauvegarde est illisible, même pour WuOS. Il sera demandé pour restaurer.",
            twice = true, onDismiss = { step = null },
        ) { pw -> if (pc != null) send(pc, pw) else { pw.fill(' '); step = null } }
        is PcStep.Files -> AlertDialog(
            onDismissRequest = { step = null },
            containerColor = Wu.elev2,
            title = { Text("Restaurer depuis « ${s.pc.name} »", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    s.files.forEach { f ->
                        val date = SimpleDateFormat("d MMMM yyyy 'à' HH:mm", Locale.FRANCE).format(Date(f.date))
                        val size = String.format(Locale.FRANCE, "%.1f Mo", f.size / 1_048_576.0)
                        Act("$date · $size") { fetch(s.pc, f) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { step = null }) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } },
        )
        is PcStep.Working -> AlertDialog(
            onDismissRequest = {},
            containerColor = Wu.elev2,
            text = { Text(s.text, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp) },
            confirmButton = {},
        )
        is PcStep.Message -> Ask("Sauvegarde vers le PC", s.text, confirm = "OK", onConfirm = { step = null }, onDismiss = { step = null })
    }
}

/** What the file holds, before « Remplacer ». */
private fun describe(s: Summary, bundle: Bundle): String {
    val date = SimpleDateFormat("d MMMM yyyy 'à' HH:mm", Locale.FRANCE).format(Date(s.createdAt))
    return buildString {
        append("Sauvegarde du ").append(date)
        if (s.phone.isNotBlank()) append(", faite sur ").append(s.phone)
        append(".\n\n• ").append(plural(s.apps, "app placée", "apps placées"))
        if (s.missing.isNotEmpty()) append(" (").append(s.missing.size).append(" à installer ici : ").append(names(s.missing, bundle)).append(")")
        append("\n• ").append(plural(s.words, "mot appris", "mots appris")).append(" par le clavier")
        append("\n• ").append(if (s.passwords == null) "sans les mots de passe" else plural(s.passwords, "mot de passe", "mots de passe"))
    }
}

/** The apps to install, by the names they had (ours by their name), a few then « … ». */
private fun names(pkgs: List<String>, bundle: Bundle): String {
    val shown = pkgs.take(8).map { pkg -> bundle.labels[pkg] ?: Family.apps.firstOrNull { it.pkg == pkg }?.name ?: pkg }
    return shown.joinToString(", ") + if (pkgs.size > shown.size) "…" else ""
}

private fun plural(n: Int, one: String, many: String) = if (n <= 1) "$n $one" else "$n $many"

@Composable
private fun Say(text: String) {
    Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
}

@Composable
private fun Act(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        text,
        color = if (enabled) Wu.teal else Wu.muted,
        fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp),
    )
}

@Composable
private fun Ask(title: String, text: String, confirm: String, danger: Boolean = false, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev2,
        title = { Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = if (danger) Wu.danger else Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold) } },
        dismissButton = if (confirm == "OK" || confirm == "Redémarrer WuOS") null else ({ TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } }),
    )
}

/** The backup's password: typed twice at export (8 characters at least, with how strong it is), once at import. */
@Composable
private fun PasswordDialog(title: String, text: String, twice: Boolean, onDismiss: () -> Unit, onDone: (CharArray) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val ok = if (twice) a.length >= BackupFile.MIN_PASSWORD && a == b else a.isNotEmpty()
    val colors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Wu.text, unfocusedTextColor = Wu.text, focusedBorderColor = Wu.teal, unfocusedBorderColor = Wu.line,
        focusedLabelColor = Wu.teal, unfocusedLabelColor = Wu.text2, cursorColor = Wu.teal,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev2,
        title = { Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
                OutlinedTextField(a, { a = it }, label = { Text("Mot de passe") }, singleLine = true, colors = colors,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (twice) {
                    if (a.isNotEmpty()) {
                        val (hint, color) = when (BackupFile.strength(a)) {
                            0 -> "Trop court : ${BackupFile.MIN_PASSWORD} caractères au moins" to Wu.danger
                            1 -> "Faible : allonge-le (une petite phrase, c'est l'idéal)" to Wu.danger
                            2 -> "Correct" to Wu.text2
                            else -> "Solide" to Wu.teal
                        }
                        Text(hint, color = color, fontFamily = Fonts.body, fontSize = 12.sp)
                    }
                    OutlinedTextField(b, { b = it }, label = { Text("Le même, encore") }, singleLine = true, colors = colors,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        isError = b.isNotEmpty() && a != b)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { val typed = a.toCharArray(); a = ""; b = ""; onDone(typed) }, enabled = ok) {
                Text("Continuer", color = if (ok) Wu.teal else Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } },
    )
}
