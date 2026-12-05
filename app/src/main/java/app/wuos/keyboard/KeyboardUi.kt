package app.wuos.keyboard

import app.wuos.ui.WuIconImage
import app.wuos.ui.WuIcons
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.keyboard.Keys.Kind
import app.wuos.keyboard.Keys.Page
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the keyboard does to the text of the app in front (the service does it, through Android). */
interface Typist {
    fun type(text: String)
    fun delete()
    fun enter()
    /** Moves the cursor [steps] characters (negative: to the left). */
    fun moveCursor(steps: Int)
    /** The few characters before the cursor. */
    fun before(): CharSequence
    /** The keyboard's other language (🌐). */
    fun nextLanguage()
    /** Android's window to choose another keyboard (🌐 held down). */
    fun chooseKeyboard()
    /** Pastes one of the copies of the 📋 bar (then it leaves the bar). */
    fun paste(id: Long)
    /** Takes one copy off the 📋 bar (its ✕), without pasting it. */
    fun dismissClip(id: Long)
    /** The next style (☺ held down), kept for the next times. */
    fun nextStyle()
    /** A new line, even where the enter key sends (held down). */
    fun newLine()
    /** Two spaces quickly: the space just typed becomes « . ». */
    fun stop()
    /** One of the words proposed above the keys: written instead of the one typed. */
    fun accept(word: String)
}

/**
 * Up to three words proposed instead of [typed] (letters or accents seemed
 * wrong, or the agreement): while the word is typed ([end] null), just after
 * it ([end]: the space or mark typed after), or for the word the cursor was
 * put in ([touched]: [typed] is its part before the cursor, [after] the rest).
 * Never written without a tap; gone at the next letter.
 */
class Proposal(val typed: String, val words: List<String>, val end: String?, val after: String = "", val touched: Boolean = false) {
    val word: String get() = words.first()
}

/** The keyboard's state while one types: the page, the shift, the emojis, the accents held. */
class KeyboardState {
    enum class Shift { OFF, ONCE, LOCK }

    var page by mutableStateOf(Page.LETTERS)
    var shift by mutableStateOf(Shift.OFF)
    var emojis by mutableStateOf(false)
    /** Capitals at the start of sentences (not in an e-mail, a link, a password). */
    var autoCap = true
    var enterLabel by mutableStateOf("↵")
    /** AZERTY or QWERTY (Spanish): the language chosen in Android. */
    var layout by mutableStateOf(app.wuos.home.Prefs.KeyboardLayout.AZERTY)
    /** Both languages are on: the 🌐 key goes from one to the other. */
    var globe by mutableStateOf(false)
    /** The style chosen in Personnaliser, or with ☺ held down (in the theme's colours). */
    var style by mutableStateOf(KeyboardStyle.MATCHED)
    var custom by mutableStateOf(CustomKeys())
    /** The last copies (3 at most, newest first), offered to paste until pasted or ✕. */
    var clips by mutableStateOf<List<ClipItem>>(emptyList())
    /** A word shown a moment on the space bar (the new style's name). */
    var notice by mutableStateOf<String?>(null)
    var enterIsAction by mutableStateOf(false)
    /** The corrector is on for this field. */
    var suggesting by mutableStateOf(false)
    var proposal by mutableStateOf<Proposal?>(null)

    /** After each change of the text: a capital for a new sentence, unless the shift is locked. */
    fun refreshCaps(typist: Typist) {
        if (shift == Shift.LOCK) return
        shift = if (autoCap && page == Page.LETTERS && Keys.sentenceStarts(typist.before())) Shift.ONCE else Shift.OFF
    }
}

/** A row of keys (the band of the words proposed is always above them). */
private val ROW = 55.5.dp
private val GAP_X = 4.dp
private val GAP_Y = 5.dp
/** Round keys (almost pebbles). */
private val RADIUS = 19.dp

/** A finger on the keyboard. */
private class Touch(var placed: Keys.Placed?, val x: Float, val y: Float) {
    var long = false
    var cursor = false
    var steps = 0
    var done = false
    var job: Job? = null
}

/**
 * The accents held up above a key, and the one chosen: the first accent at
 * once (held then lifted, E gives é), the others by sliding from [origin].
 */
private class Popup(val choices: List<String>, val left: Float, val top: Float, val cell: Float, val height: Float, val origin: Float) {
    var selected by mutableStateOf(1)
}

/** A drop where a finger touched: it spreads and fades (the "wet bubble"). */
private class Drop(val x: Float, val y: Float, val start: Long)

@Composable
fun KeyboardUi(typist: Typist, state: KeyboardState) {
    val bg = keyLook(state.style, custom = state.custom).fill
    Column(Modifier.fillMaxWidth().background(bg).navigationBarsPadding().padding(horizontal = 3.dp).padding(top = 6.dp, bottom = 4.dp)) {
        val proposal = state.proposal
        val clips = state.clips
        when {
            state.emojis -> {}
            proposal != null -> ProposalBar(proposal, typist)
            clips.isNotEmpty() -> ClipBar(clips, typist)
            // Nothing to show: the band stays (empty), so the keyboard never changes height and the app never jumps.
            else -> Box(Modifier.fillMaxWidth().height(48.dp))
        }
        if (state.emojis) EmojiPanel(typist, state) else KeysArea(typist, state)
    }
}

