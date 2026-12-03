package app.wuos.home

import kotlinx.serialization.Serializable

/**
 * What the settings screen changes. Defaults: the Braise theme, everything
 * shown, digital clock as the phone sets it, dock of 4, original icons at
 * normal size.
 */
@Serializable
data class Prefs(
    val theme: Theme = Theme.BRAISE,
    val showAlarm: Boolean = true,
    val showStorage: Boolean = true,
    val showShortcuts: Boolean = true,
    val showFrequent: Boolean = true,
    val showFavorites: Boolean = true,
    val clock: Clock = Clock.SYSTEM,
    /** Hands instead of digits (the ⇄ button on the home). */
    val analogClock: Boolean = false,
    val dockSize: Int = 4,
    val bigIcons: Boolean = false,
    /** "Icônes WuOS": the app's monochrome drawing in the theme's accent, where it has one. */
    val wuIcons: Boolean = false,
    /** The screen turns off: WuOS comes back in front (not during a call), so waking up shows it. */
    val backOnWake: Boolean = true,
) {
    enum class Clock { SYSTEM, H24, H12 }

    /** Braise (warm rose and amber), Nébuleuse (Kit-nNote's night), Papier (light), CybWu (turquoise night). */
    enum class Theme { BRAISE, NEBULA, PAPER, CYBWU }

    companion object {
        val DOCK_SIZES = listOf(4, 5)
    }
}
