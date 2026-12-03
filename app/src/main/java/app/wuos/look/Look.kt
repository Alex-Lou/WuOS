package app.wuos.look

import androidx.compose.ui.graphics.toArgb
import app.wuos.R
import app.wuos.home.Prefs
import app.wuos.ui.palette

/**
 * WuOS's look as our other apps read it (MemoClock, Fold-Up, Kit-nNote,
 * MemoCat, MemoChat…): the theme's colours, already with the main colour
 * chosen, and the fonts. Contract v1, see docs/famille.md. Plain Kotlin, tested.
 */
object Look {
    const val VERSION = 1

    /** The columns of content://app.wuos.look/look, in order. Colours are ARGB ints. */
    val COLORS = listOf("bg", "elev1", "elev2", "elev3", "surface", "text", "text2", "muted", "accent", "accent2", "onAccent", "danger", "line", "bg2")
    val COLUMNS = listOf("version", "theme", "light") + COLORS + listOf("font", "digits", "weightBoost")

    /** One row, the values in [COLUMNS]' order. */
    fun row(prefs: Prefs): List<Any> {
        val p = prefs.palette()
        // bg2: the background's gradient end, the same as bg for a plain one (added in v1, optional to read).
        val colors = listOf(p.bg, p.elev1, p.elev2, p.elev3, p.surface, p.text, p.text2, p.muted, p.accent, p.accent2, p.onAccent, p.danger, p.line, p.bg2 ?: p.bg).map { it.toArgb() }
        return listOf(VERSION, prefs.theme.name, if (p.light) 1 else 0) + colors + listOf(prefs.font.name, prefs.digits.name, prefs.weight.boost)
    }

    /**
     * The file of a font (its regular weight; a variable file holds every
     * weight): [forText] the text's, else the numbers'. The same choices as
     * Fonts.of in WuOS.
     */
    fun fontRes(choice: Prefs.FontChoice, forText: Boolean): Int = when (choice) {
        Prefs.FontChoice.WUOS -> if (forText) R.font.inter_regular else R.font.space_grotesk_medium
        Prefs.FontChoice.ROUND -> R.font.nunito
        Prefs.FontChoice.SOFT -> R.font.quicksand
        Prefs.FontChoice.COMFY -> R.font.comfortaa
        Prefs.FontChoice.ELEGANT -> R.font.playfairdisplay
        Prefs.FontChoice.HANDWRITTEN -> R.font.caveat
        Prefs.FontChoice.TECHNO -> R.font.orbitron
        Prefs.FontChoice.FREDOKA -> R.font.fredoka
        Prefs.FontChoice.BALOO -> R.font.baloo
        Prefs.FontChoice.VARELA -> R.font.varelaround
        Prefs.FontChoice.OUTFIT -> R.font.outfit
        Prefs.FontChoice.SORA -> R.font.sora
        Prefs.FontChoice.LEXEND -> R.font.lexend
        Prefs.FontChoice.MANROPE -> R.font.manrope
        Prefs.FontChoice.LORA -> R.font.lora
        Prefs.FontChoice.FRAUNCES -> R.font.fraunces
        Prefs.FontChoice.DM_SERIF -> R.font.dmserifdisplay
        Prefs.FontChoice.DANCING -> R.font.dancingscript
        Prefs.FontChoice.PACIFICO -> R.font.pacifico
        Prefs.FontChoice.RIGHTEOUS -> R.font.righteous
        Prefs.FontChoice.BUNGEE -> R.font.bungee
    }
}
