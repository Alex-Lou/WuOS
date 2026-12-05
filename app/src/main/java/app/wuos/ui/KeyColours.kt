package app.wuos.ui

import app.wuos.keyboard.keyboardBackground
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.keyboard.Ambiances
import app.wuos.keyboard.CustomKeys
import app.wuos.keyboard.GradientWay
import app.wuos.keyboard.KeyLook
import app.wuos.keyboard.customLook
import app.wuos.keyboard.fill
import app.wuos.keyboard.pawPrint
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** The five colours of « Sur mesure », each touched to change it. */
private enum class Part(val label: String) {
    TOP("Fond · 1ʳᵉ couleur"), BOTTOM("Fond · 2ᵉ couleur"), KEY("Touches"), SPECIAL("Touches spéciales (⇧ ⌫ 123)"), ACTION("Touche Entrée"),
}

private fun CustomKeys.of(p: Part) = when (p) { Part.TOP -> top; Part.BOTTOM -> bottom; Part.KEY -> key; Part.SPECIAL -> special; Part.ACTION -> action }
private fun CustomKeys.with(p: Part, c: Long) = when (p) {
    Part.TOP -> copy(top = c); Part.BOTTOM -> copy(bottom = c); Part.KEY -> copy(key = c); Part.SPECIAL -> copy(special = c); Part.ACTION -> copy(action = c)
}

private fun argb(c: Color) = c.toArgb().toLong() and 0xFFFFFFFFL

/**
 * « Sur mesure »: the keyboard as it will look, then its colours (the
 * background's two and their way, the keys, the special keys, Entrée), each
 * chosen on a wheel of hues with its saturation and its clarté.
 */
@Composable
internal fun CustomKeysEditor(custom: CustomKeys, onChange: (CustomKeys) -> Unit) {
    var editing by remember { mutableStateOf<Part?>(null) }
    var dark by remember { mutableStateOf(Color(custom.key.toInt()).luminance() < 0.45f) }
    // Foncé or Clair, then the ready-made looks in that shade (touched: the keyboard takes it whole).
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(true to "Foncé", false to "Clair").forEach { (d, label) ->
            val on = d == dark
            Text(
                label, color = if (on) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Wu.elev2)
                    .clickable(role = Role.RadioButton) { dark = d }.padding(vertical = 10.dp),
            )
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Ambiances.all.forEach { a ->
            val keys = if (dark) a.dark else a.light
            val on = keys.copy(way = custom.way) == custom
            Column(
                Modifier.width(112.dp).clip(RoundedCornerShape(14.dp)).border(if (on) 2.dp else 1.dp, if (on) Wu.teal else Wu.line, RoundedCornerShape(14.dp))
                    .clickable(role = Role.RadioButton) { onChange(keys.copy(way = custom.way)) }.padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                KeysPreview(customLook(keys.copy(way = custom.way)), height = 58.dp)
                Text(a.name, color = if (on) Wu.teal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 5.dp))
            }
        }
    }
    Text("Puis chaque couleur à ton goût :", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp))
    Part.entries.forEach { part ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { editing = part }.padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(part.label, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color(custom.of(part).toInt())).border(2.dp, Wu.line, CircleShape))
        }
        if (part == Part.BOTTOM) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GradientWay.entries.forEach { w ->
                val on = w == custom.way
                Text(
                    w.label, color = if (on) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Wu.elev2)
                        .clickable(role = Role.RadioButton) { onChange(custom.copy(way = w)) }.padding(vertical = 9.dp),
                )
            }
        }
    }
    editing?.let { part ->
        ColourDialog(part.label, Color(custom.of(part).toInt()), { c -> customLook(custom.with(part, argb(c))) },
            onDone = { c -> editing = null; if (c != null) onChange(custom.with(part, argb(c))) })
    }
}

/** A small keyboard: four rows of keys on its background. */
@Composable
internal fun KeysPreview(look: KeyLook, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 132.dp) {
    Canvas(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(if (height < 80.dp) 8.dp else 14.dp)).drawBehind { keyboardBackground(look) }) {
        val gap = (if (height < 80.dp) 2.dp else 4.dp).toPx()
        val rowH = (size.height - gap * 5) / 4
        val r = CornerRadius(5.dp.toPx())
        val unit = (size.width - gap * 11) / 10
        fun key(x: Float, row: Int, w: Float, fill: Color, ink: Color) {
            val top = gap + row * (rowH + gap)
            // « Patounes »: the letter keys as round bubbles with their paw.
            val paw = look.pad != null && fill == look.key && row < 3
            drawRoundRect(fill, Offset(x, top), Size(w, rowH), if (paw) CornerRadius(minOf(w, rowH) * 0.42f) else r)
            if (paw) pawPrint(Offset(x, top), Size(w, rowH), look.pad!!)
            else drawCircle(ink.copy(alpha = 0.8f), (if (height < 80.dp) 1.dp else 2.dp).toPx(), Offset(x + w / 2, top + rowH / 2))
        }
        for (i in 0 until 10) key(gap + i * (unit + gap), 0, unit, look.key, look.text)
        for (i in 0 until 9) key(gap + unit / 2 + i * (unit + gap), 1, unit, look.key, look.text)
        val wide = unit * 1.5f + gap / 2
        key(gap, 2, wide, look.special, look.specialText)
        for (i in 0 until 7) key(gap + wide + gap + i * (unit + gap), 2, unit, look.key, look.text)
        key(size.width - gap - wide, 2, wide, look.special, look.specialText)
        key(gap, 3, wide, look.special, look.specialText)
        key(gap * 2 + wide, 3, size.width - wide * 2 - gap * 4, look.key, look.text)
        key(size.width - gap - wide, 3, wide, look.action, look.actionText)
    }
}

