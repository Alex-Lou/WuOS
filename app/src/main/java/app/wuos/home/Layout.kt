package app.wuos.home

import kotlinx.serialization.Serializable
import java.text.Normalizer

/*
 * How the apps are put away: the drawers (the "commode") and the dock.
 * Pure Kotlin, no Android: the screens show it, the store saves it, the
 * tests check it. Apps are known by their package name.
 */

/** An installed app, as the layout sees it. [category] is Android's (ApplicationInfo.category). */
data class AppInfo(val pkg: String, val label: String, val category: Int = Category.UNDEFINED)

/** Android's app categories (ApplicationInfo.CATEGORY_*), copied so this file stays plain Kotlin. */
object Category {
    const val UNDEFINED = -1
    const val GAME = 0
    const val AUDIO = 1
    const val VIDEO = 2
    const val IMAGE = 3
    const val SOCIAL = 4
    const val NEWS = 5
    const val MAPS = 6
    const val PRODUCTIVITY = 7
}

/** A drawer: a name, a colour (an index in the screens' palette) and the apps put in it. */
@Serializable
data class Drawer(val id: String, val name: String, val color: Int, val apps: List<String> = emptyList())

@Serializable
data class Layout(val drawers: List<Drawer> = emptyList(), val dock: List<String> = emptyList())

/** A drawer ready to show: the installed apps in it, by name. */
data class Shelf(val drawer: Drawer, val apps: List<AppInfo>)

const val DOCK_SIZE = 4

/** A first drawer to suggest: which apps go in it (Android's category, or words in the package name). */
private class Suggestion(val name: String, val color: Int, val categories: Set<Int>, val words: List<String> = emptyList())

private val suggestions = listOf(
    Suggestion(
        "Appels & messages", 1, setOf(Category.SOCIAL),
        listOf("dialer", "phone", "contacts", "messaging", "mms", "sms", "whatsapp", "telegram", "signal", "messenger", "mail", "gm"),
    ),
    Suggestion(
        "Argent", 2, emptySet(),
        listOf("bank", "banque", "paypal", "revolut", "lydia", "boursorama", "bnp", "creditagricole", "societegenerale", "lcl", "n26", "wise", "caisse", "fortuneo"),
    ),
    Suggestion("Photo & musique", 3, setOf(Category.AUDIO, Category.VIDEO, Category.IMAGE), listOf("camera", "gallery", "photos", "music", "spotify", "deezer")),
    Suggestion("Jeux", 4, setOf(Category.GAME)),
    Suggestion("Infos & cartes", 5, setOf(Category.NEWS, Category.MAPS), listOf("weather", "meteo", "maps")),
    Suggestion("Outils", 6, setOf(Category.PRODUCTIVITY), listOf("calculator", "calendar", "clock", "settings", "files")),
)

/**
 * The first layout: the [installed] apps (ours excepted: they have their own
 * drawer) sorted into suggested drawers; a suggestion nothing fits is left out.
 * What fits none stays in "Tout le reste". The dock starts with our first apps.
 */
fun seedLayout(installed: List<AppInfo>, ours: List<String>): Layout {
    val taken = mutableSetOf<String>()
    val drawers = suggestions.mapIndexedNotNull { i, s ->
        val apps = installed.filter { a ->
            a.pkg !in ours && a.pkg !in taken &&
                (a.category in s.categories || s.words.any { w -> a.pkg.split('.').any { part -> fits(part, w) } })
        }.map { it.pkg }
        taken += apps
        if (apps.isEmpty()) null else Drawer("d$i", s.name, s.color, apps)
    }
    val installedPkgs = installed.map { it.pkg }.toSet()
    return Layout(drawers, ours.filter { it in installedPkgs }.take(DOCK_SIZE))
}

/** A package name part fits a word: the same short word ("gm", "sms"), or containing a longer one ("protonmail"). */
private fun fits(part: String, word: String) = part == word || (word.length >= 4 && part.contains(word))

/** The drawers with their installed apps (an uninstalled app simply disappears from view). */
fun shelves(layout: Layout, installed: List<AppInfo>): List<Shelf> {
    val byPkg = installed.associateBy { it.pkg }
    return layout.drawers.map { d -> Shelf(d, d.apps.mapNotNull { byPkg[it] }.sortedBy { sortKey(it.label) }) }
}

/** "Tout le reste": installed apps in no drawer and not ours, by name. New apps land here. */
fun rest(layout: Layout, installed: List<AppInfo>, ours: List<String>): List<AppInfo> {
    val placed = layout.drawers.flatMap { it.apps }.toSet()
    return installed.filter { it.pkg !in placed && it.pkg !in ours }.sortedBy { sortKey(it.label) }
}

/** Puts [pkg] in the drawer [drawerId], or back in "Tout le reste" when null. */
fun moveApp(layout: Layout, pkg: String, drawerId: String?): Layout = layout.copy(
    drawers = layout.drawers.map { d ->
        val without = d.apps - pkg
        if (d.id == drawerId) d.copy(apps = without + pkg) else d.copy(apps = without)
    },
)

/** The drawer holding [pkg], if any. */
fun drawerOf(layout: Layout, pkg: String): Drawer? = layout.drawers.firstOrNull { pkg in it.apps }

fun addDrawer(layout: Layout, name: String, color: Int): Layout {
    val id = "d" + ((layout.drawers.mapNotNull { it.id.drop(1).toIntOrNull() }.maxOrNull() ?: -1) + 1)
    return layout.copy(drawers = layout.drawers + Drawer(id, name.trim(), color))
}

fun editDrawer(layout: Layout, id: String, name: String, color: Int): Layout =
    layout.copy(drawers = layout.drawers.map { if (it.id == id) it.copy(name = name.trim(), color = color) else it })

/** Removes the drawer; its apps go back to "Tout le reste" (nothing is uninstalled). */
fun deleteDrawer(layout: Layout, id: String): Layout = layout.copy(drawers = layout.drawers.filterNot { it.id == id })

/** Moves the drawer up (-1) or down (+1) in the commode. */
fun shiftDrawer(layout: Layout, id: String, by: Int): Layout {
    val list = layout.drawers.toMutableList()
    val from = list.indexOfFirst { it.id == id }
    val to = from + by
    if (from < 0 || to !in list.indices) return layout
    list.add(to, list.removeAt(from))
    return layout.copy(drawers = list)
}

/** Adds [pkg] to the dock, or takes it out if it is there. A full dock refuses (returns the same layout). */
fun toggleDock(layout: Layout, pkg: String): Layout = when {
    pkg in layout.dock -> layout.copy(dock = layout.dock - pkg)
    layout.dock.size >= DOCK_SIZE -> layout
    else -> layout.copy(dock = layout.dock + pkg)
}

/** Apps whose name matches [query], accents and case aside; names that start with it first. */
fun search(apps: List<AppInfo>, query: String): List<AppInfo> {
    val q = sortKey(query.trim())
    if (q.isEmpty()) return emptyList()
    return apps.filter { sortKey(it.label).contains(q) }
        .sortedWith(compareBy({ !sortKey(it.label).startsWith(q) }, { sortKey(it.label) }))
}

/** Lower case, no accents: "Écran" and "ecran" sort and match alike. */
fun sortKey(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
