package app.wuos.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.view.WindowManager
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.passwords.Backup
import app.wuos.passwords.Csv
import app.wuos.passwords.Fresh
import app.wuos.passwords.Health
import app.wuos.passwords.Rescue
import app.wuos.passwords.Keychain
import app.wuos.passwords.Login
import app.wuos.passwords.MailCopy
import app.wuos.passwords.Plain
import app.wuos.passwords.UnlockActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What a dialog of « Mots de passe » is asking. */
private sealed interface PwAsk {
    data object Browsers : PwAsk
    data class ExportPhrase(val uri: Uri) : PwAsk
    data class RestorePhrase(val text: String) : PwAsk
    data class Imported(val count: Int, val csv: Uri?) : PwAsk
    data class Delete(val login: Login) : PwAsk
    data class Message(val text: String) : PwAsk
    class RescueCode(val texts: List<String>) : PwAsk
    data class ShowCode(val code: String) : PwAsk
    data object KeepOthersCode : PwAsk
}

/**
 * « Mots de passe »: WuOS's one vault, on the phone only. Opens after the
 * fingerprint; the list (search, add, change, delete, copy), Google's CSV
 * brought in, an encrypted backup, and the switch from Google to WuOS for
 * filling passwords in every app. No screenshot while it is shown.
 */
