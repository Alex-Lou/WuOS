package app.wuos.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import app.wuos.apps.Family
import app.wuos.system.Device

/**
 * WuOS's guide, the first time (a new install only; again from Réglages):
 * a word to welcome her, Miko who walks her through, Android's settings one
 * at a time (each « Oui » or « Plus tard », its state read again on each
 * return), the way back to Android shown and tried, and the end. Its step is
 * kept: if Android restarts WuOS meanwhile (becoming the home screen does),
 * it carries on where it was. Nothing is changed without a touch of hers.
 */
object Guide {
    private fun prefs(context: Context) = context.getSharedPreferences("guide", Context.MODE_PRIVATE)

    /** Shown now (Compose state: Réglages › « Refaire le guide » opens it at once). */
    var open by mutableStateOf(false)

    /**
     * Once, at WuOS's very first start: a new install (no settings, no home
     * written yet) is guided; an install already in use is not (its guide
     * stays a touch away in Réglages). Called before anything is written.
     */
    fun decide(context: Context) {
        val p = prefs(context)
        if (!p.contains("decided")) {
            val fresh = !java.io.File(context.filesDir, "prefs.json").exists() && !java.io.File(context.filesDir, "layout.json").exists()
            p.edit().putBoolean("decided", true).putBoolean("done", !fresh).apply()
        }
        open = !p.getBoolean("done", true)
    }

    /** The step she is at, by its name (steps can be added without moving the others). */
    fun step(context: Context): String? = prefs(context).getString("at", null)
    fun setStep(context: Context, step: String) = prefs(context).edit().putString("at", step).apply()

    fun finish(context: Context) { prefs(context).edit().putBoolean("done", true).remove("at").apply(); open = false; only = null }

    /** Opened for one thing only (« passwords »: from Miko on the home), or the whole guide (null). */
    var only by mutableStateOf<String?>(null)
        private set

    /** Her answer to « tes mots de passe, maintenant ? »: « now », « later », or null (not asked yet). */
    fun pwAnswer(context: Context): String? = prefs(context).getString("pw.answer", null)
    fun setPwAnswer(context: Context, answer: String) = prefs(context).edit().putString("pw.answer", answer).apply()

    /** « Plus tard » and nothing brought in since: Miko waits on the home, a touch on him asks again. */
    fun pwPending(context: Context): Boolean = pwAnswer(context) == "later" &&
        prefs(context).all.keys.none { it.startsWith("pw.done.") }

    /** Miko touched on the home: the guide again, its passwords step only (then whether he stays). */
    fun openPasswords(context: Context) { setPwAnswer(context, "now"); only = "passwords"; away = false; open = true }

    fun restart(context: Context) { prefs(context).edit().putBoolean("done", false).remove("at").apply(); open = true }

    /** Her word of welcome (« Partager mon look » will bring Alex's own); a plain one meanwhile. */
    fun welcome(context: Context): String? = prefs(context).getString("welcome", null)

    /**
     * Stepped aside for a task elsewhere in WuOS (« Mots de passe », to bring a file in):
     * the guide is not shown, its step is kept, and [comeBack] shows it again where it was.
     */
    var away by mutableStateOf(false)
        private set

    /** The guide steps aside: WuOS's screen for the task shows instead. */
    fun stepAside() { if (open) away = true }

    /** The task is over (done or given up): the guide again, at its step. */
    fun comeBack() { away = false }

    /** The passwords' place she was sent to (« google », « brave »), until its file comes back. */
    fun waitingFor(context: Context): String? = prefs(context).getString("pw.waiting", null)
    fun sentTo(context: Context, source: String) = prefs(context).edit().putString("pw.waiting", source).putBoolean("pw.picked", false).apply()

    /** The file picker was already opened once for this trip (never twice by itself). */
    fun pickerShown(context: Context) = prefs(context).getBoolean("pw.picked", false)
    fun markPicker(context: Context) = prefs(context).edit().putBoolean("pw.picked", true).apply()

    /** [count] passwords brought in from the place she was sent to (or a file of hers). */
    fun imported(context: Context, count: Int) {
        val p = prefs(context)
        val source = p.getString("pw.waiting", null) ?: "file"
        p.edit().putInt("pw.done.$source", count).remove("pw.waiting").apply()
    }

