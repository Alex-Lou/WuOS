package app.wuos.home

import kotlinx.serialization.Serializable
import java.text.Normalizer

/*
 * How the apps are put away: the drawers (the "commode"), the dock, the
 * hidden apps and how often each app is opened. Pure Kotlin, no Android:
 * the screens show it, the store saves it, the tests check it. Apps are
 * known by their package name.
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

/**
 * A drawer: a name, a colour (an index in the screens' palette) and its apps,
 * in the order shown. [auto]: the suggestion it was made from ("money"…), so
 * new apps of that kind land in it even once renamed; null for one you made.
 */
@Serializable
data class Drawer(val id: String, val name: String, val color: Int, val apps: List<String> = emptyList(), val auto: String? = null)

/**
 * [seen]: apps already put away once; only apps never seen are sorted
 * automatically, so an app you moved yourself stays where you put it.
 * [uses]: how many times each app was opened from WuOS.
 * [favorites]: the apps you pinned on the home, in your order.
 * [fresh]: apps installed since, not yet looked at ("Nouvelle app" card).
 * [free]: the home's free zone, cell by cell, [FREE_COLUMNS] a row; null:
 * an empty cell (an app stays where it was put, the holes too).
 */
@Serializable
data class Layout(
    val drawers: List<Drawer> = emptyList(),
    val dock: List<String> = emptyList(),
    val seen: Set<String> = emptySet(),
    val hidden: Set<String> = emptySet(),
    val uses: Map<String, Int> = emptyMap(),
    val favorites: List<String> = emptyList(),
    val fresh: List<String> = emptyList(),
    val free: List<String?> = emptyList(),
)

/** At most two rows of favourites on the home. */
const val FAVORITES_MAX = 8

/** The dock grows with what is put in it, up to this; it starts with [DOCK_START]. */
const val DOCK_MAX = 6
const val DOCK_START = 4

/** The free zone's rows: as wide as the favourites' grid. */
const val FREE_COLUMNS = 4

/** A drawer ready to show: its installed, visible apps, in its order. */
data class Shelf(val drawer: Drawer, val apps: List<AppInfo>)

/** A drawer to suggest: which apps go in it (Android's category, or words in the package name). */
private class Suggestion(val key: String, val name: String, val color: Int, val categories: Set<Int>, val words: List<String> = emptyList())

private val suggestions = listOf(
    Suggestion(
        "calls", "Appels & messages", 1, setOf(Category.SOCIAL),
        listOf("dialer", "phone", "contacts", "messaging", "mms", "sms", "whatsapp", "telegram", "signal", "messenger", "thoughtcrime"),
    ),
    Suggestion(
        "mail", "Mails", 0, emptySet(),
        listOf("gm", "mail", "protonmail", "outlook", "tutanota", "tuta", "k9", "fairemail", "thunderbird", "yahoo"),
    ),
    Suggestion(
        "money", "Argent", 2, emptySet(),
        listOf(
            // Everywhere
            "bank", "banco", "banca", "banque", "paypal", "revolut", "n26", "wise", "transferwise", "bizum", "lydia", "wallet", "bunq",
            // Spain
            "bbva", "santander", "caixabank", "lacaixa", "imagin", "sabadell", "bancsabadell", "bankinter", "openbank", "ing", "ingdirect",
            "unicaja", "abanca", "kutxabank", "ibercaja", "cajamar", "evo", "myinvestor",
            // France
            "boursorama", "bnp", "bnpparibas", "creditagricole", "societegenerale", "lcl", "caisse", "fortuneo", "creditmutuel", "cic",
            "laposte", "labanquepostale", "hellobank", "shine", "qonto",
        ),
    ),
    Suggestion("media", "Photo & musique", 3, setOf(Category.AUDIO, Category.VIDEO, Category.IMAGE), listOf("camera", "gallery", "photos", "music", "spotify", "deezer")),
    Suggestion("games", "Jeux", 4, setOf(Category.GAME), listOf("steam", "valvesoftware", "epicgames")),
    Suggestion("info", "Infos & cartes", 5, setOf(Category.NEWS, Category.MAPS), listOf("weather", "meteo", "maps")),
    Suggestion("tools", "Outils", 6, setOf(Category.PRODUCTIVITY), listOf("calculator", "calendar", "clock", "settings", "files")),
)

/** A package name part fits a word: the same short word ("gm", "ing"), or containing a longer one ("protonmail"). */
private fun fits(part: String, word: String) = part == word || (word.length >= 4 && part.contains(word))

