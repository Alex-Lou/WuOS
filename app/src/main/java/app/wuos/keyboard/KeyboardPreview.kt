package app.wuos.keyboard

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.ui.Fonts
import app.wuos.ui.Wu

/** The keyboard's four layers, bottom to top, as « En couches » shows them apart. */
internal object Layer {
    const val BACKGROUND = 1
    const val KEYS = 2
    const val LETTERS = 3
    const val EFFECTS = 4
    val names = mapOf(BACKGROUND to "Fond", KEYS to "Touches", LETTERS to "Lettres", EFFECTS to "Effets")

    /** What one change did, lit a moment so one sees it: its [n] (each change a new one), its [layers], its [parts] of the recipe (0 style, 1 effects, 2 colours). */
    data class Change(val n: Int = 0, val layers: Set<Int> = emptySet(), val parts: Set<Int> = emptySet())

    /** The change from [old] to [new], numbered [n]. */
    fun change(n: Int, old: KeyboardChoice, new: KeyboardChoice) = Change(n, changed(old, new), buildSet {
        if (old.style != new.style) add(0)
        if (old.particles != new.particles) add(1)
        if (old.colours != new.colours || old.own != new.own) add(2)
    })

    /** The layers a change of the keyboard's choice touches. */
    fun changed(old: KeyboardChoice, new: KeyboardChoice): Set<Int> = buildSet {
        if (old.style != new.style) addAll(listOf(BACKGROUND, KEYS, LETTERS, EFFECTS))
        if (old.particles != new.particles) add(EFFECTS)
        if (old.colours != new.colours) addAll(listOf(BACKGROUND, KEYS, EFFECTS))
        val a = old.own
        val b = new.own
        if (a.backdrop != b.backdrop || a.bg1 != b.bg1 || a.bg2 != b.bg2 || a.way != b.way) add(BACKGROUND)
        if (a.keys != b.keys || a.outline != b.outline || a.outline2 != b.outline2) add(KEYS)
        if (a.particles != b.particles) add(EFFECTS)
    }
}

/** A typist that only writes into [text]: the keys to try a look never type into an app. */
internal class TryTypist(private val onNextStyle: () -> Unit = {}) : Typist {
    var text by mutableStateOf("")
    override fun type(text: String) { this.text = (this.text + text).takeLast(80) }
    override fun retype(old: String, new: String): Boolean {
        val meant = Keys.retype(text, old, new) ?: return false
        text = text.dropLast(old.length) + meant
        return true
    }
    override fun delete() { text = text.dropLast(1) }
    override fun enter() {}
    override fun moveCursor(steps: Int) {}
    override fun before(): CharSequence = text.takeLast(40)
    override fun nextLanguage() {}
    override fun chooseKeyboard() {}
    override fun paste(id: Long) {}
    override fun dismissClip(id: Long) {}
    override fun nextStyle() = onNextStyle()
    override fun openSettings() {}
    override fun newLine() {}
    override fun stop() {}
    override fun accept(word: String) {}
}

/** The keys' state for trying [choice]: kept (the touches hold on to it), its look followed. */
@Composable
internal fun rememberTryState(choice: KeyboardChoice): KeyboardState {
    val state = remember {
        KeyboardState().apply { globe = true; canTune = false; style = choice.style; particles = choice.particles; colours = choice.colours; own = choice.own }
    }
    SideEffect { state.style = choice.style; state.particles = choice.particles; state.colours = choice.colours; state.own = choice.own }
    return state
}

/**
 * Personnaliser → Clavier, pinned at the top while one sets below: « En vrai »,
 * the real keyboard at its real size, to type on and see its effects; « En
 * couches », the keyboard taken apart, the layer just changed lit. Under it,
 * the recipe: style, effects, colours.
 */
@Composable
internal fun KeyboardStudio(choice: KeyboardChoice, changed: Layer.Change, onNextStyle: () -> Unit, modifier: Modifier = Modifier) {
    var layers by rememberSaveable { mutableStateOf(false) }
    val glow = remember { Animatable(0f) }
    LaunchedEffect(changed.n) { if (changed.n > 0) { glow.snapTo(1f); glow.animateTo(0f, tween(900)) } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.elev1).padding(3.dp)) {
            listOf(false to "En vrai", true to "En couches").forEach { (v, name) ->
                val on = v == layers
                Text(
                    name, color = if (on) Wu.text else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (on) Wu.elev2 else Color.Transparent)
                        .clickable(role = Role.Tab) { layers = v }.padding(vertical = 8.dp),
                )
            }
        }
        val look = keyLook(choice.style, Wu.palette, choice.colours, choice.own)
        // Both the same height: going from one to the other moves nothing below.
        if (layers) KeyboardLayers(look, choice.particles.strength, changed.layers, glow.value, Modifier.fillMaxWidth().height(STUDIO))
        else TryKeyboard(choice, onNextStyle, Modifier.fillMaxWidth().height(STUDIO))
        // The recipe, the part just changed lit too.
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            fun lit(part: Int) = if (part in changed.parts) glow.value else 0f
            Pill("Style", choice.style.label, lit(0))
            Pill("Effets", choice.particles.label, lit(1))
            Pill("Couleurs", choice.colours.label, lit(2))
        }
    }
}

