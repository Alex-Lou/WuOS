package app.wuos.ui

import android.widget.Toast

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
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import app.wuos.home.Prefs
import app.wuos.home.forgetUses
import app.wuos.home.resort
import app.wuos.home.toggleHidden
import app.wuos.system.Device
import app.wuos.update.UpdateCheck
import kotlinx.coroutines.launch

/**
 * Settings, kept short: the way to Personnaliser (the looks), WuOS first
 * (home screen, back on waking, Nyx for the links), what the home shows,
 * the hidden apps, and the tidying up at the bottom.
 */
@Composable
fun SettingsScreen(model: WuModel, onBack: () -> Unit, onBecomeHome: () -> Unit, onCustomize: () -> Unit, onSecurity: () -> Unit = {}) {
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
            CustomizeLink(onCustomize)
            WuosFirst(model, onBecomeHome)
            KeyboardSettings(model)
            Section("MemoCat") { Line("Sécurité MemoCat", onClick = onSecurity) }
            Section("Téléphone et messages") {
                Toggle("Téléphone et Messages de WuOS", prefs.wuPhone) { set(prefs.copy(wuPhone = it)) }
                Note(if (prefs.wuPhone) "Les icônes Téléphone et Messages ouvrent ceux de WuOS. L'écran d'appel et la réception des SMS restent ceux d'Android." else "Les icônes Téléphone et Messages ouvrent les apps du téléphone.")
            }

            HiddenApps(model)
            Tidying(model)
            Updates(model)

            Text(
                "WuOS by CybWu · build ${BuildConfig.BUILD_NUMBER}",
                color = Wu.muted, fontFamily = Fonts.mono, fontSize = 11.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            )
        }
    }
}


/** What the « Mise à jour » line knows. */
private sealed interface Check {
    data object Idle : Check
    data object Asking : Check
    data class UpToDate(val remembered: Boolean) : Check
    data class Newer(val build: Int, val apkUrl: String) : Check
    data object Failed : Check
}

