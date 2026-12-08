package app.wuos.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Gamepad profiles (« Once Human », « Bureau-jeu »…): several kept, one
 * in use. Each is a keyboard-and-mouse gamepad ([PadSetup], as before) or
 * an on-screen Xbox controller ([XboxSetup]). Kept as versioned JSON in the
 * remote's prefs; the gamepad saved before profiles existed becomes the
 * first one. Unreadable: the caller keeps a copy, and the profiles start
 * again from that old gamepad (never lost).
 * Without Android: tested on its own (ProfilesTest).
 */
enum class PadType(val id: String, val label: String) {
    KEYS("keys", "Clavier-souris"),
    XBOX("xbox", "Manette Xbox");

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: KEYS
    }
}

/** The on-screen Xbox controller: where its buttons are, and how the right thumb and the triggers feel. */
@Serializable
data class XboxSetup(
    val buttons: List<PadButton> = Xbox.DEFAULT_BUTTONS,
    /** The right thumb: a stick like the left one ([STICK]) or a drag that turns the camera ([CAMERA]). */
    val right: String = STICK,
    /** The camera drag's sensitivity (×). */
    val sensitivity: Float = 1f,
    /** Camera drag: up on the phone looks down. */
    val invertY: Boolean = false,
    /** Triggers: slide up or down on them to press more or less (off: always fully pressed). */
    val triggerDrag: Boolean = false,
    /** The picture fills the screen (its edges cut). */
    val fill: Boolean = false,
) {
    val camera get() = right == CAMERA

    companion object {
        const val STICK = "stick"
        const val CAMERA = "camera"
    }
}

@Serializable
data class PadProfile(
    val id: String,
    val name: String,
    val type: String = PadType.KEYS.id,
    val pad: PadSetup = PadSetup(),
    val xbox: XboxSetup = XboxSetup(),
) {
    val padType get() = PadType.of(type)
    val fill get() = if (padType == PadType.XBOX) xbox.fill else pad.fill
}

@Serializable
data class PadProfiles(
    val version: Int = ProfileStore.VERSION,
    val chosen: String = "",
    val list: List<PadProfile> = emptyList(),
) {
    /** The profile in use (the first if the one chosen is gone). */
    val current: PadProfile get() = list.firstOrNull { it.id == chosen } ?: list.firstOrNull() ?: ProfileStore.fresh(null).list.first()
}

object ProfileStore {
    const val VERSION = 1
    const val MAX = 12
    const val NAME_MAX = 24

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** What was read: the profiles, and whether the text kept was unreadable (to be backed up). */
    class Loaded(val profiles: PadProfiles, val corrupt: Boolean)

    /** The first profiles: the old gamepad ([legacyPad], its JSON, or the defaults) and an Xbox controller. */
    fun fresh(legacyPad: String?) = PadProfiles(
        chosen = "p1",
        list = listOf(
            PadProfile("p1", "Ma manette", PadType.KEYS.id, PadStore.decode(legacyPad)),
            PadProfile("p2", "Manette Xbox", PadType.XBOX.id),
        ),
    )

    fun encode(p: PadProfiles): String = json.encodeToString(PadProfiles.serializer(), p)

    /** The profiles in [text]; none yet: made from the old gamepad; unreadable: the same, and said so. */
    fun load(text: String?, legacyPad: String?): Loaded {
        if (text.isNullOrBlank()) return Loaded(fresh(legacyPad), corrupt = false)
        val read = runCatching { json.decodeFromString(PadProfiles.serializer(), text) }.getOrNull()
            ?.takeIf { it.list.isNotEmpty() }
            ?.let { runCatching { sane(it) }.getOrNull() }
        return if (read != null) Loaded(read, corrupt = false) else Loaded(fresh(legacyPad), corrupt = true)
    }

    /** Every profile sensible: ids unique, names set, known types, setups mended; one chosen. */
    fun sane(p: PadProfiles): PadProfiles {
        val ids = mutableSetOf<String>()
        val list = p.list.take(MAX).map { pr ->
            val id = pr.id.takeIf { it.isNotBlank() && it !in ids } ?: newId(ids)
            ids += id
            pr.copy(id = id, name = name(pr.name), type = pr.padType.id, pad = PadStore.sane(pr.pad), xbox = saneXbox(pr.xbox))
        }.ifEmpty { fresh(null).list }
        val chosen = p.chosen.takeIf { c -> list.any { it.id == c } } ?: list.first().id
        return PadProfiles(VERSION, chosen, list)
    }

    fun saneXbox(x: XboxSetup): XboxSetup {
        // One of each control at most, by its own id and name.
        val seen = mutableSetOf<Int>()
        val buttons = PadStore.buttons(x.buttons) { it.kind == PadAction.XBOX }
            .filter { seen.add(it.action.code) }
            .map { b -> Xbox.control(b.action.code, b.x, b.y, b.size) }
        return x.copy(
            buttons = buttons,
            right = if (x.right == XboxSetup.CAMERA) XboxSetup.CAMERA else XboxSetup.STICK,
            sensitivity = Xbox.clampSens(x.sensitivity),
        )
    }

    fun name(n: String) = n.trim().take(NAME_MAX).ifBlank { "Manette" }

    fun newId(taken: Collection<String>): String = generateSequence(1) { it + 1 }.map { "p$it" }.first { it !in taken }

    // -- What the ⚙ panel does to them ------------------------------------------

    fun choose(p: PadProfiles, id: String) = if (p.list.any { it.id == id }) p.copy(chosen = id) else p

    fun rename(p: PadProfiles, id: String, name: String) = p.copy(list = p.list.map { if (it.id == id) it.copy(name = name(name)) else it })

    /** The profile [id] changed to [profile] (same id). */
    fun update(p: PadProfiles, profile: PadProfile) = p.copy(list = p.list.map { if (it.id == profile.id) profile else it })

    /** A copy of [id] (« … (copie) »), right after it, chosen. */
    fun duplicate(p: PadProfiles, id: String): PadProfiles {
        val at = p.list.indexOfFirst { it.id == id }
        if (at < 0 || p.list.size >= MAX) return p
        val copy = p.list[at].let { it.copy(id = newId(p.list.map { o -> o.id }), name = name(it.name.take(NAME_MAX - 8) + " (copie)")) }
        return p.copy(chosen = copy.id, list = p.list.toMutableList().apply { add(at + 1, copy) })
    }

    /** A new profile of [type], at the end, chosen. */
    fun add(p: PadProfiles, type: PadType): PadProfiles {
        if (p.list.size >= MAX) return p
        val pr = PadProfile(newId(p.list.map { it.id }), type.label, type.id)
        return p.copy(chosen = pr.id, list = p.list + pr)
    }

    /** [id] gone (never the last one); the one chosen then is its neighbour. */
    fun delete(p: PadProfiles, id: String): PadProfiles {
        val at = p.list.indexOfFirst { it.id == id }
        if (at < 0 || p.list.size <= 1) return p
        val list = p.list.filter { it.id != id }
        val chosen = if (p.chosen == id) list[(at - 1).coerceAtLeast(0)].id else p.chosen
        return p.copy(chosen = chosen, list = list)
    }
}
