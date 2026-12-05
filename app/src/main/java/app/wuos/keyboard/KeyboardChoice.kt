package app.wuos.keyboard

import android.content.Context
import app.wuos.home.JsonStore
import kotlinx.serialization.Serializable

/** The keyboard's style, always drawn in a theme's colours. */
enum class KeyboardStyle(val label: String) {
    MATCHED("Assorti"), TINTED("Teinté"), GRADIENT("Dégradé"), NEON("Néon"), PASTEL("Pastel"), CONTRAST("Contraste fort"), PAWS("Patounes"),
    WOLF("Loup"), CYBER("Cyber"), GLASS("Verre"), CARBON("Carbone"), PETAL("Pétale"), PEARL("Nacre"), PLUM("Prune & or"), CUSTOM("Sur mesure"),
}

/**
 * How much a touch's effect shows (and, in the styles that have them, the
 * particles passing over the keyboard): none, a third, a little over half,
 * all. The touched key's ring and the big letter above it always stay.
 */
enum class Particles(val label: String, val strength: Float) { NONE("Aucune", 0f), LOW("Discrète", 0.3f), SOFT("Douce", 0.6f), STRONG("Forte", 1f) }

/** Which way the « Sur mesure » background goes from its first colour to its second. */
enum class GradientWay(val label: String) { DOWN("Vertical"), ACROSS("Horizontal"), DIAGONAL("Diagonal") }

/**
 * The « Sur mesure » style's own colours (ARGB), apart from any theme: the
 * background's two colours and their way, the letter keys, the special keys
 * (⇧ ⌫ 123…) and Entrée. The letters' colour follows each key's (readable).
 */
@Serializable
data class CustomKeys(
    val top: Long = 0xFF1B1530, val bottom: Long = 0xFF0B2A33, val way: GradientWay = GradientWay.DOWN,
    val key: Long = 0xFF2A2440, val special: Long = 0xFF3A3058, val action: Long = 0xFF2BC4B4,
)

/** The keyboard's background, when it is not in the theme's colours: the style's own, one colour, or two in a gradient. */
enum class Backdrop(val label: String) { STYLE("Du style"), SOLID("Uni"), GRADIENT("Dégradé") }

/**
 * « Mes couleurs », over a style when « Aux couleurs du thème » is off: its
 * background ([backdrop], from [bg1], to [bg2] the [way] it goes), its keys,
 * its particles (ARGB; null: the style's own).
 */
@Serializable
data class OwnColours(
    val backdrop: Backdrop = Backdrop.STYLE, val bg1: Long = 0xFF1B1530, val bg2: Long = 0xFF0B2A33, val way: GradientWay = GradientWay.DOWN,
    val keys: Long? = null, val particles: Long? = null,
)

/**
 * The keyboard's own look: its style, how much its effects show, and its
 * colours: shifted to the theme's ([themed], the default), else the style's
 * own with [own] over them. In a small file of its own, written by
 * Personnaliser and by the keyboard (☺ held down), read each time the
 * keyboard opens: the keyboard runs apart from WuOS, so it never writes
 * WuOS's settings.
 */
@Serializable
data class KeyboardChoice(
    val style: KeyboardStyle = KeyboardStyle.MATCHED, val custom: CustomKeys = CustomKeys(),
    val particles: Particles = Particles.SOFT, val themed: Boolean = true, val own: OwnColours = OwnColours(),
) {
    companion object {
        private fun store(context: Context) = JsonStore(context, "keyboard.json", serializer())
        fun load(context: Context) = store(context).load() ?: KeyboardChoice()
        fun save(context: Context, choice: KeyboardChoice) = store(context).save(choice)
    }
}

/** Ready-made « Sur mesure » looks, each dark or light (light: soft, never a glaring white). */
object Ambiances {
    class Ambiance(val name: String, val dark: CustomKeys, val light: CustomKeys)

    private fun keys(top: Long, bottom: Long, key: Long, special: Long, action: Long) =
        CustomKeys(top = top, bottom = bottom, key = key, special = special, action = action)

    val all = listOf(
        Ambiance("Océan", keys(0xFF0F2A3D, 0xFF08151F, 0xFF1C3A52, 0xFF25506E, 0xFF3BC9DB), keys(0xFFC4D7DE, 0xFFB1C7D1, 0xFFD6E3E8, 0xFFA5BFCB, 0xFF2E8FA3)),
        Ambiance("Aurore", keys(0xFF2A1838, 0xFF3A1E2C, 0xFF3A2A4A, 0xFF553A5E, 0xFFFF8FA3), keys(0xFFE0CCD5, 0xFFD3C0D8, 0xFFE8DAE0, 0xFFCDB6C6, 0xFFC6607E)),
        Ambiance("Forêt", keys(0xFF12241A, 0xFF0B1610, 0xFF1E3527, 0xFF2C4A36, 0xFF7FCB8A), keys(0xFFCDD8CA, 0xFFBDCCBB, 0xFFDBE3D8, 0xFFB5C6B1, 0xFF4F8A5B)),
        Ambiance("Lavande", keys(0xFF1E1A33, 0xFF15122A, 0xFF2C2648, 0xFF3E3563, 0xFFB39DFF), keys(0xFFD6D0E2, 0xFFC8C0DA, 0xFFE0DBEA, 0xFFC2B8D8, 0xFF7A62C2)),
        Ambiance("Braise", keys(0xFF2A1410, 0xFF180B08, 0xFF3A2018, 0xFF53301F, 0xFFFF8A4C), keys(0xFFE2CDC0, 0xFFD6BCAC, 0xFFE8DAD0, 0xFFD3B5A1, 0xFFC8643A)),
        Ambiance("Nuit", keys(0xFF111318, 0xFF0A0B0E, 0xFF1D2027, 0xFF2A2E38, 0xFF6AA8FF), keys(0xFFD0D3D9, 0xFFC4C8D0, 0xFFDCDFE4, 0xFFBEC3CC, 0xFF3F6FC0)),
        Ambiance("Sable", keys(0xFF2A2418, 0xFF1A160E, 0xFF3A3222, 0xFF4E4430, 0xFFE6B85C), keys(0xFFDFD6C2, 0xFFD3C8B0, 0xFFE6DFD0, 0xFFCDC0A2, 0xFFA8823A)),
        Ambiance("Corail", keys(0xFF2A1620, 0xFF1A0D14, 0xFF3D2230, 0xFF5A3044, 0xFFFF6F91), keys(0xFFE6CDD0, 0xFFDABCC2, 0xFFEADADC, 0xFFD6B3B9, 0xFFC24D6A)),
    )
}