@Composable
private fun KeysArea(typist: Typist, state: KeyboardState) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer(cacheSize = 96)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val rows = Keys.rows(state.page, state.layout, state.globe)
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { ROW.toPx() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val placed = remember(rows, size) { if (size.width == 0) emptyList() else Keys.place(rows, size.width.toFloat(), rowPx) }

    val touches = remember { mutableMapOf<PointerId, Touch>() }
    // The last finger down on a letter: when, where (a screen may see one finger as two).
    var lastDown by remember { mutableStateOf(Triple(0L, 0f, 0f)) }
    val pressed = remember { mutableStateListOf<Keys.Placed>() }
    val drops = remember { mutableStateListOf<Drop>() }
    var popup by remember { mutableStateOf<Popup?>(null) }
    var now by remember { mutableLongStateOf(0L) }
    var lastShift by remember { mutableLongStateOf(0L) }

    // The drops' animation: a frame at a time while any is still spreading.
    LaunchedEffect(Unit) {
        snapshotFlow { drops.size }.collect {
            while (drops.isNotEmpty()) withFrameMillis { t ->
                now = t
                drops.removeAll { t - it.start > DROP_MS }
            }
        }
    }

    fun tap() { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
    // Read when used (the touch handling outlives a recomposition).
    fun isUpper() = state.shift != KeyboardState.Shift.OFF && state.page == Page.LETTERS
    val upper = isUpper()

    fun write(text: String) {
        typist.type(if (isUpper()) text.uppercase() else text)
        if (state.shift == KeyboardState.Shift.ONCE) state.shift = KeyboardState.Shift.OFF
        state.refreshCaps(typist)
    }

    fun release(t: Touch) {
        t.job?.cancel()
        pressed.remove(t.placed)
        if (t.done) return
        t.done = true
        val key = t.placed?.key ?: return
        when (key.kind) {
            Kind.CHAR -> {
                val p = popup
                if (t.long && p != null) {
                    typist.type(p.choices[p.selected])
                    if (state.shift == KeyboardState.Shift.ONCE) state.shift = KeyboardState.Shift.OFF
                    state.refreshCaps(typist)
                } else write(key.text)
                popup = null
            }
            Kind.SPACE -> if (!t.cursor) {
                // Always a space: two spaces never become a full stop (it came by itself when typing fast).
                typist.type(" ")
                // As on an iPhone: a space after numbers or symbols goes back to the letters.
                if (state.page != Page.LETTERS) state.page = Page.LETTERS
                state.refreshCaps(typist)
            }
            Kind.ENTER -> { typist.enter(); state.refreshCaps(typist) }
            Kind.NUMBERS -> { state.page = Page.NUMBERS; state.refreshCaps(typist) }
            Kind.SYMBOLS -> state.page = Page.SYMBOLS
            Kind.LETTERS -> { state.page = Page.LETTERS; state.refreshCaps(typist) }
            Kind.EMOJI -> state.emojis = true
            Kind.GLOBE -> typist.nextLanguage()
            Kind.SHIFT, Kind.DELETE -> {}
        }
    }

    // Two layers: the keys (redrawn only when a key changes), and above them what moves
    // (the drops, the big letter, the accents), redrawn each frame on its own, so typing stays light.
    Box(
        Modifier
            .fillMaxWidth()
            .height(ROW * rows.size)
            .onSizeChanged { size = it }
            .pointerInput(placed) {
                val lift = 5.dp.toPx()
                val slide = 14.dp.toPx()
                val step = 11.dp.toPx()
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        for (c in event.changes) {
                            val pos = c.position
                            when {
                                c.changedToDownIgnoreConsumed() -> {
                                    // The same finger seen twice (two touches at once, side by side): one letter, not two.
                                    val at = System.currentTimeMillis()
                                    val (t0, x0, y0) = lastDown
                                    val keyW = placed.firstOrNull { it.key.kind == Kind.CHAR }?.width ?: 0f
                                    // Only almost on the same spot, almost at once: two thumbs on keys side by side are two letters.
                                    val twin = at - t0 < 40 && Math.hypot((pos.x - x0).toDouble(), (pos.y - y0).toDouble()) < keyW * 0.5 &&
                                        touches.values.any { !it.done && it.placed?.key?.kind == Kind.CHAR }
                                    if (twin) { touches[c.id] = Touch(null, pos.x, pos.y).also { it.done = true }; c.consume(); continue }
                                    lastDown = Triple(at, pos.x, pos.y)
                                    tap()
                                    // Typing fast: the key still held is written now, before this one.
                                    touches.values.filter { !it.done && !it.long && it.placed?.key?.kind == Kind.CHAR }.forEach { release(it) }
                                    val hit = Keys.hit(placed, pos.x, pos.y, lift)
                                    val t = Touch(hit, pos.x, pos.y)
                                    touches[c.id] = t
                                    drops += Drop(pos.x, pos.y, System.nanoTime() / 1_000_000)
                                    if (hit != null) pressed += hit
                                    when (hit?.key?.kind) {
                                        Kind.DELETE -> {
                                            typist.delete()
                                            t.job = scope.launch {
                                                delay(420)
                                                var n = 0
                                                while (true) {
                                                    typist.delete()
                                                    tap()
                                                    delay(if (n++ < 12) 70 else 35)
                                                }
                                            }
                                            t.done = true
                                            state.refreshCaps(typist)
                                        }
                                        Kind.SHIFT -> {
                                            val at = System.currentTimeMillis()
                                            state.shift = when {
                                                at - lastShift < 320 -> KeyboardState.Shift.LOCK
                                                state.shift == KeyboardState.Shift.OFF -> KeyboardState.Shift.ONCE
                                                else -> KeyboardState.Shift.OFF
                                            }
                                            lastShift = at
                                            t.done = true
                                        }
                                        // « Envoyer » held down: a new line instead.
                                        Kind.ENTER -> if (state.enterIsAction) t.job = scope.launch {
                                            delay(420)
                                            t.long = true
                                            t.done = true
                                            tap()
                                            typist.newLine()
                                            state.refreshCaps(typist)
                                        }
                                        // ☺ held down: the next style, its name shown on the space bar.
                                        Kind.EMOJI -> t.job = scope.launch {
                                            delay(420)
                                            t.long = true
                                            t.done = true
                                            tap()
                                            typist.nextStyle()
                                        }
                                        // 🌐 held down: Android's window to choose another keyboard (Gboard…).
                                        Kind.GLOBE -> t.job = scope.launch {
                                            delay(420)
                                            t.long = true
                                            t.done = true
                                            tap()
                                            typist.chooseKeyboard()
                                        }
                                        Kind.CHAR -> {
                                            val choices = Keys.accentsOf(hit.key.text, isUpper(), state.layout)
                                            if (choices.size > 1) t.job = scope.launch {
                                                delay(320)
                                                val k = t.placed ?: return@launch
                                                t.long = true
                                                tap()
                                                val cell = maxOf(k.width, 38.dp.toPx())
                                                val width = cell * choices.size
                                                // The first accent right above the key, the key's own just left of it.
                                                val left = (k.centerX - cell * 1.5f).coerceIn(0f, maxOf(0f, size.width - width))
                                                val h = k.height * 0.95f
                                                popup = Popup(choices, left, maxOf(0f, k.top - h), cell, h, t.x)
                                            }
                                        }
                                        else -> {}
                                    }
                                }
                                c.changedToUpIgnoreConsumed() -> touches.remove(c.id)?.let { release(it) }
                                c.positionChanged() -> touches[c.id]?.let { t ->
                                    val kind = t.placed?.key?.kind
                                    val p = popup
                                    when {
                                        t.long && p != null -> p.selected = (1 + Math.round((pos.x - p.origin) / p.cell)).coerceIn(0, p.choices.lastIndex)
                                        kind == Kind.SPACE -> {
                                            val dx = pos.x - t.x
                                            if (!t.cursor && Math.abs(dx) > slide) t.cursor = true
                                            if (t.cursor) {
                                                val steps = (dx / step).toInt()
                                                if (steps != t.steps) {
                                                    typist.moveCursor(steps - t.steps)
                                                    t.steps = steps
                                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                }
                                            }
                                        }
                                        // Sliding to the next key before lifting: that key is meant (a finger rolling as it lands is not a slide).
                                        kind == Kind.CHAR && !t.long && Keys.slidOff(pos.x - t.x, pos.y - t.y, t.placed?.width ?: 0f) -> {
                                            val hit = Keys.hit(placed, pos.x, pos.y, lift)
                                            if (hit != null && hit.key.kind == Kind.CHAR && hit != t.placed) {
                                                pressed.remove(t.placed)
                                                t.placed = hit
                                                pressed += hit
                                                t.job?.cancel()
                                            }
                                        }
                                    }
                                }
                            }
                            c.consume()
                        }
                    }
                }
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
        val gx = GAP_X.toPx()
        val gy = GAP_Y.toPx()
        val r = CornerRadius(RADIUS.toPx())
        val look = keyLook(state.style, custom = state.custom)
        val keyFill = look.key
        val specialFill = look.special
        for (k in placed) {
            val key = k.key
            val isPressed = k in pressed
            val action = key.kind == Kind.ENTER && state.enterIsAction
            val shiftOn = key.kind == Kind.SHIFT && state.shift != KeyboardState.Shift.OFF
            var fill = when {
                action -> look.action
                shiftOn && state.shift == KeyboardState.Shift.LOCK -> Wu.teal
                shiftOn -> look.text
                key.kind == Kind.CHAR || key.kind == Kind.SPACE -> keyFill
                else -> specialFill
            }
            if (isPressed) fill = lerp(fill, Wu.text, 0.16f)
            // Pressed: the glass sinks a little.
            val sink = if (isPressed) 1.dp.toPx() else 0f
            val tl = Offset(k.left + gx + sink, k.top + gy + sink)
            val sz = Size(k.width - 2 * gx - 2 * sink, k.height - 2 * gy - 2 * sink)
            // Patounes: the letter keys are round bubbles with a paw in them.
            val paw = look.pad != null && key.kind == Kind.CHAR
            val kr = if (paw) CornerRadius(minOf(sz.width, sz.height) * 0.42f) else r
            glassKey(tl, sz, kr, fill, glossy = action || (shiftOn && state.shift == KeyboardState.Shift.LOCK), pressed = isPressed, look = look)
            if (paw) pawPrint(tl, sz, if (isPressed) Wu.teal else look.pad!!)
            // Touched: a ring of the theme's colour round the key, so the finger sees which one it is on.
            if (isPressed) drawRoundRect(Wu.teal, tl, sz, kr, style = Stroke(2.dp.toPx()))
            if (action && look.actionGradient && !isPressed) {
                drawRoundRect(Brush.horizontalGradient(listOf(Wu.teal, Wu.cyan), tl.x, tl.x + sz.width), tl, sz, r)
            }
            // Néon: a lit outline, brighter on the action key.
            look.glow?.let { g ->
                val px = 1.dp.toPx()
                drawRoundRect(g.copy(alpha = 0.22f), tl - Offset(px, px), Size(sz.width + 2 * px, sz.height + 2 * px), r, style = Stroke(3 * px))
                drawRoundRect(g.copy(alpha = if (action) 1f else 0.75f), tl, sz, r, style = Stroke(1.3f * px))
            }

            val color = when {
                action -> look.actionText
                shiftOn && state.shift == KeyboardState.Shift.LOCK -> Wu.onTeal
                shiftOn -> look.key
                key.kind == Kind.SPACE -> look.text.copy(alpha = 0.7f)
                key.kind == Kind.CHAR -> look.text
                else -> look.specialText
            }
            val label = when {
                key.kind == Kind.ENTER -> state.enterLabel
                key.kind == Kind.SPACE && state.notice != null -> state.notice!!
                key.kind == Kind.CHAR && upper -> key.label.uppercase()
                else -> key.label
            }
            val big = key.kind == Kind.CHAR && key.text.firstOrNull()?.isLetter() == true
            val fontSize = when {
                big -> 23.sp
                key.kind == Kind.CHAR -> 21.sp
                key.kind == Kind.SHIFT || key.kind == Kind.DELETE || key.kind == Kind.EMOJI -> 21.sp
                key.kind == Kind.GLOBE -> 19.sp
                else -> 15.sp
            }
            val weight = if (look.bold) FontWeight.Bold else FontWeight.Medium
            var text = measurer.measure(label, TextStyle(color = color, fontFamily = Fonts.body, fontWeight = weight, fontSize = fontSize))
            // Too wide for its key (a W, "Envoyer"): a little smaller, just enough.
            val room = sz.width - 6.dp.toPx()
            if (text.size.width > room) {
                text = measurer.measure(label, TextStyle(color = color, fontFamily = Fonts.body, fontWeight = weight, fontSize = fontSize * (room / text.size.width)))
            }
            // The ↵ is drawn, not written: the font's own arrow is tiny.
            if (label == "↵") {
                enterArrow(Offset(tl.x + sz.width / 2, tl.y + sz.height / 2), 22.dp.toPx(), color, 2.4.dp.toPx())
            } else if (key.kind == Kind.EMOJI) {
                catFace(Offset(tl.x + sz.width / 2, tl.y + sz.height / 2), 24.dp.toPx(), color, 1.9.dp.toPx())
            } else {
                // On a paw, the letter sits on the big pad, a little below the middle.
                val down = if (paw) sz.height * 0.13f else 0f
                drawText(text, topLeft = Offset(tl.x + (sz.width - text.size.width) / 2, tl.y + (sz.height - text.size.height) / 2 + down))
            }
            // A small ↵ in the corner: held down, it goes to the line.
            if (action) {
                val w = 11.dp.toPx()
                enterArrow(Offset(tl.x + sz.width - w / 2 - 5.dp.toPx(), tl.y + w / 2 + 4.dp.toPx()), w, color.copy(alpha = 0.85f), 1.6.dp.toPx())
            }
        }

        }
        Canvas(Modifier.matchParentSize()) {
        val gx = GAP_X.toPx()
        val gy = GAP_Y.toPx()
        val r = CornerRadius(RADIUS.toPx())
        for (d in drops) drawDrop(d, now)

        // The key under each finger, big, above it (letters and signs only).
        if (popup == null) for (k in pressed) if (k.key.kind == Kind.CHAR) {
            val label = if (upper) k.key.text.uppercase() else k.key.text
            val w = maxOf(k.width * 1.35f, 46.dp.toPx())
            val h = k.height * 1.05f
            val left = (k.centerX - w / 2).coerceIn(0f, size.width - w)
            val top = maxOf(0f, k.top - h + gy)
            bubble(left, top, w, h)
            val text = measurer.measure(label, TextStyle(color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 30.sp))
            drawText(text, topLeft = Offset(left + (w - text.size.width) / 2, top + (h - text.size.height) / 2))
        }

        popup?.let { p ->
            bubble(p.left, p.top, p.cell * p.choices.size, p.height)
            p.choices.forEachIndexed { i, ch ->
                val x = p.left + i * p.cell
                if (i == p.selected) drawRoundRect(Wu.teal, Offset(x + gx, p.top + gy), Size(p.cell - 2 * gx, p.height - 2 * gy), r)
                val text = measurer.measure(ch, TextStyle(color = if (i == p.selected) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Medium, fontSize = 22.sp))
                drawText(text, topLeft = Offset(x + (p.cell - text.size.width) / 2, p.top + (p.height - text.size.height) / 2))
            }
        }
        }
    }
}

