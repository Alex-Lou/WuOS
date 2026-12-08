package app.wuos.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The gamepad as the owner set it up: its buttons (what each does, how,
 * where), the joystick's keys, the camera. Kept as JSON in the remote's
 * prefs ([PadStore]); places are shares of the screen (0 to 1), so they
 * hold whatever the phone, the turn or the resolution.
 * Without Android: tested on its own (PadTest).
 */

/**
 * What a button does on the PC: a key (by its place, [code] = scan code),
 * a mouse button ([code] 0 left, 1 right, 2 middle), the wheel ([code]
 * 1 up, -1 down), or a control of the on-screen Xbox controller ([code]
 * from [Xbox], sent as the controller's state, never as inputs).
 */
@Serializable
data class PadAction(val kind: String = KEY, val code: Int = 0, val extended: Boolean = false) {
    val valid: Boolean
        get() = when (kind) {
            KEY -> code in 1..0x7F
            MOUSE -> code in MOUSE_NAMES.indices
            WHEEL -> code == 1 || code == -1
            XBOX -> Xbox.known(code)
            else -> false
        }

    /** Something that can be held down (the wheel only turns, a notch each touch). */
    val holdable get() = kind != WHEEL

    /** Its name for the owner (« Z », « Clic droit », « Molette ↑ »). */
    val label: String
        get() = when (kind) {
            KEY -> GameKeys.label(code, extended)
            MOUSE -> MOUSE_LABELS.getOrElse(code) { "Souris" }
            XBOX -> Xbox.label(code)
            else -> if (code > 0) "Molette ↑" else "Molette ↓"
        }

    /** What goes to the PC when it is pressed ([down]) or let go. */
    fun inputs(down: Boolean): List<GameInput> = when (kind) {
        KEY -> listOf(GameInput.Key(code, down, extended))
        MOUSE -> listOf(GameInput.Button(MOUSE_NAMES[code], down))
        XBOX -> emptyList()
        else -> if (down) listOf(GameInput.Wheel(code > 0)) else emptyList()
    }

    companion object {
        const val KEY = "key"
        const val MOUSE = "mouse"
        const val WHEEL = "wheel"
        const val XBOX = "xbox"
        /** WuLink's names for the mouse buttons, by [code]. */
        val MOUSE_NAMES = listOf("left", "right", "middle")
        val MOUSE_LABELS = listOf("Clic gauche", "Clic droit", "Clic milieu")

        fun key(scan: Int, extended: Boolean = false) = PadAction(KEY, scan, extended)
        fun mouse(code: Int) = PadAction(MOUSE, code)
        fun wheel(up: Boolean) = PadAction(WHEEL, if (up) 1 else -1)
        fun xbox(code: Int) = PadAction(XBOX, code)

        /** Everything the picker offers that is not a key. */
        val mouseChoices = listOf(mouse(0), mouse(1), mouse(2), wheel(true), wheel(false))
    }
}

/** How a button acts: a short press, held as long as the finger, or on/off at each touch. */
enum class PadMode(val id: String, val label: String) {
    TAP("tap", "Appui"),
    HOLD("hold", "Maintenu"),
    TOGGLE("toggle", "Bascule");

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: HOLD
    }
}

/** One round button: its centre ([x], [y]: shares of the screen) and its size (dp across). */
@Serializable
data class PadButton(
    val id: String,
    val label: String,
    val action: PadAction,
    val mode: String = PadMode.HOLD.id,
    val x: Float = 0.75f,
    val y: Float = 0.5f,
    val size: Float = 64f,
) {
    val padMode get() = PadMode.of(mode)
}

/** The joystick's keys: the four ways, and the one held at its edge (sprint) if wanted. */
@Serializable
data class StickKeys(
    val up: PadAction = PadAction.key(0x11), // Z on AZERTY
    val left: PadAction = PadAction.key(0x1E), // Q
    val down: PadAction = PadAction.key(0x1F), // S
    val right: PadAction = PadAction.key(0x20), // D
    val sprint: PadAction = PadAction.key(0x2A), // Maj gauche
    val sprintOn: Boolean = true,
)

/** The camera: how far the view turns for a finger's slide. */
@Serializable
data class CameraSetup(
    /** × the base speed (0.1 to 3). */
    val sensitivity: Float = 1f,
    /** Up on the phone looks down (as some players like). */
    val invertY: Boolean = false,
    /** Fast swipes go further than slow ones (off: always the same, predictable). */
    val acceleration: Boolean = false,
)