/** The first suggestion an app fits (words first: "Gmail" is SOCIAL for Android, but a mail app for us). */
private fun suggestionFor(app: AppInfo): Suggestion? {
    val parts = app.pkg.lowercase().split('.')
    return suggestions.firstOrNull { s -> s.words.any { w -> parts.any { fits(it, w) } } }
        ?: suggestions.firstOrNull { app.category in it.categories }
}

/**
 * Puts away the apps never seen before: each in the drawer of its kind,
 * made if missing (in the suggestions' order); what fits nothing stays in
 * "Tout le reste". Ours are skipped (they have their own drawer). Run at
 * each start and each install; the very first run also fills the dock
 * with the installed apps of [firstDock], in its order. Apps already in a
 * drawer only get marked as seen. Apps installed after the first run are
 * also added to [Layout.fresh], ours included.
 */
fun placeNew(
    layout: Layout,
    installed: List<AppInfo>,
    ours: List<String>,
    dockSize: Int,
    firstDock: List<String> = ours,
    firstFavorites: List<String> = emptyList(),
): Layout {
    val firstRun = layout.seen.isEmpty()
    val placed = layout.drawers.flatMap { it.apps }.toSet()
    val fresh = installed.filter { it.pkg !in layout.seen && it.pkg !in placed && it.pkg !in ours }
    val drawers = layout.drawers.toMutableList()
    for (s in suggestions) {
        val apps = fresh.filter { suggestionFor(it) === s }.sortedBy { sortKey(it.label) }.map { it.pkg }
        if (apps.isEmpty()) continue
        // An older drawer with the same name counts as the suggestion's (layouts saved before [Drawer.auto]).
        val i = drawers.indexOfFirst { it.auto == s.key || (it.auto == null && it.name == s.name) }
        if (i >= 0) {
            drawers[i] = drawers[i].copy(apps = drawers[i].apps + apps, auto = s.key)
        } else {
            drawers += Drawer(nextId(drawers), s.name, s.color, apps, s.key)
        }
    }
    val installedPkgs = installed.map { it.pkg }.toSet()
    val dock = if (firstRun && layout.dock.isEmpty()) firstDock.filter { it in installedPkgs }.distinct().take(dockSize) else layout.dock
    val arrived = if (firstRun) emptyList() else installed.map { it.pkg }.filter { it !in layout.seen && it !in layout.fresh }
    return layout.copy(
        fresh = (layout.fresh + arrived).filter { it in installedPkgs },
        drawers = drawers,
        dock = dock,
        favorites = if (firstRun && layout.favorites.isEmpty()) {
            firstFavorites.filter { it in installedPkgs && it !in dock }.distinct().take(FAVORITES_MAX)
        } else {
            layout.favorites
        },
        seen = layout.seen + installedPkgs,
    )
}

/**
 * The camera joins the dock, once (the shortcuts' bar is gone): at the
 * end if there is room; a full dock stays as it is. It leaves the
 * favourites and the free zone.
 */
fun dockCamera(layout: Layout, camera: String): Layout {
    if (camera in layout.dock || layout.dock.size >= DOCK_MAX) return layout
    return layout.copy(dock = layout.dock + camera, favorites = layout.favorites - camera, free = layout.free.without(camera))
}

/** The maker's [camera] in the dock becomes WuOS's own [wuCamera], at the same spot; with none there, it is added. */
fun useWuCamera(layout: Layout, camera: String?, wuCamera: String): Layout {
    if (wuCamera in layout.dock) return layout
    val at = if (camera == null) -1 else layout.dock.indexOf(camera)
    if (at < 0) return dockCamera(layout, wuCamera)
    val dock = layout.dock.toMutableList().also { it[at] = wuCamera }
    return layout.copy(dock = dock, favorites = layout.favorites - wuCamera, free = layout.free.without(wuCamera))
}

/** Starts the sorting afresh (drawers rebuilt from the suggestions); dock, hidden apps and uses are kept. */
fun resort(layout: Layout, installed: List<AppInfo>, ours: List<String>, dockSize: Int): Layout =
    placeNew(layout.copy(drawers = emptyList(), seen = emptySet()), installed, ours, dockSize).copy(dock = layout.dock)

private fun nextId(drawers: List<Drawer>) =
    "d" + ((drawers.mapNotNull { it.id.drop(1).toIntOrNull() }.maxOrNull() ?: -1) + 1)

/** The drawers with their installed, visible apps, in the order you gave them. */
fun shelves(layout: Layout, installed: List<AppInfo>): List<Shelf> {
    val byPkg = installed.associateBy { it.pkg }
    return layout.drawers.map { d -> Shelf(d, d.apps.filter { it !in layout.hidden }.mapNotNull { byPkg[it] }) }
}

