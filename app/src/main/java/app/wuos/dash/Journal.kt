package app.wuos.dash

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * WuOS's own journal, for Dash: what WuOS does (calls, SMS, updates, the
 * console's link, crashes), live. On the phone only, never sent: the last
 * [MAX] lines in memory and in a file of WuOS (kept across restarts).
 * Written from any thread (services, receivers, a crash): synchronized.
 * The format is plain Kotlin, tested (JournalTest).
 */
object Journal {
    enum class Level { INFO, WARN, ERROR }

    data class Entry(val at: Long, val level: Level, val source: String, val text: String)

    const val MAX = 500
    private const val FILE = "journal.txt"

    private val lock = Any()
    private var file: File? = null
    /** Lines appended to the file since it was last rewritten. */
    private var appended = 0

    private val all = MutableStateFlow<List<Entry>>(emptyList())
    /** The entries, oldest first. */
    val entries: StateFlow<List<Entry>> get() = all

    fun info(context: Context, source: String, text: String) = log(context, Level.INFO, source, text)
    fun warn(context: Context, source: String, text: String) = log(context, Level.WARN, source, text)
    fun error(context: Context, source: String, text: String) = log(context, Level.ERROR, source, text)

    fun log(context: Context, level: Level, source: String, text: String) {
        synchronized(lock) {
            val f = open(context)
            val e = Entry(System.currentTimeMillis(), level, source, text)
            all.value = (all.value + e).takeLast(MAX)
            val whole = if (++appended > MAX) { appended = 0; all.value } else null
            val write = Runnable {
                synchronized(writing) { runCatching { if (whole != null) f.writeText(whole.joinToString("") { line(it) }) else f.appendText(line(e)) } }
            }
            // On disk away from the caller (often the screen's thread), in order; an error at once:
            // it may be the last thing the app says before it stops (a crash).
            if (level == Level.ERROR) write.run() else writer.execute(write)
        }
    }

    /** Writes the journal's lines one after the other, on a thread of its own. */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "Journal").apply { isDaemon = true } }
    /** Held while the file is written (from the writer, or at once for an error). */
    private val writing = Any()

    /** Loads the file once (the screen calls it too, to show what came before). */
    fun load(context: Context) { synchronized(lock) { open(context) } }

    fun clear(context: Context) {
        synchronized(lock) {
            val f = open(context)
            all.value = emptyList()
            runCatching { f.writeText("") }
            appended = 0
        }
    }

    private fun open(context: Context): File {
        file?.let { return it }
        val f = File(context.applicationContext.filesDir, FILE)
        all.value = runCatching { read(f.readText()) }.getOrDefault(emptyList()) + all.value
        file = f
        return f
    }

    /** « at<TAB>LEVEL<TAB>source<TAB>text », one line (tabs and line breaks in the text become spaces). */
    fun line(e: Entry): String =
        "${e.at}\t${e.level}\t${clean(e.source)}\t${clean(e.text)}\n"

    /** The last [MAX] entries of a file; broken lines skipped. */
    fun read(text: String): List<Entry> = text.lineSequence().mapNotNull { l ->
        val p = l.split('\t', limit = 4)
        if (p.size < 4) return@mapNotNull null
        val at = p[0].toLongOrNull() ?: return@mapNotNull null
        val level = runCatching { Level.valueOf(p[1]) }.getOrNull() ?: return@mapNotNull null
        Entry(at, level, p[2], p[3])
    }.toList().takeLast(MAX)

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
}
