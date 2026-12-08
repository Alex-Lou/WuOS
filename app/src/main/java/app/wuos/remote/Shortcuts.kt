package app.wuos.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The shortcut keys of the bar over the PC's picture (desktop mode), as the
 * owner set them: each a key with Ctrl / Alt / Maj / Win held, or a mouse
 * action. Kept as versioned JSON in the remote's prefs.
 *
 * A key goes the way Ctrl+C always went (KDE Connect's mousepad packet:
 * a letter or a special key, with the modifiers as flags). A key the
 * mousepad cannot name (Maj alone, ², Inser…) goes as key places instead
 * (WuLink's « wulink.key »: modifiers down, the key down and up, modifiers up).
 * Without Android: tested on its own (ShortcutsTest).
 */
@Serializable
data class Shortcut(
    val action: PadAction,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
    val win: Boolean = false,
) {
    val isKey get() = action.kind == PadAction.KEY

    /** Its name on the bar (« Ctrl+Maj+T », « Clic droit »). */
    val label: String
        get() {
            if (!isKey) return action.label
            val mods = listOfNotNull("Ctrl".takeIf { ctrl }, "Alt".takeIf { alt }, "Maj".takeIf { shift }, "Win".takeIf { win })
            return (mods + action.label).joinToString("+")
        }
}

@Serializable
data class ShortcutList(val version: Int = Shortcuts.VERSION, val items: List<Shortcut> = Shortcuts.DEFAULT)

object Shortcuts {
    const val VERSION = 1
    const val MAX = 20

    private fun key(label: String, ctrl: Boolean = false) = Shortcut(GameKeys.named(label)!!.action, ctrl = ctrl)

    /** As the bar always was: Clic droit, Échap, Ctrl+C, Ctrl+V, Ctrl+Z, Tab. */
    val DEFAULT = listOf(
        Shortcut(PadAction.mouse(1)), key("Échap"), key("C", ctrl = true), key("V", ctrl = true), key("Z", ctrl = true), key("Tab"),
    )

    /** The mousepad's « specialKey » for the key at [scan] ([extended]), or null. */
    fun special(scan: Int, extended: Boolean): Int? = when {
        scan in 0x3B..0x44 && !extended -> 21 + scan - 0x3B // F1 to F10
        scan == 0x57 && !extended -> 31 // F11
        scan == 0x58 && !extended -> 32 // F12
        else -> SPECIALS[scan to extended]
    }

    private val SPECIALS = mapOf(
        (0x0E to false) to Kde.Key.BACKSPACE, (0x0F to false) to Kde.Key.TAB, (0x1C to false) to Kde.Key.ENTER,
        (0x01 to false) to Kde.Key.ESCAPE, (0x4B to true) to Kde.Key.LEFT, (0x48 to true) to Kde.Key.UP,
        (0x4D to true) to Kde.Key.RIGHT, (0x50 to true) to Kde.Key.DOWN, (0x49 to true) to Kde.Key.PAGE_UP,
        (0x51 to true) to Kde.Key.PAGE_DOWN, (0x47 to true) to Kde.Key.HOME, (0x4F to true) to Kde.Key.END,
        (0x53 to true) to Kde.Key.DELETE,
    )

    /** The mousepad's « key » (a letter, a digit, a space) for the key at [scan], or null. */
    fun text(scan: Int, extended: Boolean): String? {
        if (extended) return null
        if (scan == 0x39) return " "
        return (GameKeys.letters + GameKeys.digits).firstOrNull { it.scan == scan }?.label?.lowercase()
    }

    /** Places of Ctrl, Alt, Maj and Win, for keys the mousepad cannot name. */
    private val CTRL = GameInput.Key(0x1D, true)
    private val ALT = GameInput.Key(0x38, true)
    private val SHIFT = GameInput.Key(0x2A, true)
    private val WIN = GameInput.Key(0x5B, true, extended = true)

    /** What goes to the PC for [s], in order (packets ready to send). */
    fun packets(s: Shortcut, now: Long = System.currentTimeMillis()): List<String> {
        val a = s.action
        return when (a.kind) {
            PadAction.KEY -> {
                val text = text(a.code, a.extended)
                val special = special(a.code, a.extended)
                if (text != null || special != null) listOf(Kde.packet(Kde.MOUSE, Kde.keyBody(text, special, s.ctrl, s.alt, s.shift, s.win), now))
                else places(s).map(Kde::game)
            }
            PadAction.MOUSE -> listOf(Kde.packet(Kde.MOUSE, Kde.body(CLICKS.getOrElse(a.code) { "singleclick" } to true), now))
            PadAction.WHEEL -> listOf(Kde.game(GameInput.Wheel(a.code > 0)))
            else -> emptyList()
        }
    }

    private val CLICKS = listOf("singleclick", "rightclick", "middleclick")

    /** A key by its place: modifiers down, the key down then up, modifiers up (the other way round). */
    fun places(s: Shortcut): List<GameInput.Key> {
        val mods = listOfNotNull(CTRL.takeIf { s.ctrl }, ALT.takeIf { s.alt }, SHIFT.takeIf { s.shift }, WIN.takeIf { s.win })
        val key = GameInput.Key(s.action.code, true, s.action.extended)
        return mods + key + key.copy(down = false) + mods.reversed().map { it.copy(down = false) }
    }

    /** [list] with the item at [from] moved to [to] (the same list if either is outside it). */
    fun move(list: List<Shortcut>, from: Int, to: Int): List<Shortcut> {
        if (from !in list.indices || to !in list.indices) return list
        return list.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Only shortcuts that make sense (a key, a mouse button or the wheel), at most [MAX]; modifiers only on keys. */
    fun sane(list: List<Shortcut>): List<Shortcut> =
        list.filter { it.action.valid && it.action.kind != PadAction.XBOX }.take(MAX)
            .map { if (it.isKey) it else Shortcut(it.action) }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(list: List<Shortcut>): String = json.encodeToString(ShortcutList.serializer(), ShortcutList(items = list))

    /** The shortcuts kept; null when [text] is there but unreadable (the caller keeps a copy, then uses [DEFAULT]). */
    fun decode(text: String?): List<Shortcut>? {
        if (text.isNullOrBlank()) return DEFAULT
        return runCatching { sane(json.decodeFromString(ShortcutList.serializer(), text).items) }.getOrNull()
    }
}