/** Every visible installed app, by name, whatever its drawer: the whole list at once. */
fun everything(layout: Layout, installed: List<AppInfo>): List<AppInfo> =
    installed.filter { it.pkg !in layout.hidden }.sortedBy { sortKey(it.label) }

/** "Tout le reste": visible installed apps in no drawer and not ours, by name. */
fun rest(layout: Layout, installed: List<AppInfo>, ours: List<String>): List<AppInfo> {
    val placed = layout.drawers.flatMap { it.apps }.toSet()
    return installed.filter { it.pkg !in placed && it.pkg !in ours && it.pkg !in layout.hidden }.sortedBy { sortKey(it.label) }
}

/**
 * The most opened visible apps (at least once), most opened first, at most
 * [count]. Apps already on the home (favourites, dock) are left out.
 */
fun frequent(layout: Layout, installed: List<AppInfo>, count: Int): List<AppInfo> =
    installed.filter {
        (layout.uses[it.pkg] ?: 0) > 0 && it.pkg !in layout.hidden && it.pkg !in layout.favorites && it.pkg !in layout.dock && it.pkg !in layout.free
    }
        .sortedWith(compareByDescending<AppInfo> { layout.uses[it.pkg] }.thenBy { sortKey(it.label) })
        .take(count)

fun recordLaunch(layout: Layout, pkg: String): Layout =
    layout.copy(uses = layout.uses + (pkg to (layout.uses[pkg] ?: 0) + 1))

fun forgetUses(layout: Layout): Layout = layout.copy(uses = emptyMap())

/** Hides the app from the drawers (it stays installed, and findable by search), or shows it again. */
fun toggleHidden(layout: Layout, pkg: String): Layout =
    layout.copy(hidden = if (pkg in layout.hidden) layout.hidden - pkg else layout.hidden + pkg)

/** Puts [pkg] in the drawer [drawerId] (at its end), or back in "Tout le reste" when null. */
fun moveApp(layout: Layout, pkg: String, drawerId: String?): Layout = layout.copy(
    drawers = layout.drawers.map { d ->
        val without = d.apps - pkg
        if (d.id == drawerId) d.copy(apps = without + pkg) else d.copy(apps = without)
    },
)

/**
 * The drawer's new order, as dragged on screen ([shown]: its visible apps).
 * Apps not shown (uninstalled, hidden) keep their place at the end.
 */
fun reorderDrawer(layout: Layout, drawerId: String, shown: List<String>): Layout = layout.copy(
    drawers = layout.drawers.map { d -> if (d.id == drawerId) d.copy(apps = shown + (d.apps - shown.toSet())) else d },
)

/** The favourites still installed, in your order. */
fun favorites(layout: Layout, installed: List<AppInfo>): List<AppInfo> {
    val byPkg = installed.associateBy { it.pkg }
    return layout.favorites.mapNotNull { byPkg[it] }
}

/** Pins [pkg] on the home (at the end), or unpins it. A full row refuses (returns the same layout). */
fun toggleFavorite(layout: Layout, pkg: String): Layout = when {
    pkg in layout.favorites -> layout.copy(favorites = layout.favorites - pkg)
    layout.favorites.size >= FAVORITES_MAX -> layout
    else -> layout.copy(favorites = layout.favorites + pkg, free = layout.free.without(pkg))
}

/** The favourites' new order, as dragged on screen. */
fun reorderFavorites(layout: Layout, shown: List<String>): Layout =
    layout.copy(favorites = shown + (layout.favorites - shown.toSet()))

/** Off the home: out of the favourites, the dock and the free zone (it stays in its drawer). */
fun offHome(layout: Layout, pkg: String): Layout =
    layout.copy(favorites = layout.favorites - pkg, dock = layout.dock - pkg, free = layout.free.without(pkg))

/** Not suggested in « Souvent utilisées » any more: its count starts again from zero. */
fun forgetUse(layout: Layout, pkg: String): Layout = layout.copy(uses = layout.uses - pkg)

/** The dock's new order, as dragged on screen. */
fun reorderDock(layout: Layout, shown: List<String>): Layout = layout.copy(dock = shown + (layout.dock - shown.toSet()))

/** The "Nouvelle app" card was answered (or the app is gone). */
fun dismissFresh(layout: Layout, pkg: String): Layout = layout.copy(fresh = layout.fresh - pkg)

/**
 * [pkg] dropped on the favourites, before the one at [index] (the end if
 * past it). Already there: it moves. Coming from the dock: it leaves it.
 * A full row refuses (returns the same layout).
 */