@Composable
fun PasswordsScreen(onBack: () -> Unit, onImported: (Int) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keychain = remember { Keychain(context) }
    var secure by remember { mutableStateOf(keychain.deviceSecure()) }
    var filling by remember { mutableStateOf(wuosFills(context)) }
    var open by remember { mutableStateOf(false) }
    var logins by remember { mutableStateOf<List<Login>>(emptyList()) }
    var broken by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Pair<Login?, Plain>?>(null) }
    var ask by remember { mutableStateOf<PwAsk?>(null) }
    var menu by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var health by remember { mutableStateOf<Health?>(null) }
    var newCode by remember { mutableStateOf<String?>(null) }
    var mail by remember { mutableStateOf<MailState?>(null) }
    var importing by remember { mutableStateOf<ImportStep?>(null) }

    // No screenshot, no preview in the recent apps, while the passwords are on screen.
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    fun reload() = scope.launch {
        val read = withContext(Dispatchers.IO) {
            // Logins kept before the code existed get their rescue seal, quietly (only if unlocked).
            runCatching { keychain.completeRescue() }
            runCatching { keychain.checkKeys(); keychain.logins() to keychain.health() }
        }
        read.onSuccess { logins = it.first; health = it.second; broken = false }.onFailure {
            // Only a real loss of key is « broken »; anything passing just says so (nothing changed).
            if (it is Keychain.Unreadable) broken = true else ask = PwAsk.Message(trouble(it))
        }
        // Then the copy off the phone, to the mailbox (only when it changed).
        if (read.isSuccess && health?.ready == true) mail = withContext(Dispatchers.IO) {
            val account = MailCopy.login(context)?.email
            if (account != null) MailCopy.push(context)
            MailState(account, MailCopy.sentAt(context))
        }
    }

    val unlocker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val then = pending
        pending = null
        if (r.resultCode == Activity.RESULT_OK) then?.invoke()
        else Toast.makeText(context, "Déverrouillage annulé", Toast.LENGTH_SHORT).show()
    }

    /** [action] now if the fingerprint was given less than 5 minutes ago, else after it. The check runs off the main thread. */
    fun unlocked(action: () -> Unit) {
        scope.launch {
            val state = withContext(Dispatchers.IO) { runCatching { keychain.isUnlocked() } }
            when {
                // The key is gone (lock screen removed): no fingerprint can help, the code de secours will.
                state.exceptionOrNull() is Keychain.Unreadable -> broken = true
                state.isFailure -> ask = PwAsk.Message(trouble(state.exceptionOrNull()!!))
                state.getOrDefault(false) -> action()
                else -> {
                    pending = action
                    unlocker.launch(Intent(context, UnlockActivity::class.java))
                }
            }
        }
    }

    /** Runs [block] away from the screen; [Keychain.Locked] asks for the fingerprint and tries again once. */
    fun work(block: suspend () -> Unit) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: Keychain.Locked) {
                unlocked { scope.launch { runCatching { withContext(Dispatchers.IO) { block() } }.onFailure { ask = PwAsk.Message(trouble(it)) } } }
            } catch (e: Keychain.Unreadable) {
                broken = true
                reload()
            } catch (e: Exception) {
                ask = PwAsk.Message(trouble(e))
            }
        }
    }

    /** Every copy within reach (this phone's, then the mailbox's, old codes' too): the code opens the first it can. */
    fun rescueFromCopy() = work {
        val texts = (runCatching { keychain.copies().map { it.first } }.getOrDefault(emptyList()) +
            runCatching { MailCopy.fetchAll(context) }.getOrDefault(emptyList())).distinct()
        if (texts.isNotEmpty()) ask = PwAsk.RescueCode(texts)
        else withContext(Dispatchers.Main) {
            ask = PwAsk.Message("Aucune copie trouvée sur ce téléphone ni dans la boîte mail. Ajoutez votre compte memocat.fr dans Mail, ou choisissez le fichier de la copie.")
        }
    }

    LaunchedEffect(secure) { if (secure) unlocked { open = true; reload() } }

    // Back from Android's settings: is WuOS the filler now? Away: locked again unless still within the 5 minutes.
    LifecycleResumeEffect(Unit) {
        secure = keychain.deviceSecure()
        filling = wuosFills(context)
        // The Keystore and the lock: off the main thread, never a frozen screen.
        if (open) scope.launch {
            if (!withContext(Dispatchers.IO) { runCatching { keychain.isUnlocked() }.getOrDefault(false) }) open = false
        }
        onPauseOrDispose { }
    }

    val chooseFiller = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { filling = wuosFills(context) }
    fun useWuos() {
        val choose = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:" + context.packageName))
        try { chooseFiller.launch(choose) } catch (e: ActivityNotFoundException) {
            runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
            Toast.makeText(context, "Paramètres › Mots de passe et comptes › Service préféré : WuOS", Toast.LENGTH_LONG).show()
        }
    }

    // Import: Google's CSV or a WuOS backup (read in memory only).
    /** A file chosen or shared to WuOS ([uri]), or its text: a WuOS copy, a backup, or a password CSV to tick. */
    fun importFrom(uri: Uri?, shared: String?) {
        work {
            val text = shared ?: readSmall(context, uri ?: return@work)
            if (Rescue.isFile(text)) { ask = PwAsk.RescueCode(listOf(text)); return@work }
            if (Backup.isBackup(text)) { ask = PwAsk.RestorePhrase(text); return@work }
            val found = Csv.logins(text) ?: run { ask = PwAsk.Message("Ce fichier n'est pas un export de mots de passe (CSV) ni une copie WuOS."); return@work }
            if (found.isEmpty()) { ask = PwAsk.Message("Ce fichier ne contient aucun mot de passe."); return@work }
            // Against the vault (needs the unlock: Locked asks for it and comes back here).
            val compared = keychain.compare(found)
            withContext(Dispatchers.Main) {
                if (compared.all { it.second == Fresh.SAME }) { importing = null; ask = PwAsk.Imported(0, uri) }
                else importing = ImportStep.Choose(compared, uri)
            }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) importFrom(uri, null) }
    // A file shared to WuOS (« Exporter » of Google or Chrome › WuOS): read once the vault is open.
    LaunchedEffect(open) { if (open) app.wuos.passwords.PasswordsInbox.take()?.let { (uri, text) -> importFrom(uri, text) } }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) ask = PwAsk.ExportPhrase(uri)
    }

    BackHandler(enabled = editing != null || importing != null) { if (importing != null) importing = null else editing = null }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Header("Mots de passe", onBack) {
            if (open) Box {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Plus d'options") { menu = true }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Plus d'options", tint = Wu.text)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(Wu.elev2)) {
                    MenuLine("Importer des mots de passe") { menu = false; importing = ImportStep.Sources }
                    MenuLine("Remplir dans Chrome et Nyx") { menu = false; ask = PwAsk.Browsers }
                    MenuLine("Exporter une sauvegarde chiffrée") {
                        menu = false
                        exporter.launch("wuos-mots-de-passe-" + SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date()) + ".wupw")
                    }
                    if (health?.ready == true) MenuLine("Voir le code de secours") {
                        menu = false
                        work { val code = keychain.rescueCode() ?: return@work; ask = PwAsk.ShowCode(code) }
                    }
                    MenuLine("Garder le code de secours d'un proche") { menu = false; ask = PwAsk.KeepOthersCode }
                    MenuLine("Récupérer avec le code de secours") { menu = false; rescueFromCopy() }
                    MenuLine("Restaurer depuis un fichier") { menu = false; importer.launch(arrayOf("*/*")) }
                    if (!filling) MenuLine("Utiliser WuOS à la place de Google", accent = true) { menu = false; useWuos() }
                }
            }
        }

        when {
            !secure -> Notice(
                "Mettez d'abord un verrouillage d'écran",
                "Vos mots de passe sont chiffrés avec le code ou l'empreinte du téléphone. S'ils étaient déjà là, ils ne sont pas perdus : remettez un verrouillage, puis votre code de secours les rendra.",
                "Ouvrir les réglages de sécurité",
            ) { runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) } }
            broken -> Notice(
                "Pas de panique : rien n'est perdu",
                "La clé du téléphone a changé (verrouillage d'écran retiré, par exemple). Entrez votre code de secours : WuOS remet tous vos mots de passe.",
                "Entrer mon code de secours",
            ) {
                rescueFromCopy()
            }
            !open -> Notice(
                "Mots de passe verrouillés",
                "Touchez le capteur d'empreinte (ou entrez le code du téléphone) pour les ouvrir pendant 5 minutes.",
                "Déverrouiller",
            ) { unlocked { open = true; reload() } }
            newCode != null -> CodeScreen(newCode!!, onNoted = {
                newCode = null
                work { keychain.markNoted(); withContext(Dispatchers.Main) { reload() } }
            })
            health?.ready == false -> RescueSetup(canRecover = logins.isEmpty(), onRecover = ::rescueFromCopy, onCreate = { own ->
                work { val code = keychain.setUpRescue(own); withContext(Dispatchers.Main) { newCode = code; reload() } }
            })
            importing is ImportStep.Sources -> ImportSources(
                onPick = { importer.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/octet-stream", "*/*")) },
                onCancel = { importing = null },
            )
            importing is ImportStep.Choose -> (importing as ImportStep.Choose).let { step ->
                ImportChoose(step.items, onCancel = { importing = null }) { chosen ->
                    work {
                        val n = keychain.merge(chosen)
                        // Done once: the list stops offering Google's import (it stays in ⋮).
                        context.getSharedPreferences("passwords", Context.MODE_PRIVATE).edit().putBoolean("imported", true).apply()
                        withContext(Dispatchers.Main) { importing = null; reload() }
                        ask = PwAsk.Imported(n, step.file)
                    }
                }
            }
            editing != null -> Editor(
                editing!!,
                onCancel = { editing = null },
                onDelete = { l -> ask = PwAsk.Delete(l) },
                onSave = { id, p -> work { if (id == null) keychain.add(p) else keychain.put(p, id); withContext(Dispatchers.Main) { editing = null; reload() } } },
            )
            else -> VaultList(
                logins, query, filling, health, mail,
                imported = logins.size >= 20 || context.getSharedPreferences("passwords", Context.MODE_PRIVATE).getBoolean("imported", false),
                onShowCode = { work { val code = keychain.rescueCode() ?: return@work; ask = PwAsk.ShowCode(code) } },
                onImport = { importing = ImportStep.Sources },
                onQuery = { query = it },
                onUseWuos = ::useWuos,
                onOpen = { l -> work { val p = keychain.reveal(l); withContext(Dispatchers.Main) { editing = l to p } } },
                onCopy = { l -> work { val p = keychain.reveal(l); withContext(Dispatchers.Main) { copySecret(context, p.password) } } },
                onAdd = { editing = null to Plain("") },
            )
        }
    }

    when (val a = ask) {
        null -> {}
        PwAsk.Browsers -> InfoDialog("Remplir dans Chrome et Nyx", BROWSERS_HELP, confirm = "OK", onConfirm = { ask = null }, onDismiss = { ask = null })
        is PwAsk.ExportPhrase -> PhraseDialog(
            "Sauvegarde chiffrée",
            "Choisissez une phrase secrète (10 caractères au moins). Sans elle, la sauvegarde ne pourra jamais être ouverte, même par WuOS.",
            twice = true, onDismiss = { ask = null },
        ) { phrase ->
            ask = null
            work {
                val text = Backup.seal(Json.encodeToString(ListSerializer(Plain.serializer()), keychain.all()), phrase)
                phrase.fill(' ')
                context.contentResolver.openOutputStream(a.uri, "wt")?.use { it.write(text.toByteArray()) } ?: error("write")
                ask = PwAsk.Message("Sauvegarde enregistrée. Gardez-la hors du téléphone (clé USB, ordinateur).")
            }
        }
        is PwAsk.RestorePhrase -> PhraseDialog(
            "Restaurer une sauvegarde", "Entrez la phrase secrète de cette sauvegarde.", twice = false, onDismiss = { ask = null },
        ) { phrase ->
            ask = null
            work {
                val json = Backup.open(a.text, phrase)
                phrase.fill(' ')
                if (json == null) { ask = PwAsk.Message("Phrase incorrecte, ou fichier abîmé."); return@work }
                // A backup may be older: what is already here stays as it is.
                val n = keychain.merge(Json.decodeFromString(ListSerializer(Plain.serializer()), json), replace = false)
                withContext(Dispatchers.Main) { reload() }
                ask = PwAsk.Imported(n, null)
            }
        }
        is PwAsk.Imported -> InfoDialog(
            when (a.count) { 0 -> "Tout est déjà dans WuOS"; 1 -> "1 mot de passe ajouté"; else -> "${a.count} mots de passe ajoutés" },
            if (a.csv != null) "Ce fichier n'est pas chiffré : n'importe qui pourrait le lire. Supprimez-le maintenant." else "Ils sont dans votre coffre WuOS.",
            confirm = if (a.csv != null) "Supprimer le fichier" else "OK",
            onConfirm = {
                ask = null
                if (a.csv != null) {
                    val gone = runCatching { DocumentsContract.deleteDocument(context.contentResolver, a.csv) }.getOrDefault(false)
                    Toast.makeText(context, if (gone) "Fichier supprimé" else "Supprimez-le dans vos fichiers (Fold-Up)", Toast.LENGTH_LONG).show()
                }
                onImported(a.count)
            },
            onDismiss = { ask = null; onImported(a.count) },
        )
        is PwAsk.Delete -> InfoDialog(
            "Supprimer « ${a.login.title} » ?", "Ce mot de passe sera effacé du coffre. Ce n'est pas réversible.",
            confirm = "Supprimer", danger = true,
            onConfirm = { ask = null; work { keychain.delete(a.login.id); withContext(Dispatchers.Main) { editing = null; reload() } } },
            onDismiss = { ask = null },
        )
        is PwAsk.Message -> InfoDialog("Mots de passe", a.text, confirm = "OK", onConfirm = { ask = null }, onDismiss = { ask = null })
        is PwAsk.RescueCode -> CodeDialog(onDismiss = { ask = null }) { code ->
            ask = null
            work {
                val n = keychain.restore(a.texts, code)
                if (n == null) { ask = PwAsk.Message("Ce code n'ouvre aucune copie trouvée. Vérifiez-le lettre par lettre."); return@work }
                ask = PwAsk.Message(when (n) { 0 -> "Tout était déjà là."; 1 -> "1 mot de passe récupéré."; else -> "$n mots de passe récupérés. Tout est revenu." })
                withContext(Dispatchers.Main) { broken = false; unlocked { open = true; reload() } }
            }
        }
        is PwAsk.KeepOthersCode -> OthersCodeDialog(onDismiss = { ask = null }) { name, code ->
            ask = null
            work {
                keychain.put(Plain(
                    title = "Code de secours · $name", password = Rescue.normalize(code),
                    note = "Le code qui remet les mots de passe WuOS de $name sur un nouveau téléphone (Mots de passe › Récupérer avec le code de secours).",
                ))
                withContext(Dispatchers.Main) { reload() }
                ask = PwAsk.Message("Le code de $name est gardé dans votre coffre, chiffré. Si $name perd son téléphone, vous pourrez le lui redonner.")
            }
        }
        is PwAsk.ShowCode -> AlertDialog(
            onDismissRequest = { ask = null },
            containerColor = Wu.elev2,
            title = { Text("Votre code de secours", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(Rescue.normalize(a.code), color = Wu.teal, fontFamily = Fonts.digits, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                    Text("Gardez-le sur papier, avec vos papiers importants. Il remet tous vos mots de passe sur n'importe quel téléphone WuOS.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
                    CodeActions(a.code)
                }
            },
            confirmButton = { TextButton(onClick = { ask = null }) { Text("Fermer", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold) } },
        )
    }
}

private fun wuosFills(context: Context): Boolean =
    runCatching { context.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() == true }.getOrDefault(false)

private fun trouble(e: Throwable): String = when (e) {
    is Keychain.Locked -> "Déverrouillage annulé."
    is Keychain.Unreadable -> "Le coffre ne peut pas être lu. Rien n'a été modifié."
    is Keychain.Busy -> "Le coffre est occupé un instant. Rien n'a été modifié : réessayez."
    else -> "Ça n'a pas marché. Rien n'a été modifié."
}

/** A small file read in memory (5 Mo at most). */
private fun readSmall(context: Context, uri: Uri): String =
    context.contentResolver.openInputStream(uri)?.use { input ->
        val bytes = input.readNBytesCompat(5 * 1024 * 1024 + 1)
        require(bytes.size <= 5 * 1024 * 1024) { "too big" }
        String(bytes)
    } ?: error("read")

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < max) {
        val r = read(buf, 0, minOf(buf.size, max - out.size()))
        if (r < 0) break
        out.write(buf, 0, r)
    }
    return out.toByteArray()
}

