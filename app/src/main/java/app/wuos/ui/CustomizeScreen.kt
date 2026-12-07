package app.wuos.ui

import app.wuos.keyboard.keyboardBackground
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.keyboard.fill
import app.wuos.keyboard.pawPrint
import app.wuos.home.Prefs
import app.wuos.apps.BubbleShapes
import androidx.compose.ui.graphics.asComposePath
import app.wuos.system.Agenda
import androidx.compose.ui.platform.LocalContext
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Personnaliser: how WuOS looks, for anyone. A live preview at the top,
 * big choices to touch below (never a list of words): the theme, the
 * fonts (numbers, text), the thickness, the size of the text, the clock
 * with hands, the main colour, the apps' bubbles, the
 * icon switches, and the home's widgets. One app on its own: long press on it.
 */
@Composable
fun CustomizeScreen(model: WuModel, start: String? = null, onBack: () -> Unit) {
    val prefs = model.prefs
    val set = model::updatePrefs

    // imePadding: the keyboard takes its room (the town's list under a search field stays in sight)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Retour", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Wu.text)
            }
            Text("Personnaliser", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.weight(1f))
        }
        // One category open at a time; all closed on arrival (but the keyboard's, from the keyboard).
        var open by rememberSaveable { mutableStateOf(start) }
        fun toggle(id: String) { open = if (open == id) null else id }
        // The keyboard has its own preview, pinned while one sets below (the home's would only take room from its menus).
        val context = LocalContext.current
        var keyboard by remember { mutableStateOf(app.wuos.keyboard.KeyboardChoice.load(context)) }
        // Changed meanwhile from the keyboard (space held): read again on each return, so an old copy is never saved over it.
        androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
            keyboard = app.wuos.keyboard.KeyboardChoice.load(context)
            onPauseOrDispose {}
        }
        var keyboardChange by remember { mutableStateOf(app.wuos.keyboard.Layer.Change()) }
        val setKeyboard = { c: app.wuos.keyboard.KeyboardChoice ->
            keyboardChange = app.wuos.keyboard.Layer.change(keyboardChange.n + 1, keyboard, c)
            keyboard = c
            app.wuos.keyboard.KeyboardChoice.save(context, c)
        }
        // A slider moving: seen at once, saved only when the finger lifts (one write, not one per move).
        val showKeyboard = { c: app.wuos.keyboard.KeyboardChoice ->
            keyboardChange = app.wuos.keyboard.Layer.change(keyboardChange.n + 1, keyboard, c)
            keyboard = c
        }
        if (open == "keyboard") {
            app.wuos.keyboard.KeyboardStudio(
                keyboard, keyboardChange,
                onNextStyle = {
                    val styles = app.wuos.keyboard.KeyboardStyle.shown
                    setKeyboard(keyboard.copy(style = styles[(styles.indexOf(keyboard.style) + 1) % styles.size]))
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        } else Preview(model, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        val clockSummary = when {
            prefs.clockScene != Prefs.ClockScene.NONE -> sceneNames.first { it.first == prefs.clockScene }.second
            prefs.analogClock -> "Aiguilles · " + dialStyleNames.first { it.first == prefs.dialStyle }.second
            else -> clockStyleNames.first { it.first == prefs.clockStyle }.second
        }
        val widgets = listOf(prefs.showClock, prefs.showWord, prefs.showAgenda, prefs.showAlarm, prefs.showFrequent, prefs.showStorage, prefs.showSecurity && model.security.admin, prefs.weather.on).count { it }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Category(WuIcons.palette, "Thème et couleurs", themeNames.first { it.first == prefs.theme }.second + (if (prefs.liveScene != Prefs.LiveScene.NONE) " · " + liveSceneNames.first { it.first == prefs.liveScene }.second else ""), open == "theme", { toggle("theme") }) {
                ThemePicker(prefs.theme, prefs.mine) { set(prefs.copy(theme = it)) }
                if (prefs.theme == Prefs.Theme.MINE) MineEditor(prefs.mine) { set(prefs.copy(mine = it)) }
                Title("Couleur principale")
                ColorPicker(prefs.accent.takeIf { prefs.accent2 == null }, "Du thème", ACCENTS) { set(prefs.copy(accent = it, accent2 = null)) }
                MonoLabel("Duos", Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp))
                DuoPicker(prefs.accent, prefs.accent2) { a, b -> set(prefs.copy(accent = a, accent2 = b)) }
                Title("Fond animé")
                IconDropdown(liveSceneNames, prefs.liveScene, { set(prefs.copy(liveScene = it)) }) { s ->
                    SceneGlyph(s, Modifier.size(width = 72.dp, height = 46.dp))
                }
                if (prefs.liveScene != Prefs.LiveScene.NONE) Hint("Il bouge derrière l'accueil, aux couleurs du thème. Pour la batterie : 30 images par seconde, en pause dès que l'accueil est caché, et remplacé par le fond du thème en économie d'énergie ou sous 20 %.")
            }

            val passage = passageFor(prefs)
            Category(
                WuIcons.box, "Menu des apps",
                menuOpeningNames.first { it.first == prefs.menuOpening }.second +
                    (if (prefs.menuOpening == Prefs.MenuOpening.THEME) " · " + (passage?.let { passageNames[it] } ?: "Glissé simple") else ""),
                open == "menu", { toggle("menu") },
            ) {
                Title("Ouverture et fermeture")
                IconDropdown(menuOpeningNames, prefs.menuOpening, { set(prefs.copy(menuOpening = it)) }) { m ->
                    OpeningGlyph(if (m == Prefs.MenuOpening.THEME) themePassage(prefs) else passageFor(prefs.copy(menuOpening = m)), auto = m == Prefs.MenuOpening.THEME, Modifier.size(width = 72.dp, height = 46.dp))
                }
                if (passage != null && passage != Passage.SILK) {
                    Title("Vitesse de l'effet")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        passagePaceNames.forEach { (pace, name) ->
                            Choice(pace == prefs.passagePace, Modifier.weight(1f).height(56.dp), onClick = { set(prefs.copy(passagePace = pace)) }) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                                    Text("%.1f s".format(pace.ms / 1000f).replace('.', ','), color = Wu.text2, fontFamily = Fonts.body, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                    Hint("Un petit glissement du pouce suffit : l'effet se joue ensuite en entier, à cette vitesse, à l'ouverture comme à la fermeture.")
                }
                Hint(
                    if (prefs.menuOpening == Prefs.MenuOpening.THEME) "Méduse pour Océan et le fond Méduses, Origami pour Papier et Vanille, Trou noir pour les ciels de nuit et le fond Système solaire, le drap de soie pour les autres."
                    else "Les tiroirs restent les mêmes une fois ouverts : seul le passage change. Animations coupées ou économie d'énergie : simple glissé.",
                )
            }

            Category(WuIcons.text, "Texte", nameOf(prefs.font) + " · " + sizeNames.first { it.first == prefs.textSize }.second, open == "text", { toggle("text") }) {
                Title("Police des chiffres")
                FontDropdown(prefs.digits, "14:57", forText = false) { set(prefs.copy(digits = it)) }
                Title("Police du texte")
                FontDropdown(prefs.font, "Bonjour", forText = true) { set(prefs.copy(font = it)) }
                FontSample()
                Title("Épaisseur")
                WeightPicker(prefs.weight) { set(prefs.copy(weight = it)) }
                Title("Taille du texte")
                SizePicker(prefs.textSize) { set(prefs.copy(textSize = it)) }
            }

            Category(WuIcons.clock, "Horloge", clockSummary, open == "clock", { toggle("clock") }) {
                Toggle("Horloge à aiguilles", prefs.analogClock && prefs.clockScene == Prefs.ClockScene.NONE) { set(prefs.copy(analogClock = it, clockScene = Prefs.ClockScene.NONE)) }
                Toggle("Relief en inclinant le téléphone", prefs.tilt) { set(prefs.copy(tilt = it)) }
                Title("Horloge vivante")
                IconDropdown(sceneNames, prefs.clockScene.takeIf { it != Prefs.ClockScene.NONE }, { set(prefs.copy(clockScene = it)) }) { s ->
                    ScenePreview(s, Modifier.size(width = 72.dp, height = 52.dp))
                }
                Hint("Une autre façon de voir l'heure, qui bouge doucement. Toucher la Nuée disperse ses particules. Choisir un style ci-dessous ou ⇄ sur l'accueil revient aux chiffres ou aux aiguilles.")
                Title("Style de l'horloge")
                IconDropdown(clockStyleNames, prefs.clockStyle.takeIf { !prefs.analogClock && prefs.clockScene == Prefs.ClockScene.NONE }, { set(prefs.copy(clockStyle = it, analogClock = false, clockScene = Prefs.ClockScene.NONE)) }) { st ->
                    Box(Modifier.size(width = 72.dp, height = 52.dp), contentAlignment = Alignment.Center) { DigitalClock(st, "14", "57", 36, animate = false, scale = 0.3f) }
                }
                if (prefs.clockStyle != Prefs.ClockStyle.PLAIN) Hint("Les chiffres roulent, les deux-points respirent, un trait de lumière compte les secondes. « Sobre » : plus calme pour la batterie.")
                Title("Chiffres du cadran")
                IconDropdown(dialNumberNames, prefs.dialNumbers, { set(prefs.copy(dialNumbers = it, analogClock = true, clockScene = Prefs.ClockScene.NONE)) }) { n ->
                    Dial(10.17f, 10, n, prefs.dialStyle, prefs.dialColor, Modifier.size(52.dp))
                }
                Title("Style du cadran")
                IconDropdown(dialStyleNames, prefs.dialStyle, { set(prefs.copy(dialStyle = it, analogClock = true, clockScene = Prefs.ClockScene.NONE)) }) { st ->
                    Dial(10.17f, 10, prefs.dialNumbers, st, prefs.dialColor, Modifier.size(52.dp))
                }
                Title("Couleur des aiguilles")
                ColorPicker(prefs.dialColor, "Du thème", BUBBLE_COLORS) { set(prefs.copy(dialColor = it, analogClock = true, clockScene = Prefs.ClockScene.NONE)) }
            }

            Category(WuIcons.paw, "Apps et icônes", shapeNames.first { it.first == prefs.bubble.shape }.second, open == "apps", { toggle("apps") }) {
                Title("Forme des apps")
                ShapePicker(null, prefs.bubble.shape, prefs.bubble.color) { set(prefs.copy(bubble = prefs.bubble.copy(shape = it))) }
                if (prefs.bubble.shape != Prefs.Shape.NATURAL) {
                    Title("Couleur des bulles")
                    ColorPicker(prefs.bubble.color, "De l'app", BUBBLE_COLORS) { set(prefs.copy(bubble = prefs.bubble.copy(color = it))) }
                }
                Hint("Pour une seule app : appui long sur elle, puis « Personnaliser cette app ».")
                if (prefs.bubbles.isNotEmpty()) {
                    val n = prefs.bubbles.size
                    Hint(
                        if (n == 1) "1 app a sa propre bulle : la remettre comme les autres" else "$n apps ont leur propre bulle : les remettre comme les autres",
                        color = Wu.teal,
                        onClick = { set(prefs.copy(bubbles = emptyMap())) },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Toggle("Grandes icônes", prefs.bigIcons) { set(prefs.copy(bigIcons = it)) }
                Toggle("Dessins des apps aux couleurs du thème", prefs.wuIcons) { set(prefs.copy(wuIcons = it)) }
            }

            KeyboardCategory(open == "keyboard", keyboard, setKeyboard, showKeyboard) { toggle("keyboard") }

            Category(WuIcons.widgets, "Widgets", if (widgets == 1) "1 actif" else "$widgets actifs", open == "widgets", { toggle("widgets") }) {
                Widget(WuIcons.clock, "Horloge", "L'heure en grand (la date reste)", prefs.showClock) { set(prefs.copy(showClock = it)) }
                Widget(WuIcons.bubble, "Mot du jour", "Un petit mot doux, selon l'heure, le jour et la saison", prefs.showWord) { set(prefs.copy(showWord = it)) }
                AgendaWidget(prefs.showAgenda) { set(prefs.copy(showAgenda = it)) }
                Widget(WuIcons.alarm, "Prochain réveil", "L'heure du prochain réveil, d'un coup d'œil", prefs.showAlarm) { set(prefs.copy(showAlarm = it)) }
                Widget(WuIcons.heart, "Souvent utilisées", "Les apps que tu ouvres le plus", prefs.showFrequent) { set(prefs.copy(showFrequent = it)) }
                Widget(WuIcons.heart, "Compagnon d'écran", "Un petit compagnon qui vit sur ton accueil, toujours derrière tes applis", prefs.companion != null) {
                    set(prefs.copy(companion = if (it) app.wuos.ui.companion.SceneCompanion.AUTO else null))
                }
                if (prefs.companion != null) CompanionChoice(prefs.companion, prefs.liveScene) { set(prefs.copy(companion = it)) }
                Widget(WuIcons.box, "Stockage", "La place prise sur le téléphone", prefs.showStorage) { set(prefs.copy(showStorage = it)) }
                if (model.security.admin) Widget(WuIcons.shield, "Sécurité MemoCat", "L'état de ta sécurité, en direct", prefs.showSecurity) { set(prefs.copy(showSecurity = it)) }
                Widget(WuIcons.sparkle, "Météo", "Une petite fenêtre sur ton accueil, ouverte sur un monde qui vit le vrai temps de ta ville", prefs.weather.on) {
                    set(prefs.copy(weather = prefs.weather.copy(on = it)))
                }
                if (prefs.weather.on) app.wuos.weather.WeatherSettings(prefs.weather) { set(prefs.copy(weather = it)) }
            }
        }
    }
}

/**
 * A category that folds: its header (icon, name, what is chosen now) and,
 * open, its settings below. The caller keeps one open at a time.
 */
@Composable
internal fun Category(icon: WuIcon, title: String, summary: String, open: Boolean, onToggle: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (open) Wu.elev1 else Wu.surface)
            .border(if (open) 2.dp else 1.dp, if (open) Wu.teal else Wu.line, shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = if (open) "Replier" else "Déplier", onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(icon)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(summary, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1)
            }
            val turn by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
            Text("▾", color = Wu.teal, fontSize = 20.sp, modifier = Modifier.rotate(turn))
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 14.dp)) { content() }
        }
    }
}

