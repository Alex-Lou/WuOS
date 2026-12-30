package app.wuos.keyboard

import app.wuos.ui.WuIconImage
import app.wuos.ui.WuIcons
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.sizeIn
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.TextMeasurer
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
    /**
     * The letter [old], written as its finger came down, becomes [new] (an accent chosen by
     * holding the key, the key the finger slid onto). Nothing happens if the text before the
     * cursor no longer ends with [old]. True when it was changed.
     */
    fun retype(old: String, new: String): Boolean = false
    fun delete()
    fun enter()
    /** Moves the cursor [steps] characters (negative: to the left). */
    fun moveCursor(steps: Int)
    /** The few characters before the cursor. */
    fun before(): CharSequence
    /** The letters of the word being typed, before the cursor ("" at a word's start). */
    fun wordSoFar(): String = ""
    /** How much a word goes on as [start] (0 to 20; -1: none does); null when the keyboard can't tell (no dictionary, other language). */
    fun likely(start: String): Int? = null
    /** How common [word] is as a finished word (0 to 20; -1: not one); null when the keyboard can't tell. */
    fun wordWeight(word: String): Int? = null
    /** As [likely], accents not needed (« ecri » goes on: écrire); null when the keyboard can't tell. */
    fun goesOn(start: String): Int? = null
    /** « + [word] » touched: one of the person's words from now on, never corrected. */
    fun keep(word: String) {}
    /** Writes [choice] (a kaomoji or a Cybwuji code of the bar) instead of what it answers to. */
    fun pickKaomoji(choice: String) {}
    /** Where this person really touches the letters (learned as they type); null: not learned here (a preview). */
    val touchModel: TouchModel? get() = null
    /**
     * The letter about to be [type]d was touched [dx], [dy] off its key's centre (key widths, heights): kept for
     * the word's correction ([TouchTrail]). Called just before that letter only, on the letters page.
     */
    fun aimed(dx: Float, dy: Float) {}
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
    /** WuOS's Personnaliser, on the keyboard (« Plus dans Personnaliser » of the settings held on the space bar). */
    fun openSettings()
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
 * [revert]: just after a change made by itself (an accent, an apostrophe put back), [typed] is what it wrote and
 * the first of [words] is the word as it was typed, shown first, in quotes: one tap puts it back and keeps it
 * (as ⌫ right after does).
 * [keep]: a word the keyboard does not know, « + word » first: one tap keeps it among the person's words
 * ([Typist.keep]); [kept]: just done, « ✓ word ». [words] may then be empty.
 */
class Proposal(
    val typed: String, val words: List<String>, val end: String?, val after: String = "", val touched: Boolean = false,
    val revert: Boolean = false, val keep: String? = null, val kept: Boolean = false,
)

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
    /** How much a touch's effect shows (Personnaliser). */
    var particles by mutableStateOf(Particles.LOW)
    var vibration by mutableStateOf(Vibration.SYSTEM)
    /** The colours: the theme's hue, the style's own, or « Les miennes » ([own]). */
    var colours by mutableStateOf(ColourMode.THEME)
    var own by mutableStateOf(OwnColours())
    /** The last copies (3 at most, newest first), offered to paste until pasted or ✕. */
    var clips by mutableStateOf<List<ClipItem>>(emptyList())
    /** A word shown a moment on the space bar (the new style's name). */
    var notice by mutableStateOf<String?>(null)
    /** The space bar held 3 s: the keyboard's settings, in place of the keys ([TunePanel]). */
    var tuning by mutableStateOf(false)
    /** The space bar filling while held, 0 to 1, before the settings open. */
    var holding by mutableFloatStateOf(0f)
    /** Holding the space bar opens the settings (not in the keys to try a look, [TryKeys]). */
    var canTune = true
    var enterIsAction by mutableStateOf(false)
    /** The corrector is on for this field. */
    var suggesting by mutableStateOf(false)
    /** « Taille des touches » (Réglages › Clavier): the keys' height as a share of the usual. */
    var keyScale by mutableFloatStateOf(1f)
    var proposal by mutableStateOf<Proposal?>(null)
    /** MemoChat's kaomoji for what was just typed (Réglages › Clavier › « Kaomoji »). */
    var kaomoji by mutableStateOf<Kaomoji.Offer?>(null)

    /** After each change of the text: a capital for a new sentence, unless the shift is locked. */
    fun refreshCaps(typist: Typist) {
        if (shift == Shift.LOCK) return
        shift = if (autoCap && page == Page.LETTERS && Keys.sentenceStarts(typist.before())) Shift.ONCE else Shift.OFF
    }
}

/** A row of keys (the band of the words proposed is always above them). */
private val ROW = Sizing.ROW.dp
/** The sizes in use (portrait's by default; landscape's inside KeyboardUi, from the window's current configuration). */
private val LocalDims = androidx.compose.runtime.compositionLocalOf { Sizing.PORTRAIT }
private val GAP_X = 4.dp
private val GAP_Y = 5.dp
/** Round keys (almost pebbles). */
private val RADIUS = 19.dp
/** How long a finger slid onto another letter stays there before that letter is the one meant. */
private const val SLIDE_MS = 60L

/**
 * How far the keys reach up into the band above them (the words proposed, the copies, the kaomoji):
 * a finger aiming at the top row and landing a little high types its letter, it never takes a word
 * or pastes a copy. That strip is the keys' own (nothing is drawn in it), the band a little shorter:
 * the keyboard keeps its height.
 */
private val REACH = Sizing.REACH.dp
/** The band above the keys in portrait (with [REACH], the 48 dp it always had); landscape shrinks it, see [Sizing]. */
private val BAND = Sizing.BAND.dp

/** A finger on the keyboard. */
private class Touch(var placed: Keys.Placed?, val x: Float, val y: Float) {
    /** The key it came down on (where it slid to is [placed]): only a touch that stayed there is learned (TouchModel). */
    val first = placed
    /**
     * What this finger wrote as it came down (a letter, in capitals with the shift): an accent chosen
     * by holding it, or the letter it slides onto, takes its place. "" while nothing was written.
     */
    var written = ""
    /** The shift was on as it came down: the accent, or the letter slid to, keeps those capitals. */
    var upper = false
    var long = false
    /** Where the finger last was (screen x): the accent under it is chosen when the bubble opens. */
    var lastPopX = x
    var cursor = false
    var steps = 0
    /** Where the cursor slide started (on the space bar): its steps counted from there. */
    var from = 0f
    /** When the finger first slid off its letter (0: not yet): the other key taken only if it stays there. */
    var slidAt = 0L
    var lastX = x
    var lastY = y
    var done = false
    var job: Job? = null
}

/**
 * The accents held up above a key, and the one chosen: the one under the finger (by its x on
 * the screen, as the cells are drawn), else the first accent, right above the key.
 */
private class Popup(val choices: List<String>, val left: Float, val top: Float, val cell: Float, val height: Float, x: Float) {
    var selected by mutableStateOf(Keys.popupIndexAt(x, left, cell, choices.size, false))
}

/** A drop where a finger touched: it spreads and fades (the "wet bubble"); [key] the key it fell on (the styles' own effects). */
private class Drop(val x: Float, val y: Float, val start: Long, val key: Keys.Placed? = null)

@Composable
fun KeyboardUi(typist: Typist, state: KeyboardState) {
    val look = keyLook(state.style, colours = state.colours, own = state.own)
    // The window's current size: turning the phone recomposes with the new one, nothing restarts.
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val rowCount = Keys.rows(state.page, state.layout, state.globe).size
    val proposal = state.proposal
    val clips = state.clips
    val showing = !state.tuning && !state.emojis && (proposal != null || state.kaomoji != null || clips.isNotEmpty())
    val dims = Sizing.of(cfg.screenWidthDp > cfg.screenHeightDp, cfg.screenHeightDp.toFloat(), rowCount, showing, state.keyScale)
    val band = dims.band.dp
    // The more air between the second row and the third (not on the pad of numbers alone).
    val split = if (rowCount == 4 && state.page != Page.PAD) dims.split.dp else 0.dp
    androidx.compose.runtime.CompositionLocalProvider(LocalDims provides dims) {
    Column(Modifier.fillMaxWidth().drawBehind { keyboardBackground(look) }.navigationBarsPadding().padding(horizontal = 3.dp).padding(top = (dims.pad * 0.6f).dp, bottom = (dims.pad * 0.4f).dp)) {
        when {
            // The settings take the band's and the keys' place, at their height: the app never jumps.
            state.tuning -> TunePanel(typist, state, look, Modifier.fillMaxWidth().height(band + dims.reach.dp + dims.row.dp * rowCount + split))
            state.emojis -> {}
            // « + word » alone leaves the band to the kaomoji of that word (« mdr »), when they are on.
            proposal != null && (proposal.words.isNotEmpty() || state.kaomoji == null) -> ProposalBar(proposal, typist)
            state.kaomoji != null -> KaomojiBar(state.kaomoji!!, typist)
            clips.isNotEmpty() -> ClipBar(clips, typist)
            // Nothing to show: the band stays (empty; none at all in landscape), so the keyboard never changes height while typing.
            else -> Box(Modifier.fillMaxWidth().height(band))
        }
        if (state.tuning) Unit else if (state.emojis) EmojiPanel(typist, state) else KeysArea(typist, state, reach = dims.reach.dp)
    }
    }
}

/**
 * The real keys, to try a look (Personnaliser, the settings held on the space bar) or a size (Réglages › Clavier,
 * [scale]: « Taille des touches »): what they type goes to [typist], never to an app.
 */
@Composable
internal fun TryKeys(typist: Typist, state: KeyboardState, only: List<List<Keys.Key>>? = null, scale: Float? = null) {
    if (scale == null) KeysArea(typist, state, only)
    else androidx.compose.runtime.CompositionLocalProvider(LocalDims provides Sizing.of(false, 0f, 4, true, scale)) { KeysArea(typist, state, only) }
}