    /** How many came from [source], or null while not done. */
    fun importedFrom(context: Context, source: String): Int? = prefs(context).let { if (it.contains("pw.done.$source")) it.getInt("pw.done.$source", 0) else null }
    fun markImported(context: Context, source: String, count: Int) = prefs(context).edit().putInt("pw.done.$source", count).apply()
}

private enum class GStep { WORD, MIKO, TRY, ANDROID, PASSWORDS, KEYBOARD, RETURN, COMPANION, END }

@Composable
fun GuideScreen(model: WuModel) {
    val context = LocalContext.current
    // « Ton clavier » only when WuPad is already there (WuOS's keyboard then takes over).
    // From Miko on the home: the passwords, then whether he stays. Else the whole guide.
    val only = Guide.only
    val steps = remember(only) {
        if (only == "passwords") listOf(GStep.PASSWORDS, GStep.COMPANION)
        else GStep.entries.filter { it != GStep.KEYBOARD || app.wuos.system.FromWuPad.present(context) }
    }
    var step by remember(only) { mutableStateOf(if (only != null) steps.first() else steps.firstOrNull { it.name == Guide.step(context) } ?: GStep.WORD) }
    // The passwords are hers to bring now or later: asked first, the step's content only after « maintenant ».
    var pwAnswer by remember { mutableStateOf(Guide.pwAnswer(context)) }
    fun go(s: GStep) { step = s; if (only == null) Guide.setStep(context, s.name) }
    fun next() { if (steps.indexOf(step) == steps.lastIndex) Guide.finish(context) else go(steps[steps.indexOf(step) + 1]) }
    BackHandler(enabled = step != GStep.WORD) { go(steps[(steps.indexOf(step) - 1).coerceAtLeast(0)]) }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp, vertical = 14.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step != GStep.WORD && step != GStep.END) Dots(steps.indexOf(step), steps.size - 2, Modifier.weight(1f)) else Box(Modifier.weight(1f))
            if (step != GStep.END) Text(
                "Finir plus tard", color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "Finir le guide plus tard (Réglages › Refaire le guide)") { Guide.finish(context) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (step) {
                GStep.WORD -> Word()
                GStep.MIKO -> MikoHello()
                GStep.TRY -> TryWuos(onNext = { next() })
                GStep.ANDROID -> AndroidSettings(model)
                GStep.PASSWORDS -> if (pwAnswer == "now") Passwords(model) else PasswordsAsk(
                    onNow = { Guide.setPwAnswer(context, "now"); pwAnswer = "now" },
                    onLater = { Guide.setPwAnswer(context, "later"); pwAnswer = "later"; next() },
                )
                GStep.KEYBOARD -> KeyboardFromWuPad(model)
                GStep.RETURN -> WayBack(model)
                GStep.COMPANION -> Companion(model, onDone = { next() })
                GStep.END -> End()
            }
        }
        when (step) {
            GStep.WORD -> Big("On y va") { next() }
            GStep.MIKO -> Big("C'est parti") { next() }
            GStep.TRY -> {} // Its own two choices.
            GStep.PASSWORDS -> if (pwAnswer == "now") Big("Continuer") { next() }
            GStep.COMPANION -> {} // Its own answers.
            GStep.ANDROID, GStep.KEYBOARD -> Big("Continuer") { next() }
            GStep.RETURN -> Big("J'ai compris") { next() }
            GStep.END -> Big("Découvrir mon WuOS") { Guide.finish(context) }
        }
    }
}

// ─── The screens ───

@Composable
private fun Word() {
    val context = LocalContext.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Miko(MikoMood.HELLO, Modifier.size(150.dp)) }
    val word = Guide.welcome(context)
    if (word != null) Text(word, color = Wu.text, fontFamily = Fonts.body, fontSize = 20.sp, lineHeight = 29.sp)
    else {
        Title("Bienvenue dans WuOS")
        Body("Un nouvel écran d'accueil, avec ses applis à lui. On l'installe ensemble, en quelques minutes ; après, tu n'auras qu'à le personnaliser à ton goût.")
    }
    Good("Rien n'est effacé : tes applis, photos, contacts et messages restent.")
    Good("Ton Android actuel reste là : tu peux y revenir quand tu veux.")
}

