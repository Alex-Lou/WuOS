package app.wuos.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.ui.ACCENTS
import app.wuos.ui.BUBBLE_COLORS
import app.wuos.ui.Fonts
import app.wuos.ui.KEYBOARD_BACKGROUNDS
import app.wuos.ui.MiniKeys
import app.wuos.ui.Wu

/** Asks WuOS to open Personnaliser on the keyboard (from [TunePanel]). */
const val EXTRA_KEYBOARD_SETTINGS = "app.wuos.KEYBOARD_SETTINGS"

private val TABS = listOf("Style", "Effets", "Couleurs")

/**
 * The keyboard's settings, opened by holding the space bar 3 s: in place of
 * the keys, at their height (the app never moves), on the keyboard's own
 * background and in its colours, so each change shows at once. Its style,
 * its effects, its colours, as in Personnaliser → Clavier (the same file,
 * keyboard.json); a row of real keys on top to try it; « Plus dans
 * Personnaliser » for the rest.
 */
@Composable
internal fun TunePanel(typist: Typist, state: KeyboardState, look: KeyLook, modifier: Modifier) {
    val context = LocalContext.current
    var choice by remember { mutableStateOf(KeyboardChoice.load(context)) }
    var tab by remember { mutableIntStateOf(0) }
    // The choice now worn, shown at once (already saved).
    fun wear(c: KeyboardChoice) {
        choice = c
        state.style = c.style
        state.particles = c.particles
        state.vibration = c.vibration
        state.colours = c.colours
        state.own = c.own
    }
    fun set(c: KeyboardChoice) {
        runCatching { KeyboardChoice.save(context, c) }
        wear(c)
    }
    // « Son clavier » (WuOS only): his wife's keyboard, to try a change as she will feel it.
    val herOffered = remember { HerKeyboard.offered(context) }
    var her by remember { mutableStateOf(HerKeyboard.load(context).on) }
    val ink = look.text
    val soft = ink.copy(alpha = 0.68f)
    // A row of real keys on top, to try the look (what it types goes nowhere): the keys are hidden while here.
    val tryTypist = remember { TryTypist() }
    val tryState = rememberTryState(choice)

    Column(modifier.padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TryKeys(tryTypist, tryState, only = listOf(Keys.rows(Keys.Page.LETTERS, state.layout).first()))
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        // The three tabs, as one strip, then « Terminé ».
        Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(look.key.copy(alpha = look.key.alpha * 0.45f)).padding(3.dp)) {
            TABS.forEachIndexed { i, name ->
                val on = i == tab
                Text(
                    name, color = if (on) ink else soft, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (on) look.key else Color.Transparent)
                        .clickable(role = Role.Tab) { tab = i }.padding(vertical = 8.dp),
                )
            }
        }
        Text(
            "Terminé", color = look.actionText, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(12.dp)).background(look.action).clickable(role = Role.Button) { state.tuning = false }
                .padding(horizontal = 14.dp, vertical = 9.dp),
        )
        }
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // First, whatever the tab, so it is never hunted for.
            if (herOffered) HerSwitch(her, look) {
                // Saved first; the switch only moves if it was (a failed write leaves everything as it was).
                HerKeyboard.set(context, !her)?.let { worn -> her = !her; wear(worn) }
            }
            when (tab) {
                0 -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KeyboardStyle.shown.forEach { st ->
                        val on = st == choice.style
                        Column(
                            Modifier.width(78.dp).clip(RoundedCornerShape(14.dp)).border(2.dp, if (on) look.action else ink.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                                .clickable(role = Role.RadioButton) { set(choice.copy(style = st)) }.padding(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            MiniKeys(keyLook(st, Wu.palette, choice.colours, choice.own))
                            Text(st.label, color = ink, fontFamily = Fonts.body, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, fontSize = 12.sp,
                                maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                1 -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Particles.entries.forEach { p ->
                            Segment(p.label, "${(p.strength * 100).toInt()} %", p == choice.particles, look) { set(choice.copy(particles = p)) }
                        }
                    }
                    Hint("Pétales, éclairs, étincelles… L'anneau de la touche et la grande lettre restent toujours.", soft)
                    Text("Vibrations", color = ink, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                    val feel = androidx.compose.ui.platform.LocalView.current
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Vibration.entries.forEach { v ->
                            Segment(v.label, v.hint, v == choice.vibration, look) { set(choice.copy(vibration = v)); Haptics.feel(feel, v) }
                        }
                    }
                }
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ColourMode.entries.forEach { m -> Segment(m.label, null, m == choice.colours, look) { set(choice.copy(colours = m)) } }
                    }
                    Hint(choice.colours.hint, soft)
                    // The ready palettes: one touch, « Les miennes » in its colours.
                    val worn = KeyPalettes.wearing(choice.own).takeIf { choice.colours == ColourMode.MINE }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        KeyPalettes.all.forEach { p ->
                            PaletteCard(p, p == worn, ink, look.action, Modifier.width(82.dp)) {
                                set(choice.copy(colours = ColourMode.MINE, own = KeyPalettes.applied(choice.own, p)))
                            }
                        }
                    }
                    if (choice.colours == ColourMode.MINE) {
                        val own = choice.own
                        Swatches("Fond", if (own.backdrop == Backdrop.SOLID) own.bg1 else null, KEYBOARD_BACKGROUNDS, look,
                            origin = { set(choice.copy(own = own.copy(backdrop = Backdrop.STYLE))) }) { set(choice.copy(own = own.copy(backdrop = Backdrop.SOLID, bg1 = it))) }
                        Swatches("Touches", own.keys, BUBBLE_COLORS, look, origin = { set(choice.copy(own = own.copy(keys = null))) }) { set(choice.copy(own = own.copy(keys = it))) }
                        Swatches("Particules", own.particles, ACCENTS + 0xFFFFFFFF, look, origin = { set(choice.copy(own = own.copy(particles = null))) }) { set(choice.copy(own = own.copy(particles = it))) }
                        Hint("Un fond en dégradé : dans Personnaliser.", soft)
                    }
                }
            }
            Text(
                "Plus dans Personnaliser  ›", color = ink, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { typist.openSettings() }.padding(horizontal = 4.dp, vertical = 10.dp),
            )
        }
    }
}

