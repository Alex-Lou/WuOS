package app.wuos.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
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
import app.wuos.camera.Crop
import app.wuos.camera.CropMath
import app.wuos.camera.EditState
import app.wuos.camera.Ratio
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import kotlin.math.roundToInt

/**
 * « Recadrer »'s picture: [base] (the photo with its quarter turns and colours) turned
 * by the straighten angle and grown to keep its frame covered (the same as on saving,
 * [CropMath.coverScale]), the crop frame over it: its corners drag (the ratio kept),
 * a drag inside moves it. [onChange] while dragging, [onDone] once let go.
 */
@Composable
internal fun CropStage(base: ImageBitmap, state: EditState, onChange: (EditState) -> Unit, onDone: () -> Unit) {
    val now by rememberUpdatedState(state)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val iw = base.width.toFloat(); val ih = base.height.toFloat()
        val density = LocalDensity.current
        val boxW = with(density) { maxWidth.toPx() }; val boxH = with(density) { maxHeight.toPx() }
        // Fitted with a margin, so the corner handles stay touchable at the edges.
        val margin = with(density) { 16.dp.toPx() }
        val scale = minOf((boxW - 2 * margin) / iw, (boxH - 2 * margin) / ih).coerceAtLeast(0.01f)
        val fw = iw * scale; val fh = ih * scale
        val cover = CropMath.coverScale(iw, ih, state.straighten)
        Box(Modifier.size(with(density) { fw.toDp() }, with(density) { fh.toDp() }).clipToBounds()) {
            Image(base, contentDescription = "Photo à recadrer", contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = state.straighten; scaleX = cover; scaleY = cover })
        }
        val reach = with(density) { 36.dp.toPx() }
        var held by remember { mutableIntStateOf(NONE) }
        Canvas(Modifier.size(with(density) { fw.toDp() }, with(density) { fh.toDp() })
            .pointerInput(fw, fh) {
                detectDragGestures(
                    onDragStart = { p -> held = grab(now.crop, p.x / fw, p.y / fh, reach / fw, reach / fh) },
                    onDragEnd = { if (held != NONE) done(); held = NONE },
                    onDragCancel = { if (held != NONE) done(); held = NONE },
                ) { c, d ->
                    if (held == NONE) return@detectDragGestures
                    c.consume()
                    val s = now
                    val crop = if (held == MOVE) CropMath.move(s.crop, d.x / fw, d.y / fh)
                    else CropMath.dragCorner(s.crop, held, d.x / fw, d.y / fh, iw, ih, s.ratio.aspect(iw, ih))
                    change(s.copy(crop = crop))
                }
            }) {
            val c = state.crop
            val l = c.l * size.width; val t = c.t * size.height; val r = c.r * size.width; val b = c.b * size.height
            val dim = Color.Black.copy(alpha = 0.5f)
            drawRect(dim, Offset.Zero, Size(size.width, t))
            drawRect(dim, Offset(0f, b), Size(size.width, size.height - b))
            drawRect(dim, Offset(0f, t), Size(l, b - t))
            drawRect(dim, Offset(r, t), Size(size.width - r, b - t))
            val line = Color.White.copy(alpha = 0.45f)
            for (i in 1..2) {
                drawLine(line, Offset(l + (r - l) * i / 3f, t), Offset(l + (r - l) * i / 3f, b), 1.dp.toPx())
                drawLine(line, Offset(l, t + (b - t) * i / 3f), Offset(r, t + (b - t) * i / 3f), 1.dp.toPx())
            }
            drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(1.5.dp.toPx()))
            // The corners: thick « L »s.
            val arm = minOf(22.dp.toPx(), (r - l) / 3f, (b - t) / 3f); val w = 3.5.dp.toPx()
            for ((x, y, sx, sy) in listOf(Corner(l, t, 1f, 1f), Corner(r, t, -1f, 1f), Corner(r, b, -1f, -1f), Corner(l, b, 1f, -1f))) {
                drawLine(Color.White, Offset(x, y), Offset(x + sx * arm, y), w, StrokeCap.Round)
                drawLine(Color.White, Offset(x, y), Offset(x, y + sy * arm), w, StrokeCap.Round)
            }
        }
    }
}

private data class Corner(val x: Float, val y: Float, val sx: Float, val sy: Float)

private const val NONE = -1
private const val MOVE = 4