@Composable
private fun KeysArea(typist: Typist, state: KeyboardState, only: List<List<Keys.Key>>? = null, reach: androidx.compose.ui.unit.Dp = 0.dp) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer(cacheSize = 96)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val rows = only ?: Keys.rows(state.page, state.layout, state.globe)
    val ROW = LocalDims.current.row.dp
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { ROW.toPx() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    // More air between the second row and the third (q above ⇧, k above n), and the third row's touch reaching up
    // over it (a thumb going for n, c, v lands a little high): letters, numbers and signs, not the pad of numbers alone.
    val split = if (rows.size == 4 && state.page != Page.PAD) LocalDims.current.split.dp else 0.dp
    val splitPx = with(density) { split.toPx() }
    val bottomReachPx = if (split > 0.dp) rowPx * Sizing.BOTTOM_REACH else 0f
    val placed = remember(rows, size, splitPx, bottomReachPx) {
        if (size.width == 0) emptyList() else Keys.place(rows, size.width.toFloat(), rowPx, splitPx, bottomReachPx)
    }
    // A letter's usual width, worked out once per layout (not at each touch).
    val unit = remember(placed) { Keys.unitOf(placed.filter { it.key.kind == Kind.CHAR }) }
    // The touch is read a little higher than the finger (lift, below): the same for what TouchModel learns.
    val liftPx = with(androidx.compose.ui.platform.LocalDensity.current) { 5.dp.toPx() }
    // The strip above the keys that is theirs too ([REACH]): a touch there is read as on the top row.
    val reachPx = with(density) { reach.toPx() }

    val touches = remember { mutableMapOf<PointerId, Touch>() }
    // The last finger down on a letter: when, where, which (a screen may see one finger as two).
    // Plain values, not Compose state: only the touch handling reads them, nothing is redrawn for them.
    val lastDown = remember { LastDown() }
    val pressed = remember { mutableStateListOf<Keys.Placed>() }
    val drops = remember { mutableStateListOf<Drop>() }
    // The style's particles (petals, arcs, sparks…), over the keys; [lookState] read by the touches and each frame.
    val sparks = remember { Sparks() }
    val lookState = rememberUpdatedState(keyLook(state.style, colours = state.colours, own = state.own))
    val context = LocalContext.current
    // Android's « animations off »: no particles at all.
    val motion = remember { if (android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) 0f else 1f }
    val u = density.density
    // What this phone can afford of the effects, learnt from the frames below (per process, never saved).
    val budget = remember { EffectBudget.of(context) }
    var popup by remember { mutableStateOf<Popup?>(null) }
    var now by remember { mutableLongStateOf(0L) }
    var lastShift by remember { mutableLongStateOf(0L) }

    // The drops' and particles' animation: a frame at a time while any is still moving (then nothing runs).
    LaunchedEffect(Unit) {
        snapshotFlow { drops.size }.collect {
            var last = 0L
            // The display's frame interval, read as each run starts (a 90/120 Hz screen may switch rates);
            // 60 Hz when the view has no display yet or the value is odd.
            val hz = try { view.display?.refreshRate ?: 60f } catch (_: Throwable) { 60f }
            val intervalMs = 1000f / (if (hz in 24f..480f) hz else 60f)
            // The slow drift after a burst only for the styles that have one (the others: nothing to move, no frame).
            while (drops.isNotEmpty() || sparks.alive || (lookState.value.drift != null && sparks.driftUntil > now)) withFrameMillis { t ->
                val frames = if (last == 0L) 1f else ((t - last) / 16.67f).coerceIn(0f, 3f)
                // How long this frame took, judged only while something animates (the first frame of a run
                // has nothing before it). A janky phone gets fewer, simpler particles; see EffectBudget.
                if (last != 0L) budget.onFrame((t - last).toFloat(), intervalMs)
                sparks.budget = budget.factor
                last = t
                now = t
                drops.removeAll { t - it.start > DROP_MS }
                sparks.shift = lookState.value.shift; sparks.only = lookState.value.particle; sparks.second = lookState.value.particle2; sparks.fade = lookState.value.particleFade
                sparks.step(frames, lookState.value.drift, size.width.toFloat(), size.height.toFloat(), state.particles.strength * motion, u, t)
            }
        }
    }

    fun tap() { Haptics.feel(view, state.vibration) }
    // Read when used (the touch handling outlives a recomposition; the keys read it as they are drawn).
    fun isUpper() = state.shift != KeyboardState.Shift.OFF && state.page == Page.LETTERS

    fun write(text: String) {
        typist.type(if (isUpper()) text.uppercase() else text)
        if (state.shift == KeyboardState.Shift.ONCE) state.shift = KeyboardState.Shift.OFF
        state.refreshCaps(typist)
    }

    /**
     * A finger slid onto another letter ([Touch.slidAt]) and stayed there long enough: that letter is
     * meant. The letter written as it came down becomes that one, only while the text still ends with
     * it; else (the text moved on) the letter stays as it was, and so does the key.
     */
    fun slideOn(t: Touch) {
        if (t.slidAt == 0L || System.currentTimeMillis() - t.slidAt < SLIDE_MS) return
        val hit = Keys.under(placed, t.lastX, t.lastY, liftPx)
        if (hit != null && hit.key.kind == Kind.CHAR && hit != t.placed) {
            val meant = Keys.cased(hit.key.text, t.upper)
            if (t.written.isNotEmpty() && !typist.retype(t.written, meant)) return
            t.written = meant
            pressed.remove(t.placed)
            t.placed = hit
            pressed += hit
            t.job?.cancel()
        }
    }

    /**
     * The finger lifted, or another came down while it was still there ([rolled]: typing fast). The
     * letters were written as they came down: here only what is left (the accent chosen, the letter
     * slid to), and the keys written on lifting (space, Entrée, the pages, 🌐).
     */
    fun release(t: Touch, rolled: Boolean = false) {
        // Still on the letter slid to (no move since): it is the one meant.
        if (!t.done && !t.long && t.placed?.key?.kind == Kind.CHAR) slideOn(t)
        t.job?.cancel()
        if (t.placed?.key?.kind == Kind.SPACE) state.holding = 0f
        pressed.remove(t.placed)
        if (t.done) return
        t.done = true
        val key = t.placed?.key ?: return
        // Where the finger landed on a letter (kept for TouchModel until the next key confirms it); any other key
        // confirms the last one. Not a letter slid to, nor one held for its accents: the finger was not aiming there.
        val habit = typist.touchModel
        val k = t.placed
        if (habit != null && k != null) {
            if (key.kind == Kind.CHAR && state.page == Page.LETTERS && !t.long && k == t.first && key.text.length == 1) {
                habit.touched(key.text[0], (t.x - k.centerX) / unit, (t.y - liftPx - k.centerY) / k.height, left = t.x < size.width / 2f)
            } else habit.settle()
        }
        when (key.kind) {
            Kind.CHAR -> {
                val p = popup
                if (t.long && p != null) {
                    // The accent chosen takes the place of the letter written as the finger came down
                    // (the key's own, first, changes nothing).
                    val chosen = p.choices.getOrNull(p.selected)
                    if (chosen != null && t.written.isNotEmpty() && typist.retype(t.written, chosen)) t.written = chosen
                    popup = null
                }
                // Never a touch that wrote nothing (it cannot happen now: a safety net, never a lost letter).
                if (t.written.isEmpty()) write(key.text)
            }
            // Held past half a second (the bar filling): no space, the finger changed its mind. Unless another
            // key came down meanwhile: typing on, the thumb was only slow to lift (a space, never lost).
            Kind.SPACE -> if (!t.cursor && (!t.long || rolled)) {
                // Always a space: two spaces never become a full stop (it came by itself when typing fast).
                typist.type(" ")
                // As on an iPhone: a space after numbers or symbols goes back to the letters (the pad stays: no letters there).
                if (state.page != Page.LETTERS && state.page != Page.PAD) state.page = Page.LETTERS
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

    val look = lookState.value

    /** One key, as it is drawn: [isPressed] while a finger is on it. */
    fun DrawScope.drawKey(k: Keys.Placed, isPressed: Boolean) {
        val gx = (GAP_X - look.grow.dp).toPx()
        val gy = (GAP_Y - look.grow.dp).toPx()
        val r = CornerRadius((look.corner?.dp ?: RADIUS).toPx())
        val key = k.key
        val action = key.kind == Kind.ENTER && state.enterIsAction
        // Lit: in the action colour (Entrée when it sends, or always in the styles that light it).
        val lit = action || (key.kind == Kind.ENTER && look.enterLit)
        val shiftOn = key.kind == Kind.SHIFT && state.shift != KeyboardState.Shift.OFF
        var fill = when {
            lit -> look.action
            // Locked: in the first colour of « Les miennes », else the theme's.
            shiftOn && state.shift == KeyboardState.Shift.LOCK -> look.accents?.get(0) ?: Wu.teal
            shiftOn -> look.text
            key.kind == Kind.CHAR || key.kind == Kind.SPACE -> look.key
            else -> look.special
        }
        if (isPressed) fill = lerp(fill, Wu.text, 0.16f)
        // Pressed: the glass sinks a little.
        val sink = if (isPressed) 1.dp.toPx() else 0f
        val tl = Offset(k.left + gx + sink, k.drawTop + gy + sink)
        val sz = Size(k.width - 2 * gx - 2 * sink, k.height - 2 * gy - 2 * sink)
        // Patounes: the letter keys are round bubbles with a paw in them.
        val paw = look.pad != null && key.kind == Kind.CHAR
        val kr = if (paw) CornerRadius(minOf(sz.width, sz.height) * 0.42f) else r
        glassKey(tl, sz, kr, fill, glossy = lit || (shiftOn && state.shift == KeyboardState.Shift.LOCK), pressed = isPressed, look = look)
        if (paw) pawPrint(tl, sz, if (isPressed) look.accents?.get(0) ?: Wu.teal else look.pad!!)
        if (action && look.actionGradient && !isPressed) {
            drawRoundRect(Brush.horizontalGradient(listOf(Wu.teal, Wu.cyan), tl.x, tl.x + sz.width), tl, sz, r)
        }
        // Néon, Cyber: a lit outline (the letters' colour, the other keys', Entrée's), with or without its halo.
        val edge = when {
            lit -> look.glowLit
            key.kind == Kind.CHAR || key.kind == Kind.SPACE -> look.glow
            else -> look.glow2 ?: look.glow
        }
        edge?.let { g ->
            val px = 1.dp.toPx()
            // The halo inside the key, never in the gap: each key keeps its air around it.
            if (look.halo) drawPath(keyPath(tl + Offset(2 * px, 2 * px), Size(sz.width - 4 * px, sz.height - 4 * px), kr, look.cut), g.copy(alpha = 0.18f), style = Stroke(3 * px))
            drawPath(keyPath(tl, sz, kr, look.cut), g.copy(alpha = if (lit) 1f else g.alpha * 0.75f), style = Stroke(if (look.halo) 1.3f * px else px))
        }
        // The space bar held: it fills from the left, in the action colour, until the settings open.
        if (key.kind == Kind.SPACE && state.holding > 0f) clipPath(keyPath(tl, sz, kr, look.cut)) {
            drawRect(Brush.horizontalGradient(listOf(look.action.copy(alpha = 0f), look.action.copy(alpha = 0.6f)), tl.x, tl.x + sz.width * state.holding),
                tl, Size(sz.width * state.holding, sz.height))
        }
        // Touched: a ring round the key (the style's colour, else the theme's), so the finger sees which one it is on.
        if (isPressed) drawPath(keyPath(tl, sz, kr, look.cut), look.ring ?: Wu.teal, style = Stroke(2.dp.toPx()))

        val color = when {
            lit -> look.actionText
            shiftOn && state.shift == KeyboardState.Shift.LOCK -> look.accents?.get(0)?.let { inkOn(it) } ?: Wu.onTeal
            shiftOn -> look.key
            key.kind == Kind.SPACE -> look.text.copy(alpha = 0.7f)
            key.kind == Kind.CHAR -> look.text
            else -> look.specialText
        }
        val label = when {
            key.kind == Kind.ENTER -> state.enterLabel
            key.kind == Kind.SPACE && state.notice != null -> state.notice!!
            key.kind == Kind.CHAR && isUpper() -> key.label.uppercase()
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
        // Néon: the letters glow like their tube.
        val shine = if (look.inkGlow && !lit) edge?.let { Shadow(it, Offset.Zero, 7.dp.toPx()) } else null
        var text = measurer.measure(label, TextStyle(color = color, fontFamily = Fonts.body, fontWeight = weight, fontSize = fontSize, shadow = shine))
        // Too wide for its key (a W, "Envoyer"): a little smaller, just enough.
        val room = sz.width - 6.dp.toPx() - if (key.kind == Kind.SPACE && look.howl) 22.dp.toPx() else 0f
        if (text.size.width > room) {
            text = measurer.measure(label, TextStyle(color = color, fontFamily = Fonts.body, fontWeight = weight, fontSize = fontSize * (room / text.size.width), shadow = shine))
        }
        // The ↵ is drawn, not written: the font's own arrow is tiny.
        if (label == "↵") {
            enterArrow(Offset(tl.x + sz.width / 2, tl.y + sz.height / 2), 22.dp.toPx(), color, 2.4.dp.toPx())
        } else if (key.kind == Kind.EMOJI) {
            val c = Offset(tl.x + sz.width / 2, tl.y + sz.height / 2)
            when (look.face) {
                Face.CAT -> catFace(c, 24.dp.toPx(), color, 1.9.dp.toPx())
                // Néon: a tube in the style's colour (turned to the theme's), or the particles' own colour.
                Face.STITCHED -> stitchedWolf(c, 24.dp.toPx(), look.particle ?: look.ring ?: Wu.teal, look.light, 1.7.dp.toPx())
                else -> themeFace(look.face, c, 24.dp.toPx(), color, look.ring ?: Wu.teal, 1.7.dp.toPx())
            }
        } else if (key.kind == Kind.SPACE && look.howl) {
            // Loup: a small wolf howling beside « espace ».
            val wh = 16.dp.toPx()
            val ww = wh * 34f / 40f
            val gap = 6.dp.toPx()
            val left = tl.x + (sz.width - (ww + gap + text.size.width)) / 2
            howl(Offset(left, tl.y + (sz.height - wh) / 2), wh, color.copy(alpha = 0.8f))
            drawText(text, topLeft = Offset(left + ww + gap, tl.y + (sz.height - text.size.height) / 2))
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

    // The touches, over the keys and the strip above them ([reach]). Each finger is followed on its own:
    // any number at once, several in one batch of events, each written in the order it came down.
    Box(
        Modifier
            .fillMaxWidth()
            .height(ROW * rows.size + split + reach)
            .pointerInput(placed, reachPx) {
                val lift = 5.dp.toPx()
                // A thumb drifting on the space bar while typing fast is still a space: the cursor only past most of a key.
                val slide = maxOf(14.dp.toPx(), (placed.firstOrNull { it.key.kind == Kind.CHAR }?.width ?: 0f) * 0.8f)
                val step = 11.dp.toPx()
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        for (c in event.changes) {
                            // Where the keys are: the strip above them reads as the top row (Keys.under keeps it there).
                            val pos = Offset(c.position.x, c.position.y - reachPx)
                            when {
                                c.changedToDownIgnoreConsumed() -> {
                                    val at = System.currentTimeMillis()
                                    val keyW = placed.firstOrNull { it.key.kind == Kind.CHAR }?.width ?: 0f
                                    // The same finger seen twice by the screen: only while the first is still down on its letter,
                                    // almost at once, almost on the same spot. A real double letter (« ll », « ss ») comes after the
                                    // first finger lifted, or from another thumb farther away: always written.
                                    val first = lastDown.id?.let { touches[it] }
                                    val twin = Keys.twin(at - lastDown.at, Math.hypot((pos.x - lastDown.x).toDouble(), (pos.y - lastDown.y).toDouble()), keyW,
                                        firstStillDown = first != null && first.first?.key?.kind == Kind.CHAR)
                                    if (twin) { touches[c.id] = Touch(null, pos.x, pos.y).also { it.done = true }; c.consume(); continue }
                                    tap()
                                    // ⌫ still held while typing on: it stops repeating (it would eat the letters just typed).
                                    touches.values.forEach { if (it.placed?.key?.kind == Kind.DELETE) it.job?.cancel() }
                                    // Typing fast: the keys still held are finished now, before this one, in the order they went down
                                    // (« bonjour moi », never « bonjourm oi »): the space and Entrée are written, a letter keeps what it
                                    // wrote (or the accent already chosen). Not a space sliding the cursor.
                                    touches.values.filter { t ->
                                        val kind = t.placed?.key?.kind
                                        !t.done && when (kind) {
                                            Kind.CHAR -> true
                                            Kind.SPACE -> !t.cursor
                                            Kind.ENTER -> !t.long
                                            else -> false
                                        }
                                    }.forEach { release(it, rolled = true) }
                                    // The letter meant, on the letters: where this person really touches each one (TouchModel),
                                    // and near a border the one that goes on with a word (or starts one).
                                    // Low on a letter just above the space bar, right after a finished word that letter cannot go on
                                    // (« vite » + n): the thumb was aiming at the space bar (Keys.spaceRather). Letters page only, and
                                    // only with the corrector on for this field (wordSoFar is "" otherwise: passwords, addresses…).
                                    var spaceInstead: Keys.Placed? = null
                                    val hit = if (state.page != Page.LETTERS) Keys.under(placed, pos.x, pos.y, lift) else {
                                        val so = typist.wordSoFar()
                                        val habit = typist.touchModel
                                        // Each thumb has its own habit: the left half of the keyboard, the right.
                                        val left = pos.x < size.width / 2f
                                        val offset = { ch: Char -> habit?.offset(ch, left) ?: Keys.NO_OFFSET }
                                        spaceInstead = if (only == null) Keys.spaceInstead(placed, pos.x, pos.y, lift, so,
                                            complete = { typist.wordWeight(it) }, goesOn = { typist.goesOn(it) }, offset = offset) else null
                                        // No word pull at a word's start, nor where the corrector is off (passwords, addresses, numbers:
                                        // wordSoFar is "" there): only the key drawn, moved by her habit.
                                        spaceInstead ?: Keys.aim(placed, pos.x, pos.y, lift, likely = { ch -> if (so.isEmpty()) null else typist.likely(so + ch.lowercaseChar()) },
                                            offset = offset, spread = { ch -> habit?.spread(ch, left) })
                                    }
                                    val t = Touch(hit, pos.x, pos.y)
                                    touches[c.id] = t
                                    // That space is written now, as the finger comes down, exactly as a tap on the space bar writes it
                                    // (the word's correction at its end, the capitals after it), so the order of the text is always
                                    // the order of the fingers, as for the letters. The touch is finished at once: it never slides the
                                    // cursor nor opens the settings as a finger held on the space bar would, nor offers accents; and
                                    // where it landed is not learned for that letter (it was not aimed at it). Two such spaces in a
                                    // row stay two spaces, as on the space bar (no full stop by itself).
                                    if (spaceInstead != null) {
                                        typist.touchModel?.settle() // the letter before is confirmed, as any other key does
                                        typist.type(" ")
                                        state.refreshCaps(typist)
                                        t.done = true
                                    }
                                    if (hit?.key?.kind == Kind.CHAR) { lastDown.at = at; lastDown.x = pos.x; lastDown.y = pos.y; lastDown.id = c.id }
                                    // A letter is written as its finger comes down (the feel of an instant keyboard): the accent held
                                    // for, or the letter slid to, takes its place afterwards. The shift is read before it goes off.
                                    var choices = emptyList<String>()
                                    if (hit != null && Keys.writesAtDown(hit.key.kind, hit.key.text)) {
                                        t.upper = isUpper()
                                        choices = Keys.accentsOf(hit.key.text, t.upper, state.layout)
                                        t.written = Keys.cased(hit.key.text, t.upper)
                                        // Where on its key the finger landed, for the word's correction at its end (two plain sums).
                                        if (state.page == Page.LETTERS && hit.key.text.length == 1 && unit > 0f && hit.height > 0f) {
                                            typist.aimed((pos.x - hit.centerX) / unit, (pos.y - lift - hit.centerY) / hit.height)
                                        }
                                        write(hit.key.text)
                                    }
                                    if (hit != null) pressed += hit
                                    drops += Drop(pos.x, pos.y, System.nanoTime() / 1_000_000, hit)
                                    if (hit != null) {
                                        val lk = lookState.value
                                        val inset = (GAP_X - lk.grow.dp).toPx()
                                        val near = if (lk.fx == Fx.BOLT) Sparks.neighbours(placed.filter { it.key.kind == Kind.CHAR }.map { Offset(it.centerX, it.centerY) }, hit.centerX, hit.centerY, hit.width) else emptyList()
                                        sparks.shift = lk.shift; sparks.only = lk.particle; sparks.second = lk.particle2; sparks.fade = lk.particleFade
                                        sparks.budget = budget.factor
                                        sparks.burst(lk.fx, lk.spark ?: lk.ring ?: Wu.teal, hit.centerX, hit.centerY, hit.width - 2 * inset, hit.height - 2 * inset,
                                            size.width.toFloat(), near, state.particles.strength * motion, u, System.nanoTime() / 1_000_000)
                                    }
                                    when (hit?.key?.kind) {
                                        Kind.DELETE -> {
                                            typist.touchModel?.erased() // the letter just written was a slip: its touch is not learned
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
                                        // Space held 3 s without sliding: the keyboard's settings. The bar fills from half a second;
                                        // sliding before is the cursor, as always.
                                        Kind.SPACE -> if (state.canTune && !t.done) t.job = scope.launch {
                                            delay(500)
                                            t.long = true
                                            val start = withFrameMillis { it }
                                            while (state.holding < 1f) state.holding = withFrameMillis { (it - start) / 2500f }.coerceAtMost(1f)
                                            state.holding = 0f
                                            t.done = true
                                            pressed.remove(t.placed)
                                            Haptics.feel(view, state.vibration, Haptics.Kind.LONG)
                                            state.tuning = true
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
                                            if (choices.size > 1) t.job = scope.launch {
                                                delay(450)
                                                val k = t.placed ?: return@launch
                                                if (t.done) return@launch
                                                t.long = true
                                                tap()
                                                val cell = maxOf(k.width, 38.dp.toPx())
                                                val width = cell * choices.size
                                                // The first accent right above the key, the key's own just left of it.
                                                val left = Keys.popupLeft(k.centerX, cell, choices.size, size.width.toFloat())
                                                val h = k.height * 0.95f
                                                popup = Popup(choices, left, maxOf(0f, k.drawTop - h), cell, h, t.lastPopX)
                                            }
                                        }
                                        else -> {}
                                    }
                                }
                                c.changedToUpIgnoreConsumed() -> touches.remove(c.id)?.let { release(it) }
                                c.positionChanged() -> touches[c.id]?.let { t ->
                                    val kind = t.placed?.key?.kind
                                    t.lastPopX = pos.x
                                    val p = popup
                                    when {
                                        t.long && p != null && !t.done -> {
                                            p.selected = Keys.popupIndexAt(pos.x, p.left, p.cell, p.choices.size, true)
                                        }
                                        t.done -> {} // already finished (the next key came down): its moves no longer count
                                        kind == Kind.SPACE -> {
                                            val dx = pos.x - t.x
                                            if (!t.cursor && Math.abs(dx) > slide) { t.cursor = true; t.from = pos.x; t.job?.cancel(); state.holding = 0f }
                                            if (t.cursor) {
                                                val steps = ((pos.x - t.from) / step).toInt()
                                                if (steps != t.steps) {
                                                    typist.moveCursor(steps - t.steps)
                                                    t.steps = steps
                                                    Haptics.feel(view, state.vibration, Haptics.Kind.TICK)
                                                }
                                            }
                                        }
                                        // Sliding to the next key before lifting: that key is meant (a finger rolling as it lands is not a slide),
                                        // once it has stayed there a moment (a thumb dragging as it lifts keeps its letter).
                                        kind == Kind.CHAR && !t.long -> if (Keys.slidOff(pos.x - t.x, pos.y - t.y, t.placed?.width ?: 0f)) {
                                            if (t.slidAt == 0L) t.slidAt = System.currentTimeMillis()
                                            t.lastX = pos.x; t.lastY = pos.y
                                            slideOn(t)
                                        } else t.slidAt = 0L
                                    }
                                }
                            }
                            c.consume()
                        }
                    }
                }
            },
    ) {
        Box(Modifier.padding(top = reach).fillMaxWidth().height(ROW * rows.size + split).onSizeChanged { size = it }) {
            // Each key in a layer of its own, redrawn only when it changes itself (pressed, lifted, its label):
            // a touch redraws one key, not the whole keyboard. Nothing here is redrawn by the drops and particles.
            for (k in placed) androidx.compose.runtime.key(k) {
                val down by remember(k) { derivedStateOf { k in pressed } }
                Canvas(Modifier.matchParentSize().graphicsLayer()) { drawKey(k, down) }
            }
            // The drops and particles, in their own layer too: their frames redraw only them.
            Canvas(Modifier.matchParentSize().graphicsLayer()) {
            val gx = (GAP_X - look.grow.dp).toPx()
            val gy = (GAP_Y - look.grow.dp).toPx()
            val r = CornerRadius(RADIUS.toPx())
            val upper = isUpper()
            // « Aucune »: no effect at all; the others paler as they go down (« Forte »: as drawn).
            val q = state.particles.strength
            val strength = 0.55f + 0.45f * q
            if (now < 0L) return@Canvas // read each frame: the particles move even when no drop is left
            if (q > 0f) for (d in drops) {
                val k = d.key
                if (look.tap == Tap.DROP || k == null) drawDrop(d, now, strength)
                else tapEffect(look, d, now, Offset(k.left + gx, k.drawTop + gy), Size(k.width - 2 * gx, k.height - 2 * gy),
                    CornerRadius((look.corner?.dp ?: RADIUS).toPx()), if (upper) k.key.label.uppercase() else k.key.label, measurer, strength)
            }

            sparks.draw(this, measurer, u)

            // The key under each finger, big, above it (letters and signs only).
            if (popup == null) for (k in pressed) if (k.key.kind == Kind.CHAR) {
                val label = if (upper) k.key.text.uppercase() else k.key.text
                val w = maxOf(k.width * 1.35f, 46.dp.toPx())
                val h = k.height * 1.05f
                val left = (k.centerX - w / 2).coerceIn(0f, size.width - w)
                val top = maxOf(0f, k.drawTop - h + gy)
                bubble(left, top, w, h)
                val text = measurer.measure(label, TextStyle(color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 30.sp))
                drawText(text, topLeft = Offset(left + (w - text.size.width) / 2, top + (h - text.size.height) / 2))
            }

            popup?.let { p ->
                bubble(p.left, p.top, p.cell * p.choices.size, p.height)
                p.choices.forEachIndexed { i, ch ->
                    val x = p.left + i * p.cell
                    // The accent chosen: in the first colour of « Les miennes », else the theme's.
                    val mine = look.accents?.get(0)
                    if (i == p.selected) drawRoundRect(mine ?: Wu.teal, Offset(x + gx, p.top + gy), Size(p.cell - 2 * gx, p.height - 2 * gy), r)
                    val text = measurer.measure(ch, TextStyle(color = if (i == p.selected) mine?.let { inkOn(it) } ?: Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Medium, fontSize = 22.sp))
                    drawText(text, topLeft = Offset(x + (p.cell - text.size.width) / 2, p.top + (p.height - text.size.height) / 2))
                }
            }
            }
        }
    }
}

/** The last finger down on a letter (to tell one finger seen twice from two letters). */
private class LastDown {
    var at = 0L
    var x = 0f
    var y = 0f
    var id: PointerId? = null
}

private const val DROP_MS = 460L

/**
 * A drop of water where the finger landed: a clear circle with a bright
 * rim that spreads, a small shine at its top left, then nothing.
 */
private fun DrawScope.drawDrop(d: Drop, now: Long, strength: Float = 1f) {
    val p = ((now - d.start).coerceAtLeast(0L) / DROP_MS.toFloat()).coerceIn(0f, 1f)
    val ease = 1f - (1f - p) * (1f - p) * (1f - p)
    val radius = 8.dp.toPx() + 26.dp.toPx() * ease
    val fade = (1f - p) * strength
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
        val shape = keyPath(tl, sz, r, look.cut)
        drawPath(shape, fill)
        if (pressed) drawPath(shape, Color.White.copy(alpha = 0.12f))
        return
    }
    val px = 1.dp.toPx()
    // Shadow: two soft layers (a blur would cost each frame).
    val shadow = if (glossy) fill.copy(alpha = if (light) 0.28f else 0.4f) else Color.Black.copy(alpha = if (light) 0.10f else 0.28f)
    // See-through keys (Verre): no shadow, it would show through them.
    if (!pressed && look?.scene != Scene.GLASS) {
        drawRoundRect(shadow.copy(alpha = shadow.alpha * 0.45f), tl + Offset(0f, 3.5f * px), sz, r)
        drawRoundRect(shadow, tl + Offset(0f, 1.5f * px), sz, r)
    }
    // Verre: every reflection kept low and diffuse (the other styles keep their shine).
    val soft = look?.scene == Scene.GLASS
    // Body: glossy keys go from a lighter top to a deeper foot.
    if (glossy) {
        drawRoundRect(Brush.verticalGradient(listOf(lerp(fill, Color.White, if (soft) 0.12f else 0.28f), fill, lerp(fill, Color.Black, if (soft) 0.12f else 0.22f)), tl.y, tl.y + sz.height), tl, sz, r)
    } else {
        drawRoundRect(fill, tl, sz, r)
    }
    // The glass sheen (bright at the top, faint in the middle, a little again at the foot); in Verre, soft, never a hard band.
    val sheen = if (soft) (if (light) 0.22f else 0.07f) else if (light) 0.55f else 0.20f
    drawRoundRect(
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = sheen),
            (if (soft) 0.6f else 0.55f) to Color.White.copy(alpha = sheen * if (soft) 0.15f else 0.2f),
            1f to Color.White.copy(alpha = sheen * if (soft) 0.25f else 0.55f),
            startY = tl.y, endY = tl.y + sz.height,
        ),
        tl, sz, r,
    )
    // Depth at the foot.
    drawRoundRect(
        Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = if (light) 0.07f else 0.22f), startY = tl.y, endY = tl.y + sz.height),
        tl, sz, r,
    )
    // The fine edge, brighter at the top (in Verre, faint: no bright rim on every key).
    drawRoundRect(
        Brush.verticalGradient(
            if (soft) listOf(Color.White.copy(alpha = if (light) 0.45f else 0.13f), Color.White.copy(alpha = if (light) 0.10f else 0.03f))
            else listOf(Color.White.copy(alpha = if (light) 0.9f else 0.42f), Color.White.copy(alpha = if (light) 0.25f else 0.10f)),
            tl.y, tl.y + sz.height,
        ),
        tl + Offset(px / 2, px / 2), Size(sz.width - px, sz.height - px), r, style = Stroke(px),
    )
    if (light) drawRoundRect(Color.Black.copy(alpha = 0.07f), tl, sz, r, style = Stroke(px * 0.8f))
    // The shine across the top (in Verre, wide and faint: it melts into the key).
    val sw = sz.width * if (soft) 0.8f else 0.6f
    val sh = sz.height * if (soft) 0.4f else 0.28f
    val so = Offset(tl.x + (sz.width - sw) / 2, tl.y + sz.height * if (soft) 0.04f else 0.06f)
    val shine = if (soft) (if (glossy) 0.16f else if (light) 0.18f else 0.05f) else if (glossy) 0.38f else if (light) 0.5f else 0.15f
    drawOval(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = shine), Color.Transparent), so.y, so.y + sh),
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
    // The family in view: in the colours of « Les miennes », else the theme's.
    val mine = keyLook(state.style, colours = state.colours, own = state.own).accents
    val lit = mine?.get(0) ?: Wu.teal
    val halo = mine?.get(1) ?: Wu.cyan
    val dims = LocalDims.current
    val ROW = dims.row.dp
    val flat = dims.flat
    val tabs = if (flat) 30.dp else 40.dp
    Column {
        Row(Modifier.fillMaxWidth().height(tabs).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            families.forEachIndexed { i, (name, _) ->
                val on = i == inView
                Box(
                    Modifier.weight(1f).fillMaxHeight().padding(2.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (on) lit.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable(onClickLabel = name) {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            scope.launch { grid.scrollToItem(starts[i]) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    familyIcons[name]?.let { WuIconImage(it, 21.dp, if (on) lit else Wu.text2, if (on) halo.copy(alpha = 0.22f) else Color.Transparent) }
                }
            }
        }
        // Bigger than the letters' rows: 7 by line, large, and a taller panel to look through.
        // Landscape: more, smaller cells and a grid sized so the whole panel is as tall as the keys would be.
        LazyVerticalGrid(GridCells.Fixed(if (flat) 14 else 7), Modifier.fillMaxWidth().height(if (flat) (dims.row * 4 + dims.reach).dp - tabs - ROW else ROW * 4.2f - 40.dp), state = grid) {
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
    val ROW = LocalDims.current.row.dp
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

/**
 * Néon's emoji key: the Loup style's wolf head bent in a neon tube, its eyes
 * crossed and its muzzle stitched (as on the mockup). The tube glows in
 * [tube]: two wide faint strokes under a pale core of the same colour.
 */
private fun DrawScope.stitchedWolf(center: Offset, w: Float, tube: Color, light: Boolean, stroke: Float) {
    val k = w / 24f
    fun o(x: Float, y: Float) = Offset(center.x + (x - 12f) * k, center.y + (y - 12f) * k)
    val face = Path().apply {
        fun m(x: Float, y: Float) = o(x, y).let { moveTo(it.x, it.y) }
        fun l(x: Float, y: Float) = o(x, y).let { lineTo(it.x, it.y) }
        fun q(cx: Float, cy: Float, x: Float, y: Float) { val c = o(cx, cy); val e = o(x, y); quadraticTo(c.x, c.y, e.x, e.y) }
        // The head (the Loup style's).
        m(5f, 3.5f); l(9f, 8.2f); q(12f, 7.2f, 15f, 8.2f); l(19f, 3.5f); q(20.2f, 8f, 19.6f, 11f)
        l(21.2f, 13.8f); l(16.4f, 15.6f); l(13.3f, 20.3f); q(12f, 21.2f, 10.7f, 20.3f)
        l(7.6f, 15.6f); l(2.8f, 13.8f); l(4.4f, 11f); q(3.8f, 8f, 5f, 3.5f); close()
        // The eyes, crossed.
        m(7.6f, 10.2f); l(9.8f, 12.4f); m(9.8f, 10.2f); l(7.6f, 12.4f)
        m(14.2f, 10.2f); l(16.4f, 12.4f); m(16.4f, 10.2f); l(14.2f, 12.4f)
        // The muzzle, stitched.
        m(9.6f, 16.4f); l(14.4f, 16.4f)
        for (x in listOf(10.4f, 12f, 13.6f)) { m(x, 15.4f); l(x, 17.4f) }
    }
    fun tubeOf(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(face, tube.copy(alpha = 0.16f), style = tubeOf(stroke * 3.4f))
    drawPath(face, tube.copy(alpha = 0.32f), style = tubeOf(stroke * 2f))
    // On light keys a pale core would vanish: the tube's own colour then.
    drawPath(face, if (light) tube else lerp(tube, Color.White, 0.55f), style = tubeOf(stroke))
}

/**
 * The emoji key of the other styles, drawn on a 24 grid (as in the mockup):
 * a little wolf (Loup), a visored helmet (Cyber), a crystal (Verre), a
 * lightning bolt (Carbone). [accent] fills the visor.
 */
private fun DrawScope.themeFace(face: Face, center: Offset, w: Float, color: Color, accent: Color, stroke: Float) {
    val k = w / 24f
    fun o(x: Float, y: Float) = Offset(center.x + (x - 12f) * k, center.y + (y - 12f) * k)
    val line = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun path(vararg pts: Float, closed: Boolean = false) = Path().apply {
        moveTo(o(pts[0], pts[1]).x, o(pts[0], pts[1]).y)
        var i = 2
        while (i < pts.size) { val p = o(pts[i], pts[i + 1]); lineTo(p.x, p.y); i += 2 }
        if (closed) close()
    }
    when (face) {
        Face.WOLF -> {
            val head = Path().apply {
                val a = o(5f, 3.5f); moveTo(a.x, a.y)
                o(9f, 8.2f).let { lineTo(it.x, it.y) }
                val q1 = o(12f, 7.2f); val e1 = o(15f, 8.2f); quadraticTo(q1.x, q1.y, e1.x, e1.y)
                o(19f, 3.5f).let { lineTo(it.x, it.y) }
                val q2 = o(20.2f, 8f); val e2 = o(19.6f, 11f); quadraticTo(q2.x, q2.y, e2.x, e2.y)
                for ((x, y) in listOf(21.2f to 13.8f, 16.4f to 15.6f, 13.3f to 20.3f)) o(x, y).let { lineTo(it.x, it.y) }
                val q3 = o(12f, 21.2f); val e3 = o(10.7f, 20.3f); quadraticTo(q3.x, q3.y, e3.x, e3.y)
                for ((x, y) in listOf(7.6f to 15.6f, 2.8f to 13.8f, 4.4f to 11f)) o(x, y).let { lineTo(it.x, it.y) }
                val q4 = o(3.8f, 8f); quadraticTo(q4.x, q4.y, a.x, a.y)
                close()
            }
            drawPath(head, color, style = line)
            for (p in listOf(path(6.3f, 6.2f, 7.7f, 8.6f), path(17.7f, 6.2f, 16.3f, 8.6f), path(8.2f, 11.4f, 10.3f, 12.3f), path(15.8f, 11.4f, 13.7f, 12.3f)))
                drawPath(p, color, style = line)
            drawPath(path(11f, 17.4f, 13f, 17.4f, 12f, 18.6f, closed = true), color)
        }
        Face.VISOR -> {
            drawPath(path(12f, 4f, 12f, 1.8f), color, style = line)
            drawPath(path(6.5f, 4f, 17.5f, 4f, 20.5f, 7f, 20.5f, 16.5f, 17.5f, 19.5f, 6.5f, 19.5f, 3.5f, 16.5f, 3.5f, 7f, closed = true), color, style = line)
            drawRoundRect(accent, o(5.5f, 8.6f), Size(13f * k, 3.8f * k), CornerRadius(0.6f * k))
            drawPath(path(9.5f, 16f, 14.5f, 16f), color, style = line)
        }
        Face.GEM -> {
            drawPath(path(7f, 4f, 17f, 4f, 21f, 9f, 12f, 20f, 3f, 9f, closed = true), color, style = line)
            drawPath(path(3f, 9f, 21f, 9f), color, style = line)
            drawPath(path(9.5f, 4f, 8f, 9f, 12f, 20f, 16f, 9f, 14.5f, 4f), color, style = line)
        }
        Face.BOLT -> {
            drawCircle(color, 9f * k, center, style = line)
            drawPath(path(13.2f, 5.5f, 8.2f, 12.6f, 11.8f, 12.6f, 10.8f, 18.5f, 15.8f, 11.3f, 12.2f, 11.3f, closed = true), color)
        }
        // Pétale: a cherry blossom, five petals round a full heart.
        Face.FLOWER -> {
            for (i in 0 until 5) rotate(i * 72f, center) {
                drawOval(color, o(10.2f, 2.8f), Size(3.6f * k, 7.4f * k), style = line)
            }
            drawCircle(color, 1.7f * k, center)
        }
        // Nacre: a scallop shell, its ribs from the hinge.
        Face.SHELL -> {
            val shell = Path().apply {
                val h = o(12f, 20.5f); moveTo(h.x, h.y)
                o(3.6f, 9.4f).let { lineTo(it.x, it.y) }
                val q1 = o(4.2f, 4.6f); val e1 = o(12f, 3.6f); quadraticTo(q1.x, q1.y, e1.x, e1.y)
                val q2 = o(19.8f, 4.6f); val e2 = o(20.4f, 9.4f); quadraticTo(q2.x, q2.y, e2.x, e2.y)
                close()
            }
            drawPath(shell, color, style = line)
            for ((x, y) in listOf(8f to 4.4f, 6.7f to 5.6f, 16f to 4.4f, 17.3f to 5.6f, 12f to 3.6f)) drawPath(path(12f, 20.5f, x, y), color, style = Stroke(stroke * 0.7f, cap = StrokeCap.Round))
        }
        // Prune & or: a crescent moon and a small gold star.
        Face.CRESCENT -> {
            val moon = Path().apply { addOval(androidx.compose.ui.geometry.Rect(o(11f, 13f), 8f * k)) }
            val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(o(15.5f, 9f), 6.6f * k)) }
            drawPath(Path().apply { op(moon, bite, androidx.compose.ui.graphics.PathOperation.Difference) }, color, style = line)
            drawPath(path(18.5f, 2.6f, 19.2f, 4.4f, 21f, 5.1f, 19.2f, 5.8f, 18.5f, 7.6f, 17.8f, 5.8f, 16f, 5.1f, 17.8f, 4.4f, closed = true), accent)
        }
        Face.CAT, Face.STITCHED -> {}
    }
}

/** Loup's space bar: a wolf sitting, howling, [h] high from [tl] (drawn on a 34 × 40 grid). */
private fun DrawScope.howl(tl: Offset, h: Float, color: Color) {
    val k = h / 40f
    fun o(x: Float, y: Float) = Offset(tl.x + x * k, tl.y + y * k)
    val p = Path().apply {
        val a = o(4f, 40f); moveTo(a.x, a.y)
        val q = o(1f, 34f); val e = o(8f, 33f); quadraticTo(q.x, q.y, e.x, e.y)
        o(10f, 26f).let { lineTo(it.x, it.y) }
        val q2 = o(12f, 18f); val e2 = o(18f, 15f); quadraticTo(q2.x, q2.y, e2.x, e2.y)
        for ((x, y) in listOf(22f to 8f, 23f to 3.5f, 25.5f to 7.5f, 32.5f to 1.5f, 31f to 5.5f, 27f to 10.5f, 25.5f to 14.5f, 24.5f to 22f, 26.5f to 30f, 26f to 40f, 22.5f to 40f, 21.5f to 33f, 17.5f to 33.5f, 16f to 40f))
            o(x, y).let { lineTo(it.x, it.y) }
        close()
    }
    drawPath(p, color)
}

/**
 * What a touch does in the styles that have their own effect, over the
 * [DROP_MS] the drop would last, on the key at [tl] [sz]:
 * Loup a burst of moonlight, Cyber a flash and the letter split in cyan and
 * magenta, Néon the tube flaring then flickering, Verre a stripe of light
 * across, Carbone an orange light under the key.
 */
private fun DrawScope.tapEffect(look: KeyLook, d: Drop, now: Long, tl: Offset, sz: Size, r: CornerRadius, label: String, measurer: TextMeasurer, strength: Float = 1f) {
    val p = ((now - d.start).coerceAtLeast(0L) / DROP_MS.toFloat()).coerceIn(0f, 1f)
    val ease = 1f - (1f - p) * (1f - p) * (1f - p)
    val fade = (1f - p) * strength
    val c = Offset(tl.x + sz.width / 2, tl.y + sz.height / 2)
    val tint = look.ring ?: Wu.teal
    when (look.tap) {
        Tap.MOON -> {
            val rad = maxOf(sz.width, sz.height) * (0.35f + 0.6f * ease)
            drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = 0.5f * fade), 0.45f to tint.copy(alpha = 0.18f * fade), 1f to Color.Transparent, center = c, radius = rad), rad, c)
        }
        Tap.GLITCH -> {
            if (p > 0.65f) return
            val shape = keyPath(tl, sz, r, true)
            drawPath(shape, tint.copy(alpha = 0.22f * fade))
            if (d.key?.key?.kind == Kind.CHAR) {
                val shift = 2.dp.toPx() * if ((p * 9).toInt() % 2 == 0) 1f else -1f
                for ((dx, col) in listOf(shift to look.accent(1, Color(0xFFFF2BD6)), -shift to look.accent(0, CYBER_CYAN))) {
                    // Measured once in white (kept by the measurer), painted its colour as it fades.
                    val t = measurer.measure(label, TextStyle(color = Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.Medium, fontSize = 23.sp))
                    drawText(t, color = col.copy(alpha = 0.8f * fade), topLeft = Offset(c.x - t.size.width / 2 + dx, c.y - t.size.height / 2))
                }
            }
        }
        Tap.FLARE -> {
            // Bright, a dip and a flicker, then back to the tube's own light.
            val flick = when { p < 0.35f -> 1f; p < 0.45f -> 0.25f; p < 0.55f -> 0.8f; else -> 1f - p } * strength
            val g = (if (d.key?.key?.kind == Kind.CHAR || d.key?.key?.kind == Kind.SPACE) look.glow else look.glow2) ?: tint
            val px = 1.dp.toPx()
            drawRoundRect(Color.White.copy(alpha = 0.10f * flick), tl, sz, r)
            drawRoundRect(g.copy(alpha = 0.35f * flick), tl - Offset(3 * px, 3 * px), Size(sz.width + 6 * px, sz.height + 6 * px), r, style = Stroke(5 * px))
            drawRoundRect(g.copy(alpha = flick), tl, sz, r, style = Stroke(2 * px))
        }
        Tap.SHEEN -> {
            val x = tl.x - sz.width + 2 * sz.width * ease
            clipPath(keyPath(tl, sz, r, false)) {
                drawRect(
                    // A wide, faint glow passing over the key (no sharp white band at each letter).
                    Brush.linearGradient(
                        0f to Color.Transparent, 0.5f to Color.White.copy(alpha = 0.2f * fade), 1f to Color.Transparent,
                        start = Offset(x - sz.width * 0.6f, tl.y), end = Offset(x + sz.width * 0.6f, tl.y + sz.height),
                    ),
                    tl, sz,
                )
            }
        }
        Tap.LED -> {
            val bw = sz.width * 0.64f
            val bh = 3.dp.toPx()
            val bar = Offset(tl.x + (sz.width - bw) / 2, tl.y + sz.height - bh - 3.dp.toPx())
            val gc = Offset(c.x, bar.y + bh / 2)
            drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.4f * fade), Color.Transparent), gc, bw * 0.6f), bw * 0.6f, gc)
            drawRoundRect(tint.copy(alpha = fade), bar, Size(bw, bh), CornerRadius(bh / 2))
        }
        Tap.DROP -> drawDrop(d, now, strength)
    }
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
internal data class KeyLook(
    val bg: Color, val key: Color, val special: Color, val action: Color, val actionGradient: Boolean,
    val text: Color, val specialText: Color, val actionText: Color,
    val light: Boolean, val glass: Boolean = true, val glow: Color? = null, val bold: Boolean = false,
    /** A background of two colours (« Les miennes », Loup, Prune & or…), going [bgWay], else [bg] alone. */
    val bgStops: List<Color>? = null,
    val bgWay: GradientWay = GradientWay.DOWN,
    /** « Patounes »: each letter key a paw in its bubble, the letter on the big pad; [pad] the toes' colour. */
    val pad: Color? = null,
    /** The outline of the other keys (⇧ ⌫ 123…), else [glow]; [glowLit] the lit Entrée's. */
    val glow2: Color? = null,
    val glowLit: Color? = glow,
    /** The outline has its soft halo (Cyber: a clean line only). */
    val halo: Boolean = true,
    /** Corners cut instead of rounded (Cyber). */
    val cut: Boolean = false,
    /** The keys' corners, in dp, else the pebbles' [RADIUS]. */
    val corner: Float? = null,
    /** The ring round the touched key, else the theme's. */
    val ring: Color? = null,
    /** The letters lit like tubes (Néon). */
    val inkGlow: Boolean = false,
    /** Entrée always in the action colour, not only when it sends. */
    val enterLit: Boolean = false,
    /** What is drawn on the background, what a touch does, the face of the emoji key. */
    val scene: Scene? = null,
    val tap: Tap = Tap.DROP,
    val face: Face = Face.CAT,
    /** Loup: a howling wolf beside « espace ». */
    val howl: Boolean = false,
    /** Verre: the colours seen through the glass (the theme's two, and a pink). */
    val blobs: List<Color>? = null,
    /** How much bigger each key is drawn on each side, in dp (taken from the gap; where it is touched never changes). */
    val grow: Float = 0f,
    /** What a touch throws out of its key ([Sparks]), in [spark] (else [ring], else the theme's); what drifts by while typing. */
    val fx: Fx = Fx.NONE,
    val spark: Color? = null,
    val drift: Drift? = null,
    /** How far round the colour wheel the style's own colours were turned (« Du thème »), for the ones drawn here and there. */
    val shift: Float = 0f,
    /** One colour for every particle (« Les miennes »), else the style's. */
    val particle: Color? = null,
    /** A second colour of particles ([particle] then this one): mixed, or each going from one to the other ([particleFade]). */
    val particle2: Color? = null,
    val particleFade: Boolean = false,
    /** « Les miennes » with particles: the two colours the style's own drawings (the wall's lights, the grid, the glitch) take instead of theirs. */
    val accents: List<Color>? = null,
)

