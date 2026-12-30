package app.wuos.ui

import android.content.Intent
import android.widget.Toast

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.BuildConfig
import app.wuos.apps.Family
import app.wuos.apps.Installed
import app.wuos.assist.Assistant
import app.wuos.home.Prefs
import app.wuos.keyboard.Learned
import app.wuos.panel.NotifMute
import app.wuos.panel.notificationAccessGranted
import app.wuos.panel.openNotificationAccess
import app.wuos.home.forgetUses
import app.wuos.home.resort
import app.wuos.home.toggleHidden
import app.wuos.system.Device
import app.wuos.update.UpdateCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings, kept short: the way to Personnaliser (the looks), WuOS first
 * (home screen, back on waking, Nyx for the links), what the home shows,
 * the hidden apps, and the tidying up at the bottom.
 */
@Composable
fun SettingsScreen(model: WuModel, onBack: () -> Unit, onBecomeHome: () -> Unit, onCustomize: () -> Unit, onSecurity: () -> Unit = {}, onApps: () -> Unit = {}, onTower: () -> Unit = {}) {
    val prefs = model.prefs
    val set = model::updatePrefs

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Retour à l'accueil", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Wu.text)
            }
            Text("Réglages", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.weight(1f))
            WordMark(16)
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp)) {
            // One category open at a time, as in Personnaliser: short titles, a summary, plain words.
            var open by rememberSaveable { mutableStateOf<String?>(null) }
            fun at(key: String) = Fold(open == key) { open = if (open == key) null else key }
            // Only when the owner's Tower restricted this phone (it never joined: nothing).
            TowerRestrictedBanner(Modifier.padding(bottom = 10.dp))
            // First of all: WuOS's update (checked by itself on opening; one touch when there is one).
            Updates(model, at("update"))
            CustomizeLink(onCustomize)
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppsSettings(model, onApps, at("apps"))
                WuosFirst(model, onBecomeHome, at("home"))
                KeyboardSettings(model, at("keyboard"))
                at("phone").let { f ->
                    Category(WuIcons.phone, "Téléphone et messages", if (prefs.wuPhone) "Ceux de WuOS" else "Ceux du téléphone", f.open, f.toggle) {
                        Toggle("Utiliser Téléphone et Messages de WuOS", prefs.wuPhone) { set(prefs.copy(wuPhone = it)) }
                        Note(if (prefs.wuPhone) "Les icônes Téléphone et Messages ouvrent ceux de WuOS. Les appels et les SMS arrivent comme d'habitude." else "Les icônes Téléphone et Messages ouvrent les apps habituelles du téléphone.")
                        CallsSettings()
                        SmsSettings()
                    }
                }
                at("contacts").let { f -> ContactsSettings(f.open, f.toggle) }
                // Only on the admin's phone (see SecurityStore.admin).
                if (model.security.admin) at("memocat").let { f ->
                    val security = model.security
                    LaunchedEffect(f.open) { if (f.open) security.refreshSaved() }
                    Category(WuIcons.cat, "MemoCat", if (security.rememberLogin) "Sécurité · mot de passe retenu" else "Sécurité", f.open, f.toggle) {
                        Line("Sécurité MemoCat", onClick = onSecurity)
                        Toggle("Retenir mon mot de passe MemoCat", security.rememberLogin) { security.setRemember(it) }
                        if (security.rememberLogin) {
                            Note(
                                security.savedName?.let { "Retenu pour « $it ». MemoCat, MemoChat et la console se remplissent seuls ; rien n'est envoyé sans toi." }
                                    ?: "Rien de retenu pour l'instant : il le sera à ta prochaine connexion à MemoCat, MemoChat ou la console.",
                            )
                            if (security.savedName != null) Line("Oublier le mot de passe", color = Wu.danger) { security.forgetLogin() }
                        }
                    }
                }
                at("backup").let { f -> BackupSettings(model, f.open, f.toggle) }
                // Which build of WuPad and WuOS goes to whom (behind the fingerprint).
                TowerEntry(onTower)
                HiddenApps(model, at("hidden"))
                Tidying(model, at("tidy"))
                at("health").let { f -> app.wuos.system.HealthJournal(f.open, f.toggle) }
            }

            // The admin's secret way in: 5 taps here open MemoCat's sign-in.
            // And a long press: « Rejoindre la Tour » (only the owner shows it).
            var taps by remember { mutableStateOf(0) }
            var join by remember { mutableStateOf(false) }
            if (join) JoinTowerDialog { join = false }
            val onSecurityNow by rememberUpdatedState(onSecurity)
            Text(
                "WuOS ${BuildConfig.VERSION_NAME} by CybWu · build ${BuildConfig.BUILD_NUMBER}",
                color = Wu.muted, fontFamily = Fonts.mono, fontSize = 11.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp)
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { join = true }) { if (++taps >= 5) { taps = 0; onSecurityNow() } } },
            )
        }
    }
}