/**
 * A drop-down whose choices each show a small drawing of themselves:
 * closed, the chosen one ([selected], or « Aucune » when none is on);
 * open, every choice in a tall row. Touching one chooses it and closes.
 */
@Composable
private fun <T> IconDropdown(items: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, icon: @Composable (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Wu.surface)
            .border(if (open) 2.dp else 1.dp, if (open) Wu.teal else Wu.line, shape),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Fermer la liste" else "Ouvrir la liste") { open = !open }.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(width = 76.dp, height = 56.dp).clip(RoundedCornerShape(10.dp)).background(Wu.elev2), contentAlignment = Alignment.Center) {
                if (selected != null) icon(selected) else Text("—", color = Wu.muted, fontSize = 18.sp)
            }
            Text(items.firstOrNull { it.first == selected }?.second ?: "Aucune", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.weight(1f).padding(start = 12.dp))
            Text(if (open) "▴" else "▾", color = Wu.teal, fontSize = 18.sp, modifier = Modifier.padding(end = 4.dp))
        }
        if (open) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Wu.line))
            items.forEach { (item, name) ->
                val on = item == selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (on) Wu.elev2 else Color.Transparent)
                        .selectable(selected = on, role = Role.RadioButton) { onSelect(item); open = false }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(width = 76.dp, height = 56.dp), contentAlignment = Alignment.Center) { icon(item) }
                    Text(name, color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Wu.teal, modifier = Modifier.padding(end = 6.dp).size(20.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

/** A tiny drawing of a passage (null: the plain slide); [auto]: chosen by the theme. */
@Composable
private fun OpeningGlyph(p: Passage?, auto: Boolean, modifier: Modifier = Modifier) {
    val ink = Wu.teal
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width; val h = size.height; val u = h / 46f
        val line = androidx.compose.ui.graphics.drawscope.Stroke(2f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        when (p) {
            null -> {
                drawRoundRect(ink.copy(alpha = 0.25f), Offset(w * 0.3f, h * 0.35f), androidx.compose.ui.geometry.Size(w * 0.4f, h * 0.6f), androidx.compose.ui.geometry.CornerRadius(5f * u))
                drawLine(ink, Offset(w / 2, h * 0.3f), Offset(w / 2, h * 0.06f), 2f * u)
                drawLine(ink, Offset(w / 2 - 6f * u, h * 0.15f), Offset(w / 2, h * 0.06f), 2f * u)
                drawLine(ink, Offset(w / 2 + 6f * u, h * 0.15f), Offset(w / 2, h * 0.06f), 2f * u)
            }
            Passage.SILK -> for (k in 0 until 3) {
                val path = androidx.compose.ui.graphics.Path()
                val y0 = h * (0.3f + k * 0.2f)
                path.moveTo(w * 0.15f, y0)
                path.cubicTo(w * 0.35f, y0 - 8f * u, w * 0.55f, y0 + 8f * u, w * 0.85f, y0 - 2f * u)
                drawPath(path, ink.copy(alpha = 1f - k * 0.25f), style = line)
            }
            Passage.JELLY -> {
                val c = Offset(w / 2, h * 0.42f)
                drawArc(ink, 180f, 180f, true, Offset(c.x - 13f * u, c.y - 12f * u), androidx.compose.ui.geometry.Size(26f * u, 24f * u), alpha = 0.85f)
                for (k in -1..1) {
                    val path = androidx.compose.ui.graphics.Path()
                    path.moveTo(c.x + k * 7f * u, c.y)
                    path.quadraticTo(c.x + k * 7f * u + 5f * u, c.y + 9f * u, c.x + k * 7f * u, c.y + 18f * u)
                    drawPath(path, ink, style = line, alpha = 0.7f)
                }
            }
            Passage.ORIGAMI -> {
                val path = androidx.compose.ui.graphics.Path()
                path.moveTo(w * 0.2f, h * 0.15f)
                for (k in 1..5) path.lineTo(if (k % 2 == 1) w * 0.8f else w * 0.2f, h * (0.15f + k * 0.14f))
                drawPath(path, ink, style = line)
            }
            Passage.HOLE -> {
                val c = Offset(w / 2, h / 2)
                drawOval(ink.copy(alpha = 0.7f), Offset(c.x - 22f * u, c.y - 7f * u), androidx.compose.ui.geometry.Size(44f * u, 14f * u), style = line)
                drawCircle(Color.Black, 8f * u, c)
                drawCircle(ink, 8.5f * u, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.2f * u))
            }
        }
        if (auto) drawCircle(Color(0xFFF5A524), 4f * u, Offset(w - 6f * u, 6f * u))
    }
}

/** A small home: the time in the chosen font and size, and the dock's apps in their bubbles. */
@Composable
private fun Preview(model: WuModel, modifier: Modifier = Modifier) {
    val apps = model.layout.dock.filter { pkg -> model.apps.any { it.pkg == pkg } }.take(4)
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Wu.bg)
            .border(1.dp, Wu.line, RoundedCornerShape(20.dp))
            .drawBehind {
                for (g in Wu.palette.glows) {
                    drawRect(Brush.radialGradient(listOf(g.color, Color.Transparent), Offset(size.width * g.x, size.height * g.y), size.width * g.radius))
                }
            }
            .padding(16.dp),
    ) {
        val prefs = model.prefs
        if (prefs.clockScene != Prefs.ClockScene.NONE) {
            ScenePreview(prefs.clockScene, Modifier.size(width = 200.dp, height = 96.dp))
        } else if (prefs.analogClock) {
            Dial(2.95f, 57, prefs.dialNumbers, prefs.dialStyle, prefs.dialColor, Modifier.size(84.dp))
        } else {
            DigitalClock(prefs.clockStyle, "14", "57", 36, animate = false, scale = 0.62f)
        }
        Text("Mercredi 3 décembre", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Medium, fontSize = 14.sp)
        Text("Un petit mot doux pour toi.", color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            apps.forEach { AppIcon(it, 48.dp, badge = false) }
        }
    }
}

