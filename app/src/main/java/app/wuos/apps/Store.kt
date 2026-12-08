package app.wuos.apps

/**
 * Wu Store's choices, in plain Kotlin (tested): each app's state chip, the
 * home's sections, and what « install this older build » really takes.
 * The screens ([app.wuos.ui.StoreScreen]) and the work ([StoreModel]) only
 * follow what is decided here.
 */
object Store {
    /** WuPad, the keyboard on its own: on our server only (apps.memocat.fr/wupad). */
    const val WUPAD = "app.wupad"

    /** WuLink, WuOS's companion on the PC (Windows): a download link, not an app for the phone. */
    const val WULINK_FOLDER = "wulink"
    const val WULINK_EXE = "${Catalog.VPS}/$WULINK_FOLDER/WuLink.exe"
    const val WULINK_SETUP = "${Catalog.VPS}/$WULINK_FOLDER/WuLink-Setup.exe"

    /** The installer when the server has one, else the program itself. */
    fun wulinkUrl(setupThere: Boolean): String = if (setupThere) WULINK_SETUP else WULINK_EXE

    /** The chip on each card. */
    enum class Chip(val label: String) { INSTALLED("Installée"), UPDATE("Mise à jour dispo"), MISSING("Pas installée") }

    fun chip(installed: Boolean, update: Boolean): Chip = when {
        !installed -> Chip.MISSING
        update -> Chip.UPDATE
        else -> Chip.INSTALLED
    }

    /** The home's sections, in this order. */
    enum class Section(val title: String) { UPDATES("Mises à jour"), INSTALLED("Installées"), DISCOVER("À découvrir") }

    fun sectionOf(chip: Chip): Section = when (chip) {
        Chip.UPDATE -> Section.UPDATES
        Chip.INSTALLED -> Section.INSTALLED
        Chip.MISSING -> Section.DISCOVER
    }

    /** [items] grouped in [Section]'s order, each keeping the list's order; empty sections left out. */
    fun <T> sections(items: List<T>, chipOf: (T) -> Chip): List<Pair<Section, List<T>>> {
        val by = items.groupBy { sectionOf(chipOf(it)) }
        return Section.entries.mapNotNull { s -> by[s]?.takeIf { it.isNotEmpty() }?.let { s to it } }
    }

    /**
     * What installing build [target] takes, with [installedCode] the build on
     * the phone (null: not installed). Android refuses to go back to an older
     * build for an ordinary installer: the app must be uninstalled first (its
     * data lost). Never for WuOS itself ([self]): it is the home that would do it.
     */
    enum class Rollback { INSTALL, UPDATE, CURRENT, UNINSTALL_FIRST, REFUSED }

    fun rollback(target: PastVersion, installedCode: Long?, self: Boolean): Rollback = when {
        self || !target.isApk -> Rollback.REFUSED
        installedCode == null -> Rollback.INSTALL
        target.build > installedCode -> Rollback.UPDATE
        target.build.toLong() == installedCode -> Rollback.CURRENT
        else -> Rollback.UNINSTALL_FIRST
    }

    /** Said before going back, honestly: then a confirmation. */
    const val ROLLBACK_WARNING =
        "Revenir à une version précédente demande de désinstaller d'abord (les données de l'app seront perdues)."

    /**
     * After Android's « Désinstaller ? » for a going back: the app is gone →
     * install the older build; still there after [GRACE_MS] back on the store →
     * the user said no, nothing more is done; otherwise wait a little more.
     */
    enum class AfterUninstall { INSTALL, WAIT, CANCELLED }

    const val GRACE_MS = 3_000L

    fun afterUninstall(stillInstalled: Boolean, backSinceMs: Long): AfterUninstall = when {
        !stillInstalled -> AfterUninstall.INSTALL
        backSinceMs >= GRACE_MS -> AfterUninstall.CANCELLED
        else -> AfterUninstall.WAIT
    }

    /**
     * A release's tag as people read it: « v1.4.2-build.25 » → « 1.4.2 (build 25) »,
     * « messenger-v1.3.0 » → « 1.3.0 », « build-12 » → « build 12 ».
     */
    fun tagLine(tag: String?): String? {
        if (tag.isNullOrBlank()) return null
        Regex("""^v?(.*)-build\.(\d+)$""").find(tag)?.let { m ->
            return versionLine(m.groupValues[1].replace(Regex("""^\D*"""), "").takeIf { it.isNotBlank() && it != "0" }, m.groupValues[2].toLongOrNull())
        }
        Regex("""^build-(\d+)$""").find(tag)?.let { return versionLine(null, it.groupValues[1].toLongOrNull()) }
        return InstallFlow.version(tag)
    }

    /** « 1.4.2 (build 25) », « 1.4.2 », « build 25 », or null when nothing is known. */
    fun versionLine(version: String?, build: Long?): String? = when {
        version != null && build != null && build > 0 -> "$version (build $build)"
        version != null -> version
        build != null && build > 0 -> "build $build"
        else -> null
    }
}
