package app.wuos.ui

/**
 * The pages of Réglages' window ([SettingsWindow]): Réglages itself, and what
 * it opens. [back] is where Back goes from each; null on Réglages itself (Back
 * then closes the window, back to the home). Pure rule, tested.
 */
enum class SettingsPage {
    MAIN, CUSTOMIZE, SECURITY, LABYRINTH, REPORT, APPS, TOWER;

    val back: SettingsPage?
        get() = when (this) {
            MAIN -> null
            // The labyrinth and the report open from the security console: back to it.
            LABYRINTH, REPORT -> SECURITY
            CUSTOMIZE, SECURITY, APPS, TOWER -> MAIN
        }
}