private const val DROP_MS = 460L

/**
 * A drop of water where the finger landed: a clear circle with a bright
 * rim that spreads, a small shine at its top left, then nothing.
 */
private fun DrawScope.drawDrop(d: Drop, now: Long) {
    val p = ((now - d.start).coerceAtLeast(0L) / DROP_MS.toFloat()).coerceIn(0f, 1f)
    val ease = 1f - (1f - p) * (1f - p) * (1f - p)
    val radius = 8.dp.toPx() + 26.dp.toPx() * ease
    val fade = 1f - p
    val c = Offset(d.x, d.y)
    drawCircle(
        Brush.radialGradient(
            0f to Wu.teal.copy(alpha = 0.06f * fade),
            0.72f to Wu.teal.copy(alpha = 0.16f * fade),
            0.93f to Wu.teal.copy(alpha = 0.5f * fade),
            1f to Color.Transparent,
            center = c, radius = radius,
        ),
        radius, c,
    )
    val shine = Offset(d.x - radius * 0.38f, d.y - radius * 0.38f)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.45f * fade), Color.Transparent), shine, radius * 0.3f), radius * 0.3f, shine)
}

/** The rounded bubble the big letter or the accents stand in: the same glass, a little lighter. */
private fun DrawScope.bubble(left: Float, top: Float, w: Float, h: Float) {
    glassKey(Offset(left, top), Size(w, h), CornerRadius(12.dp.toPx()), lerp(Wu.surface, Wu.text, if (Wu.palette.light) 0f else 0.12f), glossy = false, pressed = false)
}

