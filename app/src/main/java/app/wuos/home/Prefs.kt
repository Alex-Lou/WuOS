package app.wuos.home

import kotlinx.serialization.Serializable

/** What the settings screen changes. Defaults: everything shown, system clock, dock of 4, normal icons. */
@Serializable
data class Prefs(
    val showAlarm: Boolean = true,
    val showStorage: Boolean = true,
    val showShortcuts: Boolean = true,
    val showFrequent: Boolean = true,
    val clock: Clock = Clock.SYSTEM,
    val dockSize: Int = 4,
    val bigIcons: Boolean = false,
) {
    enum class Clock { SYSTEM, H24, H12 }

    companion object {
        val DOCK_SIZES = listOf(4, 5)
    }
}