/** A category's place: open or not, and how to open or close it. */
private class Fold(val open: Boolean, val toggle: () -> Unit)

/** What the « Mise à jour » line knows. */
private sealed interface Check {
    data object Idle : Check
    data object Asking : Check
    data class UpToDate(val remembered: Boolean) : Check
    data class Newer(val build: Int, val apkUrl: String, val version: String) : Check
    data object Failed : Check
}

/**
 * At the very top: whether WuOS is up to date (our server, else GitHub), asked by itself as Réglages opens.
 * A newer build: a big « Mettre à jour WuOS » first, one touch; else the folded line, « Vérifier » inside.
 */
@Composable
private fun Updates(model: WuModel, fold: Fold) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var check by remember { mutableStateOf<Check>(Check.Idle) }
    val progress = model.installing[context.packageName]
    suspend fun ask() {
        check = Check.Asking
        val latest = UpdateCheck.latest(context)
        check = when {
            latest == null -> Check.Failed
            UpdateCheck.isNewer(latest) -> Check.Newer(UpdateCheck.buildOfTag(latest.tag) ?: 0, latest.apkUrl, UpdateCheck.versionOfTag(latest.tag) ?: "")
            else -> Check.UpToDate(latest.remembered)
        }
    }
    LaunchedEffect(Unit) { if (BuildConfig.FROM_CI) ask() }
    val newer = check as? Check.Newer
    if (BuildConfig.FROM_CI && (newer != null || progress != null)) {
        Row(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Wu.tealGlow)
                .clickable(enabled = progress == null && newer != null, role = Role.Button) { newer?.let { model.install(context, context.packageName, it.apkUrl) } }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("↓", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    when {
                        progress == null -> "Mettre à jour WuOS"
                        progress >= 100 -> "Installation…"
                        progress < 0 -> "Téléchargement…"
                        else -> "Téléchargement… $progress %"
                    },
                    color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                )
                Text(
                    if (newer != null) "WuOS ${newer.version} disponible · vous avez la ${BuildConfig.VERSION_NAME}" else "WuOS redémarre tout seul ensuite",
                    color = Wu.onTeal.copy(alpha = 0.8f), fontFamily = Fonts.body, fontSize = 13.sp,
                )
            }
        }
        return
    }
    Box(Modifier.padding(top = 12.dp)) { Category(WuIcons.update, "Mise à jour de WuOS", "Version ${BuildConfig.VERSION_NAME}", fold.open, fold.toggle) {
        when {
            !BuildConfig.FROM_CI -> Note("Build local : il ne cherche pas de mise à jour.")
            progress != null -> Note(if (progress < 100) "Téléchargement… $progress %" else "Installation…")
            else -> when (val c = check) {
                Check.Asking -> Note("Vérification…")
                is Check.Newer -> Line("Mettre à jour vers WuOS ${c.version}", color = Wu.teal) {
                    model.install(context, context.packageName, c.apkUrl)
                }
                else -> {
                    if (c is Check.UpToDate) Note(
                        if (c.remembered) "Pas de réponse en ligne pour l'instant. D'après la dernière vérification, WuOS est à jour (version ${BuildConfig.VERSION_NAME})."
                        else "WuOS est à jour (version ${BuildConfig.VERSION_NAME}).",
                    )
                    if (c == Check.Failed) Note("Vérification impossible : vérifie la connexion et réessaie.")
                    Line("Vérifier maintenant") { scope.launch { ask() } }
                    Note("WuOS vérifie aussi tout seul : toutes les 15 minutes, même fermé (une notification le dit), et toutes les 10 minutes sur l'accueil.")
                }
            }
        }
    } }
}