@Composable
private fun MikoHello() {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Miko(MikoMood.CALM, Modifier.size(92.dp))
        Bubble("Coucou ! Moi c'est Miko. Je t'accompagne jusqu'au bout. (◕‿◕)", Modifier.weight(1f))
    }
    Title("Voilà ce qu'on va faire")
    listOf("① Essayer WuOS, tout de suite", "② Quelques « oui » à Android, un à la fois", "③ Tes mots de passe, ramenés dans WuOS", "④ Le chemin pour revenir à ton Android", "⑤ Et c'est à toi").forEach { Card { Text(it, color = Wu.text, fontFamily = Fonts.body, fontSize = 17.sp) } }
    Hint("Chaque étape peut attendre : « Plus tard », et le guide se retrouve dans Réglages.")
}

/**
 * The one choice: try WuOS now (it becomes the home screen at once, Android
 * only asks to confirm) or stay on her Android as it is (WuOS stays an app;
 * the home's card « En faire l'accueil » is there for later). Read again on
 * each return from Android's question.
 */
@Composable
private fun TryWuos(onNext: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    val asked = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }
    val home = remember(tick) { runCatching { Device.isHome(context) }.getOrDefault(false) }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Miko(MikoMood.CALM, Modifier.size(64.dp))
        Bubble(if (home) "C'est fait, WuOS est ton écran d'accueil ! (◕‿◕)" else "Pas d'inquiétude : rien n'est effacé, et on peut revenir en arrière.", Modifier.weight(1f))
    }
    if (home) {
        Title("WuOS est ton accueil")
        Good("Le bouton Accueil t'amène ici maintenant.")
        Big("Continuer", onClick = onNext)
        return
    }
    Title("Tu veux essayer WuOS maintenant ?")
    Choice("Essayer WuOS maintenant", "WuOS devient ton écran d'accueil tout de suite. Android te montre une liste : touche « WuOS ».", main = true) {
        val intent = runCatching { Device.becomeHomeIntent(context) }.getOrNull()
        if (intent == null) tick++ else runCatching { asked.launch(intent) }.onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }
    Choice("Rester sur mon Android actuel", "Rien ne change. WuOS reste une appli : tu pourras l'essayer plus tard, depuis son écran.", main = false) { Guide.finish(context) }
}

/** One of the two answers: what it is, and what happens then. */
@Composable
private fun Choice(title: String, what: String, main: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Wu.elev2).border(if (main) 2.dp else 1.dp, if (main) Wu.teal else Wu.line, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, color = if (main) Wu.teal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(what, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 21.sp)
    }
}

/** One of Android's settings: what it changes, its state (read again on each return), « Oui » / « Plus tard ». */
private class AndroidRole(val title: String, val what: String, val done: (Context) -> Boolean, val ask: (Context) -> Intent?)

private fun autofillIsWuos(context: Context) =
    runCatching { context.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() == true }.getOrDefault(false)

@Composable
private fun AndroidSettings(model: WuModel) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val later = remember { mutableStateOf(setOf<String>()) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    val asked = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }
    val roles = buildList {
        add(AndroidRole("Appels", "L'écran d'appel de WuOS. Android garde le journal et les sonneries.", { Device.defaultDialer(it) == it.packageName }, { Device.becomeDialerIntent(it) }))
        add(AndroidRole("Messages (SMS)", "Les SMS dans WuOS. Ils restent sur le téléphone, rien n'est déplacé.", { Device.defaultSms(it) == it.packageName }, { Device.becomeSmsIntent(it) }))
        add(AndroidRole("Mots de passe", "WuOS remplit tes mots de passe à la place de Google.", ::autofillIsWuos, {
            Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:" + it.packageName))
        }))
    }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Miko(MikoMood.CALM, Modifier.size(64.dp))
        Bubble("À chaque « Oui », Android te pose la question lui-même. Tout se défait dans Réglages.", Modifier.weight(1f))
    }
    Title("WuOS peut aussi…")
    roles.forEach { r ->
        val done = remember(tick) { runCatching { r.done(context) }.getOrDefault(false) }
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                when {
                    done -> Text("✓ fait", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    r.title in later.value -> Text("plus tard", color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp)
                }
            }
            Text(r.what, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 21.sp)
            if (!done) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill("Oui", main = true, Modifier.weight(1f)) {
                    val intent = runCatching { r.ask(context) }.getOrNull()
                    if (intent == null) tick++ else runCatching { asked.launch(intent) }.onFailure { runCatching { context.startActivity(Device.defaultAppsSettings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                    if (r.title == "Appels" || r.title.startsWith("Messages")) model.updatePrefs(model.prefs.copy(wuPhone = true))
                }
                Pill("Plus tard", main = false, Modifier.weight(1f)) { later.value = later.value + r.title }
            }
        }
    }
}