/**
 * One key in glass, as MemoChat's call buttons: a soft shadow under it,
 * a sheen from top to bottom, a darker depth at its foot, a fine bright
 * edge and a shine across its top. [glossy]: the coloured key (Envoyer,
 * capitals locked), deeper and with a glow of its colour.
 */
private fun DrawScope.glassKey(tl: Offset, sz: Size, r: CornerRadius, fill: Color, glossy: Boolean, pressed: Boolean, look: KeyLook? = null) {
    val light = look?.light ?: Wu.palette.light
    // Néon and Contraste: flat keys, no glass.
    if (look != null && !look.glass) {
        drawRoundRect(fill, tl, sz, r)
        if (pressed) drawRoundRect(Color.White.copy(alpha = 0.12f), tl, sz, r)
        return
    }
    val px = 1.dp.toPx()
    // Shadow: two soft layers (a blur would cost each frame).
    val shadow = if (glossy) fill.copy(alpha = if (light) 0.28f else 0.4f) else Color.Black.copy(alpha = if (light) 0.10f else 0.28f)
    if (!pressed) {
        drawRoundRect(shadow.copy(alpha = shadow.alpha * 0.45f), tl + Offset(0f, 3.5f * px), sz, r)
        drawRoundRect(shadow, tl + Offset(0f, 1.5f * px), sz, r)
    }
    // Body: glossy keys go from a lighter top to a deeper foot.
    if (glossy) {
        drawRoundRect(Brush.verticalGradient(listOf(lerp(fill, Color.White, 0.28f), fill, lerp(fill, Color.Black, 0.22f)), tl.y, tl.y + sz.height), tl, sz, r)
    } else {
        drawRoundRect(fill, tl, sz, r)
    }
    // The glass sheen (bright at the top, faint in the middle, a little again at the foot).
    val sheen = if (light) 0.55f else 0.20f
    drawRoundRect(
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = sheen),
            0.55f to Color.White.copy(alpha = sheen * 0.2f),
            1f to Color.White.copy(alpha = sheen * 0.55f),
            startY = tl.y, endY = tl.y + sz.height,
        ),
        tl, sz, r,
    )
    // Depth at the foot.
    drawRoundRect(
        Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = if (light) 0.07f else 0.22f), startY = tl.y, endY = tl.y + sz.height),
        tl, sz, r,
    )
    // The fine edge, brighter at the top.
    drawRoundRect(
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = if (light) 0.9f else 0.42f), Color.White.copy(alpha = if (light) 0.25f else 0.10f)),
            tl.y, tl.y + sz.height,
        ),
        tl + Offset(px / 2, px / 2), Size(sz.width - px, sz.height - px), r, style = Stroke(px),
    )
    if (light) drawRoundRect(Color.Black.copy(alpha = 0.07f), tl, sz, r, style = Stroke(px * 0.8f))
    // The shine across the top.
    val sw = sz.width * 0.6f
    val sh = sz.height * 0.28f
    val so = Offset(tl.x + (sz.width - sw) / 2, tl.y + sz.height * 0.06f)
    drawOval(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = if (glossy) 0.38f else if (light) 0.5f else 0.15f), Color.Transparent), so.y, so.y + sh),
        so, Size(sw, sh),
    )
    if (pressed) drawRoundRect(Color.White.copy(alpha = if (light) 0.18f else 0.08f), tl, sz, r)
}

