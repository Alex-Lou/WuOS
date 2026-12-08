package app.wuos.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.wuos.control.Control
import app.wuos.control.PaperKey
import app.wuos.tower.UrgenceModel

/**
 * « Tour de contrôle › Urgence » (docs/controle-urgence.md): the owners' keys
 * (this phone, the paper code, the PC), the first file, the devices and their
 * orders, and the « Urgence GitHub » checklist. Only reached behind the
 * fingerprint (the Tower's door). Nothing is sent without a touch here.
 */
@Composable
fun UrgenceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val model = remember { UrgenceModel(context, scope) }
    var page by remember { mutableStateOf(UPage.MAIN) }
    var dialog by remember { mutableStateOf<UDialog?>(null) }
    LaunchedEffect(Unit) { model.refresh() }

    if (page == UPage.GITHUB) {
        BackHandler { page = UPage.MAIN }
        GitHubUrgence(onBack = { page = UPage.MAIN })
        return
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Urgence", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            model.error?.let { UBanner(it, Wu.danger) }
            model.notice?.let { UBanner(it, Wu.teal) }
            USmall(
                "Un fichier signé, lu par les appareils inscrits, qui peut mettre en pause leurs mises à jour ou fermer leur Store. " +
                    "Rien ne change tant qu'aucun appareil n'a rejoint la Tour. Jamais d'effacement, jamais le clavier ni l'accueil.",
            )
            Keys(model) { dialog = it }
            FileCard(model) { dialog = it }
            Devices(model) { dialog = it }
            FoldCard(FoldState.of(context), "urg.github", false, "Urgence GitHub · jeton ou compte compromis", gap = 0.dp, header = { UTitle("Urgence GitHub") }) {
                USmall("Si un jeton ou un compte est compromis : quoi révoquer, où, et ce que chaque coupure arrête.")
                ULine("Ouvrir la liste ›", color = Wu.teal) { page = UPage.GITHUB }
            }
        }
    }

    when (val d = dialog) {
        UDialog.Paper -> PaperDialog(model) { dialog = null }
        UDialog.Bootstrap -> TypedDialog("Publier le premier fichier", "Tape le code de secours (écrit sur papier) : il signe avec ce téléphone. Il n'est pas gardé.", "Signer et envoyer", code = true,
            onDone = { model.bootstrap(it); dialog = null }) { dialog = null }
        UDialog.Pc -> PcDialog(model) { dialog = null }
        UDialog.Scan -> QrScanDialog("Scanner l'appareil", onRead = { text ->
            dialog = Control.readJoin(text)?.let { UDialog.Add(it) } ?: run { toast(context, "Ce n'est pas un code « Rejoindre la Tour »"); null }
        }) { dialog = null }
        UDialog.PasteJoin -> TypedDialog("Coller le code de l'appareil", "Le texte sous le QR de « Rejoindre la Tour ».", "Lire", code = false, onDone = { text ->
            dialog = Control.readJoin(text)?.let { UDialog.Add(it) } ?: run { toast(context, "Ce n'est pas un code « Rejoindre la Tour »"); null }
        }) { dialog = null }
        is UDialog.Add -> TypedDialog("Ajouter ${d.join.app}", "Son nom dans la Tour (appareil ${d.join.device.take(8)}…).", "Ajouter", code = false, initial = d.join.name,
            onDone = { model.addDevice(d.join, it); dialog = null }) { dialog = null }
        is UDialog.Device -> DeviceDialog(model, d.device) { dialog = null }
        null -> {}
    }
    model.pending?.let { SecondDialog(model, it) }
}

private enum class UPage { MAIN, GITHUB }

private sealed interface UDialog {
    data object Paper : UDialog
    data object Bootstrap : UDialog
    data object Pc : UDialog
    data object Scan : UDialog
    data object PasteJoin : UDialog
    data class Add(val join: Control.Join) : UDialog
    data class Device(val device: Control.Device) : UDialog
}