/** Copied as « sensitive » (Android hides it in its preview), wiped after 45 seconds. */
private fun copySecret(screen: Context, secret: String, said: String = "Mot de passe copié (effacé dans 45 s)") {
    // The application, not the screen: the wipe 45 s later holds nothing that should be let go.
    val context = screen.applicationContext
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(CLIP_LABEL, secret)
    clip.description.extras = PersistableBundle().apply {
        putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
    }
    cm.setPrimaryClip(clip)
    Toast.makeText(context, said, Toast.LENGTH_SHORT).show()
    Handler(Looper.getMainLooper()).postDelayed({
        runCatching {
            val label = cm.primaryClipDescription?.label
            // Unreadable (WuOS not in front) or still ours: wiped.
            if (label == null || label == CLIP_LABEL) {
                if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }, 45_000)
}

private const val CLIP_LABEL = "WuOS mot de passe"

// ------------------------------------------------------------------ list

/** From how many the list is shown by letter (folded). */
private const val GROUP_FROM = 12

/** The letter a login is filed under: its name's first letter, accents off; « # » for the rest. */
private fun letterOf(title: String): String {
    val c = java.text.Normalizer.normalize(title.trim().take(1), java.text.Normalizer.Form.NFD).firstOrNull()?.uppercaseChar() ?: return "#"
    return if (c in 'A'..'Z') c.toString() else "#"
}

@Composable
private fun VaultList(
    logins: List<Login>, query: String, filling: Boolean, health: Health?, mail: MailState?,
    imported: Boolean,
    onShowCode: () -> Unit,
    onImport: () -> Unit,
    onQuery: (String) -> Unit, onUseWuos: () -> Unit, onOpen: (Login) -> Unit, onCopy: (Login) -> Unit, onAdd: () -> Unit,
) {
    val q = query.trim().lowercase()
    val shown = if (q.isEmpty()) logins else logins.filter { l -> listOf(l.title, l.site, l.app, l.username).any { q in it.lowercase() } }
    var unfolded by remember { mutableStateOf<Set<String>>(emptySet()) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { SearchField(query, onQuery, "Rechercher un site, une appli…") }
            item { if (filling) FillingBanner() else Activation(onUseWuos) }
            if (health != null) item { Protection(health, mail, onShowCode) }
            // Bringing the passwords in, in sight until done once (then only in ⋮): big while the vault is nearly empty.
            if (!imported) item { ImportCard(big = logins.size < 5, onImport) }
            // Many: by letter, each letter folded or unfolded; a search shows its finds flat.
            val grouped = q.isEmpty() && shown.size > GROUP_FROM
            val groups = if (grouped) shown.groupBy { letterOf(it.title) }.toSortedMap() else sortedMapOf()
            item {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (logins.isEmpty()) "Aucun mot de passe pour l'instant" else "${shown.size} mot${if (shown.size > 1) "s" else ""} de passe",
                        color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                        modifier = Modifier.weight(1f).padding(start = 2.dp).semantics { heading() },
                    )
                    if (grouped) TextButton(onClick = { unfolded = if (unfolded.size == groups.size) emptySet() else groups.keys }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (unfolded.size == groups.size) "Tout replier" else "Tout déplier", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    }
                }
            }
            if (!grouped) items(shown, key = { it.id }) { l -> LoginRow(l, onOpen = { onOpen(l) }, onCopy = { onCopy(l) }) }
            else groups.forEach { (letter, list) ->
                val open = letter in unfolded
                item(key = "letter-$letter") {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).background(Wu.elev2)
                            .clickable(onClickLabel = if (open) "Replier" else "Déplier") { unfolded = if (open) unfolded - letter else unfolded + letter }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(letter, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.width(36.dp))
                        Text("${list.size}", color = Wu.text2, fontFamily = Fonts.body, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Text(if (open) "▾" else "▸", color = Wu.text, fontSize = 20.sp)
                    }
                }
                if (open) items(list, key = { it.id }) { l -> LoginRow(l, onOpen = { onOpen(l) }, onCopy = { onCopy(l) }) }
            }
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(20.dp).size(60.dp).clip(RoundedCornerShape(18.dp)).background(Wu.teal)
                .clickable(role = Role.Button, onClickLabel = "Ajouter un mot de passe", onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Add, contentDescription = "Ajouter un mot de passe", tint = Wu.onTeal, modifier = Modifier.size(28.dp)) }
    }
}

