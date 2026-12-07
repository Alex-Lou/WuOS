package app.wuos.assist

import app.wuos.apps.Family
import app.wuos.apps.OwnApp
import app.wuos.home.AppInfo
import app.wuos.home.search
import app.wuos.phone.Person
import app.wuos.phone.PhoneText

/**
 * What the assistant finds for what is typed, kept apart from the screen so it can be
 * tested on its own. Apps use the home's own search (accents and capitals aside, names
 * that start with it first), so the assistant finds exactly what the home would.
 */
object AssistSearch {
    const val MAX_APPS = 8
    const val MAX_CONTACTS = 5

    /** How a found app opens: its own window, a screen inside the home, or an installed app. */
    enum class Opening { OWN_WINDOW, IN_HOME, INSTALLED }

    /** The phone's apps plus WuOS's own (Mail, Agenda, Téléphone…), each once. */
    fun everyApp(installed: List<AppInfo>): List<AppInfo> = (Family.ownScreenApps + installed).distinctBy { it.pkg }

    /** The apps for [query], best first; nothing for an empty field. */
    fun apps(all: List<AppInfo>, query: String, max: Int = MAX_APPS): List<AppInfo> = search(all, query).take(max)

    /**
     * The contacts for [query] (name, or two digits or more of a number): those whose name
     * starts with it first, then a word of their name, then anywhere. Nothing for an empty field.
     */
    fun contacts(people: List<Person>, query: String, max: Int = MAX_CONTACTS): List<Person> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val folded = PhoneText.fold(q)
        // sortedBy is stable: within a rank, the contacts keep their alphabetical order.
        return PhoneText.search(people, q).sortedBy { rank(PhoneText.fold(it.name), folded) }.take(max)
    }

    /** 0: the name starts with it; 1: one of its words does; 2: elsewhere (or a number). */
    internal fun rank(name: String, query: String): Int = when {
        name.startsWith(query) -> 0
        name.split(' ', '-', '\'').any { it.startsWith(query) } -> 1
        else -> 2
    }

    fun opening(pkg: String): Opening = when {
        OwnApp.ofPkg(pkg) != null -> Opening.OWN_WINDOW
        pkg in Family.ownScreens -> Opening.IN_HOME
        else -> Opening.INSTALLED
    }
}