/** What a touch at ([x], [y]) (fractions) takes: the nearest corner within reach, else the frame if inside it. */
private fun grab(c: Crop, x: Float, y: Float, reachX: Float, reachY: Float): Int {
    val corners = listOf(c.l to c.t, c.r to c.t, c.r to c.b, c.l to c.b)
    var best = NONE; var bestD = Float.MAX_VALUE
    corners.forEachIndexed { i, (cx, cy) ->
        val dx = (cx - x) / reachX; val dy = (cy - y) / reachY
        val d = dx * dx + dy * dy
        if (d <= 1f && d < bestD) { best = i; bestD = d }
    }
    if (best != NONE) return best
    return if (x in c.l..c.r && y in c.t..c.b) MOVE else NONE
}

/** « Recadrer »'s tools: the ratios and « Pivoter », then the straighten dial. */
@Composable
internal fun CropPanel(state: EditState, frameW: Float, frameH: Float, onPick: (EditState) -> Unit, onChange: (EditState) -> Unit, onDone: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Ratio.entries.forEach { r ->
                val on = r == state.ratio
                Text(r.label, color = if (on) Wu.onTeal else Wu.text2, fontFamily = if (r == Ratio.FREE) Fonts.body else Fonts.digits,
                    fontWeight = if (r == Ratio.FREE) FontWeight.SemiBold else FontWeight.Medium, fontSize = 13.5.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Wu.elev2)
                        .semantics { contentDescription = "Format " + r.label; selected = on }
                        .clickable(role = Role.Tab) {
                            onPick(state.copy(ratio = r, crop = if (r == Ratio.FREE) state.crop else CropMath.centred(frameW, frameH, r.aspect(frameW, frameH))))
                        }.padding(horizontal = 13.dp, vertical = 7.dp))
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(50)).background(Wu.elev2)
                .semantics(mergeDescendants = true) { contentDescription = "Pivoter d'un quart de tour" }
                .clickable(role = Role.Button) { onPick(state.turned()) }.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CamGlyph(CamIcons.rotate, Wu.text, 16.dp)
                Text("Pivoter", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            }
        }
        StraightenDial(state.straighten, onChange = { onChange(state.withStraighten(it)) }, onDone = onDone)
    }
}

/** « Redresser »: a ruler from −45° to +45° (a mark every 3°), slid sideways; its value touched goes back to 0°. */
@Composable
private fun StraightenDial(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val current by rememberUpdatedState(value)
    val accent = Wu.teal; val major = Wu.muted; val minor = Wu.elev3; val zero = Wu.text2
    val shown = value.roundToInt()
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text("Redresser", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
            Text(signed(shown) + "°", color = accent, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                modifier = Modifier.clickable(onClickLabel = "Remettre à 0°") { change(0f); done() })
        }
        Canvas(Modifier.fillMaxWidth().height(44.dp)
            .semantics {
                contentDescription = "Redresser"
                stateDescription = signed(shown) + "°"
                progressBarRangeInfo = ProgressBarRangeInfo(value, -45f..45f)
                setProgress { v -> change(v.coerceIn(-45f, 45f)); done(); true }
            }
            .pointerInput(Unit) {
                var start = 0f; var moved = 0f
                detectHorizontalDragGestures(
                    onDragStart = { start = current; moved = 0f },
                    onDragEnd = { done() }, onDragCancel = { done() },
                ) { c, dx ->
                    c.consume()
                    moved += dx
                    val inner = size.width - 2 * 22.dp.toPx()
                    var v = (start + moved / inner * 90f).coerceIn(-45f, 45f)
                    // A light catch at 0°: easy to find straight again.
                    if (kotlin.math.abs(v) < 0.6f) v = 0f
                    change((v * 10).roundToInt() / 10f)
                }
            }) {
            val pad = 22.dp.toPx(); val inner = size.width - 2 * pad
            fun x(d: Float) = pad + (d + 45f) / 90f * inner
            val mid = size.height / 2f
            var d = -45
            while (d <= 45) {
                val isZero = d == 0; val isMajor = d % 15 == 0
                val h = (if (isZero) 12 else if (isMajor) 10 else 6).dp.toPx()
                drawLine(if (isZero) zero else if (isMajor) major else minor, Offset(x(d.toFloat()), mid - h / 2), Offset(x(d.toFloat()), mid + h / 2),
                    (if (isZero) 2f else 1.4f).dp.toPx(), StrokeCap.Round)
                d += 3
            }
            drawLine(accent, Offset(x(value), mid - 11.dp.toPx()), Offset(x(value), mid + 11.dp.toPx()), 2.6.dp.toPx(), StrokeCap.Round)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            Text("−45°", color = Wu.muted, fontFamily = Fonts.digits, fontSize = 11.sp)
            Text("0°", color = Wu.muted, fontFamily = Fonts.digits, fontSize = 11.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text("+45°", color = Wu.muted, fontFamily = Fonts.digits, fontSize = 11.sp)
        }
    }
}