private const val BRAVE = "com.brave.browser"
/** Nyx's own ways, when its version has them (else the guide falls back): the browser role, and its passwords handed to WuOS. */
private const val NYX_DEFAULT = "io.nyx.browser.action.BECOME_DEFAULT_BROWSER"
private const val NYX_GIVE = "io.nyx.browser.action.GIVE_PASSWORDS_TO_WUOS"

/** The file picker, opened on « Téléchargements » (a hint: a phone may open elsewhere). */
private class PickPasswordFile : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input).putExtra(
        android.provider.DocumentsContract.EXTRA_INITIAL_URI,
        android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"),
    )
}
private val CSV_TYPES = arrayOf("text/csv", "text/comma-separated-values", "application/csv", "text/plain", "application/octet-stream")

/** Miko asks, without pushing: the passwords now, or later (he then waits on the home). */
@Composable
private fun PasswordsAsk(onNow: () -> Unit, onLater: () -> Unit) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Miko(MikoMood.CALM, Modifier.size(64.dp))
        Bubble("Tu veux qu'on ramène tes mots de passe maintenant ? Sinon, on pourra le faire après, comme tu veux.", Modifier.weight(1f))
    }
    Title("Tes mots de passe")
    Body("Ceux de Google, de Brave et de Nyx, rangés dans WuOS. Ça prend deux minutes.")
    Choice("On le fait maintenant", "Je te montre où toucher, je fais le reste.", main = true, onClick = onNow)
    Choice("Plus tard", "Je t'attendrai sur ton accueil : touche-moi quand tu veux.", main = false, onClick = onLater)
}

/**
 * Whether Miko stays on her home as a companion (always behind the apps). « Non »: he says
 * goodbye. Passwords still to bring (« plus tard »): he waits on the home anyway, for them.
 */
@Composable
private fun Companion(model: WuModel, onDone: () -> Unit) {
    val context = LocalContext.current
    var bye by remember { mutableStateOf(false) }
    if (Guide.pwPending(context)) {
        Box(Modifier.fillMaxWidth().padding(top = 18.dp), contentAlignment = Alignment.Center) { Miko(MikoMood.HELLO, Modifier.size(150.dp)) }
        Title("Je t'attends sur ton accueil")
        Body("Je me promène en bas de ton écran. Quand tu veux ramener tes mots de passe, touche-moi.")
        Big("D'accord", onClick = onDone)
        return
    }
    if (bye) {
        Box(Modifier.fillMaxWidth().padding(top = 18.dp), contentAlignment = Alignment.Center) { Miko(MikoMood.KISS, Modifier.size(150.dp)) }
        Title("D'accord, je te laisse !")
        Body("Bisous. Si un jour tu veux que je revienne : Personnaliser, puis « Miko, compagnon d'écran ».")
        Big("À bientôt", onClick = onDone)
        return
    }
    Box(Modifier.fillMaxWidth().padding(top = 18.dp), contentAlignment = Alignment.Center) { Miko(MikoMood.HELLO, Modifier.size(150.dp)) }
    Title("Je reste avec toi ?")
    Body("Je peux vivre sur ton accueil : me promener, grimper, jouer, faire la sieste… toujours derrière tes applis, jamais par-dessus.")
    Choice("Oui, reste !", "Tu pourras me ranger quand tu veux, dans Personnaliser.", main = true) {
        model.updatePrefs(model.prefs.copy(companion = "miko")); onDone()
    }
    Choice("Non merci", "Je te dis au revoir, et je reste dans mon coin.", main = false) {
        model.updatePrefs(model.prefs.copy(companion = null)); bye = true
    }
}