/** The agenda widget: switching it on asks Android first; refused, it stays off. */
@Composable
private fun AgendaWidget(on: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onChange(true)
        else Toast.makeText(context, "Sans l'autorisation, WuOS ne peut pas lire l'agenda", Toast.LENGTH_LONG).show()
    }
    Widget(WuIcons.calendar, "Agenda", "Tes 3 prochains rendez-vous, anniversaires compris", on) { want ->
        if (want && !Agenda.allowed(context)) ask.launch(Agenda.PERMISSION) else onChange(want)
    }
}

/** One widget of the home: a small drawing, what it shows, and its switch (the whole card switches). */
@Composable
private fun Widget(icon: WuIcon, title: String, text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Wu.surface)
            .border(1.dp, if (on) Wu.teal else Wu.line, RoundedCornerShape(16.dp))
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, tile = 44.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
        }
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

@Composable
private fun Title(text: String) = MonoLabel(text, Modifier.padding(start = 4.dp, top = 20.dp, bottom = 10.dp))

@Composable
private fun Hint(text: String, color: Color = Wu.text2, onClick: (() -> Unit)? = null) {
    Text(
        text, color = color, fontFamily = Fonts.body, fontSize = 13.sp,
        modifier = Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 4.dp, vertical = 6.dp),
    )
}

/**
 * Which companion: « Selon la scène » or any of them. Pip and the Méduse are made of their own scene:
 * with another one they can't be chosen (and one chosen before stays Miko until its scene comes back).
 */
