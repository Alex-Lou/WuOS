package app.wuos.mail

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * WuMail's own settings, on the phone: its look (WuOS's theme, or dark, or
 * light), how the bin and the junk folder empty themselves, and what a
 * swipe on a mail does. Compose state: a change redraws at once.
 */
class MailLook(context: Context) {
    enum class Mode { OS, DARK, LIGHT }
    enum class Right { ARCHIVE, READ }
    enum class Left { TRASH, JUNK }

    private val prefs = context.applicationContext.getSharedPreferences("mail_look", Context.MODE_PRIVATE)

    var mode by mutableStateOf(enumOr(prefs.getString("mode", null), Mode.OS)); private set
    var cleanTrash by mutableStateOf(prefs.getBoolean("cleanTrash", true)); private set
    var cleanJunk by mutableStateOf(prefs.getBoolean("cleanJunk", true)); private set
    /** Hide codes, passwords, IBANs, cards and keys in a mail until the reader agrees. On by default. */
    var hideSensitive by mutableStateOf(prefs.getBoolean("hideSensitive", true)); private set
    var days by mutableStateOf(prefs.getInt("days", 30).takeIf { it in DAYS } ?: 30); private set
    var right by mutableStateOf(enumOr(prefs.getString("right", null), Right.ARCHIVE)); private set
    var left by mutableStateOf(enumOr(prefs.getString("left", null), Left.TRASH)); private set

    fun mode(v: Mode) { mode = v; prefs.edit().putString("mode", v.name).apply() }
    fun cleanTrash(v: Boolean) { cleanTrash = v; prefs.edit().putBoolean("cleanTrash", v).apply() }
    fun cleanJunk(v: Boolean) { cleanJunk = v; prefs.edit().putBoolean("cleanJunk", v).apply() }
    fun hideSensitive(v: Boolean) { hideSensitive = v; prefs.edit().putBoolean("hideSensitive", v).apply() }
    fun days(v: Int) { days = v; prefs.edit().putInt("days", v).apply() }
    fun right(v: Right) { right = v; prefs.edit().putString("right", v.name).apply() }
    fun left(v: Left) { left = v; prefs.edit().putString("left", v.name).apply() }

    companion object {
        val DAYS = listOf(7, 15, 30)
        private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
            runCatching { enumValueOf<E>(name!!) }.getOrDefault(default)
    }
}

/**
 * The bin and the junk folder empty themselves: a mail goes for good [days]
 * after WuMail first saw it there (the server does not say when a mail was
 * put in a folder, so the phone notes it). Without Android: tested (BinTest).
 */
object Bin {
    const val DAY = 24L * 60 * 60 * 1000

    /** What is in the folder now ([ids]) against what was noted ([seen], id → first seen): the new notes, and the mails whose time is up. */
    fun sweep(seen: Map<String, Long>, ids: Collection<String>, now: Long, days: Int): Pair<Map<String, Long>, List<String>> {
        val notes = ids.associateWith { seen[it] ?: now }
        val due = notes.filter { (_, at) -> now - at >= days * DAY }.keys.toList()
        return notes - due.toSet() to due
    }

    /** The whole days left before a mail first seen at [at] goes (at least 0). */
    fun left(at: Long?, now: Long, days: Int): Int =
        if (at == null) days else maxOf(0, days - ((now - at) / DAY).toInt())
}
