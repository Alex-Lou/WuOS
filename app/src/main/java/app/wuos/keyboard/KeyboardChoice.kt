package app.wuos.keyboard

import android.content.Context
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import kotlinx.serialization.Serializable

/** The keyboard's style, always drawn in a theme's colours. */
enum class KeyboardStyle(val label: String) {
    MATCHED("Assorti"), TINTED("Teinté"), GRADIENT("Dégradé"), NEON("Néon"), PASTEL("Pastel"), CONTRAST("Contraste fort"),
}

/**
 * The keyboard's own look: its style, and its colours ([theme] null: the
 * same as WuOS). In a small file of its own, written by Personnaliser and by
 * the keyboard (☺ held down), read each time the keyboard opens: the
 * keyboard runs apart from WuOS, so it never writes WuOS's settings.
 */
@Serializable
data class KeyboardChoice(val style: KeyboardStyle = KeyboardStyle.MATCHED, val theme: Prefs.Theme? = null) {
    companion object {
        private fun store(context: Context) = JsonStore(context, "keyboard.json", serializer())
        fun load(context: Context) = store(context).load() ?: KeyboardChoice()
        fun save(context: Context, choice: KeyboardChoice) = store(context).save(choice)
    }
}