/** A colour, chosen on a wheel of hues, then its saturation and its clarté; the keyboard shows it as it goes. */
@Composable
private fun ColourDialog(title: String, start: Color, preview: (Color) -> KeyLook, onDone: (Color?) -> Unit) {
    val hsl = remember { FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(start.toArgb(), it) } }
    var hue by remember { mutableFloatStateOf(hsl[0]) }
    var sat by remember { mutableFloatStateOf(hsl[1]) }
    var lum by remember { mutableFloatStateOf(hsl[2]) }
    val colour = Color.hsl(hue, sat, lum)
    AlertDialog(
        onDismissRequest = { onDone(null) }, containerColor = Wu.elev1,
        title = { Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                KeysPreview(preview(colour), height = 104.dp)
                Spacer(Modifier.height(12.dp))
                Swatches(colour) { c -> FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(c.toArgb(), it) }.let { hue = it[0]; sat = it[1]; lum = it[2] } }
                Spacer(Modifier.height(12.dp))
                HueWheel(hue, colour) { hue = it }
                Spacer(Modifier.height(14.dp))
                Bar("Saturation", sat, listOf(Color.hsl(hue, 0f, lum), Color.hsl(hue, 1f, lum))) { sat = it }
                Bar("Clarté", lum, listOf(Color.Black, Color.hsl(hue, sat, 0.5f), Color.White)) { lum = it }
            }
        },
        confirmButton = {
            Text("OK", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onDone(colour) }.padding(12.dp))
        },
        dismissButton = {
            Text("Annuler", color = Wu.text2, fontFamily = Fonts.body,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onDone(null) }.padding(12.dp))
        },
    )
}

/** A palette in three rows: deep, bright, soft (never glaring), eight hues each. */
@Composable
private fun Swatches(now: Color, onPick: (Color) -> Unit) {
    val hues = listOf(350f, 20f, 42f, 140f, 172f, 200f, 228f, 268f)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0.45f to 0.24f, 0.62f to 0.55f, 0.32f to 0.80f).forEach { (s, l) ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                hues.forEach { h ->
                    val c = Color.hsl(h, s, l)
                    val on = argb(c) == argb(now)
                    Box(Modifier.size(28.dp).clip(CircleShape).background(c).border(if (on) 3.dp else 1.dp, if (on) Wu.teal else Wu.line, CircleShape)
                        .clickable(role = Role.Button) { onPick(c) })
                }
            }
        }
    }
}

/** The ring of hues (touched or slid round), the colour chosen in its middle. */
@Composable
private fun HueWheel(hue: Float, colour: Color, onHue: (Float) -> Unit) {
    val hues = remember { (0..360 step 30).map { Color.hsl(it.toFloat() % 360f, 1f, 0.5f) } }
    fun pick(o: Offset, w: Float) {
        val a = Math.toDegrees(atan2((o.y - w / 2).toDouble(), (o.x - w / 2).toDouble())).toFloat()
        onHue((a + 360f) % 360f)
    }
    Canvas(
        Modifier.size(190.dp)
            .pointerInput(Unit) { detectTapGestures { pick(it, size.width.toFloat()) } }
            .pointerInput(Unit) { detectDragGestures { c, _ -> pick(c.position, size.width.toFloat()) } },
    ) {
        val ring = size.width * 0.16f
        val radius = size.width / 2 - ring / 2
        drawCircle(Brush.sweepGradient(hues, center), radius, center, style = Stroke(ring))
        drawCircle(colour, radius - ring / 2 - 10.dp.toPx(), center)
        val a = hue / 180f * PI.toFloat()
        val dot = Offset(center.x + cos(a) * radius, center.y + sin(a) * radius)
        drawCircle(Color.White, ring / 2 - 2.dp.toPx(), dot, style = Stroke(3.dp.toPx()))
    }
}

/** A slider drawn as its own range of colours. */
@Composable
private fun Bar(label: String, value: Float, colours: List<Color>, onValue: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
        Canvas(
            Modifier.fillMaxWidth().height(30.dp)
                .pointerInput(Unit) { detectTapGestures { onValue((it.x / size.width).coerceIn(0f, 1f)) } }
                .pointerInput(Unit) { detectDragGestures { c, _ -> onValue((c.position.x / size.width).coerceIn(0f, 1f)) } },
        ) {
            val h = 14.dp.toPx()
            val top = (size.height - h) / 2
            drawRoundRect(Brush.horizontalGradient(colours), Offset(0f, top), Size(size.width, h), CornerRadius(h / 2))
            val x = (value * size.width).coerceIn(h / 2, size.width - h / 2)
            drawCircle(Color.White, size.height / 2 - 2.dp.toPx(), Offset(x, size.height / 2))
            drawCircle(Color.Black.copy(alpha = 0.35f), size.height / 2 - 2.dp.toPx(), Offset(x, size.height / 2), style = Stroke(1.5.dp.toPx()))
        }
    }
}