/** The first line: the colours, fonts and bubbles have their own screen. */
@Composable
private fun CustomizeLink(onClick: () -> Unit) {
    Row(
        Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Wu.tealGlow)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(BrushIcon, contentDescription = null, tint = Wu.onTeal)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("Personnaliser", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("Thème, police, couleurs, formes des apps", color = Wu.onTeal.copy(alpha = 0.8f), fontFamily = Fonts.body, fontSize = 13.sp)
        }
    }
}

/**
 * Applications: every app of the phone, each with its page in WuOS; and
 * which of ours may notify ([NotifMute]): WuOS's own, then our installed apps.
 */
@Composable
private fun AppsSettings(model: WuModel, onApps: () -> Unit, fold: Fold) {
    val context = LocalContext.current
    var off by remember { mutableStateOf(NotifMute.muted(context)) }
    var access by remember { mutableStateOf(notificationAccessGranted(context)) }
    LifecycleResumeEffect(Unit) {
        access = notificationAccessGranted(context)
        onPauseOrDispose { }
    }
    val ours = NotifMute.own + Family.apps.filter { f -> model.apps.any { it.pkg == f.pkg } }.map { NotifMute.Source(it.pkg, it.name, it.pkg) }
    val summary = when (val n = ours.count { it.key in off }) {
        0 -> "Notifications : toutes"
        1 -> "Notifications : 1 coupée"
        else -> "Notifications : $n coupées"
    }
    Category(WuIcons.box, "Applications", summary, fold.open, fold.toggle) {
        // Our apps: install, update, go back to a previous build, in Wu Store (its own window).
        Line("Nos apps : Wu Store (installer, mettre à jour)", color = Wu.teal) {
            app.wuos.OwnAppActivity.open(context, app.wuos.apps.OwnApp.STORE)
        }
        Line("Toutes les apps : place, utilisation, autorisations", onClick = onApps)
        Text("Notifications", color = Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 2.dp))
        if (!access) Line("Donner à WuOS l'accès aux notifications", color = Wu.teal) { openNotificationAccess(context) }
        ours.forEach { src ->
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(src.icon, 32.dp, badge = false)
                Box(Modifier.weight(1f).padding(start = 4.dp)) {
                    Toggle(src.name, src.key !in off) { on ->
                        NotifMute.set(context, src.key, on)
                        off = NotifMute.muted(context)
                    }
                }
            }
        }
        Note("Coupée : WuOS ne la montre plus (ni point, ni flèche) et l'efface aussitôt d'Android ; les SMS et mails de WuOS ne sont même plus annoncés. Android peut encore sonner un instant pour les autres apps, et garde les notifications permanentes (lecture, enregistrement).")
    }
}

/**
 * WuOS first: the home screen of the phone, back in front when the phone
 * wakes (plan B if Android refuses it), and Nyx to open the links. Each
 * line only when there is something to do.
 */