/** Each family's tab icon. */
private val familyIcons = mapOf(
    Emojis.RECENT to WuIcons.clock, Emojis.SMILEYS to WuIcons.smile, Emojis.PEOPLE to WuIcons.hand,
    Emojis.NATURE to WuIcons.paw, Emojis.FOOD to WuIcons.apple, Emojis.TRAVEL to WuIcons.car,
    Emojis.ACTIVITIES to WuIcons.ball, Emojis.OBJECTS to WuIcons.bulb, Emojis.SYMBOLS to WuIcons.hash, Emojis.FLAGS to WuIcons.flag,
)

/**
 * The emojis, as on Android: a tab per family on top (touched, it jumps
 * there; the family in view is lit), the recent ones first; ABC and delete below.
 */
@Composable
private fun EmojiPanel(typist: Typist, state: KeyboardState) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var recent by remember { mutableStateOf(Emojis.recent(context)) }
    val families = (if (recent.isNotEmpty()) listOf(Emojis.RECENT to recent) else emptyList()) + Emojis.families
    // Where each family's title is in the grid (the title, then its emojis).
    val starts = families.runningFold(0) { at, (_, list) -> at + 1 + list.size }.dropLast(1)
    val grid = rememberLazyGridState()
    val inView by remember(starts) { derivedStateOf { starts.indexOfLast { it <= grid.firstVisibleItemIndex }.coerceAtLeast(0) } }
    Column {
        Row(Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            families.forEachIndexed { i, (name, _) ->
                val on = i == inView
                Box(
                    Modifier.weight(1f).fillMaxHeight().padding(2.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (on) Wu.teal.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable(onClickLabel = name) {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            scope.launch { grid.scrollToItem(starts[i]) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    familyIcons[name]?.let { WuIconImage(it, 21.dp, if (on) Wu.teal else Wu.text2, if (on) Wu.cyan.copy(alpha = 0.22f) else Color.Transparent) }
                }
            }
        }
        // Bigger than the letters' rows: 7 by line, large, and a taller panel to look through.
        LazyVerticalGrid(GridCells.Fixed(7), Modifier.fillMaxWidth().height(ROW * 4.2f - 40.dp), state = grid) {
            fun header(name: String) = item(span = { GridItemSpan(maxLineSpan) }) {
                Text(name, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 4.dp))
            }
            families.forEach { (name, list) ->
                header(name)
                items(list) { e ->
                    Box(
                        Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            typist.type(e)
                            Emojis.used(context, e)
                        },
                        contentAlignment = Alignment.Center,
                    ) { Text(e, fontSize = 32.sp) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(ROW).padding(vertical = GAP_Y), horizontalArrangement = Arrangement.spacedBy(GAP_X * 2)) {
            SmallKey("ABC", Modifier.weight(1f)) {
                recent = Emojis.recent(context)
                state.emojis = false
                state.refreshCaps(typist)
            }
            SmallKey(Keys.spaceLabel(state.layout), Modifier.weight(3f)) { typist.type(" ") }
            SmallKey("⌫", Modifier.weight(1f)) { typist.delete() }
        }
    }
}

@Composable
private fun SmallKey(label: String, modifier: Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    Box(
        modifier
            .fillMaxWidth()
            .height(ROW - GAP_Y * 2)
            .clip(RoundedCornerShape(RADIUS))
            .background(lerp(Wu.surface, Wu.text, if (Wu.palette.light) 0.1f else 0.04f))
            .clickable { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); onClick() },
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Medium, fontSize = 16.sp) }
}

/** The ↵ arrow, [w] wide around [center]: down from the top right, then left to the arrowhead. */
/**
 * The emoji key: our own little cat's face, drawn (not a font's emoji): a
 * round head with short soft ears, one eye open, one winking, a smile and
 * the tip of a tongue in the theme's accent. Drawn on the mockup's grid
 * (the head from 26 to 94 across).
 */
private fun DrawScope.catFace(center: Offset, w: Float, color: Color, stroke: Float) {
    val k = w / 70f
    fun x(v: Float) = center.x + (v - 60f) * k
    fun y(v: Float) = center.y + (v - 63f) * k
    val head = Path().apply {
        moveTo(x(30f), y(52f))
        quadraticTo(x(26f), y(28f), x(40f), y(32f)); quadraticTo(x(48f), y(34f), x(52f), y(40f))
        quadraticTo(x(60f), y(38f), x(68f), y(40f)); quadraticTo(x(72f), y(34f), x(80f), y(32f))
        quadraticTo(x(94f), y(28f), x(90f), y(52f)); quadraticTo(x(96f), y(64f), x(92f), y(76f))
        quadraticTo(x(84f), y(96f), x(60f), y(96f)); quadraticTo(x(36f), y(96f), x(28f), y(76f))
        quadraticTo(x(24f), y(64f), x(30f), y(52f)); close()
    }
    val round = { width: Float -> Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    drawPath(head, color, style = round(stroke))
    drawCircle(color, 4.5f * k, Offset(x(47f), y(64f)))
    val face = Path().apply {
        moveTo(x(67f), y(65f)); quadraticTo(x(73f), y(60f), x(79f), y(65f)) // the wink
        moveTo(x(52f), y(78f)); quadraticTo(x(60f), y(88f), x(68f), y(78f)) // the smile
    }
    drawPath(face, color, style = round(stroke * 0.8f))
    val tongue = Path().apply { moveTo(x(58f), y(83f)); quadraticTo(x(60f), y(90f), x(64f), y(84f)); close() }
    drawPath(tongue, Wu.teal)
}

private fun DrawScope.enterArrow(center: Offset, w: Float, color: Color, stroke: Float) {
    val h = w * 0.7f
    val right = center.x + w / 2
    val left = center.x - w / 2
    val top = center.y - h / 2
    val bottom = center.y + h / 2
    val head = h * 0.45f
    val path = Path().apply {
        moveTo(right, top)
        lineTo(right, bottom)
        lineTo(left, bottom)
        moveTo(left + head, bottom - head)
        lineTo(left, bottom)
        lineTo(left + head, bottom + head)
    }
    drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** The paw of a « Patounes » key: four toes at its top, a soft big pad under the letter. */
internal fun DrawScope.pawPrint(tl: Offset, sz: Size, color: Color) {
    val cx = tl.x + sz.width / 2
    val u = minOf(sz.width / 64f, sz.height / 78f)
    fun oval(x: Float, y: Float, rx: Float, ry: Float, c: Color) =
        drawOval(c, Offset(cx + (x - 32f) * u - rx * u, tl.y + y * u - ry * u + (sz.height - 78f * u) * 0.35f), Size(2 * rx * u, 2 * ry * u))
    oval(14f, 22f, 5f, 6.5f, color)
    oval(25f, 13f, 5f, 6.5f, color)
    oval(39f, 13f, 5f, 6.5f, color)
    oval(50f, 22f, 5f, 6.5f, color)
    oval(32f, 50f, 19f, 17f, color.copy(alpha = color.alpha * 0.45f))
}

/** One keyboard style's colours, made from the theme's (see [keyLook]). */
internal class KeyLook(
    val bg: Color, val key: Color, val special: Color, val action: Color, val actionGradient: Boolean,
    val text: Color, val specialText: Color, val actionText: Color,
    val light: Boolean, val glass: Boolean = true, val glow: Color? = null, val bold: Boolean = false,
    /** A background of two colours (« Sur mesure »), else [bg] alone. */
    val bgBrush: Brush? = null,
    /** « Patounes »: each letter key a paw in its bubble, the letter on the big pad; [pad] the toes' colour. */
    val pad: Color? = null,
)

/** The keyboard's background: its gradient, or its colour. */
internal val KeyLook.fill: Brush get() = bgBrush ?: SolidColor(bg)

/** Black or white letters, whichever reads better on [c]. */
private fun inkOn(c: Color) = if (c.luminance() > 0.45f) Color(0xFF111111) else Color.White

/** The « Sur mesure » style: its own colours, no theme. */
internal fun customLook(c: CustomKeys): KeyLook {
    val top = Color(c.top.toInt()); val bottom = Color(c.bottom.toInt())
    val key = Color(c.key.toInt()); val special = Color(c.special.toInt()); val action = Color(c.action.toInt())
    val brush = when (c.way) {
        GradientWay.DOWN -> Brush.verticalGradient(listOf(top, bottom))
        GradientWay.ACROSS -> Brush.horizontalGradient(listOf(top, bottom))
        GradientWay.DIAGONAL -> Brush.linearGradient(listOf(top, bottom), start = Offset.Zero, end = Offset.Infinite)
    }
    return KeyLook(
        bg = lerp(top, bottom, 0.5f), key = key, special = special, action = action, actionGradient = false,
        text = inkOn(key), specialText = inkOn(special), actionText = inkOn(action),
        light = lerp(top, bottom, 0.5f).luminance() > 0.45f, bgBrush = brush,
    )
}

/** The six styles, each in the colours of the theme chosen in WuOS. */
internal fun keyLook(style: KeyboardStyle, p: app.wuos.ui.Palette = Wu.palette, custom: CustomKeys = CustomKeys()): KeyLook {
    val light = p.light
    val matchedKey = lerp(p.surface, p.text, if (light) 0f else 0.07f)
    return when (style) {
        KeyboardStyle.CUSTOM -> customLook(custom)
        KeyboardStyle.MATCHED -> KeyLook(
            bg = lerp(p.bg, p.surface, 0.55f), key = matchedKey,
            special = lerp(p.surface, p.text, if (light) 0.1f else 0.02f), action = p.accent, actionGradient = false,
            text = p.text, specialText = p.text, actionText = p.onAccent, light = light,
        )
        KeyboardStyle.TINTED -> KeyLook(
            bg = lerp(lerp(p.bg, p.surface, 0.55f), p.accent, 0.08f), key = lerp(matchedKey, p.accent, if (light) 0.10f else 0.16f),
            special = lerp(p.surface, p.accent, if (light) 0.30f else 0.34f), action = p.accent, actionGradient = false,
            text = p.text, specialText = p.text, actionText = p.onAccent, light = light,
        )
        KeyboardStyle.GRADIENT -> KeyLook(
            bg = lerp(p.bg, p.surface, 0.55f), key = matchedKey,
            special = lerp(p.surface, p.accent2, if (light) 0.22f else 0.26f), action = p.accent, actionGradient = true,
            text = p.text, specialText = p.text, actionText = p.onAccent, light = light,
        )
        KeyboardStyle.NEON -> KeyLook(
            bg = Color(0xFF050507), key = Color(0xFF0D0D12), special = Color(0xFF0D0D12),
            action = p.accent.copy(alpha = 0.30f).compositeOver(Color(0xFF0D0D12)), actionGradient = false,
            text = lerp(p.accent, Color.White, 0.55f), specialText = p.accent2, actionText = lerp(p.accent, Color.White, 0.7f),
            light = false, glass = false, glow = p.accent,
        )
        KeyboardStyle.PASTEL -> {
            val ink = lerp(p.accent, Color.Black, 0.72f)
            KeyLook(
                bg = lerp(p.accent, Color.White, 0.88f), key = lerp(p.accent, Color.White, 0.80f),
                special = lerp(p.accent2, Color.White, 0.62f), action = lerp(p.accent, Color.White, 0.35f), actionGradient = false,
                text = ink, specialText = ink, actionText = ink, light = true,
            )
        }
        KeyboardStyle.PAWS -> KeyLook(
            bg = lerp(p.bg, p.surface, 0.55f), key = lerp(matchedKey, p.accent2, if (light) 0.08f else 0.10f),
            special = lerp(p.surface, p.accent2, if (light) 0.20f else 0.22f), action = p.accent, actionGradient = false,
            text = p.text, specialText = p.text, actionText = p.onAccent, light = light,
            pad = lerp(matchedKey, p.accent2, if (light) 0.45f else 0.40f),
        )
        KeyboardStyle.CONTRAST -> KeyLook(
            bg = Color.Black, key = Color(0xFF1C1C1C), special = Color(0xFF3A3A3A),
            action = app.wuos.ui.readableOn(p.accent, Color.Black, false), actionGradient = false,
            text = Color.White, specialText = Color.White, actionText = Color.Black,
            light = false, glass = false, bold = true,
        )
    }
}

/** Above the keys: the words proposed (the likeliest first, brighter), one touched is written instead of the one typed. */
@Composable
private fun ProposalBar(p: Proposal, typist: Typist) {
    val view = LocalView.current
    val typed = p.typed + p.after
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 4.dp).height(40.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        p.words.forEachIndexed { i, word ->
            Box(
                Modifier
                    .weight(1f, fill = p.words.size > 1)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Wu.teal.copy(alpha = if (i == 0) 0.2f else 0.08f))
                    .clickable(onClickLabel = "Écrire $word au lieu de $typed") {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        typist.accept(word)
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    word, color = if (i == 0) Wu.teal else Wu.text, fontFamily = Fonts.body,
                    fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal, fontSize = 17.sp,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** One copy offered on the 📋 bar: its first words (dots for a password). */
data class ClipItem(val id: Long, val preview: String)

/**
 * Above the keys, the last copies (3 at most, newest first and widest, the
 * older ones a little paler): touch one to paste it, its ✕ to take it off.
 * Like a blinker, each stays until it is pasted or taken off.
 */
@Composable
private fun ClipBar(clips: List<ClipItem>, typist: Typist) {
    val view = LocalView.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 4.dp).height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        clips.forEachIndexed { i, c ->
            Row(
                Modifier
                    .weight(if (i == 0) 1.5f else 1f)
                    .padding(start = if (i == 0) 0.dp else 6.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Wu.teal.copy(alpha = if (i == 0) 0.16f else 0.09f))
                    .clickable(onClickLabel = "Coller") { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); typist.paste(c.id) }
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    (if (i == 0) "📋 " else "") + c.preview, color = if (i == 0) Wu.teal else Wu.text2, fontFamily = Fonts.body,
                    fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal, fontSize = 14.sp,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.fillMaxHeight().width(30.dp).clickable(onClickLabel = "Retirer") { typist.dismissClip(c.id) },
                    contentAlignment = Alignment.Center,
                ) { Text("✕", color = Wu.text2, fontSize = 12.sp) }
            }
        }
    }
}