/** One choice of a row: its name (and a word under it), filled in the action colour when chosen. */
@Composable
private fun RowScope.Segment(name: String, under: String?, on: Boolean, look: KeyLook, onClick: () -> Unit) {
    val ink = if (on) look.actionText else look.text
    Column(
        Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(11.dp)).background(if (on) look.action else look.key)
            .clickable(role = Role.RadioButton, onClick = onClick).padding(vertical = 5.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(name, color = ink, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
        under?.let { Text(it, color = ink.copy(alpha = 0.7f), fontFamily = Fonts.body, fontSize = 11.sp, maxLines = 1) }
    }
}

/** A line of « Les miennes »: its name, « D'origine », then its colours (the chosen one ringed). */
@Composable
private fun Swatches(name: String, chosen: Long?, colours: List<Long>, look: KeyLook, origin: () -> Unit, onPick: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = look.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.width(76.dp).padding(start = 2.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            val none = chosen == null
            Text(
                "D'origine", color = if (none) look.actionText else look.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(if (none) look.action else look.key).clickable(role = Role.RadioButton, onClick = origin)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            colours.forEach { c ->
                val on = c == chosen
                Box(
                    Modifier.size(30.dp).clip(CircleShape).border(if (on) 2.5.dp else 1.dp, if (on) look.action else look.text.copy(alpha = 0.25f), CircleShape)
                        .padding(if (on) 4.dp else 0.dp).clip(CircleShape).background(Color(c)).clickable(role = Role.RadioButton) { onPick(c) },
                )
            }
        }
    }
}

@Composable
private fun Hint(text: String, colour: Color) =
    Text(text, color = colour, fontFamily = Fonts.body, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(horizontal = 2.dp))

/**
 * « Son clavier »: one line, on or off as plainly as can be (the switch, and
 * its line outlined in the action colour while on), and what it does under it.
 */
@Composable
private fun HerSwitch(on: Boolean, look: KeyLook, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(look.key.copy(alpha = look.key.alpha * 0.45f))
            .border(2.dp, if (on) look.action else Color.Transparent, RoundedCornerShape(12.dp))
            .toggleable(value = on, role = Role.Switch) { onToggle() }.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Son clavier (Patounes, téléphone modeste)", color = look.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(
                if (on) "Activé : tu tapes comme elle. Éteins-le pour retrouver le tien." else "Désactivé : ton clavier à toi.",
                color = look.text.copy(alpha = 0.68f), fontFamily = Fonts.body, fontSize = 11.sp, lineHeight = 14.sp,
            )
        }
        Switch(
            checked = on, onCheckedChange = null, modifier = Modifier.padding(start = 8.dp),
            colors = SwitchDefaults.colors(
                checkedThumbColor = look.actionText, checkedTrackColor = look.action,
                uncheckedThumbColor = look.text.copy(alpha = 0.7f), uncheckedTrackColor = look.key, uncheckedBorderColor = look.text.copy(alpha = 0.3f),
            ),
        )
    }
}