@Serializable
data class PadSetup(
    val version: Int = VERSION,
    val buttons: List<PadButton> = DEFAULT_BUTTONS,
    val stick: StickKeys = StickKeys(),
    val camera: CameraSetup = CameraSetup(),
    /** The picture fills the screen (its edges cut) instead of fitting in it (black bands). */
    val fill: Boolean = false,
) {
    companion object {
        const val VERSION = 1
        const val MAX_BUTTONS = 16
        const val MIN_SIZE = 40f
        const val MAX_SIZE = 140f

        /** Like a phone shooter's: all on the right, out of the joystick's 40 %, apart from each other. */
        val DEFAULT_BUTTONS = listOf(
            PadButton("tir", "Tir", PadAction.mouse(0), PadMode.HOLD.id, 0.80f, 0.62f, 84f),
            PadButton("viser", "Viser", PadAction.mouse(1), PadMode.TOGGLE.id, 0.68f, 0.80f, 64f),
            PadButton("saut", "Saut", GameKeys.named("Espace")!!.action, PadMode.HOLD.id, 0.92f, 0.80f, 68f),
            PadButton("accroupi", "Accroupi", GameKeys.named("C")!!.action, PadMode.HOLD.id, 0.92f, 0.50f, 60f),
            PadButton("recharger", "Recharger", GameKeys.named("R")!!.action, PadMode.HOLD.id, 0.70f, 0.40f, 56f),
            PadButton("interagir", "Interagir", GameKeys.named("E")!!.action, PadMode.HOLD.id, 0.82f, 0.30f, 56f),
            PadButton("echap", "Échap", GameKeys.named("Échap")!!.action, PadMode.TAP.id, 0.50f, 0.08f, 44f),
        )

        val DEFAULT = PadSetup()
    }
}

/** The setup to and from its JSON: anything odd is mended or dropped, anything unreadable gives the defaults. */
object PadStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(setup: PadSetup): String = json.encodeToString(PadSetup.serializer(), setup)

    fun decode(text: String?): PadSetup {
        if (text.isNullOrBlank()) return PadSetup.DEFAULT
        return runCatching { sane(json.decodeFromString(PadSetup.serializer(), text)) }.getOrNull() ?: PadSetup.DEFAULT
    }

    /** Every value inside its bounds; buttons that make no sense dropped; ids unique. */
    fun sane(s: PadSetup): PadSetup {
        val buttons = buttons(s.buttons) { it.kind != PadAction.XBOX }
        val d = StickKeys()
        fun ok(a: PadAction, or: PadAction) = if (a.valid && a.holdable) a else or
        val stick = s.stick.copy(
            up = ok(s.stick.up, d.up), left = ok(s.stick.left, d.left), down = ok(s.stick.down, d.down),
            right = ok(s.stick.right, d.right), sprint = ok(s.stick.sprint, d.sprint),
        )
        val sens = s.camera.sensitivity.takeIf { it.isFinite() } ?: 1f
        return s.copy(
            version = PadSetup.VERSION, buttons = buttons, stick = stick,
            camera = s.camera.copy(sensitivity = sens.coerceIn(Camera.SLOWEST, Camera.FASTEST)),
        )
    }

    /** The buttons that make sense and that [keep] takes, at most [PadSetup.MAX_BUTTONS], each inside its bounds, ids unique. */
    fun buttons(list: List<PadButton>, keep: (PadAction) -> Boolean): List<PadButton> {
        val ids = mutableSetOf<String>()
        return list.filter { it.action.valid && keep(it.action) }.take(PadSetup.MAX_BUTTONS).map { b ->
            val id = b.id.takeIf { it.isNotBlank() && it !in ids } ?: newId(ids)
            ids += id
            b.copy(
                id = id,
                label = b.label.trim().take(LABEL_MAX).ifBlank { b.action.label.take(LABEL_MAX) },
                mode = PadMode.of(b.mode).id,
                x = share(b.x), y = share(b.y),
                size = if (b.size.isFinite()) b.size.coerceIn(PadSetup.MIN_SIZE, PadSetup.MAX_SIZE) else 64f,
            )
        }
    }

    /** An id not yet in [taken]. */
    fun newId(taken: Collection<String>): String = generateSequence(1) { it + 1 }.map { "b$it" }.first { it !in taken }

    private fun share(v: Float) = if (v.isFinite()) v.coerceIn(0f, 1f) else 0.5f

    const val LABEL_MAX = 12
}

/** From shares of the screen to pixels, and back; a button kept whole on the screen. */
object PadGeometry {
    /** The pixel at [share] (0 to 1) of [extent] pixels. */
    fun toPx(share: Float, extent: Float): Float = share.coerceIn(0f, 1f) * extent

    /** The share (0 to 1) of [extent] at pixel [px]. */
    fun toShare(px: Float, extent: Float): Float = if (extent <= 0f) 0.5f else (px / extent).coerceIn(0f, 1f)

    /** A centre at [px] moved, if need be, so that a button of [radius] is all on the screen. */
    fun inside(px: Float, radius: Float, extent: Float): Float =
        if (extent <= 2 * radius) extent / 2 else px.coerceIn(radius, extent - radius)
}