fun dropOnFavorites(layout: Layout, pkg: String, index: Int): Layout {
    val others = layout.favorites - pkg
    if (pkg !in layout.favorites && others.size >= FAVORITES_MAX) return layout
    val favorites = others.toMutableList().apply { add(index.coerceIn(0, size), pkg) }
    return layout.copy(favorites = favorites, dock = layout.dock - pkg, free = layout.free.without(pkg))
}

/**
 * [pkg] dropped on the dock at [index]. Already there: it moves. Room
 * left: it goes in at [index]. Full: it takes the place of the app at
 * [index], which goes where [pkg] was (they swap, in the favourites or
 * the free zone); from a drawer, at the end of the favourites if there is
 * room, else in the free zone: it never leaves the home. The app leaves
 * the favourites and the free zone when it joins the dock.
 */
fun dropOnDock(layout: Layout, pkg: String, index: Int, dockSize: Int): Layout {
    val dock = layout.dock
    if (pkg in dock) {
        val others = dock - pkg
        return layout.copy(dock = others.toMutableList().apply { add(index.coerceIn(0, size), pkg) })
    }
    if (dock.size < dockSize) {
        return layout.copy(
            dock = dock.toMutableList().apply { add(index.coerceIn(0, size), pkg) },
            favorites = layout.favorites - pkg, free = layout.free.without(pkg),
        )
    }
    if (dock.isEmpty()) return layout
    val at = index.coerceIn(0, dock.size - 1)
    val replaced = dock[at]
    val newDock = dock.toMutableList().apply { this[at] = pkg }
    val favIndex = layout.favorites.indexOf(pkg)
    val freeIndex = layout.free.indexOf(pkg)
    return when {
        favIndex >= 0 -> layout.copy(dock = newDock, favorites = layout.favorites.toMutableList().apply { this[favIndex] = replaced })
        freeIndex >= 0 -> layout.copy(dock = newDock, free = layout.free.toMutableList().apply { this[freeIndex] = replaced })
        layout.favorites.size < FAVORITES_MAX -> layout.copy(dock = newDock, favorites = layout.favorites + replaced)
        else -> dropOnFree(layout.copy(dock = newDock), replaced, null)
    }
}

/**
 * [pkg] put in the free zone at [cell] (null: the first empty cell),
 * taken from wherever it was on the home. An app already in that cell
 * swaps with it: it goes to [pkg]'s old cell, or the first empty one.
 * Empty cells at the end are not kept (the home always shows a free row).
 */
fun dropOnFree(layout: Layout, pkg: String, cell: Int?): Layout {
    val old = layout.free.indexOf(pkg)
    val free = layout.free.map { if (it == pkg) null else it }.toMutableList()
    fun firstEmpty() = free.indexOf(null).let { if (it < 0) free.size else it }
    fun put(i: Int, p: String) {
        while (free.size <= i) free.add(null)
        free[i] = p
    }
    // At most one row past the last one (where the home shows its empty row).
    val at = (cell ?: firstEmpty()).coerceIn(0, free.size + FREE_COLUMNS - 1)
    val there = free.getOrNull(at)
    put(at, pkg)
    if (there != null) put(if (old >= 0) old else firstEmpty(), there)
    return layout.copy(favorites = layout.favorites - pkg, dock = layout.dock - pkg, free = free.dropLastWhile { it == null })
}

/** The app's menu: out of the free zone (its cell left empty), or into its first empty cell. */
fun toggleFree(layout: Layout, pkg: String): Layout =
    if (pkg in layout.free) layout.copy(free = layout.free.without(pkg)) else dropOnFree(layout, pkg, null)

/** The free zone without [pkg] (its cell left empty), and no empty cells at its end. */
private fun List<String?>.without(pkg: String): List<String?> =
    if (pkg !in this) this else map { if (it == pkg) null else it }.dropLastWhile { it == null }

/** The drawer holding [pkg], if any. */
fun drawerOf(layout: Layout, pkg: String): Drawer? = layout.drawers.firstOrNull { pkg in it.apps }

fun addDrawer(layout: Layout, name: String, color: Int): Layout =
    layout.copy(drawers = layout.drawers + Drawer(nextId(layout.drawers), name.trim(), color))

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
fun toggleDock(layout: Layout, pkg: String, dockSize: Int): Layout = when {
    pkg in layout.dock -> layout.copy(dock = layout.dock - pkg)
    layout.dock.size >= dockSize -> layout
    else -> layout.copy(dock = layout.dock + pkg, free = layout.free.without(pkg))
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
