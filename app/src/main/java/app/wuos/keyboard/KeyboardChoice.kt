package app.wuos.keyboard

import android.content.Context
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import kotlinx.serialization.Serializable

/** The keyboard's style, always drawn in a theme's colours. */
enum class KeyboardStyle(val label: String) {
    MATCHED("Assorti"), TINTED("Teinté"), GRADIENT("Dégradé"), NEON("Néon"), PASTEL("Pastel"), CONTRAST("Contraste fort"), CUSTOM("Sur mesure"),
}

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

/**
 * The keyboard's own look: its style, and its colours ([theme] null: the
 * same as WuOS). In a small file of its own, written by Personnaliser and by
 * the keyboard (☺ held down), read each time the keyboard opens: the
 * keyboard runs apart from WuOS, so it never writes WuOS's settings.
 */
@Serializable
data class KeyboardChoice(val style: KeyboardStyle = KeyboardStyle.MATCHED, val theme: Prefs.Theme? = null, val custom: CustomKeys = CustomKeys()) {
    companion object {
        private fun store(context: Context) = JsonStore(context, "keyboard.json", serializer())
        fun load(context: Context) = store(context).load() ?: KeyboardChoice()
        fun save(context: Context, choice: KeyboardChoice) = store(context).save(choice)
    }
}