@Composable
private fun LoginRow(l: Login, onOpen: () -> Unit, onCopy: () -> Unit) {
    val color = Wu.drawerColor(l.title.hashCode())
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(14.dp)).background(Wu.surface)
            .clickable(onClickLabel = "Voir et modifier", onClick = onOpen).padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
            Text(l.title.take(1).uppercase(), color = color, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
        Column(Modifier.weight(1f)) {
            Text(l.title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(l.username.ifEmpty { l.site.ifEmpty { l.app } }, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onCopy, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Copier", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
    }
}

@Composable
private fun FillingBanner() {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.teal.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.Lock, contentDescription = null, tint = Wu.teal, modifier = Modifier.size(18.dp))
        Text("WuOS remplit vos mots de passe", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Medium, fontSize = 14.sp)
    }
}

/** Google still fills: why and how to switch (the mock-up's screen 5). */
@Composable
private fun Activation(onUseWuos: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Wu.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = Wu.cyan, modifier = Modifier.size(20.dp))
            Text("Google remplit encore vos mots de passe", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                modifier = Modifier.semantics { heading() })
        }
        Text("Passez à WuOS : tout reste sur ce téléphone, rien chez Google.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
        Step(1, "Touchez le bouton ci-dessous")
        Step(2, "Choisissez « WuOS » dans la liste")
        Step(3, "Facultatif : importez le fichier de Google (menu ⋮)")
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(Wu.teal)
                .clickable(role = Role.Button, onClick = onUseWuos).padding(12.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Utiliser WuOS à la place de Google", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
        Text("Si rien ne s'ouvre (Xiaomi) : Paramètres › Mots de passe et comptes › Service préféré.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(if (n < 3) Wu.teal else Wu.elev3), contentAlignment = Alignment.Center) {
            Text("$n", color = if (n < 3) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Text(text, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp)
    }
}

@Composable
private fun Notice(title: String, text: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(32.dp))
        Box(Modifier.size(72.dp).clip(CircleShape).background(Wu.teal.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = Wu.teal, modifier = Modifier.size(34.dp))
        }
        Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.semantics { heading() })
        Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp)
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(Wu.teal)
                .clickable(role = Role.Button, onClick = onAction).padding(12.dp),
            contentAlignment = Alignment.Center,
        ) { Text(action, color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
    }
}