private val STUDIO = 266.dp

@Composable
private fun Pill(name: String, value: String, lit: Float) {
    Text(
        buildString { append(name); append(" · "); append(value) },
        color = androidx.compose.ui.graphics.lerp(Wu.text2, Wu.teal, lit), fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Wu.elev1)
            .border(1.dp, androidx.compose.ui.graphics.lerp(Wu.line, Wu.teal, lit), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** The real keyboard, with a band above where what is typed shows (never sent anywhere). */
@Composable
internal fun TryKeyboard(choice: KeyboardChoice, onNextStyle: () -> Unit, modifier: Modifier = Modifier) {
    val next by rememberUpdatedState(onNextStyle)
    val typist = remember { TryTypist { next() } }
    val state = rememberTryState(choice)
    val look = keyLook(choice.style, Wu.palette, choice.colours, choice.own)
    Column(modifier.clip(RoundedCornerShape(16.dp)).drawBehind { keyboardBackground(look) }.padding(horizontal = 3.dp, vertical = 4.dp)) {
        // 30 dp: with the more air between the second row and the third, the keys still fit their 266 dp.
        TriedText(typist, look)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) { TryKeys(typist, state) }
    }
}

/**
 * Réglages › Clavier › « Taille des touches »: the real keys at the height chosen ([scale]), in the look worn, with
 * the band where what is typed shows (never sent anywhere). As tall as the keys make it: the size is seen at once.
 */
@Composable
internal fun KeySizePreview(scale: Float, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val choice = remember { KeyboardChoice.load(context) }
    val typist = remember { TryTypist() }
    val state = rememberTryState(choice)
    val look = keyLook(choice.style, Wu.palette, choice.colours, choice.own)
    Column(modifier.clip(RoundedCornerShape(16.dp)).drawBehind { keyboardBackground(look) }.padding(horizontal = 3.dp, vertical = 4.dp)) {
        TriedText(typist, look)
        TryKeys(typist, state, scale = scale)
    }
}

/** Above the keys to try: what was typed on them, and « Effacer ». */
@Composable
private fun TriedText(typist: TryTypist, look: KeyLook) {
    Row(Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val empty = typist.text.isEmpty()
        Text(
            if (empty) "Touche les lettres pour essayer" else typist.text.takeLast(34), color = look.text.copy(alpha = if (empty) 0.55f else 1f),
            fontFamily = Fonts.body, fontSize = 15.sp, maxLines = 1, modifier = Modifier.weight(1f),
        )
        if (!empty) Text(
            "Effacer", color = look.text.copy(alpha = 0.7f), fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { typist.text = "" }.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/**
 * The keyboard taken apart in its four layers, seen from above at an angle:
 * its background, its keys, its letters and outlines, its effects. [lit]
 * the layers just changed, outlined in teal by [glow]; « Assembler » puts
 * them back together.
 */
@Composable
internal fun KeyboardLayers(look: KeyLook, strength: Float, lit: Set<Int>, glow: Float, modifier: Modifier = Modifier) {
    var apart by rememberSaveable { mutableStateOf(true) }
    val spread by animateFloatAsState(if (apart) 1f else 0f, tween(500), label = "spread")
    val measurer = rememberTextMeasurer(cacheSize = 48)
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(Wu.elev1)) {
        Canvas(Modifier.fillMaxSize()) {
            val pw = size.width * 0.6f
            val ph = pw * 0.46f
            val cx = size.width * 0.4f
            val base = size.height * 0.74f
            val step = size.height * 0.15f * spread
            for (layer in Layer.BACKGROUND..Layer.EFFECTS) {
                val cy = base - (layer - 1) * step
                withTransform({
                    translate(cx, cy)
                    scale(1f, 0.55f, Offset.Zero)
                    rotate(-28f, Offset.Zero)
                    translate(-pw / 2, -ph / 2)
                }) {
                    plate(layer, look, strength, Size(pw, ph), measurer)
                    if (layer in lit && glow > 0f) drawRoundRect(Wu.teal.copy(alpha = glow), Offset.Zero, Size(pw, ph), CornerRadius(10.dp.toPx()), style = Stroke(2.5.dp.toPx()))
                }
                // Its name on the right, at its height, not tilted.
                val on = layer in lit && glow > 0f
                val text = measurer.measure("$layer ${Layer.names[layer]}", TextStyle(color = if (on) androidx.compose.ui.graphics.lerp(Wu.text2, Wu.teal, glow) else Wu.text2,
                    fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 12.sp))
                if (spread > 0.5f) drawText(text, topLeft = Offset(size.width - text.size.width - 12.dp.toPx(), cy - text.size.height / 2))
            }
        }
        Text(
            if (apart) "Assembler" else "Démonter", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).clip(RoundedCornerShape(10.dp)).background(Wu.elev2)
                .clickable(role = Role.Button) { apart = !apart }.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

/** The keys' places on a plate of [s]: AZERTY's four rows, as fractions; each with its fill (0 letter, 1 other, 2 action) and its letter. */
private val PLATE_KEYS: List<Triple<FloatArray, Int, String>> = buildList {
    val gap = 0.012f
    val unit = (1f - gap * 11) / 10
    val rowH = (1f - gap * 5) / 4
    fun add(x: Float, row: Int, w: Float, kind: Int, label: String) = add(Triple(floatArrayOf(x, gap + row * (rowH + gap), w, rowH), kind, label))
    "azertyuiop".forEachIndexed { i, c -> add(gap + i * (unit + gap), 0, unit, 0, c.toString()) }
    "qsdfghjklm".forEachIndexed { i, c -> add(gap + i * (unit + gap), 1, unit, 0, c.toString()) }
    val wide = unit * 1.5f + gap / 2
    add(gap, 2, wide, 1, "⇧")
    "wxcvbn'".forEachIndexed { i, c -> add(gap + wide + gap + i * (unit + gap), 2, unit, 0, c.toString()) }
    add(1f - gap - wide, 2, wide, 1, "⌫")
    add(gap, 3, wide, 1, "?123")
    add(gap * 2 + wide, 3, 1f - wide * 2 - gap * 4, 0, "espace")
    add(1f - gap - wide, 3, wide, 2, "↵")
}

/** One layer drawn flat on its plate of [s] (the plate is then tilted). */
private fun DrawScope.plate(layer: Int, look: KeyLook, strength: Float, s: Size, measurer: TextMeasurer) {
    val r = CornerRadius(10.dp.toPx())
    val kr = CornerRadius(minOf((look.corner ?: 19f) * 0.35f, 6f).dp.toPx())
    fun each(block: (Offset, Size, Int, String) -> Unit) = PLATE_KEYS.forEach { (f, kind, label) ->
        block(Offset(f[0] * s.width, f[1] * s.height), Size(f[2] * s.width, f[3] * s.height), kind, label)
    }
    when (layer) {
        Layer.BACKGROUND -> {
            val stops = look.bgStops
            val brush = if (stops != null) when (look.bgWay) {
                GradientWay.DOWN -> Brush.verticalGradient(stops, 0f, s.height)
                GradientWay.ACROSS -> Brush.horizontalGradient(stops, 0f, s.width)
                GradientWay.DIAGONAL -> Brush.linearGradient(stops, Offset.Zero, Offset(s.width, s.height))
            } else Brush.linearGradient(listOf(look.bg, look.bg))
            drawRoundRect(brush, Offset.Zero, s, r)
            drawRoundRect(Color.White.copy(alpha = 0.14f), Offset.Zero, s, r, style = Stroke(1.dp.toPx()))
        }
        Layer.KEYS -> {
            drawRoundRect(Color.White.copy(alpha = 0.10f), Offset.Zero, s, r, style = Stroke(1.dp.toPx()))
            each { tl, sz, kind, _ -> drawRoundRect(when (kind) { 0 -> look.key; 1 -> look.special; else -> look.action }, tl, sz, kr) }
        }
        Layer.LETTERS -> {
            drawRoundRect(Color.White.copy(alpha = 0.10f), Offset.Zero, s, r, style = Stroke(1.dp.toPx()))
            each { tl, sz, kind, label ->
                (if (kind == 2) look.glowLit else if (kind == 0) look.glow else look.glow2 ?: look.glow)?.let { g ->
                    drawRoundRect(g.copy(alpha = g.alpha * 0.8f), tl, sz, kr, style = Stroke(0.8.dp.toPx()))
                }
                val ink = when (kind) { 0 -> look.text; 1 -> look.specialText; else -> look.actionText }
                val text = measurer.measure(label, TextStyle(color = ink, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = if (label.length > 1) 6.sp else 9.sp))
                drawText(text, topLeft = Offset(tl.x + (sz.width - text.size.width) / 2, tl.y + (sz.height - text.size.height) / 2))
            }
        }
        else -> {
            drawRoundRect(Color.White.copy(alpha = 0.10f), Offset.Zero, s, r, style = Stroke(1.dp.toPx()))
            val colour = look.particle ?: look.spark ?: look.ring ?: Wu.teal
            // The same dots each time (seeded), more of them as the effects are stronger.
            var seed = 7L
            fun next(): Float { seed = seed * 16807 % 2147483647; return (seed % 1000) / 1000f }
            repeat((26 * strength).toInt()) { i ->
                val x = next() * s.width
                val y = next() * s.height
                // Two colours of mine: every other dot in the second.
                val c = if (i % 2 == 1) look.particle2 ?: colour else colour
                drawCircle(c.copy(alpha = 0.35f), 4.dp.toPx(), Offset(x, y))
                drawCircle(c, 1.8.dp.toPx(), Offset(x, y))
            }
        }
    }
}
