package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.panel.AppBrightness
import kotlin.math.roundToInt

/**
 * « Luminosité pour cette appli » (the app's long-press menu): the screen at
 * this level whenever WuOS opens the app, the phone's own back on the home.
 */
@Composable
fun AppBrightnessEditor(pkg: String) {
    val context = LocalContext.current
    // Checked again on coming back from Android's settings page.
    var allowed by remember { mutableStateOf(AppBrightness.canWrite(context)) }
    LifecycleResumeEffect(Unit) { allowed = AppBrightness.canWrite(context); onPauseOrDispose { } }
    var level by remember(pkg) { mutableStateOf(AppBrightness.of(context, pkg)) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Luminosité pour cette appli", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        if (!allowed) {
            Text("Pour changer la luminosité, Android doit autoriser WuOS à modifier les paramètres système.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
            Pill("Autoriser", lit = true) { AppBrightness.openPermission(context) }
            return@Column
        }
        Text("Quand tu l'ouvres depuis WuOS ; la luminosité du téléphone revient sur l'accueil.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
        Text(level?.let { "$it %" } ?: "Comme le téléphone", color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp)
        Slider(
            (level ?: 50).toFloat(), { level = it.roundToInt() }, valueRange = 0f..100f,
            onValueChangeFinished = { AppBrightness.set(context, pkg, level) },
            colors = SliderDefaults.colors(thumbColor = Wu.teal, activeTrackColor = Wu.teal),
        )
        Row { Pill("Aucune (comme le téléphone)", lit = level == null) { level = null; AppBrightness.set(context, pkg, null) } }
    }
}

@Composable
private fun Pill(text: String, lit: Boolean, onClick: () -> Unit) {
    Text(
        text, color = if (lit) Wu.teal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (lit) Wu.teal.copy(alpha = 0.18f) else Wu.elev2)
            .border(1.dp, if (lit) Wu.teal else Wu.line, RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}
