package app.wuos.ui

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

/**
 * Settings: the theme, the home screen option and tidying up, what the
 * home shows, the dock and icons, the hidden apps.
 */
@Composable
fun SettingsScreen(model: WuModel, onBack: () -> Unit, onBecomeHome: () -> Unit) {
    val prefs = model.prefs
    val set = model::updatePrefs

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Retour à l'accueil", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Wu.text)
            }
            Text("Réglages", color = Wu.text, fontFamily = Fonts.display, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.weight(1f))
            WordMark(16)
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp)) {
            ThemePicker(prefs.theme) { set(prefs.copy(theme = it)) }
            HomeAndTidying(model, onBecomeHome)
            Priority(model)

            Section("Affichage de l'accueil") {
                Toggle("Prochain réveil", prefs.showAlarm) { set(prefs.copy(showAlarm = it)) }
                Toggle("Stockage", prefs.showStorage) { set(prefs.copy(showStorage = it)) }
                Toggle("Raccourcis (Note, Réveils, Fichiers)", prefs.showShortcuts) { set(prefs.copy(showShortcuts = it)) }
                Toggle("Favoris", prefs.showFavorites) { set(prefs.copy(showFavorites = it)) }
                Toggle("Souvent utilisées", prefs.showFrequent) { set(prefs.copy(showFrequent = it)) }
                Choice("Horloge", listOf(false to "Chiffres", true to "Aiguilles"), prefs.analogClock) { set(prefs.copy(analogClock = it)) }
                Choice(
                    "Heure",
                    listOf(Prefs.Clock.SYSTEM to "Système", Prefs.Clock.H24 to "24 h", Prefs.Clock.H12 to "12 h"),
                    prefs.clock,
                ) { set(prefs.copy(clock = it)) }
            }

            Section("Dock et icônes") {
                Choice("Apps dans le dock", Prefs.DOCK_SIZES.map { it to "$it" }, prefs.dockSize) { size ->
                    set(prefs.copy(dockSize = size))
                    // A smaller dock: the apps beyond it leave the dock (they stay in their drawer).
                    if (model.layout.dock.size > size) model.update(model.layout.copy(dock = model.layout.dock.take(size)))
                }
                Choice("Taille des icônes", listOf(false to "Normales", true to "Grandes"), prefs.bigIcons) { set(prefs.copy(bigIcons = it)) }
                Choice("Style des icônes", listOf(false to "D'origine", true to "WuOS"), prefs.wuIcons) { set(prefs.copy(wuIcons = it)) }
                Note("WuOS : les apps qui ont un dessin monochrome (Android 13 et plus) prennent la couleur du thème ; les autres gardent leur icône, posée sur la même tuile.")
            }

            HiddenApps(model)

            Text(
                "WuOS by CybWu · build ${BuildConfig.BUILD_NUMBER}",
                color = Wu.muted, fontFamily = Fonts.mono, fontSize = 11.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            )
        }
    }
}

private val themeNames = listOf(
    Prefs.Theme.BRAISE to "Braise",
    Prefs.Theme.NEBULA to "Nébuleuse",
    Prefs.Theme.PAPER to "Papier",
    Prefs.Theme.CYBWU to "CybWu",
)

/** The four themes, two by two, each drawn in its own colours: a tiny home (time, a card, the dock). */
@Composable
private fun ThemePicker(selected: Prefs.Theme, onSelect: (Prefs.Theme) -> Unit) {
    MonoLabel("Thème", Modifier.padding(start = 4.dp, top = 12.dp, bottom = 10.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        themeNames.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (theme, name) -> ThemeCard(Palettes.of(theme), name, theme == selected, Modifier.weight(1f)) { onSelect(theme) } }
            }
        }
    }
}

@Composable
private fun ThemeCard(p: Palette, name: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .clip(shape)
            .background(p.surface)
            .border(if (on) 1.5.dp else 1.dp, if (on) p.accent else Wu.line, shape)
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick)
            .padding(8.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(p.bg)
                .drawBehind {
                    for (g in p.glows) {
                        drawRect(Brush.radialGradient(listOf(g.color, Color.Transparent), Offset(size.width * g.x, size.height * g.y), size.width * g.radius))
                    }
                },
        ) {
            Text("14:57", color = p.text, fontFamily = Fonts.display, fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.6).sp, modifier = Modifier.padding(start = 10.dp, top = 6.dp))
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 10.dp).size(22.dp).clip(RoundedCornerShape(7.dp))
                    .background(Brush.linearGradient(listOf(p.accent, p.accent2))),
            )
            Box(Modifier.padding(start = 10.dp, end = 44.dp, top = 40.dp).fillMaxWidth().height(10.dp).clip(RoundedCornerShape(4.dp)).background(p.elev2))
            Box(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 10.dp, vertical = 9.dp).fillMaxWidth().height(16.dp)
                    .clip(RoundedCornerShape(6.dp)).background(p.elev2).border(1.dp, p.line, RoundedCornerShape(6.dp)),
            )
        }
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 2.dp, top = 9.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = p.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
            if (on) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = p.onAccent, modifier = Modifier.size(12.dp))
                }
            }
        }
    }
}

