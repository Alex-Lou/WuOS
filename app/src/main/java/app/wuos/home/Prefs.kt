package app.wuos.home

import kotlinx.serialization.Serializable

/**
 * What the settings screen changes. Defaults: everything shown, digital
 * clock as the phone sets it, dock of 4, original icons at normal size.
 */
@Serializable
data class Prefs(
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
    /** "Icônes WuOS": turquoise on night where the app has a monochrome drawing. */
    val wuIcons: Boolean = false,
) {
    enum class Clock { SYSTEM, H24, H12 }

    companion object {
        val DOCK_SIZES = listOf(4, 5)
    }
}