/** A colour of the style's own (a neon tube, the grid's cyan…), in the theme's hues when the style is. */
internal fun KeyLook.hued(c: Color) = if (shift == 0f) c else hueShift(c, shift)

/** The style's own colour [c] (its [i]th, 0 or 1), or the one chosen in « Les miennes » instead. */
internal fun KeyLook.accent(i: Int, c: Color) = accents?.get(i) ?: hued(c)

private val NEON_PINK = Color(0xFFFF3EA5)
private val NEON_CYAN = Color(0xFF00E5FF)
private val CYBER_CYAN = Color(0xFF00F0FF)
private val CARBON_ORANGE = Color(0xFFFF6A13)

/** The keyboard's background: its colour or gradient, then its scene (the moon's light, a grid, the weave…). */
internal fun DrawScope.keyboardBackground(look: KeyLook) {
    drawRect(look.fill)
    val w = size.width
    val h = size.height
    when (look.scene) {
        Scene.MOON -> {
            val c = Offset(w * 0.88f, -h * 0.12f)
            drawCircle(Brush.radialGradient(listOf((look.ring ?: Color.White).copy(alpha = 0.2f), Color.Transparent), c, w * 0.7f), w * 0.7f, c)
        }
        Scene.GRID -> {
            // Fine lines every 14 dp, both ways: two repeated gradients, no loop of lines.
            val step = 14.dp.toPx()
            val f = 1f / step
            val line = look.accent(0, CYBER_CYAN).copy(alpha = 0.06f)
            drawRect(Brush.horizontalGradient(0f to line, f to line, f to Color.Transparent, 1f to Color.Transparent, startX = 0f, endX = step, tileMode = TileMode.Repeated))
            drawRect(Brush.verticalGradient(0f to line, f to line, f to Color.Transparent, 1f to Color.Transparent, startY = 0f, endY = step, tileMode = TileMode.Repeated))
        }
        Scene.WALL -> {
            val a = Offset(w * 0.2f, 0f)
            val b = Offset(w, h)
            drawCircle(Brush.radialGradient(listOf(look.accent(0, NEON_PINK).copy(alpha = 0.10f), Color.Transparent), a, w * 0.7f), w * 0.7f, a)
            drawCircle(Brush.radialGradient(listOf(look.accent(1, NEON_CYAN).copy(alpha = 0.08f), Color.Transparent), b, w * 0.7f), w * 0.7f, b)
        }
        Scene.GLASS -> look.blobs?.let { colours ->
            val at = listOf(Offset(w * 0.15f, h * 0.3f), Offset(w * 0.85f, h * 0.2f), Offset(w * 0.6f, h * 0.95f))
            colours.zip(at).forEach { (c, o) -> drawCircle(Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), o, w * 0.45f), w * 0.45f, o) }
        }
        // Pétale, Nacre, Prune & or: soft lights in the corners (a pink sky, mother-of-pearl, a gold glow).
        Scene.BLOOM -> look.blobs?.let { colours ->
            val at = listOf(Offset(w, 0f), Offset(0f, h), Offset(w * 0.6f, h * 1.05f))
            colours.zip(at).forEach { (c, o) -> drawCircle(Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), o, w * 0.6f), w * 0.6f, o) }
        }
        Scene.WEAVE -> {
            // Carbon: two crossing diagonal stripes make the small checks of the weave.
            val s = 6.dp.toPx()
            val dark = Color(0xFF16181B)
            drawRect(Brush.linearGradient(0f to dark, 0.5f to dark, 0.5f to Color.Transparent, 1f to Color.Transparent, start = Offset.Zero, end = Offset(s, s), tileMode = TileMode.Repeated), alpha = 0.6f)
            drawRect(Brush.linearGradient(0f to dark, 0.5f to dark, 0.5f to Color.Transparent, 1f to Color.Transparent, start = Offset.Zero, end = Offset(s, -s), tileMode = TileMode.Repeated), alpha = 0.6f)
        }
        null -> {}
    }
}

