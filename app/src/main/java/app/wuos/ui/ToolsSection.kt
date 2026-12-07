package app.wuos.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.panel.EqProfile
import app.wuos.panel.NightSchedule
import app.wuos.panel.NightScreen
import app.wuos.panel.ShieldState
import app.wuos.panel.SoundBoost
import app.wuos.panel.ToolsPrefs
import app.wuos.panel.ToolsState
import app.wuos.panel.Torch
import app.wuos.panel.TorchMode
import kotlin.math.roundToInt

private enum class Tool(val icon: String, val label: String) { TORCH("🔦", "Lampe"), NIGHT("🌙", "Écran nuit"), SOUND("🔊", "Son boosté"), SHIELD("🛡️", "Bouclier") }

/**
 * The panel's « Outils »: one small chip per tool (lit when it is on); a touch
 * opens its settings just under, one at a time, so the panel stays short.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ToolsSection() {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val tools = Tool.entries.filter { it != Tool.TORCH || Torch.available }
    Text("Outils", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
    // All in sight, wrapping to a second line when they don't fit (a row sliding sideways hid the last ones).
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tools.forEach { t ->
            val on = when (t) { Tool.TORCH -> Torch.lit; Tool.NIGHT -> ToolsState.night; Tool.SOUND -> ToolsState.boost; Tool.SHIELD -> ShieldState.running }
            ToolChip("${t.icon}  ${t.label}", lit = on, open = open == t.name) { open = if (open == t.name) null else t.name }
        }
    }
    ToolsState.message?.let { m ->
        Text(m, color = Wu.danger, fontFamily = Fonts.body, fontSize = 13.sp,
            modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Compris") { ToolsState.message = null })
    }
    ShieldState.message?.let { m ->
        Text(m, color = Wu.danger, fontFamily = Fonts.body, fontSize = 13.sp,
            modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Compris") { ShieldState.message = null })
    }
    val p = ToolsState.prefs(context)
    when (open) {
        Tool.TORCH.name -> ToolBox { TorchControls(p) }
        Tool.NIGHT.name -> ToolBox { NightControls(p) }
        Tool.SOUND.name -> ToolBox { SoundControls(p) }
        Tool.SHIELD.name -> ToolBox { ShieldControls() }
    }
}

/** The settings' frame under the chips. */
@Composable
private fun ToolBox(content: @Composable () -> Unit) {
    Column(
        Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
private fun TorchControls(p: ToolsPrefs) {
    val context = LocalContext.current
    ToolChip(if (Torch.lit) "Éteindre" else "Allumer", lit = Torch.lit) { ToolsState.message = null; Torch.toggle(context) }
    Small("Mode")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TorchMode.entries.forEach { m ->
            ToolChip(m.label, lit = p.torchMode == m) {
                if (p.torchMode == m) return@ToolChip
                ToolsState.savePrefs(context, p.copy(torchMode = m))
                if (Torch.lit) Torch.turnOn(context)
            }
        }
    }
    if (Torch.adjustable) {
        val max = Torch.maxLevel
        var level by remember(max) { mutableIntStateOf(Torch.strength(context)) }
        Small("Intensité : $level / $max")
        Slider(
            level.toFloat(), { level = it.roundToInt().coerceIn(1, max) }, valueRange = 1f..max.toFloat(), steps = (max - 2).coerceIn(0, 100),
            onValueChangeFinished = { ToolsState.savePrefs(context, ToolsState.prefs(context).copy(torchStrength = level)); Torch.strengthChanged(context) },
            colors = sliderColors(),
        )
    } else Small("Intensité non réglable sur ce téléphone")
}

@Composable
private fun NightControls(p: ToolsPrefs) {
    val context = LocalContext.current
    // Checked again on coming back from Android's settings page.
    var allowed by remember { mutableStateOf(NightScreen.allowed(context)) }
    LifecycleResumeEffect(Unit) { allowed = NightScreen.allowed(context); onPauseOrDispose { } }
    if (!allowed) {
        Small("Pour voiler l'écran, WuOS doit pouvoir s'afficher par-dessus les autres applis.")
        ToolChip("Autoriser", lit = true) { NightScreen.openPermission(context) }
        return
    }
    ToolChip(if (ToolsState.night) "Éteindre" else "Allumer", lit = ToolsState.night) { ToolsState.message = null; ToolsState.setNight(context, !ToolsState.night) }
    Small("Assombrir : ${p.nightDim} %")
    Slider(
        p.nightDim.toFloat(), { ToolsState.savePrefs(context, ToolsState.prefs(context).copy(nightDim = it.roundToInt()), persist = false); ToolsState.nightChanged(context) },
        valueRange = 0f..NightScreen.MAX_DIM.toFloat(), onValueChangeFinished = { ToolsState.savePrefs(context, ToolsState.prefs(context)) }, colors = sliderColors(),
    )
    Small("Chaleur : ${p.nightWarmth} %")
    Slider(
        p.nightWarmth.toFloat(), { ToolsState.savePrefs(context, ToolsState.prefs(context).copy(nightWarmth = it.roundToInt()), persist = false); ToolsState.nightChanged(context) },
        valueRange = 0f..100f, onValueChangeFinished = { ToolsState.savePrefs(context, ToolsState.prefs(context)) }, colors = sliderColors(),
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ToolChip(if (p.nightScheduled) "Programmé" else "Programmer", lit = p.nightScheduled) { schedule(context, p.copy(nightScheduled = !p.nightScheduled)) }
        if (p.nightScheduled) {
            Small("de")
            ToolChip(NightSchedule.label(p.nightFrom)) { pickTime(context, p.nightFrom) { schedule(context, ToolsState.prefs(context).copy(nightFrom = it)) } }
            Small("à")
            ToolChip(NightSchedule.label(p.nightTo)) { pickTime(context, p.nightTo) { schedule(context, ToolsState.prefs(context).copy(nightTo = it)) } }
        }
    }
}

/** The hours changed: saved, the alarms set again, and the veil as the hours say right now. */
private fun schedule(context: android.content.Context, next: ToolsPrefs) {
    ToolsState.savePrefs(context, next)
    NightSchedule.arm(context)
    NightSchedule.applyNow(context)
}

private fun pickTime(context: android.content.Context, minutes: Int, done: (Int) -> Unit) {
    runCatching { TimePickerDialog(context, { _, h, m -> done(h * 60 + m) }, minutes / 60, minutes % 60, true).show() }
}

@Composable
private fun SoundControls(p: ToolsPrefs) {
    val context = LocalContext.current
    var warning by remember { mutableStateOf<Int?>(null) }
    fun gain(mb: Int, persist: Boolean) {
        ToolsState.savePrefs(context, ToolsState.prefs(context).copy(boostGain = mb), persist)
        ToolsState.boostChanged(context)
    }
    ToolChip(if (ToolsState.boost) "Éteindre" else "Allumer", lit = ToolsState.boost) { ToolsState.message = null; ToolsState.setBoost(context, !ToolsState.boost) }
    Small("Plus fort : +%.1f dB".format(p.boostGain / 100f))
    Slider(
        p.boostGain.toFloat(),
        { v ->
            val mb = v.roundToInt().coerceIn(0, SoundBoost.MAX_GAIN_MB)
            // The first time it goes above 0: a word of warning before anything is louder.
            if (mb > 0 && !ToolsState.prefs(context).boostWarned) warning = mb else gain(mb, persist = false)
        },
        valueRange = 0f..SoundBoost.MAX_GAIN_MB.toFloat(), onValueChangeFinished = { ToolsState.savePrefs(context, ToolsState.prefs(context)) }, colors = sliderColors(),
    )
    Small("Égaliseur")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        EqProfile.entries.forEach { e ->
            ToolChip(e.label, lit = p.eq == e) { ToolsState.savePrefs(context, p.copy(eq = e)); ToolsState.boostChanged(context) }
        }
    }
    warning?.let { mb ->
        AlertDialog(
            onDismissRequest = { warning = null }, containerColor = Wu.elev1,
            title = { Text("Son boosté", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
            text = {
                Text("Plus fort, le son sature et fatigue les oreilles et le haut-parleur. Garde-le pour les vidéos trop basses.",
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
            },
            confirmButton = {
                TextButton({
                    warning = null
                    ToolsState.savePrefs(context, ToolsState.prefs(context).copy(boostWarned = true))
                    gain(mb, persist = true)
                }) { Text("Continuer", color = Wu.teal) }
            },
            dismissButton = { TextButton({ warning = null }) { Text("Annuler", color = Wu.text2) } },
        )
    }
}

@Composable
internal fun Small(text: String) = Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)

@Composable
private fun sliderColors() = SliderDefaults.colors(thumbColor = Wu.teal, activeTrackColor = Wu.teal)

/** A small round button: [lit] when on (or chosen), [open] when its settings show. */
@Composable
internal fun ToolChip(text: String, lit: Boolean = false, open: Boolean = false, onClick: () -> Unit) {
    Text(
        text, color = if (lit) Wu.teal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (lit) Wu.teal.copy(alpha = 0.18f) else Wu.elev1)
            .border(if (open) 2.dp else 1.dp, if (lit || open) Wu.teal else Wu.line, RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    )
}