// ------------------------------------------------------------- Cards --

@Composable
private fun Keys(model: UrgenceModel, open: (UDialog) -> Unit) {
    val context = LocalContext.current
    val published = model.doc != null
    FoldCard(FoldState.of(context), "urg.keys", false, TowerFold.keysLine(model.phonePub != null, model.paperPub != null, model.pcPub != null), gap = 4.dp, header = { UTitle("Propriétaires") }) {
        run {
            if (model.phonePub == null) ULine("Créer la clé de ce téléphone", color = Wu.teal, enabled = !model.busy) { model.createPhoneKey() }
            else {
                UKey("Ce téléphone", model.phoneId)
                ULine("Copier sa clé publique") { copy(context, model.phonePub!!) }
            }
            if (model.paperPub == null) ULine("Créer le code de secours…", color = Wu.teal) { open(UDialog.Paper) }
            else {
                UKey("Code de secours (papier)", model.paperId)
                if (!published) ULine("Refaire le code de secours…", color = Wu.text2) { model.forgetPaper(); open(UDialog.Paper) }
            }
            UKey("PC (WuLink)", model.pcId ?: "pas encore")
            ULine(if (model.pcPub == null) "Ajouter la clé du PC…" else "Changer la clé du PC…") { open(UDialog.Pc) }
            val doc = model.doc
            if (doc != null && model.pcId != null && doc.owner(model.pcId!!) == null) {
                ULine("Mettre le PC parmi les propriétaires… (2 signatures)", color = Wu.teal, enabled = !model.busy) { model.preparePc() }
            }
        }
    }
}

@Composable
private fun FileCard(model: UrgenceModel, open: (UDialog) -> Unit) {
    val line = when (val r = model.server) {
        null -> TowerFold.fileLine(null, "lecture…")
        is app.wuos.control.ControlDevice.Read.Failed -> TowerFold.fileLine(null, "serveur muet")
        is app.wuos.control.ControlDevice.Read.None -> TowerFold.fileLine(null, "pas encore publié")
        is app.wuos.control.ControlDevice.Read.Found -> TowerFold.fileLine(r.doc.seq, "")
    }
    FoldCard(FoldState.of(LocalContext.current), "urg.file", false, line, gap = 4.dp, header = { UTitle("Fichier de contrôle") }) {
        run {
            when (val r = model.server) {
                null -> USmall("Lecture du serveur…")
                is app.wuos.control.ControlDevice.Read.Failed -> USmall("Le serveur ne répond pas (${r.why}).")
                is app.wuos.control.ControlDevice.Read.None -> {
                    USmall("Pas encore publié : aucun appareil ne peut obéir à quoi que ce soit.")
                    val ready = model.phonePub != null && model.paperPub != null
                    if (!ready) USmall("Il faut d'abord la clé de ce téléphone et le code de secours.")
                    ULine("Publier le premier fichier…", color = Wu.teal, enabled = ready && !model.busy) { open(UDialog.Bootstrap) }
                }
                is app.wuos.control.ControlDevice.Read.Found -> {
                    USmall("Ordre n° ${r.doc.seq} · ${r.doc.issued}")
                    USmall("Empreinte des propriétaires : ${Control.fingerprint(r.doc.owners)} (la même s'affiche sur l'appareil qui rejoint).")
                    USmall("Propriétaires : " + r.doc.owners.joinToString(" · ") { it.id })
                }
            }
            ULine("Actualiser", enabled = !model.busy) { model.refresh() }
        }
    }
}

