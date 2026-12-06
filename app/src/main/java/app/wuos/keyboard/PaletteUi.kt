package app.wuos.keyboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.ui.Fonts

/** A palette in small: its background, two keys and the action key, a few particles; its name under. [ring] outlines it when chosen. */
@Composable
internal fun PaletteCard(p: KeyPalette, on: Boolean, ink: Color, ring: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).border(2.dp, if (on) ring else ink.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .clickable(role = Role.RadioButton, onClick = onClick).padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(9.dp))) {
            val bg = p.bg.map { Color(it.toInt()) }
            drawRect(if (bg.size > 1) Brush.verticalGradient(bg) else Brush.linearGradient(listOf(bg[0], bg[0])))
            val parts = p.particles.map { Color(it.toInt()) }
            listOf(0.12f to 0.2f, 0.84f to 0.26f, 0.2f to 0.8f, 0.74f to 0.76f, 0.5f to 0.14f, 0.92f to 0.62f).forEachIndexed { i, (x, y) ->
                drawCircle(parts[i % parts.size], 2.4.dp.toPx(), Offset(size.width * x, size.height * y))
            }
            val w = 13.dp.toPx()
            val h = 19.dp.toPx()
            val gap = 3.dp.toPx()
            val left = (size.width - 3 * w - 2 * gap) / 2
            val top = (size.height - h) / 2
            val fills = listOf(Color(p.keys.toInt()), Color(p.keys.toInt()), parts[0])
            fills.forEachIndexed { i, c -> drawRoundRect(c, Offset(left + i * (w + gap), top), Size(w, h), CornerRadius(4.dp.toPx())) }
        }
        Text(p.name, color = if (on) ring else ink, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Any colour: its hue on a rainbow track, then how light it is. Each move gives the colour ([onPick], to see it), the finger lifted says it is chosen ([onDone]). */
@Composable
internal fun FreeColour(hue: Float, light: Float, ink: Color, accent: Color, onDone: () -> Unit = {}, onPick: (hue: Float, light: Float) -> Unit) {
    Column {
        Text("Teinte", color = ink.copy(alpha = 0.7f), fontFamily = Fonts.body, fontSize = 12.sp)
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(12.dp).clip(RoundedCornerShape(6.dp))
                .background(Brush.horizontalGradient(listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { Color(KeyPalettes.hsl(it % 360f, 0.55f, 0.85f).toInt()) })))
            Slider(hue, { onPick(it, light) }, valueRange = 0f..359f, onValueChangeFinished = onDone,
                colors = SliderDefaults.colors(thumbColor = Color(KeyPalettes.hsl(hue, light).toInt()), activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent))
        }
        Text("Clarté", color = ink.copy(alpha = 0.7f), fontFamily = Fonts.body, fontSize = 12.sp)
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(12.dp).clip(RoundedCornerShape(6.dp))
                .background(Brush.horizontalGradient(listOf(0.08f, 0.5f, 0.96f).map { Color(KeyPalettes.hsl(hue, it).toInt()) })))
            Slider(light, { onPick(hue, it) }, valueRange = 0.08f..0.96f, onValueChangeFinished = onDone,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent))
        }
    }
}
