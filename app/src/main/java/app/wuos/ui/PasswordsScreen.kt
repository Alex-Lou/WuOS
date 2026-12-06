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
import app.wuos.passwords.Keychain
import app.wuos.passwords.Login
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
    data object ImportHelp : PwAsk
    data class ExportPhrase(val uri: Uri) : PwAsk
    data class RestorePhrase(val text: String) : PwAsk
    data class Imported(val count: Int, val csv: Uri?) : PwAsk
    data class Delete(val login: Login) : PwAsk
    data class Message(val text: String) : PwAsk
}

/**
 * « Mots de passe »: WuOS's one vault, on the phone only. Opens after the
 * fingerprint; the list (search, add, change, delete, copy), Google's CSV
 * brought in, an encrypted backup, and the switch from Google to WuOS for
 * filling passwords in every app. No screenshot while it is shown.
 */
@Composable
fun PasswordsScreen(onBack: () -> Unit) {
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

    // No screenshot, no preview in the recent apps, while the passwords are on screen.
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    fun reload() = scope.launch {
        val read = withContext(Dispatchers.IO) { runCatching { keychain.logins() } }
        read.onSuccess { logins = it; broken = false }.onFailure { broken = true }
    }

    val unlocker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val then = pending
        pending = null
        if (r.resultCode == Activity.RESULT_OK) then?.invoke()
    }

    /** [action] now if the fingerprint was given less than 5 minutes ago, else after it. */
    fun unlocked(action: () -> Unit) {
        val ok = runCatching { keychain.isUnlocked() }.getOrDefault(false)
        if (ok) action() else {
            pending = action
            unlocker.launch(Intent(context, UnlockActivity::class.java))
        }
    }

    /** Runs [block] away from the screen; [Keychain.Locked] asks for the fingerprint and tries again once. */
    fun work(block: suspend () -> Unit) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: Keychain.Locked) {
                unlocked { scope.launch { runCatching { withContext(Dispatchers.IO) { block() } }.onFailure { ask = PwAsk.Message(trouble(it)) } } }
            } catch (e: Exception) {
                ask = PwAsk.Message(trouble(e))
            }
        }
    }

    LaunchedEffect(secure) { if (secure) unlocked { open = true; reload() } }

    // Back from Android's settings: is WuOS the filler now? Away: locked again unless still within the 5 minutes.
    LifecycleResumeEffect(Unit) {
        secure = keychain.deviceSecure()
        filling = wuosFills(context)
        if (open && !runCatching { keychain.isUnlocked() }.getOrDefault(false)) open = false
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
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        work {
            val text = readSmall(context, uri)
            if (Backup.isBackup(text)) { ask = PwAsk.RestorePhrase(text); return@work }
            val found = Csv.google(text) ?: run { ask = PwAsk.Message("Ce fichier n'est ni l'export de Google ni une sauvegarde WuOS."); return@work }
            val n = keychain.merge(found)
            withContext(Dispatchers.Main) { reload() }
            ask = PwAsk.Imported(n, uri)
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) ask = PwAsk.ExportPhrase(uri)
    }

    BackHandler(enabled = editing != null) { editing = null }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Header("Mots de passe", onBack) {
            if (open) Box {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Plus d'options") { menu = true }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Plus d'options", tint = Wu.text)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.background(Wu.elev2)) {
                    MenuLine("Importer depuis Google (CSV)") { menu = false; ask = PwAsk.ImportHelp }
                    MenuLine("Exporter une sauvegarde chiffrée") {
                        menu = false
                        exporter.launch("wuos-mots-de-passe-" + SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date()) + ".wupw")
                    }
                    MenuLine("Restaurer une sauvegarde") { menu = false; importer.launch(arrayOf("*/*")) }
                    if (!filling) MenuLine("Utiliser WuOS à la place de Google", accent = true) { menu = false; useWuos() }
                }
            }
        }

        when {
            !secure -> Notice(
                "Mettez d'abord un verrouillage d'écran",
                "Vos mots de passe sont chiffrés avec le code ou l'empreinte du téléphone. Sans verrouillage, WuOS ne peut pas les garder en sécurité.",
                "Ouvrir les réglages de sécurité",
            ) { runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) } }
            broken -> Notice(
                "Le coffre ne peut plus être ouvert",
                "La clé du téléphone a changé (verrouillage d'écran retiré ?). Rien n'a été effacé. Restaurez une sauvegarde chiffrée pour retrouver vos mots de passe.",
                "Restaurer une sauvegarde",
            ) { importer.launch(arrayOf("*/*")) }
            !open -> Notice(
                "Mots de passe verrouillés",
                "Touchez le capteur d'empreinte (ou entrez le code du téléphone) pour les ouvrir pendant 5 minutes.",
                "Déverrouiller",
            ) { unlocked { open = true; reload() } }
            editing != null -> Editor(
                editing!!,
                onCancel = { editing = null },
                onDelete = { l -> ask = PwAsk.Delete(l) },
                onSave = { id, p -> work { keychain.put(p, id); withContext(Dispatchers.Main) { editing = null; reload() } } },
            )
            else -> VaultList(
                logins, query, filling,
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
        PwAsk.ImportHelp -> InfoDialog(
            "Importer depuis Google",
            "1. Sur un ordinateur ou dans Chrome : passwords.google.com › Paramètres › Exporter les mots de passe.\n" +
                "2. Mettez le fichier sur le téléphone, puis choisissez-le ici.\n" +
                "3. Ensuite, supprimez le fichier : il n'est pas chiffré.",
            confirm = "Choisir le fichier", onConfirm = { ask = null; importer.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*")) },
            onDismiss = { ask = null },
        )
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
                val n = keychain.merge(Json.decodeFromString(ListSerializer(Plain.serializer()), json))
                withContext(Dispatchers.Main) { reload() }
                ask = PwAsk.Imported(n, null)
            }
        }
        is PwAsk.Imported -> InfoDialog(
            if (a.count == 1) "1 mot de passe ajouté" else "${a.count} mots de passe ajoutés",
            if (a.csv != null) "Le fichier de Google n'est pas chiffré : supprimez-le maintenant." else "Ils sont dans votre coffre WuOS.",
            confirm = if (a.csv != null) "Supprimer le fichier" else "OK",
            onConfirm = {
                ask = null
                if (a.csv != null) {
                    val gone = runCatching { DocumentsContract.deleteDocument(context.contentResolver, a.csv) }.getOrDefault(false)
                    Toast.makeText(context, if (gone) "Fichier supprimé" else "Supprimez-le dans vos fichiers (Fold-Up)", Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = { ask = null },
        )
        is PwAsk.Delete -> InfoDialog(
            "Supprimer « ${a.login.title} » ?", "Ce mot de passe sera effacé du coffre. Ce n'est pas réversible.",
            confirm = "Supprimer", danger = true,
            onConfirm = { ask = null; work { keychain.delete(a.login.id); withContext(Dispatchers.Main) { editing = null; reload() } } },
            onDismiss = { ask = null },
        )
        is PwAsk.Message -> InfoDialog("Mots de passe", a.text, confirm = "OK", onConfirm = { ask = null }, onDismiss = { ask = null })
    }
}

private fun wuosFills(context: Context): Boolean =
    runCatching { context.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() == true }.getOrDefault(false)

private fun trouble(e: Throwable): String = when (e) {
    is Keychain.Locked -> "Déverrouillage annulé."
    is Keychain.Unreadable -> "Le coffre ne peut pas être lu. Rien n'a été modifié."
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
private fun copySecret(context: Context, secret: String) {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(CLIP_LABEL, secret)
    clip.description.extras = PersistableBundle().apply {
        putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
    }
    cm.setPrimaryClip(clip)
    Toast.makeText(context, "Mot de passe copié (effacé dans 45 s)", Toast.LENGTH_SHORT).show()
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

@Composable
private fun VaultList(
    logins: List<Login>, query: String, filling: Boolean,
    onQuery: (String) -> Unit, onUseWuos: () -> Unit, onOpen: (Login) -> Unit, onCopy: (Login) -> Unit, onAdd: () -> Unit,
) {
    val q = query.trim().lowercase()
    val shown = if (q.isEmpty()) logins else logins.filter { l -> listOf(l.title, l.site, l.app, l.username).any { q in it.lowercase() } }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { SearchField(query, onQuery, "Rechercher un site, une appli…") }
            item { if (filling) FillingBanner() else Activation(onUseWuos) }
            item {
                Text(
                    if (logins.isEmpty()) "Aucun mot de passe pour l'instant" else "${shown.size} mot${if (shown.size > 1) "s" else ""} de passe",
                    color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp, start = 2.dp).semantics { heading() },
                )
            }
            items(shown, key = { it.id }) { l -> LoginRow(l, onOpen = { onOpen(l) }, onCopy = { onCopy(l) }) }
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
            Text(l.title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(l.username.ifEmpty { l.site.ifEmpty { l.app } }, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onCopy, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Copier", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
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