@Composable
private fun Devices(model: UrgenceModel, open: (UDialog) -> Unit) {
    val doc = model.doc ?: return
    val all = doc.devices.values
    val line = TowerFold.devicesLine(all.size, all.count { it.state == Control.State.RESTRICTED }, all.count { it.state == Control.State.QUARANTINED })
    FoldCard(FoldState.of(LocalContext.current), "urg.devices", false, line, gap = 4.dp, header = { UTitle("Appareils") }) {
        run {
            if (doc.devices.isEmpty()) USmall("Aucun pour l'instant. Sur l'appareil : « Rejoindre la Tour » (endroit caché), puis scanne son QR.")
            doc.devices.values.sortedBy { it.name }.forEach { d ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { open(UDialog.Device(d)) }.padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(d.name.ifBlank { d.id }, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("${d.app} · ${d.id.take(8)}…", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
                    }
                    val (word, color) = stateWord(d.state)
                    Text(word, color = color, fontFamily = Fonts.body, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
            ULine("Scanner un appareil…", color = Wu.teal, enabled = !model.busy) { open(UDialog.Scan) }
            ULine("Coller son code…", enabled = !model.busy) { open(UDialog.PasteJoin) }
        }
    }
}

private fun stateWord(state: Control.State): Pair<String, Color> = when (state) {
    Control.State.OK -> "normal" to Wu.teal
    Control.State.RESTRICTED -> "restreint" to Wu.text2
    Control.State.QUARANTINED -> "quarantaine" to Wu.danger
}

// ------------------------------------------------------------- Dialogs --

@Composable
private fun DeviceDialog(model: UrgenceModel, d: Control.Device, onDismiss: () -> Unit) {
    UDialogBox(d.name.ifBlank { d.id }, onDismiss) {
        USmall("${d.app} · ${d.id} · ${stateWord(d.state).first}")
        if (d.state != Control.State.RESTRICTED) ULine("Restreindre (pas de mise à jour ni d'installation)") { model.setState(d.id, Control.State.RESTRICTED); onDismiss() }
        if (d.state != Control.State.QUARANTINED) ULine("Quarantaine (plus de Store, de Tour ni de WuLink)", color = Wu.danger) { model.setState(d.id, Control.State.QUARANTINED); onDismiss() }
        if (d.state != Control.State.OK) ULine("Réactiver", color = Wu.teal) { model.setState(d.id, Control.State.OK); onDismiss() }
        ULine("Oublier (il quitte la Tour)", color = Wu.text2) { model.forget(d.id); onDismiss() }
    }
}

/** « Code de secours »: shown once, written on paper, two groups typed back. Never stored. */
@Composable
private fun PaperDialog(model: UrgenceModel, onDismiss: () -> Unit) {
    val raw = remember { PaperKey.newCode() }
    val groups = remember { PaperKey.groups(raw) }
    val asked = remember { (0 until groups.size).shuffled().take(2).sorted() }
    var written by remember { mutableStateOf(false) }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val close = { raw.fill(0); onDismiss() }
    UDialogBox("Code de secours", close) {
        if (!written) {
            USmall("Écris ces 13 groupes sur papier et range-le en lieu sûr. Il ne sera plus jamais affiché, et n'est gardé nulle part.")
            Text(groups.chunked(4).joinToString("\n") { it.joinToString("  ") }, color = Wu.text, fontFamily = Fonts.mono, fontSize = 18.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.elev2).padding(12.dp))
            UButton("C'est écrit") { written = true }
        } else {
            USmall("Pour vérifier le papier : tape le groupe n° ${asked[0] + 1} et le groupe n° ${asked[1] + 1}.")
            UField(a, { a = it.take(4) }, "Groupe ${asked[0] + 1}", code = true)
            UField(b, { b = it.take(4) }, "Groupe ${asked[1] + 1}", code = true)
            val ok = a.uppercase() == groups[asked[0]] && b.uppercase() == groups[asked[1]]
            UButton("Valider", enabled = ok) { model.keepPaper(raw); close() }
            ULine("Revoir le code") { written = false; a = ""; b = "" }
        }
    }
}

@Composable
private fun PcDialog(model: UrgenceModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var scan by remember { mutableStateOf(false) }
    if (scan) {
        QrScanDialog("Scanner la clé du PC", onRead = { text ->
            scan = false
            if (model.keepPc(text)) onDismiss() else toast(context, "Ce n'est pas une clé de PC (P-256)")
        }) { scan = false }
        return
    }
    TypedDialog("Clé du PC", "Dans WuLink › Tour : la clé publique du PC (base64), à coller ici, ou à scanner.", "Garder", code = false,
        extra = { ULine("Scanner son QR…") { scan = true } },
        onDone = { if (model.keepPc(it)) onDismiss() else toast(context, "Ce n'est pas une clé de PC (P-256)") }, onDismiss = onDismiss)
}

/** An owner change: signed by this phone, it needs a second owner (the paper code, or the PC). */
@Composable
private fun SecondDialog(model: UrgenceModel, p: UrgenceModel.Pending) {
    val context = LocalContext.current
    var code by remember { mutableStateOf("") }
    var sig by remember { mutableStateOf("") }
    UDialogBox(p.what, onDismiss = model::cancelPending) {
        USmall("Les propriétaires changent : il faut une deuxième signature, du code de secours ou du PC.")
        UField(code, { code = it }, "Code de secours", code = true)
        UButton("Signer avec le code", enabled = code.isNotBlank() && !model.busy) { model.secondByPaper(code) }
        USmall("Ou signé par le PC : copie le fichier, signe-le dans WuLink › Tour, puis colle sa signature.")
        ULine("Copier le fichier à signer") { model.pendingForPc()?.let { copy(context, it) } }
        UField(sig, { sig = it }, "Signature du PC (base64)", code = false)
        UButton("Envoyer avec la signature du PC", enabled = sig.isNotBlank() && !model.busy) { model.secondByPc(sig) }
        model.error?.let { USmall(it) }
    }
}

/** One text to type (or paste), then an action. */
@Composable
private fun TypedDialog(
    title: String, hint: String, action: String, code: Boolean, initial: String = "",
    extra: @Composable () -> Unit = {}, onDone: (String) -> Unit, onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    UDialogBox(title, onDismiss) {
        USmall(hint)
        UField(text, { text = it }, "", code = code)
        UButton(action, enabled = text.isNotBlank()) { onDone(text) }
        extra()
    }
}

// ------------------------------------------------------------- « Urgence GitHub » --

/** One thing to cut, where, and what stops working once it is cut. */
private class GhStep(val title: String, val how: String, val breaks: String, val url: String?)

/** The same list, in the same order, as WuLink › Tour on the PC. */
private val STEPS = listOf(
    GhStep(
        "1. Jeton de la Tour (ce téléphone)",
        "Révoque « wuos-tour », puis crée un nouveau jeton fine-grained (Actions et Issues en écriture, Contents en lecture, dépôt Alex-Lou/WuOS) et colle-le dans la Tour.",
        "Coupé : la Tour ne peut plus rien envoyer (versions, signalements, ordres d'urgence) jusqu'au nouveau jeton.",
        "https://github.com/settings/personal-access-tokens",
    ),
    GhStep(
        "2. Jeton de WuLink (PC)",
        "Même page : révoque le jeton du PC, recrée-le, colle-le dans WuLink › Tour.",
        "Coupé : le PC ne peut plus lancer les envois ni les ordres d'urgence.",
        "https://github.com/settings/personal-access-tokens",
    ),
    GhStep(
        "3. Jeton des copies WULINK_READ_TOKEN",
        "Révoque-le (page des jetons), puis mets le nouveau dans le secret WULINK_READ_TOKEN du dépôt.",
        "Coupé : les copies de WuLink, WuTorrent et WuCiné vers le serveur s'arrêtent.",
        "https://github.com/Alex-Lou/WuOS/settings/secrets/actions",
    ),
    GhStep(
        "4. TOWER_DISPATCH_TOKEN (s'il existe)",
        "Même page des secrets : révoque le jeton, remplace la valeur du secret.",
        "Coupé : ce qui lance les workflows avec lui s'arrête jusqu'au nouveau.",
        "https://github.com/Alex-Lou/WuOS/settings/secrets/actions",
    ),
    GhStep(
        "5. Clé de déploiement du serveur APPS_DEPLOY_KEY",
        "Il faut un accès au serveur : retire l'ancienne clé de ses authorized_keys, crée une nouvelle paire, mets la privée dans le secret APPS_DEPLOY_KEY.",
        "Coupé : plus rien n'est publié sur apps.memocat.fr (versions, copies, fichier de contrôle). Les applis déjà installées continuent.",
        "https://github.com/Alex-Lou/WuOS/settings/secrets/actions",
    ),
    GhStep(
        "6. Activité inconnue",
        "Regarde le journal de sécurité du compte : connexions, jetons, clés que tu ne reconnais pas.",
        "Rien n'est coupé : c'est pour savoir quoi couper.",
        "https://github.com/settings/security-log",
    ),
)

@Composable
private fun GitHubUrgence(onBack: () -> Unit) {
    val context = LocalContext.current
    var done by remember { mutableStateOf(setOf<Int>()) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Urgence GitHub", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            USmall("Dans l'ordre. Chaque lien ouvre la bonne page de GitHub. Les applis installées et le fichier de contrôle déjà publié ne dépendent d'aucun de ces jetons.")
            STEPS.forEachIndexed { i, s ->
                FoldCard(
                    FoldState.of(context), TowerFold.ghKey(i), false, (if (i in done) "✓ " else "○ ") + s.title, gap = 4.dp,
                    header = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.title, color = if (i in done) Wu.muted else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            Text(if (i in done) "✓" else "○", color = Wu.teal, fontSize = 20.sp,
                                modifier = Modifier.clip(CircleShape).clickable(role = Role.Checkbox) { done = if (i in done) done - i else done + i }.padding(6.dp))
                        }
                    },
                ) {
                    USmall(s.how)
                    USmall(s.breaks)
                    s.url?.let { url -> ULine("Ouvrir ›", color = Wu.teal) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }
                }
            }
        }
    }
}