/** A key's outline: rounded, or with its corners cut (Cyber). */
private fun keyPath(tl: Offset, sz: Size, r: CornerRadius, cut: Boolean): Path = Path().apply {
    if (cut) {
        val c = minOf(r.x, sz.width / 3, sz.height / 3)
        moveTo(tl.x + c, tl.y); lineTo(tl.x + sz.width, tl.y); lineTo(tl.x + sz.width, tl.y + sz.height - c)
        lineTo(tl.x + sz.width - c, tl.y + sz.height); lineTo(tl.x, tl.y + sz.height); lineTo(tl.x, tl.y + c); close()
    } else addRoundRect(androidx.compose.ui.geometry.RoundRect(tl.x, tl.y, tl.x + sz.width, tl.y + sz.height, r))
}

internal enum class Scene { MOON, GRID, WALL, GLASS, WEAVE, BLOOM }
internal enum class Tap { DROP, MOON, GLITCH, FLARE, SHEEN, LED }
internal enum class Face { CAT, WOLF, VISOR, STITCHED, GEM, BOLT, FLOWER, SHELL, CRESCENT }

/** The keyboard's background: its gradient, or its colour. */
internal val KeyLook.fill: Brush get() = bgStops?.let { stops ->
    when (bgWay) {
        GradientWay.DOWN -> Brush.verticalGradient(stops)
        GradientWay.ACROSS -> Brush.horizontalGradient(stops)
        GradientWay.DIAGONAL -> Brush.linearGradient(stops, start = Offset.Zero, end = Offset.Infinite)
    }
} ?: SolidColor(bg)