@Composable
private fun MenuLine(text: String, accent: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, color = if (accent) Wu.teal else Wu.text, fontFamily = Fonts.body, fontSize = 15.sp) },
        onClick = onClick,
    )
}

// ------------------------------------------------------------------ safety net

/** Where the copy off the phone stands: the account it goes to (null: none in WuMail), when it last got there. */
private data class MailState(val account: String?, val sentAt: Long?)

/** One line on how safe the passwords are; a gentle nudge while the code isn't written down. */
@Composable
private fun Protection(h: Health, mail: MailState?, onShowCode: () -> Unit) {
    val ok = h.ready && h.noted && h.missing == 0
    val day = SimpleDateFormat("d MMM 'à' HH:mm", Locale.FRANCE)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (ok) Wu.surface else Wu.cyan.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            when {
                !h.noted -> "Notez votre code de secours"
                h.missing > 0 -> "Copie de secours à compléter"
                else -> "Mots de passe protégés"
            },
            color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        )
        Text(
            when {
                !h.noted -> "C'est la seule clé pour tout récupérer si le téléphone change ou se perd."
                h.missing > 0 -> "${h.missing} mot(s) de passe seront ajoutés à la copie au prochain déverrouillage."
                h.lastCopy != null -> "Copie de secours sur ce téléphone : " + day.format(Date(h.lastCopy))
                else -> "Copie de secours prête."
            },
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
        )
        if (h.ready && mail != null) Text(
            when {
                mail.account == null -> "Pour une copie hors du téléphone : ajoutez votre compte memocat.fr dans Mail."
                mail.sentAt != null -> "Copie dans la boîte mail (${mail.account}) : " + day.format(Date(mail.sentAt))
                else -> "Copie dans la boîte mail : pas encore envoyée (elle part dès que le réseau répond)."
            },
            color = if (mail.account == null) Wu.cyan else Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
        )
        if (!h.noted) TextButton(onClick = onShowCode, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Voir mon code", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The first time: why a code, then made by WuOS (advised) or chosen by the person. [onCreate]: null = made by WuOS. */
@Composable
private fun RescueSetup(canRecover: Boolean, onRecover: () -> Unit, onCreate: (String?) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    Column {
        Notice(
            "Protégez vos mots de passe",
            "Il faut un code de secours. Notez-le une fois sur papier : si le téléphone est perdu, changé ou réinitialisé, ce code remet tous vos mots de passe. Rien d'autre à faire ensuite, la copie se fait toute seule.",
            "Générer mon code (conseillé)",
        ) { onCreate(null) }
        // A new phone (nothing here yet): the old passwords can come back with the old code.
        if (canRecover) TextButton(onClick = onRecover, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 24.dp)) {
            Text("J'ai déjà un code de secours : récupérer mes mots de passe", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        TextButton(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 24.dp)) {
            Text("Choisir mon propre code", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }
    if (choosing) OwnCodeDialog(onDismiss = { choosing = false }) { own -> choosing = false; onCreate(own) }
}

/** A code of one's own, seen while typed (a mistake here would lock the safety net); « Générer » fills one in. */
@Composable
private fun OwnCodeDialog(onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    val left = Rescue.MIN_OWN - Rescue.normalize(code).count { it != '-' }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev2,
        title = { Text("Mon code de secours", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Une phrase que vous retiendrez : 5 mots ou plus, c'est le mieux (${Rescue.MIN_OWN} lettres ou chiffres au moins, variés). Majuscules, espaces et tirets ne comptent pas.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
                OutlinedTextField(code, { code = it }, label = { Text("Code de secours") }, colors = fieldColors(), minLines = 2,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                Text(if (left > 0) "Encore $left caractère${if (left > 1) "s" else ""}" else "Bien. Vous le reverrez juste après pour le noter.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
                TextButton(onClick = { code = Rescue.newCode() }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Générer un code à la place", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(code); code = "" }, enabled = left <= 0) {
                Text("Utiliser ce code", color = if (left <= 0) Wu.teal else Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } },
    )
}

/** The code, big and spaced, to copy on paper; « Je l'ai noté » closes it. */
@Composable
private fun CodeScreen(code: String, onNoted: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Votre code de secours", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.semantics { heading() })
        Text("Recopiez-le sur une feuille, à garder avec vos papiers importants.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Wu.surface).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Rescue.normalize(code).split("-").chunked(3).forEach { line ->
                Text(line.joinToString("  "), color = Wu.teal, fontFamily = Fonts.digits, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, letterSpacing = 2.sp)
            }
            CodeActions(code)
        }
        Text(
            (if (Rescue.looksLikeCode(code)) "Il n'y a ni 0, ni O, ni 1, ni I, ni L : pas de confusion possible. " else "") + "Vous pourrez le revoir dans le menu ⋮, après l'empreinte.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
        )
        Text("Un deuxième filet : sur le téléphone de votre proche, Mots de passe › ⋮ › « Garder le code de secours d'un proche », et tapez-le une fois.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(Wu.teal)
                .clickable(role = Role.Button, onClick = onNoted).padding(12.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Je l'ai noté", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
    }
}

/**
 * Under the code: « Copier » (marked sensitive, wiped after 45 s; no free selection, which would keep it)
 * and « Note Kit-nNote » (a new note with the code, after a warning: a note isn't sealed like the vault).
 */
@Composable
private fun CodeActions(code: String) {
    val context = LocalContext.current
    var warn by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { copySecret(context, Rescue.normalize(code), "Code copié (effacé dans 45 s)") }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Copier", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        TextButton(onClick = { warn = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Note Kit-nNote", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }
    if (warn) AlertDialog(
        onDismissRequest = { warn = false },
        containerColor = Wu.elev2,
        title = { Text("Garder le code dans Kit-nNote ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                "Kit-nNote crée une note avec votre code. Attention : la note n'est pas chiffrée comme le coffre. Quelqu'un qui ouvre Kit-nNote sur ce téléphone déverrouillé pourra la lire, et si vos notes sont sauvegardées ou synchronisées ailleurs, le code part avec. Le papier reste le plus sûr ; la note est un filet de plus.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = { warn = false; noteInKitnNote(context, code) }) {
                Text("Créer la note", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = { warn = false }) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } },
    )
}

/** Kit-nNote makes a new note of a text shared to it (its title from the subject). Only Kit-nNote, never another app. */
private fun noteInKitnNote(context: Context, code: String) {
    val day = SimpleDateFormat("d MMMM yyyy", Locale.FRANCE).format(Date())
    val text = "Code de secours WuOS\n\n" + Rescue.normalize(code) + "\n\n" +
        "Il remet tous mes mots de passe WuOS sur un nouveau téléphone : Mots de passe › Récupérer avec le code de secours.\n" +
        "Créé le $day. Ne pas le donner à quelqu'un d'autre."
    // Only to the real Kit-nNote: an app merely taking its name gets nothing.
    if (!app.wuos.apps.FamilyTrust.isFamily(context, app.wuos.apps.Family.NOTES)) {
        Toast.makeText(context, "Kit-nNote n'est pas installé, ou pas la vraie (Applications › Kit-nNote)", Toast.LENGTH_LONG).show()
        return
    }
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(app.wuos.apps.Family.NOTES)
        .putExtra(Intent.EXTRA_SUBJECT, "Code de secours WuOS")
        .putExtra(Intent.EXTRA_TEXT, text)
    try {
        context.startActivity(send)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "Kit-nNote n'est pas installé (Applications › Kit-nNote)", Toast.LENGTH_LONG).show()
    }
}

/** A close one's code, typed once with them: kept in this vault like a password (never offered to an app). */
@Composable
private fun OthersCodeDialog(onDismiss: () -> Unit, onDone: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val ok = name.isNotBlank() && Rescue.acceptable(code)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev2,
        title = { Text("Code de secours d'un proche", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Son téléphone l'affiche (Mots de passe › ⋮ › Voir le code de secours). Tapez-le ici une fois : il sera gardé chiffré dans votre coffre.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
                OutlinedTextField(name, { name = it }, label = { Text("Prénom") }, singleLine = true, colors = fieldColors())
                OutlinedTextField(code, { code = it }, label = { Text("Son code de secours") }, singleLine = true, colors = fieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters))
                if (code.isNotEmpty() && !Rescue.acceptable(code)) Text("${Rescue.MIN_OWN} lettres ou chiffres au moins", color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(name.trim(), code); code = "" }, enabled = ok) {
                Text("Garder", color = if (ok) Wu.teal else Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } },
    )
}

@Composable
private fun CodeDialog(onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    val ok = Rescue.acceptable(code)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev2,
        title = { Text("Code de secours", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Le code noté sur votre feuille. Majuscules, tirets et espaces : comme vous voulez.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
                OutlinedTextField(code, { code = it }, label = { Text("Code") }, singleLine = true, colors = fieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters))
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(code); code = "" }, enabled = ok) {
                Text("Récupérer", color = if (ok) Wu.teal else Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } },
    )
}

// ------------------------------------------------------------------ editor

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Wu.text, unfocusedTextColor = Wu.text, cursorColor = Wu.teal,
    focusedBorderColor = Wu.teal, unfocusedBorderColor = Wu.line, focusedLabelColor = Wu.teal, unfocusedLabelColor = Wu.text2,
)