// ------------------------------------------------------------- Pieces --

@Composable
private fun UDialogBox(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Wu.elev1).border(1.dp, Wu.line, RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UTitle(title)
            content()
            ULine("Fermer", color = Wu.text2, onClick = onDismiss)
        }
    }
}

@Composable
private fun UTitle(text: String) = Text(text, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp)

@Composable
private fun USmall(text: String) = Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)

@Composable
private fun UKey(name: String, id: String?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(name, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(id ?: "—", color = Wu.text2, fontFamily = Fonts.mono, fontSize = 13.sp)
    }
}

@Composable
private fun UBanner(text: String, color: Color) {
    Text(
        text, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(12.dp)).padding(12.dp),
    )
}

@Composable
private fun ULine(text: String, enabled: Boolean = true, color: Color = Wu.text, onClick: () -> Unit) {
    Text(
        text, color = if (enabled) color else Wu.muted, fontFamily = Fonts.body, fontSize = 15.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
    )
}

@Composable
private fun UButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (enabled) Wu.teal else Wu.elev2)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
    ) {
        Text(text, color = if (enabled) Wu.onTeal else Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun UField(value: String, onChange: (String) -> Unit, placeholder: String, code: Boolean) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (code) KeyboardType.Password else KeyboardType.Text,
            capitalization = if (code) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
            autoCorrectEnabled = false,
        ),
        textStyle = TextStyle(color = Wu.text, fontFamily = Fonts.mono, fontSize = 15.sp),
        cursorBrush = SolidColor(Wu.teal),
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(Wu.elev2).padding(12.dp),
        decorationBox = { field -> if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, color = Wu.muted, fontFamily = Fonts.mono, fontSize = 15.sp); field() },
    )
}

private fun copy(context: Context, text: String) {
    runCatching {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Tour", text))
        toast(context, "Copié")
    }
}

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