@Composable
private fun WuosFirst(model: WuModel, onBecomeHome: () -> Unit, fold: Fold) {
    val context = LocalContext.current
    val prefs = model.prefs
    var isHome by remember { mutableStateOf(Device.isHome(context)) }
    var showOver by remember { mutableStateOf(Device.canShowOver(context)) }
    var browser by remember { mutableStateOf(Device.browser(context)) }
    var assistant by remember { mutableStateOf(Assistant.isDefault(context)) }
    LifecycleResumeEffect(Unit) {
        isHome = Device.isHome(context)
        showOver = Device.canShowOver(context)
        browser = Device.browser(context)
        assistant = Assistant.isDefault(context)
        onPauseOrDispose { }
    }
    // Android's own question if this phone allows it (stock Android doesn't: its window closes at once),
    // then, if WuOS still isn't the assistant, Android's page where it is chosen.
    val askAssistant = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        assistant = Assistant.isDefault(context)
        if (!assistant) Assistant.openSettings(context)
    }
    Category(WuIcons.home, "Écran d'accueil", if (isHome) "WuOS est l'accueil du téléphone" else "WuOS n'est pas encore l'accueil", fold.open, fold.toggle) {
        if (isHome) {
            Note("WuOS est l'écran d'accueil du téléphone.")
        } else {
            Line("Utiliser WuOS comme écran d'accueil", color = Wu.teal, onClick = onBecomeHome)
        }
        Toggle("Retrouver WuOS quand je rallume l'écran", prefs.backOnWake) { model.updatePrefs(prefs.copy(backOnWake = it)) }
        if (prefs.backOnWake && !showOver) {
            Line("Ça ne marche pas ? Donner la permission à WuOS", color = Wu.text2) { Installed.start(context, Device.showOverSettings(context)) }
        }
        if (model.isInstalled(Family.BROWSER) && browser != Family.BROWSER) {
            Line("Ouvrir les liens internet avec Nyx", color = Wu.teal) { Installed.start(context, Device.defaultAppsSettings) }
        }
        if (assistant) {
            Note("Assistant : WuOS. Un appui long sur le bouton d'accueil ouvre la recherche de WuOS.")
        } else {
            Line("Assistant : WuOS", color = Wu.teal) {
                val ask = Assistant.requestIntent(context)
                if (ask == null || runCatching { askAssistant.launch(ask) }.isFailure) Assistant.openSettings(context)
            }
            Note("Un appui long sur le bouton d'accueil ouvre WuOS au lieu de Google. Android le fait choisir dans ses réglages : « Assistant numérique par défaut ».")
        }
        // Also: three quick taps just under the wolf (top right of the home) show a small cross that does the same.
        Line("Quitter WuOS (revenir à l'accueil d'Android)", color = Wu.text2) { model.leave(context) }
        Line("Refaire le guide d'installation", color = Wu.text2) { app.wuos.ui.Guide.restart(context) }
        SafetyTests()
    }
}

/**
 * The safety net, tried for real: a crash, or a frozen WuOS (10 s). Each time
 * the phone must land on Android's own home, with a « WuOS a planté » notification;
 * twice within 5 minutes puts WuOS aside (rescue) until it is restarted.
 */
@Composable
private fun SafetyTests() {
    var trying by remember { mutableStateOf<String?>(null) }
    Note("Filet de sauvetage : si WuOS plante ou se fige plus de 10 secondes, le téléphone revient tout seul à l'accueil d'Android, avec une notification pour relancer WuOS. Deux fois en 5 minutes : WuOS se met de côté jusqu'à ce qu'on le relance. Dernier recours, toujours : redémarrer en mode sécurisé (appui long sur « Éteindre »).")
    Line("Tester : simuler un plantage", color = Wu.text2) { trying = "crash" }
    Line("Tester : simuler un gel (10 secondes)", color = Wu.text2) { trying = "freeze" }
    trying?.let { what ->
        AlertDialog(
            onDismissRequest = { trying = null },
            containerColor = Wu.elev1,
            title = { Text(if (what == "crash") "Simuler un plantage ?" else "Simuler un gel ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (what == "crash") "WuOS va planter exprès. Tu dois arriver sur l'accueil d'Android, avec la notification « WuOS a planté »."
                    else "WuOS va se figer exprès. Au bout de 10 secondes, tu dois arriver sur l'accueil d'Android, avec la notification « WuOS s'est figé ».",
                    color = Wu.text2, fontFamily = Fonts.body,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    trying = null
                    val main = android.os.Handler(android.os.Looper.getMainLooper())
                    if (what == "crash") main.postDelayed({ throw RuntimeException("Test du filet de sauvetage (plantage simulé depuis Réglages)") }, 300)
                    else main.postDelayed({ Thread.sleep(15_000) }, 300)
                }) { Text("Oui, essayer", color = Wu.danger, fontFamily = Fonts.body) }
            },
            dismissButton = { TextButton(onClick = { trying = null }) { Text("Annuler", color = Wu.text, fontFamily = Fonts.body) } },
        )
    }
}