/**
 * Her passwords, brought into WuOS: Nyx made the browser (one « Oui »), then each
 * place her passwords are (Google, Brave, Nyx), one button each that opens the right
 * app, with what to touch there. Their file comes back by itself: shared to WuOS, or
 * saved, and then the picker opens on return. « Mots de passe » takes it (fingerprint,
 * the list, the file deleted after), and the guide comes back at this step.
 */
@Composable
private fun Passwords(model: WuModel) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val nyx = model.isInstalled(Family.BROWSER)
    val brave = model.isInstalled(BRAVE)
    fun resolves(action: String) = runCatching { context.packageManager.resolveActivity(Intent(action).setPackage(Family.BROWSER), 0) != null }.getOrDefault(false)
    val pick = rememberLauncherForActivityResult(PickPasswordFile()) { uri ->
        if (uri != null) { app.wuos.passwords.PasswordsInbox.put(uri, null); Guide.stepAside(); model.want = WuModel.Want.PASSWORDS }
    }
    val nyxDefault = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }
    val nyxGive = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) Guide.markImported(context, "nyx", r.data?.getIntExtra("added", 0) ?: 0)
        tick++
    }
    LifecycleResumeEffect(Unit) {
        tick++
        // Back from Google or Brave with the file saved (not shared to WuOS): the picker opens by itself, once a trip.
        if (Guide.waitingFor(context) != null && !Guide.pickerShown(context) && !app.wuos.passwords.PasswordsInbox.waiting()) {
            Guide.markPicker(context)
            runCatching { pick.launch(CSV_TYPES) }
        }
        onPauseOrDispose { }
    }
    val nyxIsBrowser = remember(tick) { runCatching { Device.browser(context) == Family.BROWSER }.getOrDefault(false) }
    val waiting = remember(tick) { Guide.waitingFor(context) }

    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Miko(MikoMood.CALM, Modifier.size(64.dp))
        Bubble("Tes mots de passe, je les ramène ici. Tu n'as qu'à toucher où je te dis.", Modifier.weight(1f))
    }
    Title("Tes mots de passe")
    if (nyx) Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Nyx, ton navigateur", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            if (nyxIsBrowser) Text("✓ fait", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        Text("Les liens s'ouvrent dans Nyx.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 21.sp)
        if (!nyxIsBrowser) {
            val oneTouch = resolves(NYX_DEFAULT)
            if (!oneTouch) Text("Dans la page d'Android : « Navigateur », puis « Nyx ». Ensuite, Retour.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 21.sp)
            Pill("Oui", main = true, Modifier.fillMaxWidth()) {
                if (oneTouch) runCatching { nyxDefault.launch(Intent(NYX_DEFAULT).setPackage(Family.BROWSER)) }.onFailure { tick++ }
                else runCatching { context.startActivity(Device.defaultAppsSettings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
    PasswordSource(
        "Google (et Chrome)", Guide.importedFrom(context, "google"),
        "① Touche « Ouvrir Google ».\n② En haut, ⚙ (Paramètres), puis « Exporter les mots de passe » et « Exporter ».\n③ Si « WuOS » est proposé, touche-le. Sinon « Enregistrer », puis reviens ici : WuOS ouvre le fichier tout seul.",
        "Ouvrir Google",
    ) {
        Guide.sentTo(context, "google")
        if (!openGoogle(context)) android.widget.Toast.makeText(context, "Ouvre les Paramètres du téléphone, puis « Google »", android.widget.Toast.LENGTH_LONG).show()
    }
    if (brave) PasswordSource(
        "Brave", Guide.importedFrom(context, "brave"),
        "① Touche « Ouvrir Brave ».\n② ⋮ › Paramètres › Gestionnaire de mots de passe.\n③ ⋮ en haut › « Exporter les mots de passe ».\n④ Si « WuOS » est proposé, touche-le. Sinon « Enregistrer », puis reviens ici.",
        "Ouvrir Brave",
    ) {
        Guide.sentTo(context, "brave")
        if (!app.wuos.apps.Installed.launch(context, BRAVE)) android.widget.Toast.makeText(context, "Brave ne s'ouvre pas", android.widget.Toast.LENGTH_LONG).show()
    }
    if (nyx) {
        val got = remember(tick) { Guide.importedFrom(context, "nyx") }
        if (resolves(NYX_GIVE)) PasswordSource("Ceux de Nyx", got, "Un toucher : Nyx les donne à WuOS. Rien ne sort du téléphone.", "Les reprendre") {
            runCatching { nyxGive.launch(Intent(NYX_GIVE).setPackage(Family.BROWSER)) }.onFailure { tick++ }
        } else Good("Ceux de Nyx arrivent tout seuls dans WuOS.")
    }
    if (waiting != null && Guide.importedFrom(context, waiting) == null) Card {
        Text("Le fichier est enregistré ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text("Touche-le dans la liste : WuOS le lit, puis propose de l'effacer.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 21.sp)
        Pill("Choisir le fichier", main = true, Modifier.fillMaxWidth()) { runCatching { pick.launch(CSV_TYPES) } }
    }
    Hint("Le fichier exporté n'est pas chiffré : WuOS propose de l'effacer juste après l'avoir lu.")
}

/** One place her passwords are: what to touch there, its button, and « ✓ » with how many once brought in. */
@Composable
private fun PasswordSource(title: String, done: Int?, how: String, button: String, onOpen: () -> Unit) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            if (done != null) Text(if (done == 0) "✓ déjà là" else "✓ $done repris", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        if (done == null) {
            Text(how, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 22.sp)
            Pill(button, main = true, Modifier.fillMaxWidth(), onClick = onOpen)
        }
    }
}

/**
 * WuPad already there: WuOS's keyboard (the same one, set from WuOS) takes over.
 * Her settings come along (style, colours, words learned), then « WuOS Clavier »
 * switched on and chosen, each state read again on each return. WuPad stays installed.
 */
@Composable
private fun KeyboardFromWuPad(model: WuModel) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var taken by remember { mutableStateOf<app.wuos.system.FromWuPad.Taken?>(null) }
    var taking by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    val on = remember(tick) { runCatching { Device.keyboardOn(context) }.getOrDefault(false) }
    val chosen = remember(tick) { runCatching { Device.keyboardInUse(context) }.getOrDefault(false) }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Miko(MikoMood.CALM, Modifier.size(64.dp))
        Bubble("Tu as déjà WuPad : WuOS a le même clavier, en mieux rangé. Il reprend tes réglages.", Modifier.weight(1f))
    }
    Title("Ton clavier")
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("① Reprendre mes réglages de WuPad", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            if (taken != null) Text("✓ fait", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        Text(taken?.let { t -> listOfNotNull(if (t.look) "style et couleurs" else null, if (t.words > 0) "${t.words} mots appris" else null, "accents ${if (t.correct) "oui" else "non"}", "kaomoji ${if (t.kaomoji) "oui" else "non"}").joinToString(" · ") }
            ?: "Le style (Patounes…), les couleurs, les mots appris, les accents et les kaomoji. WuPad n'est pas touché.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 21.sp)
        if (taken == null) Pill(if (taking) "Un instant…" else "Reprendre", main = true, Modifier.fillMaxWidth()) {
            if (taking) return@Pill
            taking = true
            scope.launch {
                val t = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    app.wuos.system.FromWuPad.take(context)
                }
                if (t != null) model.updatePrefs(model.prefs.copy(keyboardCorrect = t.correct, keyboardKaomoji = t.kaomoji))
                taken = t ?: app.wuos.system.FromWuPad.Taken(false, 0, model.prefs.keyboardCorrect, model.prefs.keyboardKaomoji)
                taking = false
            }
        }
    }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("② Allumer « WuOS Clavier »", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            if (on) Text("✓ fait", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        Text("Dans la liste des claviers d'Android : l'interrupteur de « WuOS Clavier », puis OK. Reviens ici avec Retour.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 21.sp)
        if (!on) Pill("Ouvrir la liste des claviers", main = true, Modifier.fillMaxWidth()) { runCatching { context.startActivity(Device.keyboardSettings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("③ Le choisir", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
            if (chosen) Text("✓ fait", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        Text("Dans la petite fenêtre d'Android, coche « WuOS Clavier ».", color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 21.sp)
        if (on && !chosen) Pill("Choisir WuOS Clavier", main = true, Modifier.fillMaxWidth()) { runCatching { Device.chooseKeyboard(context) }; tick++ }
    }
    // The picker is a window over WuOS (no return to read it again): looked at a few times after.
    androidx.compose.runtime.LaunchedEffect(on, chosen) { if (on && !chosen) repeat(20) { kotlinx.coroutines.delay(700); tick++ } }
    Hint("WuPad peut rester installé : ses réglages sont maintenant dans WuOS. Tu pourras le désinstaller quand tu veux, rien ne se perd.")
}

@Composable
private fun WayBack(model: WuModel) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Miko(MikoMood.CALM, Modifier.size(64.dp))
        Bubble("Le plus important : revenir à Android, quand tu veux.", Modifier.weight(1f))
    }
    Title("Le chemin du retour")
    Card {
        Text("① Touche 3 fois vite juste sous la tête du loup, en haut à droite de l'accueil (là où sont les Réglages).", color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp, lineHeight = 23.sp)
        Text("② Une petite croix ✕ apparaît : touche-la.", color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp, lineHeight = 23.sp)
        val other = remember { runCatching { Device.otherHomeName(context) }.getOrNull() }
        Text("③ « Revenir à mon Android » : Android te montre la liste des accueils, touche " + (other?.let { "« $it »" } ?: "ton ancien") + ". WuOS reste installé, rien n'est effacé.", color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp, lineHeight = 23.sp)
    }
    Hint("Pour revenir ensuite à WuOS : ouvre l'appli WuOS.")
    Good("Si WuOS plante ou se fige, le téléphone revient tout seul à Android, avec un message.")
    Hint("Dernier recours, toujours possible : appui long sur « Éteindre », puis encore un appui long sur « Éteindre » : le téléphone redémarre en mode sécurisé, sans WuOS. Un redémarrage normal le remet comme avant.")
}

@Composable
private fun End() {
    Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) { Miko(MikoMood.KISS, Modifier.size(170.dp)) }
    Text("C'est à toi maintenant", color = Wu.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 28.sp, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().semantics { heading() })
    Text("Tout est en place. Change les couleurs, le fond, les applis quand tu veux : le pinceau, en haut à droite de l'accueil. Les mises à jour arrivent toutes seules.",
        color = Wu.text2, fontFamily = Fonts.body, fontSize = 17.sp, lineHeight = 25.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

// ─── Pieces ───

@Composable
private fun Dots(at: Int, of: Int, modifier: Modifier) = Row(modifier.padding(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    for (i in 1..of) Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(if (i <= at) Wu.teal else Wu.elev2))
}

@Composable
private fun Title(text: String) = Text(text, color = Wu.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 27.sp,
    modifier = Modifier.semantics { heading() })

@Composable
private fun Body(text: String) = Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 18.sp, lineHeight = 26.sp)

@Composable
private fun Hint(text: String) = Text(text, color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 20.sp)

@Composable
private fun Good(text: String) = Text("✓  $text", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp)

@Composable
private fun Bubble(text: String, modifier: Modifier) = Text(
    text, color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp, lineHeight = 22.sp,
    modifier = modifier.clip(RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp)).background(Wu.elev2).border(1.dp, Wu.line, RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp)).padding(14.dp),
)

@Composable
private fun Card(content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Wu.elev1).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
) { content() }

@Composable
private fun Pill(text: String, main: Boolean, modifier: Modifier, onClick: () -> Unit) = Box(
    modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(if (main) Wu.teal else Color.Transparent)
        .then(if (main) Modifier else Modifier.border(1.dp, Wu.line, RoundedCornerShape(14.dp)))
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
    contentAlignment = Alignment.Center,
) { Text(text, color = if (main) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }

@Composable
private fun Big(text: String, onClick: () -> Unit) = Box(
    Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 58.dp).clip(RoundedCornerShape(18.dp)).background(Wu.teal)
        .clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Text(text, color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp) }