/** At the very bottom: ask now whether WuOS is up to date (our server, else GitHub), and update it from here. */
@Composable
private fun Updates(model: WuModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var check by remember { mutableStateOf<Check>(Check.Idle) }
    val progress = model.installing[context.packageName]
    Section("Mise à jour") {
        when {
            !BuildConfig.FROM_CI -> Note("Build local : il ne cherche pas de mise à jour.")
            progress != null -> Note(if (progress < 100) "Téléchargement… $progress %" else "Installation…")
            else -> when (val c = check) {
                Check.Asking -> Note("Vérification…")
                is Check.Newer -> Line("Mettre à jour vers le build ${c.build}", color = Wu.teal) {
                    model.install(context, context.packageName, c.apkUrl)
                }
                else -> {
                    if (c is Check.UpToDate) Note(
                        if (c.remembered) "Pas de réponse en ligne pour l'instant. D'après la dernière vérification, WuOS est à jour (build ${BuildConfig.BUILD_NUMBER})."
                        else "WuOS est à jour (build ${BuildConfig.BUILD_NUMBER}).",
                    )
                    if (c == Check.Failed) Note("Vérification impossible : vérifie la connexion et réessaie.")
                    Line("Vérifier les mises à jour") {
                        check = Check.Asking
                        scope.launch {
                            val latest = UpdateCheck.latest(context)
                            check = when {
                                latest == null -> Check.Failed
                                UpdateCheck.isNewer(latest) -> Check.Newer(UpdateCheck.buildOfTag(latest.tag) ?: 0, latest.apkUrl)
                                else -> Check.UpToDate(latest.remembered)
                            }
                        }
                    }
                }
            }
        }
    }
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
 * WuOS first: the home screen of the phone, back in front when the phone
 * wakes (plan B if Android refuses it), and Nyx to open the links. Each
 * line only when there is something to do.
 */
@Composable
private fun WuosFirst(model: WuModel, onBecomeHome: () -> Unit) {
    val context = LocalContext.current
    val prefs = model.prefs
    var isHome by remember { mutableStateOf(Device.isHome(context)) }
    var showOver by remember { mutableStateOf(Device.canShowOver(context)) }
    var browser by remember { mutableStateOf(Device.browser(context)) }
    LifecycleResumeEffect(Unit) {
        isHome = Device.isHome(context)
        showOver = Device.canShowOver(context)
        browser = Device.browser(context)
        onPauseOrDispose { }
    }
    Section("WuOS") {
        if (isHome) {
            Note("WuOS est l'écran d'accueil du téléphone.")
        } else {
            Line("En faire l'écran d'accueil", color = Wu.teal, onClick = onBecomeHome)
        }
        Toggle("Revenir à WuOS en sortant de veille", prefs.backOnWake) { model.updatePrefs(prefs.copy(backOnWake = it)) }
        if (prefs.backOnWake && !showOver) {
            Line("Il ne revient pas ? Autoriser l'affichage par-dessus", color = Wu.text2) { Installed.start(context, Device.showOverSettings(context)) }
        }
        if (model.isInstalled(Family.BROWSER) && browser != Family.BROWSER) {
            Line("Ouvrir les liens avec Nyx", color = Wu.teal) { Installed.start(context, Device.defaultAppsSettings) }
        }
        // Also: a double tap at the top right of the home shows a small cross that does the same.
        Line("Quitter WuOS (revenir à l'accueil d'Android)", color = Wu.text2) { model.leave(context) }
    }
}

/**
 * WuOS Clavier's settings, here only (never in the keyboard): switch it
 * on, choose it, and its letters (AZERTY in French or QWERTY in Spanish).
 */
@Composable
private fun KeyboardSettings(model: WuModel) {
    val context = LocalContext.current
    val prefs = model.prefs
    var on by remember { mutableStateOf(Device.keyboardOn(context)) }
    var inUse by remember { mutableStateOf(Device.keyboardInUse(context)) }
    LifecycleResumeEffect(Unit) {
        on = Device.keyboardOn(context)
        inUse = Device.keyboardInUse(context)
        onPauseOrDispose { }
    }
    Section("Clavier") {
        // First switched on in Android's list (Android warns about every keyboard), then chosen.
        when {
            !on -> Line("Activer le clavier WuOS", color = Wu.teal) {
                Toast.makeText(context, "Active « WuOS Clavier », puis reviens ici", Toast.LENGTH_LONG).show()
                Installed.start(context, Device.keyboardSettings)
            }
            !inUse -> Line("Choisir le clavier WuOS", color = Wu.teal) { Device.chooseKeyboard(context) }
            else -> Note("Le clavier WuOS est le clavier du téléphone.")
        }
        Pick("Français (AZERTY)", prefs.keyboard == Prefs.KeyboardLayout.AZERTY) { model.updatePrefs(prefs.copy(keyboard = Prefs.KeyboardLayout.AZERTY)) }
        Pick("Español (QWERTY)", prefs.keyboard == Prefs.KeyboardLayout.QWERTY_ES) { model.updatePrefs(prefs.copy(keyboard = Prefs.KeyboardLayout.QWERTY_ES)) }
    }
}

/** One of a few choices: a check on the chosen one; the whole line chooses. */
@Composable
private fun Pick(text: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Wu.teal, modifier = Modifier.size(20.dp))
    }
}

/** At the bottom: start the sorting afresh, forget what I open (each confirmed), back to the phone's own home. */
@Composable
private fun Tidying(model: WuModel) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf<String?>(null) }
    Section("Rangement") {
        if (confirm == RESORT) {
            Note("Les tiroirs sont refaits d'après le type de chaque app. Barre du bas, Favoris et apps masquées ne bougent pas.")
            Line("Oui, tout ranger à nouveau", color = Wu.danger) {
                model.update(resort(model.layout, model.apps, model.ourPackages, model.prefs.dockSize))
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
private fun HiddenApps(model: WuModel) {
    val hidden = model.apps.filter { it.pkg in model.layout.hidden }
    Section("Apps masquées") {
        if (hidden.isEmpty()) {
            Note("Aucune. Appui long sur une app, puis « Masquer ».")
        }
        hidden.forEach { app ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.pkg, 36.dp)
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
internal fun Section(title: String, content: @Composable () -> Unit) {
    MonoLabel(title, Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Wu.surface)
            .border(1.dp, Wu.line, RoundedCornerShape(16.dp))
            .padding(vertical = 6.dp, horizontal = 4.dp),
    ) { content() }
}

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