/**
 * WuOS Clavier's settings, here only (never in the keyboard): switch it
 * on, choose it, and its languages in Android (French AZERTY, Spanish
 * QWERTY: one, the other or both, then 🌐 on the keyboard).
 */
@Composable
private fun KeyboardSettings(model: WuModel, fold: Fold) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(Device.keyboardOn(context)) }
    var inUse by remember { mutableStateOf(Device.keyboardInUse(context)) }
    LifecycleResumeEffect(Unit) {
        on = Device.keyboardOn(context)
        inUse = Device.keyboardInUse(context)
        onPauseOrDispose { }
    }
    val summary = when { inUse -> "Le clavier WuOS est utilisé"; on -> "Activé, pas encore choisi"; else -> "Clavier du téléphone" }
    Category(WuIcons.keyboard, "Clavier", summary, fold.open, fold.toggle) {
        // First switched on in Android's list (Android warns about every keyboard), then chosen.
        when {
            !on -> {
                Note("Deux étapes : l'activer dans Android, puis le choisir.")
                Line("Étape 1 : activer le clavier WuOS", color = Wu.teal) {
                    Toast.makeText(context, "Active « WuOS Clavier », puis reviens ici", Toast.LENGTH_LONG).show()
                    Installed.start(context, Device.keyboardSettings)
                }
            }
            !inUse -> Line("Étape 2 : choisir le clavier WuOS", color = Wu.teal) { Device.chooseKeyboard(context) }
            else -> Note("Le clavier WuOS est le clavier du téléphone.")
        }
        if (on) {
            Line("Langues : français, espagnol ou les deux") { Installed.start(context, Device.keyboardLanguages(context)) }
            Note("Avec les deux, la touche 🌐 du clavier passe de l'une à l'autre. Appui long sur 🌐 : choisir un autre clavier, comme Gboard.")
            KeySizeSetting(model)
            Toggle("Corrections sûres (accents, apostrophes)", model.prefs.keyboardSafe) { model.updatePrefs(model.prefs.copy(keyboardSafe = it)) }
            Note("Seulement le sûr, à l'espace : ca → ça, deja → déjà, l heure → l'heure, j'ai lance → j'ai lancé, a tout a l heure → à tout à l'heure. Jamais un mot remplacé par un autre (wsh, jsp, mdr restent). Le mot tel que tapé est proposé en premier au-dessus des touches, entre guillemets : un toucher le garde, comme ⌫ juste après.")
            Toggle("Correction des mots", model.prefs.keyboardCorrect) { model.updatePrefs(model.prefs.copy(keyboardCorrect = it)) }
            Note("En plus : un mot mal tapé (femle) : le bon mot (femme) est proposé au-dessus des touches, et écrit seul quand c'est presque certain. Jamais dans les mots de passe ni les adresses. ⌫ juste après annule. Tout reste sur le téléphone.")
            Note("Dictionnaire : Lexique 3.83 (B. New, C. Pallier, lexique.org), licence CC BY-SA 4.0. Langues : wordfreq 3.1 (R. Speer), licence CC BY-SA 4.0.")
            Toggle("Espace avant ? ! : ;", model.prefs.keyboardFrenchSpaces) { model.updatePrefs(model.prefs.copy(keyboardFrenchSpaces = it)) }
            Note("« quoi? » devient « quoi ? », comme on l'écrit en français (une espace insécable). Jamais après un chiffre (12:30), dans un lien ou une adresse, ni dans un smiley :) ;-)")
            Toggle("Kaomoji de MemoChat", model.prefs.keyboardKaomoji) { model.updatePrefs(model.prefs.copy(keyboardKaomoji = it)) }
            Note("Tape « câlin » : (づ｡◕‿‿◕｡)づ est proposé au-dessus des touches ; « ( » propose des visages. Dans MemoChat et MemoCat, les Cybwuji aussi. Un toucher l'écrit. Tout reste sur le téléphone. Liste : kaomoji-collection, licence MIT.")
            LearnedWords()
            TouchReset()
        }
        // Diagnostic: what Android says, and the keyboard's last error. A tap copies it, to send it.
        val report = Device.keyboardReport(context) + (Device.keyboardCrash(context)?.let { "\n\nDernière erreur :\n$it" } ?: "")
        Line("Le clavier ne s'affiche pas ? Copier le diagnostic", color = Wu.text2) {
            context.getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText("Diagnostic clavier", report))
            Toast.makeText(context, "Diagnostic copié : colle-le à Claude", Toast.LENGTH_LONG).show()
        }
    }
}