/** Black or white letters, whichever reads better on [c]. */
private fun inkOn(c: Color) = if (c.luminance() > 0.45f) Color(0xFF111111) else Color.White

/**
 * [style] as chosen. [ColourMode.THEME]: the styles made of the theme's
 * colours take them, the others (Néon, Loup, Pétale…) keep their light and
 * their effects, their colours turned round to the theme's hue.
 * [ColourMode.ORIGINAL]: the style's own colours. [ColourMode.MINE]: those,
 * with « Les miennes » ([own]) over them.
 */
internal fun keyLook(
    style: KeyboardStyle, p: app.wuos.ui.Palette = Wu.palette, colours: ColourMode = ColourMode.THEME, own: OwnColours = OwnColours(),
): KeyLook {
    val base = styleLook(style, p)
    if (colours == ColourMode.ORIGINAL) return base
    if (colours == ColourMode.MINE) return base.withOwn(own)
    val from = STYLE_HUE[style] ?: return base
    val to = hueOf(p.accent) ?: return base
    return base.turned(to - from)
}

/** The hue (degrees) each style of its own colours is built round: its main colour's. */
private val STYLE_HUE = mapOf(
    KeyboardStyle.NEON to 328f, KeyboardStyle.WOLF to 224f, KeyboardStyle.CYBER to 184f, KeyboardStyle.CARBON to 22f,
    KeyboardStyle.PETAL to 344f, KeyboardStyle.PEARL to 256f, KeyboardStyle.PLUM to 35f,
)

