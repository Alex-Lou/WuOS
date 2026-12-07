package app.wuos.panel

import kotlinx.serialization.Serializable

/**
 * The Bouclier's settings (shield.json, beside tools.json). Never a name
 * that was asked or blocked: only counts.
 */
@Serializable
data class ShieldPrefs(
    /** Switched on by the person: brought back when WuOS starts again (until switched off). */
    val enabled: Boolean = false,
    /** Apps left outside the Bouclier (their package names). WuOS always is. */
    val excluded: Set<String> = emptySet(),
    /** When the list was last downloaded (ms), 0: never. */
    val listUpdatedAt: Long = 0,
    /** Blocked since the Bouclier was switched on, and today (the day as epoch days). */
    val blockedTotal: Long = 0,
    val blockedDay: Long = 0,
    val blockedToday: Long = 0,
    /** Apps whose DNS questions all get « no such name » (« Internet coupé »): never also in [excluded]. */
    val cut: Set<String> = emptySet(),
) {
    // An app is either outside the Bouclier or cut, never both: an app outside never asks the
    // tunnel anything, so its cut could not work. Choosing one undoes the other.
    fun withExcluded(pkg: String, out: Boolean) = if (out) copy(excluded = excluded + pkg, cut = cut - pkg) else copy(excluded = excluded - pkg)

    fun withCut(pkg: String, on: Boolean) = if (on) copy(cut = cut + pkg, excluded = excluded - pkg) else copy(cut = cut - pkg)
}