/** At the bottom: start the sorting afresh, forget what I open (each confirmed), back to the phone's own home. */
@Composable
private fun Tidying(model: WuModel, fold: Fold) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf<String?>(null) }
    Category(WuIcons.sparkle, "Rangement des tiroirs", "Ranger à nouveau, oublier", fold.open, fold.toggle) {
        if (confirm == RESORT) {
            Note("Les tiroirs sont refaits d'après le type de chaque app. Barre du bas, Favoris et apps masquées ne bougent pas.")
            Line("Oui, tout ranger à nouveau", color = Wu.danger) {
                model.update(resort(model.layout, model.apps, model.ourPackages, app.wuos.home.DOCK_START))
                confirm = null
            }
            Line("Annuler", color = Wu.text2) { confirm = null }
        } else {
            Line("Tout ranger à nouveau") { confirm = RESORT }
        }
        if (confirm == FORGET) {
            Line("Oui, oublier les apps souvent utilisées", color = Wu.danger) {
                model.update(forgetUses(model.layout))
                confirm = null
            }
            Line("Annuler", color = Wu.text2) { confirm = null }
        } else {
            Line("Oublier les apps souvent utilisées", enabled = model.layout.uses.isNotEmpty()) { confirm = FORGET }
        }
        if (Device.isHome(context)) {
            Line("Revenir à l'accueil d'origine", color = Wu.text2) { Installed.start(context, Device.homeSettings) }
        }
    }
}

private const val RESORT = "resort"
private const val FORGET = "forget"


/** The apps hidden from the drawers, each with "Afficher". */
@Composable
private fun HiddenApps(model: WuModel, fold: Fold) {
    val hidden = model.apps.filter { it.pkg in model.layout.hidden }
    Category(WuIcons.hidden, "Apps masquées", if (hidden.isEmpty()) "Aucune" else "${hidden.size} masquée" + if (hidden.size > 1) "s" else "", fold.open, fold.toggle) {
        if (hidden.isEmpty()) {
            Note("Aucune. Appui long sur une app, puis « Masquer ».")
        }
        hidden.forEach { app ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.pkg, 36.dp, badge = false)
                Text(app.label, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 12.dp))
                Text(
                    "Afficher",
                    color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClickLabel = "Afficher ${app.label}", role = Role.Button) { model.update(toggleHidden(model.layout, app.pkg)) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

// ------------------------------------------------------------- Pieces --

@Composable
private fun Note(text: String) {
    Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
}

/** A line you tap. */
@Composable
private fun Line(text: String, enabled: Boolean = true, color: Color = Wu.text, onClick: () -> Unit) {
    Text(
        text,
        color = if (enabled) color else Wu.muted,
        fontFamily = Fonts.body,
        fontSize = 15.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp),
    )
}

/** A line with a switch; the whole line toggles it. */
@Composable
internal fun Toggle(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = on,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Wu.onTeal, checkedTrackColor = Wu.teal,
                uncheckedThumbColor = Wu.text2, uncheckedTrackColor = Wu.elev2, uncheckedBorderColor = Wu.elev3,
            ),
        )
    }
}

/**
 * « Taille des touches »: Petit, Normal (as always), Grand, Très grand; the keys just under, at the size chosen,
 * to try (what is typed stays here). The keyboard takes it the next time it opens.
 */