/** Every colour of the look turned [degrees] round the wheel (greys stay grey). */
private fun KeyLook.turned(degrees: Float): KeyLook {
    fun t(c: Color) = hueShift(c, degrees)
    fun t(c: Color?) = c?.let { hueShift(it, degrees) }
    return copy(
        bg = t(bg), key = t(key), special = t(special), action = t(action),
        text = t(text), specialText = t(specialText), actionText = t(actionText),
        glow = t(glow), bgStops = bgStops?.map { t(it) }, pad = t(pad), glow2 = t(glow2), glowLit = t(glowLit),
        ring = t(ring), blobs = blobs?.map { t(it) }, spark = t(spark), shift = degrees,
    )
}

/** « Les miennes » over the style's own: its background (one colour, or two in a gradient), its keys, its particles. */
private fun KeyLook.withOwn(own: OwnColours): KeyLook {
    var look = this
    val c1 = Color(own.bg1.toInt()); val c2 = Color(own.bg2.toInt())
    when (own.backdrop) {
        Backdrop.STYLE -> {}
        Backdrop.SOLID -> look = look.copy(bg = c1, bgStops = null)
        Backdrop.GRADIENT -> look = look.copy(bg = lerp(c1, c2, 0.5f), bgStops = listOf(c1, c2), bgWay = own.way)
    }
    own.keys?.let { k ->
        val key = Color(k.toInt())
        val lightKey = key.luminance() > 0.45f
        // The other keys (⇧ ⌫ 123…) a shade apart, so they still read as other keys.
        val special = lerp(key, if (lightKey) Color.Black else Color.White, 0.12f)
        look = look.copy(key = key, special = special, text = inkOn(key), specialText = inkOn(special), light = lightKey)
    }
    own.particles?.let {
        val a = Color(it.toInt())
        val second = own.particles2?.let { b -> Color(b.toInt()) }
        look = look.copy(particle = a, particle2 = second, particleFade = own.mix == ParticleMix.FADE)
            .accented(a, second ?: a, ownKeys = own.keys != null)
    }
    own.outline?.let {
        val a = Color(it.toInt())
        val b = own.outline2?.let { o -> Color(o.toInt()) } ?: a
        // The style's outlines in these (as faint as its own); a style without any gets a fine one.
        val tubes = glow != null
        look = look.copy(
            glow = a.copy(alpha = look.glow?.alpha ?: OUTLINE), glow2 = b.copy(alpha = look.glow2?.alpha ?: look.glow?.alpha ?: OUTLINE),
            glowLit = b, halo = look.halo && tubes,
        )
        // The tubes' letters (Néon, Cyber, Prune) of their tube's colour, unless the keys are one's own.
        if (tubes && own.keys == null) look = look.copy(text = lerp(a, Color.White, 0.8f), specialText = lerp(b, Color.White, 0.7f))
    }
    return look
}