@Composable
private fun Editor(start: Pair<Login?, Plain>, onCancel: () -> Unit, onDelete: (Login) -> Unit, onSave: (String?, Plain) -> Unit) {
    val (login, plain) = start
    var title by remember { mutableStateOf(plain.title) }
    var site by remember { mutableStateOf(plain.site) }
    var user by remember { mutableStateOf(plain.username) }
    var password by remember { mutableStateOf(plain.password) }
    var note by remember { mutableStateOf(plain.note) }
    var shown by remember { mutableStateOf(false) }
    val ready = password.isNotEmpty() && (title.isNotBlank() || site.isNotBlank())

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (login == null) "Nouveau mot de passe" else "Modifier", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp,
            modifier = Modifier.semantics { heading() })
        OutlinedTextField(title, { title = it }, label = { Text("Nom") }, singleLine = true, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(site, { site = it }, label = { Text("Site web (ex. memocat.fr)") }, singleLine = true, colors = fieldColors(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
        if (plain.app.isNotEmpty()) Text("Appli : ${plain.app}", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
        OutlinedTextField(user, { user = it }, label = { Text("Identifiant") }, singleLine = true, colors = fieldColors(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            password, { password = it }, label = { Text("Mot de passe") }, singleLine = true, colors = fieldColors(),
            visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                TextButton(onClick = { shown = !shown }) { Text(if (shown) "Cacher" else "Voir", color = Wu.teal, fontFamily = Fonts.body) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { password = strongPassword(); shown = true }) {
            Text("Générer un mot de passe solide", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
        }
        OutlinedTextField(note, { note = it }, label = { Text("Note (chiffrée)") }, colors = fieldColors(), minLines = 2, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (login != null) TextButton(onClick = { onDelete(login) }) { Text("Supprimer", color = Wu.danger, fontFamily = Fonts.body) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) }
            Box(
                Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(if (ready) Wu.teal else Wu.elev3)
                    .clickable(enabled = ready, role = Role.Button) { onSave(login?.id, Plain(title, site, plain.app, user, password, note)) }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Enregistrer", color = if (ready) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** 20 characters, without the ones easy to mix up (0/O, 1/l/I). */
private fun strongPassword(): String {
    val chars = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789-_.!?@#%+="
    val rnd = SecureRandom()
    return String(CharArray(20) { chars[rnd.nextInt(chars.length)] })
}

// ------------------------------------------------------------------ dialogs

@Composable
private fun InfoDialog(title: String, text: String, confirm: String, danger: Boolean = false, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev2,
        title = { Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = if (danger) Wu.danger else Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold) } },
        dismissButton = if (confirm == "OK") null else ({ TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } }),
    )
}

@Composable
private fun PhraseDialog(title: String, text: String, twice: Boolean, onDismiss: () -> Unit, onDone: (CharArray) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val ok = if (twice) a.length >= 10 && a == b else a.isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev2,
        title = { Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
                OutlinedTextField(a, { a = it }, label = { Text("Phrase secrète") }, singleLine = true, colors = fieldColors(),
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (twice) {
                    OutlinedTextField(b, { b = it }, label = { Text("La même, encore") }, singleLine = true, colors = fieldColors(),
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        isError = b.isNotEmpty() && a != b)
                    if (a.isNotEmpty() && a.length < 10) Text("Encore ${10 - a.length} caractères au moins", color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(a.toCharArray()); a = ""; b = "" }, enabled = ok) {
                Text("Continuer", color = if (ok) Wu.teal else Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } },
    )
}