@Composable
private fun KeySizeSetting(model: WuModel) {
    val size = model.prefs.keyboardKeySize
    Text("Taille des touches", color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp)).background(Wu.elev1).padding(3.dp)) {
        Prefs.KeySize.entries.forEach { s ->
            val on = s == size
            Text(
                s.label, color = if (on) Wu.text else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                textAlign = TextAlign.Center, maxLines = 1,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (on) Wu.elev2 else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { model.updatePrefs(model.prefs.copy(keyboardKeySize = s)) }
                    .padding(vertical = 9.dp),
            )
        }
    }
    app.wuos.keyboard.KeySizePreview(size.scale, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp))
}

/**
 * The words WuOS Clavier learned (its file, read here, written back when one is
 * forgotten; the keyboard reads it again the next time it opens).
 */
@Composable
private fun LearnedWords() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { java.io.File(context.filesDir, Learned.FILE) }
    var learned by remember { mutableStateOf<Learned?>(null) }
    var words by remember { mutableStateOf(emptyList<String>()) }
    var open by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        scope.launch {
            val l = withContext(Dispatchers.IO) { Learned.load(file) }
            learned = l
            words = l.words()
        }
        onPauseOrDispose { }
    }
    fun change(edit: (Learned) -> Unit) {
        val l = learned ?: return
        edit(l)
        words = l.words()
        scope.launch(Dispatchers.IO) { l.save(file) }
    }
    Line("Mots appris : ${words.size}", color = Wu.text2) { sure = false; open = true }
    Note("Seulement ceux que tu choisis : un mot inconnu s'affiche au-dessus des touches avec un « + », touche-le pour le garder. Il n'est plus jamais corrigé. Les mots que tu mets à la suite aident à choisir (comme cz → comme ça). Sur le téléphone seulement.")
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        containerColor = Wu.elev1,
        title = { Text("Mots appris", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (words.isEmpty()) Text("Aucun pour l'instant.", color = Wu.text2, fontFamily = Fonts.body)
                words.forEach { w ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(w, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("✕", color = Wu.text2, fontFamily = Fonts.body, fontSize = 16.sp,
                            modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) { change { it.forget(w) } }.padding(10.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Fermer", color = Wu.text, fontFamily = Fonts.body) } },
        dismissButton = {
            TextButton(onClick = { if (sure) { change { it.clear() }; open = false } else sure = true }) {
                Text(if (sure) "Sûr ? Tout oublier" else "Tout oublier", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.Bold)
            }
        },
    )
}

/**
 * « Réapprendre ma frappe »: forgets where this person touches the keys (its file deleted;
 * the keyboard starts learning again the next time it opens). Asked once more before.
 */
@Composable
private fun TouchReset() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    Line(if (done) "Frappe oubliée : le clavier réapprend" else "Réapprendre ma frappe", color = Wu.text2) { if (!done) ask = true }
    Note("Le clavier apprend où chaque pouce touche les lettres, pour viser juste. Si un autre a beaucoup tapé, ou si tu changes de prise : il repart de zéro. Les mots appris restent.")
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        containerColor = Wu.elev1,
        title = { Text("Réapprendre ma frappe ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { Text("Le clavier oublie où tu touches les touches et réapprend en quelques phrases.", color = Wu.text2, fontFamily = Fonts.body) },
        confirmButton = {
            TextButton(onClick = {
                ask = false
                scope.launch(Dispatchers.IO) { runCatching { java.io.File(context.filesDir, app.wuos.keyboard.TouchModel.FILE).delete() } }
                done = true
            }) { Text("Réapprendre", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Annuler", color = Wu.text, fontFamily = Fonts.body) } },
    )
}

/**
 * WuOS as the phone app (Android asks): its own call screen for every call, and
 * the blocked numbers kept here. Back to the phone's own app in Android's « Apps par défaut ».
 */
@Composable
private fun CallsSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ours by remember { mutableStateOf(Device.defaultDialer(context) == context.packageName) }
    var blocked by remember { mutableStateOf(emptyList<Pair<Long, String>>()) }
    var showBlocked by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        ours = Device.defaultDialer(context) == context.packageName
        scope.launch { blocked = withContext(Dispatchers.IO) { if (app.wuos.phone.Blocked.allowed(context)) app.wuos.phone.Blocked.list(context) else emptyList() } }
        onPauseOrDispose { }
    }
    val notifications = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    val become = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        ours = Device.defaultDialer(context) == context.packageName
        // Its notification (Répondre / Raccrocher), from Android 13 on.
        if (ours && android.os.Build.VERSION.SDK_INT >= 33) notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    if (ours) {
        Note("Appels : WuOS est l'app de téléphone. Chaque appel s'affiche sur l'écran d'appel de WuOS ; Android sonne et garde le journal comme avant.")
        Line("Numéros bloqués : ${blocked.size}", color = Wu.text2) { showBlocked = true }
        Line("Revenir à l'app de téléphone d'Android", color = Wu.text2) {
            if (!Device.openDefaultApps(context)) Toast.makeText(context, "Impossible d'ouvrir les réglages : ${Device.DEFAULT_PHONE_PATH}", Toast.LENGTH_LONG).show()
        }
        Note("Sinon : ${Device.DEFAULT_PHONE_PATH}.")
    } else {
        Line("Appels : utiliser l'écran d'appel de WuOS", color = Wu.teal) {
            Device.becomeDialerIntent(context)?.let { runCatching { become.launch(it) } } ?: Installed.start(context, Device.defaultAppsSettings)
        }
        Note("Android demande une fois. Ensuite WuOS répond, raccroche, met en attente, bloque les numéros. Réversible à tout moment.")
        Line("Numéros bloqués d'Android", color = Wu.text2) {
            if (!app.wuos.phone.Blocked.openAndroidList(context)) Toast.makeText(context, "Impossible : ce téléphone n'ouvre pas sa liste de numéros bloqués", Toast.LENGTH_LONG).show()
        }
    }
    if (showBlocked) BlockedNumbersDialog {
        showBlocked = false
        scope.launch { blocked = withContext(Dispatchers.IO) { if (app.wuos.phone.Blocked.allowed(context)) app.wuos.phone.Blocked.list(context) else emptyList() } }
    }
}

/**
 * WuOS as the SMS app (Android asks): it receives the SMS, keeps them and shows
 * them; MMS not yet (a notification says so). The app before is remembered, to go back.
 */
@Composable
private fun SmsSettings() {
    val context = LocalContext.current
    val store = remember { context.getSharedPreferences("wuos", android.content.Context.MODE_PRIVATE) }
    var ours by remember { mutableStateOf(Device.defaultSms(context) == context.packageName) }
    LifecycleResumeEffect(Unit) { ours = Device.defaultSms(context) == context.packageName; onPauseOrDispose { } }
    val notifications = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    val become = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        ours = Device.defaultSms(context) == context.packageName
        if (ours && android.os.Build.VERSION.SDK_INT >= 33) notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    val before = store.getString("smsBefore", null)
    val beforeName = before?.let { pkg -> runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull() }
    if (ours) {
        Note("Messages : WuOS est l'app SMS. Il reçoit, garde et affiche les SMS. Les MMS (photos, groupes) ne sont pas encore téléchargés : une notification le dit à chaque fois.")
        Line("Revenir à " + (beforeName ?: "l'ancienne app SMS"), color = Wu.text2) {
            val back = if (android.os.Build.VERSION.SDK_INT < 29 && before != null)
                Intent(android.provider.Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).putExtra(android.provider.Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, before)
            else Device.defaultAppsSettings
            Installed.start(context, back)
        }
    } else {
        Line("Messages : recevoir les SMS dans WuOS", color = Wu.teal) {
            Device.defaultSms(context)?.let { store.edit().putString("smsBefore", it).apply() }
            Device.becomeSmsIntent(context)?.let { runCatching { become.launch(it) } } ?: Installed.start(context, Device.defaultAppsSettings)
        }
        Note("Android demande une fois. Attention : tant que WuOS ne télécharge pas les MMS, garde l'ancienne app si tu reçois souvent des photos par SMS. Réversible à tout moment.")
    }
}