/** How much a fine outline, added to a style that has none, shows. */
private const val OUTLINE = 0.9f

/**
 * The style's accents in the particles' colours too: its tubes and outlines,
 * the ring and the touch, Entrée, what is drawn on its background. [a] for
 * the letters' (Néon's first tube), [b] for the rest (its second).
 */
private fun KeyLook.accented(a: Color, b: Color, ownKeys: Boolean): KeyLook {
    fun keep(c: Color?, to: Color) = c?.let { to.copy(alpha = it.alpha) }
    // Entrée: a dark key lit by its outline (Néon) stays dark, a shade of [b]; a coloured one takes [b].
    val darkEnter = action.luminance() < 0.08f
    // The lights on the background: soft on a light one (Pétale's pink sky), as they are on a dark one.
    val softBg = bg.luminance() > 0.5f
    var look = copy(
        glow = keep(glow, a), glow2 = keep(glow2, b), glowLit = keep(glowLit, b),
        ring = a, spark = a, pad = keep(pad, a), accents = listOf(a, b),
        action = if (darkEnter) lerp(Color.Black, b, 0.14f) else b.copy(alpha = action.alpha),
        actionText = if (darkEnter) lerp(b, Color.White, 0.7f) else inkOn(b), actionGradient = false,
        blobs = blobs?.mapIndexed { i, c -> (if (i % 2 == 0) a else b).let { k -> if (softBg) lerp(k, Color.White, 0.75f) else k }.copy(alpha = c.alpha) },
    )
    // The tubes' letters (Néon, Cyber, Prune), of the style's tint: of these, unless the keys are one's own (then black or white).
    if (!ownKeys && glow != null) look = look.copy(text = lerp(a, Color.White, 0.8f), specialText = lerp(b, Color.White, 0.7f))
    return look
}