/** The home screen option, then "start the sorting afresh" and "forget what I open", each with a confirmation. */
@Composable
private fun HomeAndTidying(model: WuModel, onBecomeHome: () -> Unit) {
    val context = LocalContext.current
    var isHome by remember { mutableStateOf(Device.isHome(context)) }
    LifecycleResumeEffect(Unit) {
        isHome = Device.isHome(context)
        onPauseOrDispose { }
    }
    var confirm by remember { mutableStateOf<String?>(null) }

    Section("Écran d'accueil et rangement") {
        if (isHome) {
            Note("WuOS est ton écran d'accueil. Le bouton Accueil du téléphone ramène ici.")
            Line("Revenir à l'accueil d'origine") { Installed.start(context, Device.homeSettings) }
        } else {
            Note(
                "WuOS peut remplacer l'écran d'accueil du téléphone. Android te demande de confirmer, " +
                    "et tu peux revenir à l'accueil d'origine quand tu veux. Rien d'autre n'est changé.",
            )
            Line("Utiliser WuOS comme écran d'accueil", color = Wu.teal, onClick = onBecomeHome)
        }
        Divider()
        if (confirm == RESORT) {
            Note(
                "Les tiroirs sont refaits d'après le type de chaque app (banques, mails, jeux…). " +
                    "Les tiroirs que tu as créés disparaissent, leurs apps sont rangées à nouveau. " +
                    "Le dock, les apps masquées et « Souvent utilisées » ne bougent pas.",
            )
            Line("Oui, tout ranger à nouveau", color = Wu.danger) {
                model.update(resort(model.layout, model.apps, model.ourPackages, model.prefs.dockSize))
                confirm = null
            }
            Line("Annuler", color = Wu.text2) { confirm = null }
        } else {
            Line("Tout ranger à nouveau") { confirm = RESORT }
        }
        if (confirm == FORGET) {
            Note("« Souvent utilisées » repart de zéro. Rien d'autre ne change.")
            Line("Oui, oublier", color = Wu.danger) {
                model.update(forgetUses(model.layout))
                confirm = null
            }
            Line("Annuler", color = Wu.text2) { confirm = null }
        } else {
            Line("Oublier les apps souvent utilisées", enabled = model.layout.uses.isNotEmpty()) { confirm = FORGET }
        }
    }
}

/**
 * WuOS first: back in front when the phone wakes (with plan B if Android
 * refuses it), and Nyx to open the links.
 */
@Composable
private fun Priority(model: WuModel) {
    val context = LocalContext.current
    val prefs = model.prefs
    var showOver by remember { mutableStateOf(Device.canShowOver(context)) }
    var browser by remember { mutableStateOf(Device.browser(context)) }
    LifecycleResumeEffect(Unit) {
        showOver = Device.canShowOver(context)
        browser = Device.browser(context)
        onPauseOrDispose { }
    }
    Section("Priorité à WuOS") {
        Toggle("Revenir à WuOS en sortant de veille", prefs.backOnWake) { model.updatePrefs(prefs.copy(backOnWake = it)) }
        Note(
            "L'écran s'éteint : WuOS revient devant, l'app ouverte reste dans les apps récentes (le carré). " +
                "Jamais pendant un appel.",
        )
        if (prefs.backOnWake && !showOver) {
            Note("Si WuOS ne revient pas au réveil, Android le bloque : autorise-le à s'afficher par-dessus les autres apps.")
            Line("Autoriser l'affichage par-dessus") { Installed.start(context, Device.showOverSettings(context)) }
        }
        if (model.isInstalled(Family.BROWSER)) {
            Divider()
            if (browser == Family.BROWSER) {
                Note("Nyx ouvre les liens du téléphone.")
            } else {
                Note("Les liens s'ouvrent ailleurs que dans Nyx. Dans « Navigateur » ou « Appli de navigateur », choisis Nyx.")
                Line("Faire de Nyx le navigateur par défaut", color = Wu.teal) { Installed.start(context, Device.defaultAppsSettings) }
            }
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
            Note("Aucune. Pour masquer une app : appui long dessus, puis « Masquer ». Elle reste trouvable par la recherche.")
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
private fun Section(title: String, content: @Composable () -> Unit) {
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

@Composable
private fun Divider() {
    Box(Modifier.padding(vertical = 4.dp, horizontal = 8.dp).fillMaxWidth().size(1.dp).background(Wu.elev3))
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
private fun Toggle(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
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

/** A title and a few choices side by side; the chosen one is turquoise. */
@Composable
private fun <T> Choice(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
        Text(title, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.elev2).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            options.forEach { (value, label) ->
                val on = value == selected
                Text(
                    label,
                    color = if (on) Wu.onTeal else Wu.text2,
                    fontFamily = Fonts.body,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (on) Wu.teal else Color.Transparent)
                        .selectable(selected = on, role = Role.RadioButton) { onSelect(value) }
                        .padding(vertical = 9.dp),
                )
            }
        }
    }
}
