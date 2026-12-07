package app.wuos.keyboard

import android.content.Context
import app.wuos.home.JsonStore
import kotlinx.serialization.Serializable

/** The keyboard's style, in the theme's colours or its own (see keyLook). */
enum class KeyboardStyle(val label: String) {
    MATCHED("Assorti"), TINTED("Teinté"), GRADIENT("Dégradé"), NEON("Néon"), PASTEL("Pastel"), CONTRAST("Contraste fort"), PAWS("Patounes"),
    WOLF("Loup"), CYBER("Cyber"), GLASS("Verre"), CARBON("Carbone"), PETAL("Pétale"), PEARL("Nacre"), PLUM("Prune & or"),

    /** The old « Sur mesure », now « Les miennes »: only read from an older keyboard.json, then turned into those (see [KeyboardChoice.load]). */
    CUSTOM("Sur mesure"),
    ;

    companion object {
        /** The styles one can choose (Personnaliser, ☺ held down). */
        val shown = entries - CUSTOM
    }
}

/**
 * How much a touch's effect shows (and, in the styles that have them, the
 * particles passing over the keyboard): none, a third, a little over half,
 * all. The touched key's ring and the big letter above it always stay.
 */
enum class Particles(val label: String, val strength: Float) { NONE("Aucun", 0f), LOW("Léger", 0.3f), SOFT("Moyen", 0.6f), STRONG("Fort", 1f) }

/** Which way a background in two colours goes from the first to the second. */
enum class GradientWay(val label: String) { DOWN("↓ Vertical"), ACROSS("→ Horizontal"), DIAGONAL("↘ Diagonal") }

/** The old « Sur mesure » colours (ARGB), only read from an older keyboard.json (see [KeyboardChoice.load]). */
@Serializable
data class CustomKeys(
    val top: Long = 0xFF1B1530, val bottom: Long = 0xFF0B2A33, val way: GradientWay = GradientWay.DOWN,
    val key: Long = 0xFF2A2440, val special: Long = 0xFF3A3058, val action: Long = 0xFF2BC4B4,
)

/** The keyboard's background, when it is not in the theme's colours: the style's own, one colour, or two in a gradient. */
enum class Backdrop(val label: String) { STYLE("D'origine"), SOLID("Uni"), GRADIENT("Dégradé") }

/**
 * The keyboard's colours: the style's turned to the theme's hue (the
 * default), the style's own as it was drawn, or « Les miennes » ([OwnColours]).
 */
enum class ColourMode(val label: String, val hint: String) {
    THEME("Du thème", "Le style prend la teinte de ton thème WuOS. Ses effets restent."),
    ORIGINAL("D'origine", "Les vraies couleurs du style, comme il a été dessiné."),
    MINE("Les miennes", "Tu choisis toi-même le fond, les touches et les particules."),
}

/** Two colours of particles: each one or the other, or each going from the first to the second. */
enum class ParticleMix(val label: String, val hint: String) {
    MIXED("Mélangées", "Chaque particule prend l'une ou l'autre couleur."),
    FADE("Fondu", "Chaque particule passe de la première couleur à la seconde."),
}

/**
 * « Les miennes », over a style ([ColourMode.MINE]): its
 * background ([backdrop], from [bg1], to [bg2] the [way] it goes), its keys,
 * its particles (ARGB; null: the style's own), and a second colour of
 * particles ([particles2], mixed the [mix] way; null: one colour), its
 * outlines ([outline] the letters', [outline2] the other keys' and Entrée's;
 * null: the style's own, or none).
 */
@Serializable
data class OwnColours(
    val backdrop: Backdrop = Backdrop.STYLE, val bg1: Long = 0xFF1B1530, val bg2: Long = 0xFF0B2A33, val way: GradientWay = GradientWay.DOWN,
    val keys: Long? = null, val particles: Long? = null,
    val particles2: Long? = null, val mix: ParticleMix = ParticleMix.MIXED,
    val outline: Long? = null, val outline2: Long? = null,
)

/**
 * The keyboard's own look: its style, how much its effects show, and its
 * colours ([colours]: the theme's hue, the style's own, or mine, [own]).
 * [themed] is only read from an older keyboard.json (false: mine).
 * In a small file of its own, written by
 * Personnaliser and by the keyboard (☺ held down), read each time the
 * keyboard opens: the keyboard runs apart from WuOS, so it never writes
 * WuOS's settings.
 */
@Serializable
data class KeyboardChoice(
    val style: KeyboardStyle = KeyboardStyle.MATCHED, val custom: CustomKeys? = null,
    val particles: Particles = Particles.SOFT, val colours: ColourMode = ColourMode.THEME, val own: OwnColours = OwnColours(),
    val themed: Boolean? = null,
    /** How strongly the keys vibrate ([Haptics]); « Comme Android » as before. */
    val vibration: Vibration = Vibration.SYSTEM,
) {
    /**
     * An older choice made today's: « Sur mesure » turned into « Les miennes »,
     * as close as they go (its background, its keys, its Entrée's colour for
     * the particles); « Du thème » off turned into « Les miennes ».
     */
    fun migrated(): KeyboardChoice {
        if (style != KeyboardStyle.CUSTOM) {
            if (custom == null && themed == null) return this
            return copy(custom = null, themed = null, colours = if (themed == false) ColourMode.MINE else colours)
        }
        val c = custom ?: CustomKeys()
        return KeyboardChoice(
            style = KeyboardStyle.MATCHED, particles = particles, colours = ColourMode.MINE,
            own = OwnColours(Backdrop.GRADIENT, c.top, c.bottom, c.way, keys = c.key, particles = c.action),
        )
    }

    companion object {
        private fun store(context: Context) = JsonStore(context, "keyboard.json", serializer())
        fun load(context: Context): KeyboardChoice {
            // Nothing chosen yet (a new install, WuPad on its own): the light effects, kindest to a mid-range
            // phone typing fast. Only here: a saved choice keeps whatever it holds, including the older
            // « Moyen » default it was written with (not written in the file, so the field's default stays).
            val saved = store(context).load() ?: return KeyboardChoice(particles = Particles.LOW)
            return saved.migrated().also { if (it != saved) save(context, it) }
        }
        fun save(context: Context, choice: KeyboardChoice) = store(context).save(choice)
    }
}