/** The styles, each in the colours of the theme chosen in WuOS, or in its own. */
private fun styleLook(style: KeyboardStyle, p: app.wuos.ui.Palette): KeyLook {
    val light = p.light
    val matchedKey = lerp(p.surface, p.text, if (light) 0f else 0.07f)
    return when (style) {
        // The old « Sur mesure » never reaches here (turned into « Les miennes » on load): drawn as Assorti.
        KeyboardStyle.MATCHED, KeyboardStyle.CUSTOM -> KeyLook(
            bg = lerp(p.bg, p.surface, 0.55f), key = matchedKey,
            special = lerp(p.surface, p.text, if (light) 0.1f else 0.02f), action = p.accent, actionGradient = false,
            text = p.text, specialText = p.text, actionText = p.onAccent, light = light,
            fx = Fx.RIPPLE, spark = p.accent,
        )
        KeyboardStyle.TINTED -> KeyLook(
            bg = lerp(lerp(p.bg, p.surface, 0.55f), p.accent, 0.08f), key = lerp(matchedKey, p.accent, if (light) 0.10f else 0.16f),
            special = lerp(p.surface, p.accent, if (light) 0.30f else 0.34f), action = p.accent, actionGradient = false,
            text = p.text, specialText = p.text, actionText = p.onAccent, light = light,
            fx = Fx.INK, spark = p.accent,
        )
        KeyboardStyle.GRADIENT -> KeyLook(
            bg = lerp(p.bg, p.surface, 0.55f), key = matchedKey,
            special = lerp(p.surface, p.accent2, if (light) 0.22f else 0.26f), action = p.accent, actionGradient = true,
            text = p.text, specialText = p.text, actionText = p.onAccent, light = light,
            fx = Fx.COMET,
        )
        // Tubes on a black wall: pink letters, cyan for the rest.
        KeyboardStyle.NEON -> KeyLook(
            // Each tube on a lightly tinted key, so the whole key shows (not just its line).
            bg = Color(0xFF050507), key = Color(0xFF1A0C17), special = Color(0xFF08171C),
            action = Color(0xFF0A2229), actionGradient = false,
            text = Color(0xFFFFD1EA), specialText = Color(0xFFBFF6FF), actionText = Color(0xFFBFF6FF),
            light = false, glass = false, glow = NEON_PINK, glow2 = NEON_CYAN, glowLit = NEON_CYAN,
            corner = 16f, grow = 1f, ring = NEON_PINK, inkGlow = true, enterLit = true, scene = Scene.WALL, tap = Tap.FLARE, face = Face.STITCHED, fx = Fx.BOLT,
        )
        // A winter night: the touched key catches the moonlight (a little of the theme's colour in it).
        KeyboardStyle.WOLF -> {
            val moon = lerp(Color(0xFFC9D8FF), p.accent, 0.25f)
            KeyLook(
                bg = Color(0xFF0D1422), key = Color(0xFF1A2640), special = Color(0xFF223250), action = moon, actionGradient = false,
                text = Color(0xFFDFE8FF), specialText = Color(0xFFB6C6EC), actionText = Color(0xFF0D1730), light = false,
                bgStops = listOf(Color(0xFF111A2C), Color(0xFF080C15)),
                corner = 13f, ring = moon, enterLit = true, scene = Scene.MOON, tap = Tap.MOON, face = Face.WOLF, howl = true, fx = Fx.FROST, drift = Drift.SNOW,
            )
        }
        // Cut corners on a cyan grid; the touched letter glitches.
        KeyboardStyle.CYBER -> KeyLook(
            bg = Color(0xFF06080C), key = Color(0xFF0D1620), special = Color(0xFF0D1620), action = Color(0xFFF5E600), actionGradient = false,
            text = Color(0xFFC9FBFF), specialText = Color(0xFFFF8AE9), actionText = Color(0xFF0A0A00), light = false, glass = false,
            glow = Color(0x7300F0FF), glow2 = Color(0x8CFF2BD6), glowLit = null, halo = false, cut = true,
            ring = CYBER_CYAN, enterLit = true, scene = Scene.GRID, tap = Tap.GLITCH, face = Face.VISOR, fx = Fx.GLITCH, drift = Drift.RAIN,
        )
        // Frosted glass over the theme's colours; a stripe of light runs across the touched key.
        KeyboardStyle.GLASS -> KeyLook(
            bg = Color(0xFF1A1C2E), key = Color.White.copy(alpha = 0.18f), special = Color.White.copy(alpha = 0.09f),
            action = Color.White.copy(alpha = 0.72f), actionGradient = false,
            text = Color.White, specialText = Color.White, actionText = Color(0xFF2A2550), light = false,
            blobs = listOf(p.accent, p.accent2, Color(0xFFFF5C8A)), corner = 14f, ring = Color.White, enterLit = true, scene = Scene.GLASS, tap = Tap.SHEEN, face = Face.GEM, fx = Fx.PRISM,
        )
        // Weave and graphite; an orange light glows under the touched key.
        KeyboardStyle.CARBON -> KeyLook(
            bg = Color(0xFF1F2226), key = Color(0xFF2D3035), special = Color(0xFF23262A), action = CARBON_ORANGE, actionGradient = false,
            text = Color(0xFFEEF1F4), specialText = Color(0xFFC7CCD3), actionText = Color(0xFF1A0D00), light = false,
            corner = 9f, ring = CARBON_ORANGE, enterLit = true, scene = Scene.WEAVE, tap = Tap.LED, face = Face.BOLT, fx = Fx.GRIND,
        )
        // A spring morning: white pebbles on pink, cherry petals at each touch.
        KeyboardStyle.PETAL -> KeyLook(
            bg = Color(0xFFFFF6F3), key = Color.White, special = Color(0xFFFBE4E8), action = Color(0xFFE46F8E), actionGradient = false,
            text = Color(0xFF7A4A58), specialText = Color(0xFFA1707D), actionText = Color.White, light = true,
            blobs = listOf(Color(0xFFFFD6DF), Color(0xFFFFE6D8)), corner = 18f, ring = Color(0xFFE46F8E), enterLit = true,
            scene = Scene.BLOOM, face = Face.FLOWER, fx = Fx.PETALS, drift = Drift.PETALS,
        )
        // Mother-of-pearl: pearly keys, iridescent bubbles rising.
        KeyboardStyle.PEARL -> KeyLook(
            bg = Color(0xFFF1EEF8), key = Color(0xFFFBF8FF), special = Color(0xFFE6E4F3), action = Color(0xFFCDBCF2), actionGradient = false,
            text = Color(0xFF4F4866), specialText = Color(0xFF6B6390), actionText = Color(0xFF3E3560), light = true,
            blobs = listOf(Color(0xFFF3DCF3), Color(0xFFD6EAFC), Color(0xFFD8F5E8)), corner = 20f, ring = Color(0xFF8B6FD6), enterLit = true,
            scene = Scene.BLOOM, face = Face.SHELL, fx = Fx.PEARLS, spark = Color(0xFF8B6FD6), drift = Drift.BUBBLES,
        )
        // Plum velvet, gold lines; gold dust spirals up from the key.
        KeyboardStyle.PLUM -> KeyLook(
            bg = Color(0xFF2E1733), key = Color(0xFF4A2948), special = Color(0xFF3B2039), action = Color(0xFFDDB57E), actionGradient = false,
            text = Color(0xFFF5E7D3), specialText = Color(0xFFDCC6AD), actionText = Color(0xFF3A1F3A), light = false,
            bgStops = listOf(Color(0xFF3D2040), Color(0xFF22102A)), blobs = listOf(Color(0x33D6AA78)),
            glow = Color(0x73DCB57E), halo = false, corner = 16f, ring = Color(0xFFE6C48C), enterLit = true,
            scene = Scene.BLOOM, face = Face.CRESCENT, fx = Fx.GOLD,
        )
        KeyboardStyle.PASTEL -> {
            val ink = lerp(p.accent, Color.Black, 0.72f)
            KeyLook(
                bg = lerp(p.accent, Color.White, 0.88f), key = lerp(p.accent, Color.White, 0.80f),
                special = lerp(p.accent2, Color.White, 0.62f), action = lerp(p.accent, Color.White, 0.35f), actionGradient = false,
                text = ink, specialText = ink, actionText = ink, light = true, fx = Fx.CONFETTI,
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
            light = false, glass = false, bold = true, fx = Fx.STAMP, spark = app.wuos.ui.readableOn(p.accent, Color.Black, false),
        )
    }
}

/** Above the keys: the words proposed (the likeliest first, brighter), one touched is written instead of the one typed. */
@Composable
private fun ProposalBar(p: Proposal, typist: Typist) {
    val view = LocalView.current
    val typed = p.typed + p.after
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 3.dp).padding(top = 4.dp).height(LocalDims.current.band.dp - 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (p.keep != null) Box(
            Modifier
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(Wu.text.copy(alpha = 0.08f))
                .clickable(enabled = !p.kept, onClickLabel = "Garder ${p.keep} dans mes mots") {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    typist.keep(p.keep)
                }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                (if (p.kept) "✓ " else "+ ") + p.keep, color = if (p.kept) Wu.teal else Wu.text2, fontFamily = Fonts.body, fontSize = 17.sp,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.sizeIn(maxWidth = 150.dp),
            )
        }
        p.words.forEachIndexed { i, word ->
            // The word as typed, after a change made by itself: in quotes, first, one tap keeps it.
            val asTyped = p.revert && i == 0
            Box(
                Modifier
                    .weight(1f, fill = p.words.size > 1)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Wu.teal.copy(alpha = if (i == 0) 0.2f else 0.08f))
                    .clickable(onClickLabel = if (asTyped) "Garder $word comme tapé" else "Écrire $word au lieu de $typed") {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        typist.accept(word)
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (asTyped) "«\u202F$word\u202F»" else word, color = if (i == 0) Wu.teal else Wu.text, fontFamily = Fonts.body,
                    fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal, fontSize = 17.sp,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** MemoChat's kaomoji for the word (or sign) just typed: a row that scrolls, one touch writes it. */
@Composable
private fun KaomojiBar(offer: Kaomoji.Offer, typist: Typist) {
    val view = LocalView.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 3.dp).padding(top = 4.dp).height(LocalDims.current.band.dp - 4.dp)
            .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        offer.choices.forEach { choice ->
            Box(
                Modifier.fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(Wu.teal.copy(alpha = 0.12f))
                    .clickable(onClickLabel = "Écrire $choice") {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        typist.pickKaomoji(choice)
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(choice, color = Wu.text, fontSize = 17.sp, maxLines = 1) }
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
        Modifier.fillMaxWidth().padding(horizontal = 3.dp).padding(top = 4.dp).height(LocalDims.current.band.dp - 4.dp),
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
