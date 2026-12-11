package app.wuos.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.camera.EditState
import app.wuos.camera.Filters
import app.wuos.camera.Tool
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import kotlin.math.roundToInt

/** The Studio's three tabs. */
internal enum class StudioTab(val title: String, val icon: CamIcon) {
    CROP("Recadrer", CamIcons.crop), ADJUST("Réglages", CamIcons.sliders), FILTERS("Filtres", CamIcons.filters)
}

/** « +25 », « −40 », « 0 ». */
internal fun signed(v: Int): String = when {
    v > 0 -> "+$v"
    v < 0 -> "−${-v}"
    else -> "0"
}

@Composable
internal fun StudioTabs(tab: StudioTab, onPick: (StudioTab) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Wu.elev2).padding(3.dp)) {
        StudioTab.entries.forEach { t ->
            val on = t == tab
            Row(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) Wu.elev3 else Color.Transparent)
                .semantics(mergeDescendants = true) { selected = on }
                .clickable(role = Role.Tab) { onPick(t) }.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                CamGlyph(t.icon, if (on) Wu.text else Wu.text2, 16.dp)
                Text(t.title, color = if (on) Wu.text else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            }
        }
    }
}

/**
 * One slider: [centred] (−100…+100, filled from the middle, a mark at 0) or from the start
 * (0…[max], filled with the accent's gradient). Dragged or touched; a double touch goes back
 * to 0. [onChange] while moving, [onDone] once let go (one step for « Annuler »).
 */
@Composable
internal fun WuSlider(value: Float, min: Float, max: Float, centred: Boolean, label: String, onChange: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val accent = Wu.teal; val accent2 = Wu.cyan; val track = Wu.elev3; val mark = Wu.muted
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    // The knob's room at each end of the track.
    val pad = 14.dp
    fun at(x: Float, w: Float, padPx: Float) = (min + ((x - padPx) / (w - 2 * padPx)).coerceIn(0f, 1f) * (max - min))
    Canvas(modifier.fillMaxWidth().height(36.dp)
        .semantics {
            contentDescription = label
            stateDescription = signed(value.roundToInt())
            progressBarRangeInfo = ProgressBarRangeInfo(value, min..max)
            setProgress { v -> change(v.coerceIn(min, max)); done(); true }
        }
        .pointerInput(min, max) {
            detectTapGestures(
                onDoubleTap = { change(if (centred) 0f else min.coerceAtLeast(0f)); done() },
                onTap = { p -> change(at(p.x, size.width.toFloat(), pad.toPx())); done() },
            )
        }
        .pointerInput(min, max) {
            var x = 0f
            detectHorizontalDragGestures(
                onDragStart = { p -> x = p.x },
                onDragEnd = { done() }, onDragCancel = { done() },
            ) { c, dx ->
                c.consume()
                x += dx
                val v = at(x, size.width.toFloat(), pad.toPx())
                if (v != current) change(v)
            }
        }) {
        val padPx = pad.toPx()
        val left = padPx; val right = size.width - padPx
        val y = size.height / 2f
        val h = 4.dp.toPx()
        fun xOf(v: Float) = left + (v - min) / (max - min) * (right - left)
        drawRoundRect(track, Offset(left, y - h / 2), Size(right - left, h), CornerRadius(h / 2))
        val from = xOf(if (centred) 0f else min); val to = xOf(value)
        val brush = if (centred) Brush.linearGradient(listOf(accent, accent)) else Brush.horizontalGradient(listOf(accent, accent2), startX = left, endX = right)
        drawRoundRect(brush, Offset(minOf(from, to), y - h / 2), Size(kotlin.math.abs(to - from), h), CornerRadius(h / 2))
        if (centred) drawRoundRect(mark, Offset(from - 1.dp.toPx(), y - 8.dp.toPx()), Size(2.dp.toPx(), 16.dp.toPx()), CornerRadius(1.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.35f), 12.dp.toPx(), Offset(to, y + 1.dp.toPx()))
        drawCircle(accent, 12.5.dp.toPx(), Offset(to, y))
        drawCircle(Color.White, 9.5.dp.toPx(), Offset(to, y))
    }
}

/** « Réglages »: the value of the tool in hand, its slider, then the six tools (a dot under those in use). */
@Composable
internal fun AdjustPanel(state: EditState, tool: Tool, onTool: (Tool) -> Unit, onChange: (EditState) -> Unit, onDone: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        val v = state.get(tool).roundToInt()
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.Bottom) {
            Text(tool.label, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
            Text(signed(v), color = Wu.teal, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        WuSlider(state.get(tool), -100f, 100f, centred = true, label = tool.label,
            onChange = { onChange(state.with(tool, it)) }, onDone = onDone, modifier = Modifier.padding(horizontal = 4.dp))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Tool.entries.forEach { t ->
                val on = t == tool
                Column(Modifier.width(56.dp).semantics(mergeDescendants = true) { selected = on }
                    .clickable(role = Role.Tab) { onTool(t) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(if (on) Wu.teal else Wu.elev2), contentAlignment = Alignment.Center) {
                        CamGlyph(toolIcon(t), if (on) Wu.onTeal else Wu.text, 20.dp)
                    }
                    Text(t.label, color = if (on) Wu.teal else Wu.text2, fontFamily = Fonts.body, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        fontSize = 10.5.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                    Box(Modifier.padding(top = 3.dp).size(4.dp).clip(CircleShape).background(if (state.get(t) != 0f && !on) Wu.cyan else Color.Transparent))
                }
            }
        }
    }
}

private fun toolIcon(t: Tool) = when (t) {
    Tool.LIGHT -> CamIcons.sun
    Tool.CONTRAST -> CamIcons.contrast
    Tool.SATURATION -> CamIcons.drop
    Tool.WARMTH -> CamIcons.thermo
    Tool.SHARPNESS -> CamIcons.sharp
    Tool.VIGNETTE -> CamIcons.vignette
}

/** « Filtres »: the strip (the photo seen through each), then the chosen one's intensity. */
@Composable
internal fun FiltersPanel(state: EditState, sample: ImageBitmap?, onPick: (String) -> Unit, onChange: (EditState) -> Unit, onDone: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Filters.all.forEach { f ->
                val on = f.id == state.filter
                Column(Modifier.width(58.dp).semantics(mergeDescendants = true) { contentDescription = "Filtre " + f.label; selected = on }
                    .clickable(role = Role.Button) { onPick(f.id) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    FilterSample(f, sample, 58.dp, 14.dp, on)
                    Text(f.label, color = if (on) Wu.teal else Wu.text2, fontFamily = Fonts.body, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        val f = Filters.byId(state.filter)
        if (!f.natural) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp), verticalAlignment = Alignment.Bottom) {
                Text("Intensité", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                Text(" · " + f.label, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
                Text("${(state.amount * 100).roundToInt()} %", color = Wu.teal, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            WuSlider(state.amount * 100f, 0f, 100f, centred = false, label = "Intensité du filtre " + f.label,
                onChange = { onChange(state.withAmount(it / 100f)) }, onDone = onDone, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
}