@Composable
private fun CompanionChoice(chosen: String, scene: Prefs.LiveScene, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        for (p in app.wuos.ui.companion.SceneCompanion.PICKS) {
            val can = p.only == null || p.only == scene
            Choice(p.id == chosen, Modifier.fillMaxWidth().padding(bottom = 6.dp).alpha(if (can) 1f else 0.45f), onClick = { if (can) onPick(p.id) }) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                    Text(p.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    val only = p.only?.let { o -> liveSceneNames.firstOrNull { it.first == o }?.second }
                    Text(if (!can && only != null) "Seulement avec la scène animée « $only »" else p.what, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                }
            }
        }
        if (scene == Prefs.LiveScene.NONE && chosen != "miko") Hint("Sans scène animée (Thème et couleurs), c'est Miko qui vient.")
    }
}

/** A choice card: thick turquoise border when chosen. */
@Composable
private fun Choice(on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (on) Wu.elev2 else Wu.surface)
            .border(if (on) 2.dp else 1.dp, if (on) Wu.teal else Wu.line, shape)
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick)
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Every font, by family, with its name (the list of the drop-down). */
private val fontFamilies = listOf(
    "Rondes et douces" to listOf(
        Prefs.FontChoice.ROUND to "Nunito", Prefs.FontChoice.SOFT to "Quicksand", Prefs.FontChoice.COMFY to "Comfortaa",
        Prefs.FontChoice.FREDOKA to "Fredoka", Prefs.FontChoice.BALOO to "Baloo", Prefs.FontChoice.VARELA to "Varela Round",
    ),
    "Modernes et nettes" to listOf(
        Prefs.FontChoice.WUOS to "WuOS", Prefs.FontChoice.OUTFIT to "Outfit", Prefs.FontChoice.SORA to "Sora",
        Prefs.FontChoice.LEXEND to "Lexend", Prefs.FontChoice.MANROPE to "Manrope",
    ),
    "Élégantes" to listOf(
        Prefs.FontChoice.ELEGANT to "Playfair", Prefs.FontChoice.LORA to "Lora", Prefs.FontChoice.FRAUNCES to "Fraunces",
        Prefs.FontChoice.DM_SERIF to "DM Serif",
    ),
    "Manuscrites et fun" to listOf(
        Prefs.FontChoice.HANDWRITTEN to "Caveat", Prefs.FontChoice.DANCING to "Dancing Script", Prefs.FontChoice.PACIFICO to "Pacifico",
        Prefs.FontChoice.RIGHTEOUS to "Righteous", Prefs.FontChoice.BUNGEE to "Bungee", Prefs.FontChoice.TECHNO to "Orbitron",
    ),
)

private fun nameOf(choice: Prefs.FontChoice) = fontFamilies.flatMap { it.second }.first { it.first == choice }.second

/**
 * A drop-down of fonts: closed, the chosen one written in itself; open,
 * every font by family, each written in itself with [sample]. Touching one
 * chooses it (the sample below and the preview at the top show it) and closes.
 */
@Composable
private fun FontDropdown(selected: Prefs.FontChoice, sample: String, forText: Boolean, onSelect: (Prefs.FontChoice) -> Unit) {
    val boost = LocalLook.current.weight.boost
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Wu.surface)
            .border(if (open) 2.dp else 1.dp, if (open) Wu.teal else Wu.line, shape),
    ) {
        val family = remember(selected, boost, forText) { Fonts.of(selected, boost, forText) }
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Fermer la liste" else "Ouvrir la liste des polices") { open = !open }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(nameOf(selected), color = Wu.text, fontFamily = family, fontSize = 20.sp, modifier = Modifier.weight(1f))
            Text(sample, color = Wu.text2, fontFamily = family, fontSize = 16.sp, modifier = Modifier.padding(end = 10.dp))
            Text(if (open) "▴" else "▾", color = Wu.teal, fontSize = 18.sp)
        }
        if (open) fontFamilies.forEach { (group, fonts) ->
            Text(group, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 2.dp))
            fonts.forEach { (choice, name) ->
                val f = remember(choice, boost, forText) { Fonts.of(choice, boost, forText) }
                val on = choice == selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (on) Wu.elev2 else Color.Transparent)
                        .selectable(selected = on, role = Role.RadioButton) { onSelect(choice); open = false }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name, color = Wu.text, fontFamily = f, fontSize = 19.sp, maxLines = 1, modifier = Modifier.weight(1f))
                    Text(sample, color = Wu.text2, fontFamily = f, fontSize = 16.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                    if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Wu.teal, modifier = Modifier.padding(start = 8.dp).size(18.dp))
                }
            }
        }
        if (open) Spacer(Modifier.height(8.dp))
    }
}

/** What the chosen fonts give: the time and the digits in one, a sentence in the other, at the chosen thickness and size. */
@Composable
private fun FontSample() {
    WuCard(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Column {
            Text("14:57", color = Wu.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 44.sp)
            Text("0 1 2 3 4 5 6 7 8 9", color = Wu.text2, fontFamily = Fonts.digits, fontWeight = FontWeight.Medium, fontSize = 18.sp)
            Text("Bonjour toi, belle journée ! Ça va très bien.", color = Wu.text, fontFamily = Fonts.body, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp))
            Text("Mot du jour · Agenda · Favoris", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

private val weightNames = listOf(
    Prefs.Weight.NORMAL to "Normal",
    Prefs.Weight.BOLD to "Épais",
    Prefs.Weight.EXTRA to "Très épais",
)

/** Each thickness shows itself, in the chosen text font. */
@Composable
private fun WeightPicker(selected: Prefs.Weight, onSelect: (Prefs.Weight) -> Unit) {
    val font = LocalLook.current.font
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        weightNames.forEach { (weight, name) ->
            val family = remember(font, weight) { Fonts.of(font, weight.boost, forText = true) }
            Choice(weight == selected, Modifier.weight(1f).height(76.dp), onClick = { onSelect(weight) }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Aa", color = Wu.text, fontFamily = family, fontSize = 24.sp)
                    Text(name, color = Wu.text2, fontFamily = Fonts.body, fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private val dialNumberNames = listOf(
    Prefs.DialNumbers.NONE to "Sans",
    Prefs.DialNumbers.FOUR to "12 · 3 · 6 · 9",
    Prefs.DialNumbers.ALL to "Tous",
    Prefs.DialNumbers.ROMAN to "Romains",
)

private val sceneNames = listOf(
    Prefs.ClockScene.SPIRAL to "Spirale",
    Prefs.ClockScene.PLANET to "Planète",
    Prefs.ClockScene.HOURGLASS to "Sablier",
    Prefs.ClockScene.GLASS3D to "Verre 3D",
    Prefs.ClockScene.SWARM to "Nuée",
    Prefs.ClockScene.HORIZON to "Horizon",
    Prefs.ClockScene.TUBES to "Tubes",
)

private val liveSceneNames = listOf(
    Prefs.LiveScene.NONE to "Aucun",
    Prefs.LiveScene.VORTEX to "Tourbillon",
    Prefs.LiveScene.FLUX to "Flux",
    Prefs.LiveScene.SPHERE to "Sphère",
    Prefs.LiveScene.TESS to "Tesseract",
    Prefs.LiveScene.GEODE to "Géode",
    Prefs.LiveScene.TOPO to "Topographie",
    Prefs.LiveScene.MEDUSES to "Méduses",
    Prefs.LiveScene.SOLAIRE to "Système solaire",
)

/** A small still drawing of each animated background (the scenes themselves run only on the home). */
@Composable
private fun SceneGlyph(scene: Prefs.LiveScene, modifier: Modifier) {
    val a = Wu.teal
    val b = Wu.cyan
    val muted = Wu.muted
    Canvas(modifier) {
        val c = center
        val r = size.minDimension * 0.4f
        val thin = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
        when (scene) {
            Prefs.LiveScene.NONE -> drawLine(muted, Offset(c.x - r, c.y), Offset(c.x + r, c.y), 2.dp.toPx(), StrokeCap.Round)
            Prefs.LiveScene.VORTEX -> for (arm in 0 until 3) {
                val path = Path()
                for (i in 0..40) {
                    val t = i / 40f
                    val ang = arm * 2.094f + t * 4.2f
                    val p = Offset(c.x + cos(ang) * r * t, c.y + sin(ang) * r * t)
                    if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                drawPath(path, if (arm == 1) b else a, style = thin)
            }
            Prefs.LiveScene.FLUX -> for (k in 0 until 4) {
                val path = Path()
                for (i in 0..40) {
                    val x = c.x - r * 1.4f + i / 40f * r * 2.8f
                    val y = c.y + (k - 1.5f) * r * 0.35f + sin(i / 40f * 6.28f + k) * r * 0.25f
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, lerp(a, b, k / 3f), style = thin)
            }
            Prefs.LiveScene.SPHERE -> {
                drawCircle(a, r, c, style = thin)
                for (k in 1..2) drawOval(b, Offset(c.x - r, c.y - r * k / 3f), Size(r * 2, r * 2 * k / 3f), style = thin)
                drawOval(b, Offset(c.x - r / 3f, c.y - r), Size(r * 2 / 3f, r * 2), style = thin)
            }
            Prefs.LiveScene.TESS -> {
                val o = r * 0.9f
                val i = r * 0.45f
                drawRect(a, Offset(c.x - o, c.y - o), Size(o * 2, o * 2), style = thin)
                drawRect(b, Offset(c.x - i, c.y - i), Size(i * 2, i * 2), style = thin)
                for ((sx, sy) in listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f)) drawLine(lerp(a, b, 0.5f), Offset(c.x + sx * o, c.y + sy * o), Offset(c.x + sx * i, c.y + sy * i), thin.width)
            }
            Prefs.LiveScene.GEODE -> {
                val pts = (0 until 6).map { Offset(c.x + cos(it * 1.047f) * r, c.y + sin(it * 1.047f) * r) }
                pts.forEachIndexed { k, p -> drawLine(a, p, pts[(k + 1) % 6], thin.width); drawLine(b, p, c, thin.width) }
            }
            Prefs.LiveScene.TOPO -> for (k in 1..4) {
                val f = k / 4f
                drawOval(lerp(b, a, f), Offset(c.x - r * 1.3f * f, c.y - r * f + (1 - f) * r * 0.2f), Size(r * 2.6f * f, r * 2 * f), style = thin)
            }
            Prefs.LiveScene.MEDUSES -> for ((dx, col) in listOf(-0.6f to a, 0.6f to b)) {
                val x = c.x + dx * r
                val top = c.y - r * 0.6f
                drawArc(col, 180f, 180f, false, Offset(x - r * 0.4f, top), Size(r * 0.8f, r * 0.8f), style = thin)
                for (t in -1..1) drawLine(col, Offset(x + t * r * 0.22f, top + r * 0.4f), Offset(x + t * r * 0.26f, top + r * 1.3f), thin.width)
            }
            Prefs.LiveScene.SOLAIRE -> {
                drawCircle(a, r * 0.18f, c)
                for (k in 1..3) {
                    val d = r * (0.35f + k * 0.22f)
                    drawCircle(muted.copy(alpha = 0.6f), d, c, style = Stroke(1.dp.toPx()))
                    drawCircle(if (k == 2) a else b, r * 0.07f + k, Offset(c.x + cos(k * 2.1f) * d, c.y + sin(k * 2.1f) * d))
                }
            }
        }
    }
}

/** A living clock, still, at 14:57 (the previews). */
@Composable
private fun ScenePreview(scene: Prefs.ClockScene, modifier: Modifier) {
    val millis = remember {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 14)
        cal.set(java.util.Calendar.MINUTE, 57)
        cal.set(java.util.Calendar.SECOND, 20)
        androidx.compose.runtime.mutableLongStateOf(cal.timeInMillis)
    }
    val tilt = remember { mutableStateOf(Offset.Zero) }
    ClockScene(scene, millis, tilt, true, modifier, still = true)
}

private val clockStyleNames = listOf(
    Prefs.ClockStyle.GLOW to "Lumineux",
    Prefs.ClockStyle.NEON to "Néon",
    Prefs.ClockStyle.STACKED to "Empilé",
    Prefs.ClockStyle.GLASS to "Verre",
    Prefs.ClockStyle.PLAIN to "Sobre",
)

private val dialStyleNames = listOf(
    Prefs.DialStyle.CLASSIC to "Classique",
    Prefs.DialStyle.HALO to "Halo",
    Prefs.DialStyle.NEON to "Néon",
    Prefs.DialStyle.PASTEL to "Pastel",
    Prefs.DialStyle.MINIMAL to "Épuré",
    Prefs.DialStyle.LIQUID to "Goutte liquide",
    Prefs.DialStyle.ORBITS to "Orbites",
    Prefs.DialStyle.INK to "Anneaux",
    Prefs.DialStyle.GLASS to "Verre",
)

private val sizeNames = listOf(
    Prefs.TextSize.SMALL to "Petit",
    Prefs.TextSize.NORMAL to "Normal",
    Prefs.TextSize.BIG to "Grand",
    Prefs.TextSize.HUGE to "Très grand",
)

@Composable
private fun SizePicker(selected: Prefs.TextSize, onSelect: (Prefs.TextSize) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        sizeNames.forEachIndexed { i, (size, name) ->
            Choice(size == selected, Modifier.weight(1f).height(76.dp), onClick = { onSelect(size) }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Aa", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = (15 + i * 4).sp)
                    Text(name, color = Wu.text2, fontFamily = Fonts.body, fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** Round swatches; the first one is "no colour of mine" ([none]: "Du thème", "De l'app"). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorPicker(selected: Long?, none: String, colors: List<Long>, onSelect: (Long?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Swatch(selected == null, Brush.sweepGradient(listOf(Wu.teal, Wu.cyan, Wu.elev3, Wu.teal)), none) { onSelect(null) }
        colors.forEach { c -> Swatch(selected == c, Brush.linearGradient(listOf(Color(c.toInt()), Color(c.toInt()))), null) { onSelect(c) } }
    }
}

@Composable
private fun Swatch(on: Boolean, fill: Brush, label: String?, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(CircleShape)
            .border(if (on) 2.5.dp else 1.dp, if (on) Wu.text else Wu.line, CircleShape)
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
            if (on && label == null) Icon(Icons.Filled.Check, contentDescription = null, tint = Color.Black.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
        }
        if (label != null) Text(label, color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp, end = 10.dp))
    }
}

private val shapeNames = listOf(
    Prefs.Shape.NATURAL to "D'origine",
    Prefs.Shape.ROUND to "Rond",
    Prefs.Shape.SQUARE to "Carré",
    Prefs.Shape.DROP to "Goutte",
    Prefs.Shape.PAW to "Papatte",
    Prefs.Shape.HEART to "Cœur",
    Prefs.Shape.STAR to "Étoile",
    Prefs.Shape.FLOWER to "Fleur",
    Prefs.Shape.CLOUD to "Nuage",
    Prefs.Shape.DUCK to "Canard",
    Prefs.Shape.HEN to "Poule",
)

/**
 * Each shape: with a real app in it ([sample], one app's own sheet), or
 * alone (Personnaliser: no app's icon, so no mix-up), filled in the bubbles'
 * [color] or the main colour.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShapePicker(sample: String?, selected: Prefs.Shape, color: Long?, onSelect: (Prefs.Shape) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shapeNames.forEach { (shape, name) ->
            Choice(shape == selected, Modifier.width(84.dp), onClick = { onSelect(shape) }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (sample != null) {
                        AppIcon(sample, 46.dp, Prefs.Bubble(shape, color), badge = false)
                    } else {
                        ShapeGlyph(shape, color, Modifier.size(46.dp))
                    }
                    Text(name, color = Wu.text2, fontFamily = Fonts.body, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

/**
 * A shape alone, in the bubbles' [color] or the main colour, made lighter
 * on a dark theme or darker on a light one when it would not stand out.
 * « D'origine » (each app keeps its own icon): only its outline.
 */
@Composable
private fun ShapeGlyph(shape: Prefs.Shape, color: Long?, modifier: Modifier) {
    val fill = readableOn(color?.let { Color(it.toInt()) } ?: Wu.teal, Wu.bg, Wu.palette.light)
    Canvas(modifier) {
        val path = BubbleShapes.path(shape, size.minDimension).asComposePath()
        if (shape == Prefs.Shape.NATURAL) drawPath(path, fill, style = Stroke(2.dp.toPx())) else drawPath(path, fill)
    }
}

/**
 * One app's own bubble, in its long-press sheet: its shape and colour,
 * seen at once on the app; "Comme les autres" gives it back the common one.
 */
@Composable
fun AppBubbleEditor(model: WuModel, pkg: String) {
    val prefs = model.prefs
    val own = prefs.bubbles[pkg]
    val bubble = own ?: prefs.bubble
    fun set(b: Prefs.Bubble?) = model.updatePrefs(prefs.copy(bubbles = if (b == null) prefs.bubbles - pkg else prefs.bubbles + (pkg to b)))

    Box(Modifier.fillMaxWidth().padding(bottom = 6.dp), contentAlignment = Alignment.Center) { AppIcon(pkg, 72.dp, badge = false) }
    MonoLabel("Forme", Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp))
    ShapePicker(pkg, bubble.shape, bubble.color) { set(bubble.copy(shape = it)) }
    if (bubble.shape != Prefs.Shape.NATURAL) {
        MonoLabel("Couleur", Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp))
        ColorPicker(bubble.color, "De l'app", BUBBLE_COLORS) { set(bubble.copy(color = it)) }
    }
    if (own != null) Hint("Comme les autres apps", color = Wu.teal, onClick = { set(null) })
}
private val themeNames = listOf(
    Prefs.Theme.BRAISE to "Braise",
    Prefs.Theme.NEBULA to "Nébuleuse",
    Prefs.Theme.PAPER to "Papier",
    Prefs.Theme.CYBWU to "CybWu",
    Prefs.Theme.STARRY to "Nuit étoilée",
    Prefs.Theme.PEACH to "Pêche douce",
    Prefs.Theme.FOREST to "Forêt",
    Prefs.Theme.OCEAN to "Océan",
    Prefs.Theme.RETRO to "Néon rétro",
    Prefs.Theme.LAVENDER to "Lavande",
    Prefs.Theme.SAKURA to "Sakura",
    Prefs.Theme.AMBER to "Ambre",
    Prefs.Theme.AUTUMN to "Automne",
    Prefs.Theme.WINTER to "Hiver",
    Prefs.Theme.SPRING to "Printemps",
    Prefs.Theme.SUMMER to "Été",
    Prefs.Theme.MINT to "Menthe",
    Prefs.Theme.COTTON to "Barbe à papa",
    Prefs.Theme.VANILLA to "Vanille",
    Prefs.Theme.SKY to "Ciel",
    Prefs.Theme.CHERRY to "Cerise noire",
    Prefs.Theme.AURORA to "Aurore boréale",
    Prefs.Theme.VOLCANO to "Volcan",
    Prefs.Theme.GALAXY to "Galaxie",
    Prefs.Theme.MINE to "Mon thème",
)

/** The themes, two by two, each drawn in its own colours: a tiny home (time, a card, the dock). « Mon thème » last. */
@Composable
internal fun ThemePicker(selected: Prefs.Theme, mine: Prefs.Mine, onSelect: (Prefs.Theme) -> Unit) {
    MonoLabel("Thème", Modifier.padding(start = 4.dp, top = 12.dp, bottom = 10.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        themeNames.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (theme, name) ->
                    val p = if (theme == Prefs.Theme.MINE) Palettes.mine(mine) else Palettes.of(theme)
                    ThemeCard(p, name, theme == selected, Modifier.weight(1f)) { onSelect(theme) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** « Mon thème »: the background (one colour, or a gradient to a second) and the two lit colours. */
@Composable
private fun MineEditor(mine: Prefs.Mine, onChange: (Prefs.Mine) -> Unit) {
    MonoLabel("Fond", Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp))
    ColorChoices(mine.bg, MINE_BACKGROUNDS) { onChange(mine.copy(bg = it)) }
    MonoLabel("Dégradé du fond vers", Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp))
    ColorPicker(mine.bg2, "Uni", MINE_BACKGROUNDS) { onChange(mine.copy(bg2 = it)) }
    MonoLabel("Couleur principale", Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp))
    ColorChoices(mine.accent, MINE_ACCENTS) { onChange(mine.copy(accent = it)) }
    MonoLabel("Seconde couleur", Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp))
    ColorChoices(mine.accent2, MINE_ACCENTS) { onChange(mine.copy(accent2 = it)) }
    Hint("WuOS en tire le reste : les cartes, un texte qui se lit, les traits et les halos. Clair ou sombre selon le fond.")
}

/** Colours to pick one from (always one chosen). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorChoices(selected: Long, colors: List<Long>, onSelect: (Long) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        colors.forEach { c -> Swatch(selected == c, Brush.linearGradient(listOf(Color(c.toInt()), Color(c.toInt()))), null) { onSelect(c) } }
    }
}

/** Two colours that go together, set at once as the main and the second colour, on any theme. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DuoPicker(accent: Long?, accent2: Long?, onSelect: (Long, Long) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DUOS.forEach { (a, b) ->
            Swatch(accent == a && accent2 == b, Brush.linearGradient(listOf(Color(a.toInt()), Color(b.toInt()))), null) { onSelect(a, b) }
        }
    }
}

/** « Mon thème »'s backgrounds: nights first, then lights. */
private val MINE_BACKGROUNDS = listOf(
    0xFF140E15, 0xFF0D0B1A, 0xFF0A0E14, 0xFF1A1230, 0xFF3A1D4A, 0xFF2A1650, 0xFF0F1030,
    0xFF16301F, 0xFF0E3B53, 0xFF1C130B, 0xFF3A2410, 0xFF1E1E22,
    0xFF14070C, 0xFF3A0B1E, 0xFF06141C, 0xFF0F2E3A, 0xFF120807, 0xFF3B0F08, 0xFF070818, 0xFF2B0F4A, 0xFF2A140C, 0xFF4A2412,
    0xFFF2E9DA, 0xFFFFE8D6, 0xFFFFD1DC, 0xFFFFF0F5, 0xFFEDE7F6, 0xFFE3F2EC, 0xFFE6F1FA, 0xFFFFFFFF,
    0xFFEEF4FA, 0xFFD8E6F3, 0xFFF0F8EC, 0xFFFBE3EC, 0xFFFFF4E0, 0xFFD8F3EE, 0xFFE8F7F1, 0xFFFDEEF6, 0xFFE6EEFF, 0xFFFFF8E7, 0xFFEAF4FF,
)

/** « Mon thème »'s lit colours: the usual ones, then deeper and softer shades (for light backgrounds too). */
private val MINE_ACCENTS = ACCENTS + listOf(
    0xFF3F7FC2, 0xFF3380D0, 0xFF8070E0, 0xFF9A6BD0, 0xFFD95C9C, 0xFFE05A8A, 0xFFFF3B6B, 0xFFFF5A1F,
    0xFFC07A22, 0xFF4F9A66, 0xFF2F8F72, 0xFF17938A, 0xFF3DF2A6, 0xFFE879F9, 0xFF60A5FA, 0xFFFF9EB5,
).distinct()

/** The duos: main colour and second colour. */
private val DUOS = listOf(
    0xFFFF5BAA to 0xFFA86BFA, 0xFF2DE2C0 to 0xFF36C7FF, 0xFFF5D04C to 0xFFFF8A65, 0xFFFF7D96 to 0xFFF6B566,
    0xFF7FC9B4 to 0xFF5B8DEF, 0xFFC98BE0 to 0xFFFF7D96, 0xFF3DDC84 to 0xFFF5D04C, 0xFFFF3D9A to 0xFF22D3EE,
    0xFF9F8CFF to 0xFFFFD45E, 0xFFFF5C6C to 0xFFFFB86B,
    0xFF3DF2A6 to 0xFFA78BFA, 0xFFE879F9 to 0xFF60A5FA, 0xFFFF5A1F to 0xFFFFC53D, 0xFFFF3B6B to 0xFFFF9EB5,
    0xFFF08A3C to 0xFFE8C25A, 0xFF3F7FC2 to 0xFF6FA8CC, 0xFF4F9A66 to 0xFFD9709A, 0xFFD95C9C to 0xFF6F8FE0,
)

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
                .background(p.bgBrush())
                .drawBehind {
                    for (g in p.glows) {
                        drawRect(Brush.radialGradient(listOf(g.color, Color.Transparent), Offset(size.width * g.x, size.height * g.y), size.width * g.radius))
                    }
                },
        ) {
            Text("14:57", color = p.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.6).sp, modifier = Modifier.padding(start = 10.dp, top = 6.dp))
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



/**
 * The keyboard, in three numbered blocks, every choice in sight: 1. its
 * style (all of them side by side, small), 2. its effects at a touch
 * (Aucun, Léger, Moyen, Fort), 3. its colours (Du thème, D'origine, Les
 * miennes: then its background, its keys and its particles). Kept apart
 * (see KeyboardChoice).
 */
@Composable
private fun KeyboardCategory(
    open: Boolean, choice: app.wuos.keyboard.KeyboardChoice, set: (app.wuos.keyboard.KeyboardChoice) -> Unit,
    show: (app.wuos.keyboard.KeyboardChoice) -> Unit, onToggle: () -> Unit,
) {
    fun look(st: app.wuos.keyboard.KeyboardStyle) = app.wuos.keyboard.keyLook(st, Wu.palette, choice.colours, choice.own)
    Category(WuIcons.keyboard, "Clavier", "${choice.style.label} · ${choice.colours.label.lowercase()}", open, onToggle) {
        Block(1, "Style", choice.style.label) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                app.wuos.keyboard.KeyboardStyle.shown.forEach { st ->
                    val on = st == choice.style
                    Column(
                        Modifier.width(80.dp).clip(RoundedCornerShape(14.dp)).border(2.dp, if (on) Wu.teal else Wu.line, RoundedCornerShape(14.dp))
                            .selectable(selected = on, role = Role.RadioButton) { set(choice.copy(style = st)) }.padding(5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        MiniKeys(look(st))
                        Text(st.label, color = if (on) Wu.teal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                            maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        Block(2, "Effets au toucher", "pétales, éclairs, étincelles…") {
            Segments(app.wuos.keyboard.Particles.entries.map { it to it.label }, choice.particles, { "${(it.strength * 100).toInt()} %" }) { set(choice.copy(particles = it)) }
        }
        Block(3, "Vibrations", "la force des touches") {
            val feel = androidx.compose.ui.platform.LocalView.current
            Segments(app.wuos.keyboard.Vibration.entries.map { it to it.label }, choice.vibration, { if (it.strength >= 0) "${(it.strength * 100).toInt()} %" else "" }) {
                set(choice.copy(vibration = it)); app.wuos.keyboard.Haptics.feel(feel, it)   // felt at once
            }
        }
        Block(4, "Couleurs", null) {
            Segments(app.wuos.keyboard.ColourMode.entries.map { it to it.label }, choice.colours) { set(choice.copy(colours = it)) }
            Hint(choice.colours.hint)
            // The palettes, whatever the mode: one touch puts its colours on (« Les miennes »).
            KeyboardPalettes(choice) { set(it) }
            if (choice.colours == app.wuos.keyboard.ColourMode.MINE) OwnColoursEditor(choice.own, { show(choice.copy(own = it)) }) { set(choice.copy(own = it)) }
        }
        Hint("Dans le clavier : appui long sur ☺ pour le style suivant, 3 secondes sur espace pour ces réglages.")
    }
}

/** One numbered block of the keyboard's settings: its number, its name, a word on the right, then its choices. */
@Composable
private fun Block(n: Int, title: String, aside: String?, content: @Composable () -> Unit) {
    Column(
        Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Wu.elev1)
            .border(1.dp, Wu.line, RoundedCornerShape(18.dp)).padding(14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(Wu.elev2), contentAlignment = Alignment.Center) {
                Text("$n", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(start = 8.dp).weight(1f))
            if (aside != null) Text(aside, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1)
        }
        content()
    }
}

/** A row of choices side by side, the chosen one outlined. */
@Composable
private fun <T> Segments(options: List<Pair<T, String>>, selected: T, under: ((T) -> String)? = null, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            Choice(on, Modifier.weight(1f).heightIn(min = 48.dp), onClick = { onSelect(value) }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                    under?.let { Text(it(value), color = if (on) Wu.teal else Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 1) }
                }
            }
        }
    }
}

/** The ready palettes (all, the dark ones, the light ones), three by row; the one worn outlined. */
@Composable
private fun KeyboardPalettes(choice: app.wuos.keyboard.KeyboardChoice, set: (app.wuos.keyboard.KeyboardChoice) -> Unit) {
    var filter by rememberSaveable { mutableStateOf(0) }
    val worn = app.wuos.keyboard.KeyPalettes.wearing(choice.own).takeIf { choice.colours == app.wuos.keyboard.ColourMode.MINE }
    OwnLine("Palettes")
    Segments(listOf(0 to "Toutes", 1 to "Sombres", 2 to "Claires"), filter) { filter = it }
    Spacer(Modifier.height(10.dp))
    val shown = app.wuos.keyboard.KeyPalettes.all.filter { filter == 0 || it.dark == (filter == 1) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { p ->
                    app.wuos.keyboard.PaletteCard(p, p == worn, Wu.text, Wu.teal, Modifier.weight(1f)) {
                        set(choice.copy(colours = app.wuos.keyboard.ColourMode.MINE, own = app.wuos.keyboard.KeyPalettes.applied(choice.own, p)))
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    Hint("Une palette pose le fond, les touches et les particules d'un coup. Tu retouches ensuite.")
}

/**
 * « Les miennes », over the style's own: the background (the style's, one
 * colour, or two and their way), the keys (their letters' colour follows by
 * itself), the particles (the style's, one colour, or two, mixed or fading).
 * A colour is changed by touching its dot: the colours by family, or any
 * colour. Keys that melt into their background are said, and corrected on
 * a touch.
 */
@Composable
private fun OwnColoursEditor(own: app.wuos.keyboard.OwnColours, onShow: (app.wuos.keyboard.OwnColours) -> Unit, onChange: (app.wuos.keyboard.OwnColours) -> Unit) {
    // The colour being changed: "bg1", "bg2", "keys", "o1", "o2" (outlines), "p1", "p2", or none.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    fun colourOf(slot: String) = when (slot) { "bg1" -> own.bg1; "bg2" -> own.bg2; "keys" -> own.keys; "o1" -> own.outline; "o2" -> own.outline2; "p1" -> own.particles; else -> own.particles2 } ?: 0xFF59D2C3
    // [save]: false while a slider moves (seen, not yet written).
    fun put(slot: String, c: Long, save: Boolean = true) = (if (save) onChange else onShow)(when (slot) {
        "bg1" -> own.copy(bg1 = c); "bg2" -> own.copy(bg2 = c); "keys" -> own.copy(keys = c); "o1" -> own.copy(outline = c); "o2" -> own.copy(outline2 = c); "p1" -> own.copy(particles = c); else -> own.copy(particles2 = c)
    })
    @Composable
    fun Dots(vararg slots: String) {
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            slots.forEach { slot ->
                val on = editing == slot
                Box(
                    Modifier.size(38.dp).clip(CircleShape).border(if (on) 3.dp else 1.dp, if (on) Wu.teal else Wu.line, CircleShape).padding(if (on) 5.dp else 0.dp)
                        .clip(CircleShape).background(Color(colourOf(slot).toInt())).clickable(onClickLabel = "Changer cette couleur") { editing = if (on) null else slot },
                )
            }
            Text(if (editing in slots) "Choisis-la ci-dessous" else "Touche une pastille pour la changer", color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp)
        }
        slots.firstOrNull { it == editing }?.let { slot -> ColourChoice(slot, colourOf(slot), { put(slot, it, save = false) }) { put(slot, it) } }
    }

    OwnLine("Fond")
    Segments(listOf(app.wuos.keyboard.Backdrop.STYLE to "D'origine", app.wuos.keyboard.Backdrop.SOLID to "1 couleur", app.wuos.keyboard.Backdrop.GRADIENT to "2 couleurs"), own.backdrop) { onChange(own.copy(backdrop = it)); editing = null }
    when (own.backdrop) {
        app.wuos.keyboard.Backdrop.STYLE -> {}
        app.wuos.keyboard.Backdrop.SOLID -> Dots("bg1")
        app.wuos.keyboard.Backdrop.GRADIENT -> {
            Dots("bg1", "bg2")
            Hint("Dans quel sens")
            Segments(app.wuos.keyboard.GradientWay.entries.map { it to it.label }, own.way) { onChange(own.copy(way = it)) }
        }
    }

    OwnLine("Touches")
    Segments(listOf(false to "D'origine", true to "Ma couleur"), own.keys != null) {
        onChange(own.copy(keys = if (it) own.keys ?: 0xFF2A2440 else null)); editing = null
    }
    own.keys?.let { k ->
        Dots("keys")
        Hint(if (app.wuos.keyboard.KeyPalettes.luminance(k) > 0.4) "Lettres foncées, toutes seules." else "Lettres claires, toutes seules.")
    }

    OwnLine("Contours")
    val lines = if (own.outline == null) 0 else if (own.outline2 == null) 1 else 2
    Segments(listOf(0 to "D'origine", 1 to "1 couleur", 2 to "2 couleurs"), lines) { n ->
        onChange(when (n) {
            0 -> own.copy(outline = null, outline2 = null)
            1 -> own.copy(outline = own.outline ?: 0xFFFF3EA5, outline2 = null)
            else -> own.copy(outline = own.outline ?: 0xFFFF3EA5, outline2 = own.outline2 ?: 0xFF00E5FF)
        })
        editing = null
    }
    when (lines) {
        0 -> Hint("Ceux du style (les tubes du Néon…), ou aucun.")
        1 -> { Dots("o1"); Hint("Un style sans contour en reçoit un, fin.") }
        else -> { Dots("o1", "o2"); Hint("La première pour les lettres, la seconde pour les autres touches et Entrée.") }
    }

    OwnLine("Particules")
    val count = if (own.particles == null) 0 else if (own.particles2 == null) 1 else 2
    Segments(listOf(0 to "D'origine", 1 to "1 couleur", 2 to "2 couleurs"), count) { n ->
        onChange(when (n) {
            0 -> own.copy(particles = null, particles2 = null)
            1 -> own.copy(particles = own.particles ?: 0xFF59D2C3, particles2 = null)
            else -> own.copy(particles = own.particles ?: 0xFF59D2C3, particles2 = own.particles2 ?: 0xFF00E5FF)
        })
        editing = null
    }
    when (count) {
        1 -> Dots("p1")
        2 -> {
            Dots("p1", "p2")
            Spacer(Modifier.height(10.dp))
            Segments(app.wuos.keyboard.ParticleMix.entries.map { it to it.label }, own.mix) { onChange(own.copy(mix = it)) }
            Hint(own.mix.hint + " Éclairs du Néon : l'arc dans la première, son halo dans la seconde.")
        }
    }

    // Keys that melt into their background: said, and corrected on a touch.
    if (!app.wuos.keyboard.KeyPalettes.keysShow(own)) {
        Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.elev2).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Les touches se voient mal sur ce fond.", color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text("Corriger", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onChange(app.wuos.keyboard.KeyPalettes.fixed(own)) }.padding(12.dp))
        }
    }
}

/** The colours of one dot: by family (dark, soft, vivid), then any colour (hue and lightness). */
@Composable
private fun ColourChoice(slot: String, current: Long, onTry: (Long) -> Unit, onPick: (Long) -> Unit) {
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.elev2).padding(12.dp)) {
        listOf("Sombres" to app.wuos.keyboard.KeyPalettes.DARK, "Douces" to app.wuos.keyboard.KeyPalettes.SOFT, "Vives" to app.wuos.keyboard.KeyPalettes.VIVID).forEach { (name, colours) ->
            Text(name, color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
            ColorChoices(current, colours, onPick)
        }
        Text("Libre", color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
        // Started from the colour of the dot; each move shows the colour, the finger lifted keeps it.
        var hl by remember(slot) { mutableStateOf(app.wuos.keyboard.KeyPalettes.hueLight(current)) }
        app.wuos.keyboard.FreeColour(hl.first, hl.second, Wu.text, Wu.teal, onDone = { onPick(app.wuos.keyboard.KeyPalettes.hsl(hl.first, hl.second)) }) { h, l ->
            hl = h to l; onTry(app.wuos.keyboard.KeyPalettes.hsl(h, l))
        }
    }
}

/** The name of one line of « Les miennes ». */
@Composable
private fun OwnLine(name: String) =
    Text(name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(start = 2.dp, top = 16.dp, bottom = 8.dp))

