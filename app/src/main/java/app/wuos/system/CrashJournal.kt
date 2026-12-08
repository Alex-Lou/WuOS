package app.wuos.system

import android.content.Context
import android.os.Build
import app.wuos.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * WuOS's health journal, on the phone only (never sent by itself): each
 * crash, each exit Android tells about (« ne répond pas », native crash,
 * memory full), each slow moment of the screen and each setting repaired is
 * one small file in filesDir/crashes/ (the last [KEEP], at most [MAX_BYTES]
 * each). Written from any process (the keyboard's, the filler's…) and from
 * a crash handler: everything here is synchronous, short, and never throws.
 * Shown in Réglages, « Journal de santé ». The text rules are plain Kotlin,
 * tested (CrashJournalTest).
 */
object CrashJournal {
    const val KEEP = 20
    const val MAX_BYTES = 64 * 1024
    const val DIR = "crashes"
    private const val MAGIC = "WUOS-SANTE"

    /** What happened; [serious]: worth the badge on Réglages. */
    enum class Kind(val label: String, val serious: Boolean) {
        CRASH("Plantage", true),
        FROZEN("Écran figé", true),
        ANR("Ne répondait plus", true),
        NATIVE("Plantage natif", true),
        LOW_MEMORY("Fermé, mémoire pleine", false),
        EXIT("Arrêté par Android", false),
        STALL("Lenteur", false),
        REPAIR("Réglage réparé", false),
    }

    /** One line of the journal: when, what, why in a line, and its file. */
    data class Entry(val at: Long, val kind: Kind, val cause: String, val name: String)

    fun dir(context: Context) = File(context.filesDir, DIR)

    // ------------------------------------------------------------- Writing --

    /** From a crash handler: the report written at once. Never throws. */
    fun crash(context: Context, process: String, thread: Thread, error: Throwable, frozen: Boolean = false) {
        runCatching {
            val trace = android.util.Log.getStackTraceString(error).ifBlank { error.toString() }
            write(context, if (frozen) Kind.FROZEN else Kind.CRASH, System.currentTimeMillis(), oneLine(trace), trim(trace), process, thread.name, android.os.Process.myPid())
        }
    }

    /** For an app with no handler of its own (WuPad): the report, then whatever handled crashes before. */
    fun install(context: Context, process: String) {
        val app = context.applicationContext ?: context
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            crash(app, process, thread, error)
            previous?.uncaughtException(thread, error)
        }
    }

    /** The screen's thread late to answer: its stack at that moment. */
    fun stall(context: Context, stack: Array<StackTraceElement>) {
        runCatching {
            val lines = stack.map { "\tat $it" }
            val where = stack.firstOrNull { it.className.startsWith("app.wuos") } ?: stack.firstOrNull()
            val cause = "L'écran n'a pas répondu en 2 s" + (where?.let { " (${it.className.substringAfterLast('.')}.${it.methodName})" } ?: "")
            write(context, Kind.STALL, System.currentTimeMillis(), cause, trim("Fil principal :\n" + lines.joinToString("\n")), "main", "main", android.os.Process.myPid())
        }
    }

    /** A store that would not read: put aside and started afresh ([what]: in plain words). */
    fun repaired(context: Context, what: String, details: String) {
        runCatching { write(context, Kind.REPAIR, System.currentTimeMillis(), "Réglage réparé : $what", details, "main", "wuos-health", android.os.Process.myPid()) }
    }

    /** One entry: its file, then the oldest beyond [KEEP] removed. Never throws. */
    fun write(context: Context, kind: Kind, at: Long, cause: String, body: String, process: String, thread: String, pid: Int) {
        runCatching {
            val dir = dir(context).apply { mkdirs() }
            val text = report(
                kind, at, cause, process, thread,
                "${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_NUMBER})",
                "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                "${Build.MANUFACTURER} ${Build.MODEL}",
                body,
            )
            File(dir, fileName(at, kind, pid)).writeBytes(capBytes(text, MAX_BYTES))
            prune(dir)
        }
    }

    private fun prune(dir: File) {
        val names = dir.list()?.toList() ?: return
        toDelete(names, KEEP).forEach { runCatching { File(dir, it).delete() } }
    }

    // ------------------------------------------------------------- Reading --

    /** The entries, newest first (their first line only: cheap). Off the screen's thread. */
    fun entries(context: Context): List<Entry> = runCatching {
        val files = dir(context).listFiles()?.filter { it.name.endsWith(".txt") } ?: emptyList()
        files.mapNotNull { f -> runCatching { f.bufferedReader().use { r -> header(r.readLine(), f.name) } }.getOrNull() }
            .sortedByDescending { it.at }
    }.getOrDefault(emptyList())

    fun text(context: Context, entry: Entry): String =
        runCatching { File(dir(context), entry.name).readText() }.getOrDefault("(entrée introuvable)")

    fun clear(context: Context) {
        runCatching { dir(context).listFiles()?.forEach { it.delete() } }
    }

    // ------------------------------------------------- Seen, exits (main) --

    private fun prefs(context: Context) = context.getSharedPreferences("health", Context.MODE_PRIVATE)

    /** How many serious entries came since the journal was last looked at. */
    fun unseen(context: Context): Int = unseen(entries(context), prefs(context).getLong("seen", 0))

    fun markSeen(context: Context) {
        val newest = entries(context).maxOfOrNull { it.at } ?: return
        prefs(context).edit().putLong("seen", newest).apply()
    }

    /** An exit as Android keeps it (Android 11 and later). */
    data class Exit(val at: Long, val pid: Int, val reason: Int, val process: String, val description: String)

    /**
     * Android 11+: why WuOS's processes ended lately (ANR, native crash,
     * memory full…), the new ones added to the journal. Once per start of
     * WuOS's main process, off the screen's thread.
     */
    fun readExits(context: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return
            val infos = am.getHistoricalProcessExitReasons(null, 0, 0)
            val after = prefs(context).getLong("exitsAfter", 0)
            val exits = infos.map { Exit(it.timestamp, it.pid, it.reason, it.processName ?: "?", it.description ?: "") }
            val fresh = fresh(exits, after)
            for (e in fresh) {
                val kind = exitKind(e.reason) ?: continue
                val info = infos.firstOrNull { it.timestamp == e.at && it.pid == e.pid }
                val trace = if (e.reason == REASON_ANR) runCatching { info?.traceInputStream?.use { anrMain(it.bufferedReader().readText()) } }.getOrNull() else null
                val cause = kind.label + (e.description.takeIf { it.isNotBlank() }?.let { " : " + it.lineSequence().first().take(120) } ?: "")
                val body = "Raison Android : ${e.reason}\n" + e.description + (trace?.let { "\n\n$it" } ?: "")
                write(context, kind, e.at, cause, body, e.process, "-", e.pid)
            }
            exits.maxOfOrNull { it.at }?.let { if (it > after) prefs(context).edit().putLong("exitsAfter", it).apply() }
        }
    }

    // ------------------------------------------------- Pure rules, tested --

    // ApplicationExitInfo's reasons (as numbers: the same on every Android 11+).
    const val REASON_LOW_MEMORY = 3
    const val REASON_CRASH = 4
    const val REASON_CRASH_NATIVE = 5
    const val REASON_ANR = 6
    const val REASON_INITIALIZATION_FAILURE = 7
    const val REASON_EXCESSIVE_RESOURCE_USAGE = 9

    /** Which exits are worth a line; null: not (a normal end, or a Java crash already written by the handler). */
    fun exitKind(reason: Int): Kind? = when (reason) {
        REASON_ANR -> Kind.ANR
        REASON_CRASH_NATIVE -> Kind.NATIVE
        REASON_LOW_MEMORY -> Kind.LOW_MEMORY
        REASON_INITIALIZATION_FAILURE, REASON_EXCESSIVE_RESOURCE_USAGE -> Kind.EXIT
        else -> null
    }

    /** The exits newer than [after], each once (by time and process), oldest first. */
    fun fresh(exits: List<Exit>, after: Long): List<Exit> =
        exits.filter { it.at > after }.distinctBy { it.at to it.pid }.sortedBy { it.at }

    fun unseen(entries: List<Entry>, seenAt: Long) = entries.count { it.kind.serious && it.at > seenAt }

    /** « 0001700000000000-CRASH-1234.txt »: sorted by name is sorted by time. */
    fun fileName(at: Long, kind: Kind, pid: Int) = "%016d-%s-%d.txt".format(Locale.ROOT, at, kind.name, pid)

    /** The names to remove so only the newest [keep] entries stay. */
    fun toDelete(names: List<String>, keep: Int): List<String> {
        val ours = names.filter { it.endsWith(".txt") }.sorted()
        return ours.dropLast(keep)
    }

    /** The first line of an entry's file read back; null if it is not one. */
    fun header(line: String?, name: String): Entry? {
        val p = line?.split('\t', limit = 4) ?: return null
        if (p.size < 4 || p[0] != MAGIC) return null
        val at = p[1].toLongOrNull() ?: return null
        val kind = runCatching { Kind.valueOf(p[2]) }.getOrNull() ?: return null
        return Entry(at, kind, p[3], name)
    }

    /** The whole entry: a first line for the list, then what a person reads. */
    fun report(kind: Kind, at: Long, cause: String, process: String, thread: String, version: String, android: String, phone: String, body: String): String {
        val cleanCause = cause.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').take(200)
        return "$MAGIC\t$at\t${kind.name}\t$cleanCause\n" +
            "${kind.label} — " + date(at) + "\n" +
            "Cause : $cleanCause\n" +
            "WuOS : $version\n" +
            "Android : $android\n" +
            "Téléphone : $phone\n" +
            "Processus : $process, fil « $thread »\n\n" +
            body.trimEnd() + "\n"
    }

    fun date(at: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE).format(Date(at))

    /** At most [max] bytes of UTF-8, cut on a whole character, « … » said when cut. */
    fun capBytes(text: String, max: Int): ByteArray {
        val bytes = text.toByteArray()
        if (bytes.size <= max) return bytes
        val tail = "\n… (coupé)\n".toByteArray()
        var end = max - tail.size
        // Not in the middle of a character (UTF-8 continuation bytes are 10xxxxxx).
        while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
        return bytes.copyOf(end) + tail
    }

    /** One line saying why: the deepest « Caused by », else the first line; at most 160 characters. */
    fun oneLine(trace: String): String {
        val lines = trace.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val deepest = lines.lastOrNull { it.startsWith("Caused by:") }?.removePrefix("Caused by:")?.trim()
        val line = deepest ?: lines.firstOrNull() ?: "?"
        // « java.lang.IllegalStateException: … » → « IllegalStateException: … ».
        val name = line.substringBefore(':')
        val short = if (' ' !in name && '.' in name) name.substringAfterLast('.') + line.removePrefix(name) else line
        return short.take(160)
    }

    /** A frame of Android, Compose, Kotlin… (or one renamed by the shrinker): not WuOS's own. */
    private fun framework(line: String): Boolean {
        val t = line.trim()
        return t.startsWith("at ") && !ours(t)
    }

    private fun ours(line: String) = "app.wuos" in line || "app.wupad" in line

    /** Worth keeping past the first lines: WuOS's own frames, and every cause. */
    private fun important(line: String): Boolean {
        val t = line.trim()
        return ours(t) || t.startsWith("Caused by") || t.startsWith("Suppressed")
    }

    /**
     * A stack made short: runs of frames not WuOS's (Compose's recompositions, Android's
     * looper…) kept to their first two and counted; the first [head] lines; then only WuOS's
     * frames and the « Caused by »; at most [max] lines in all.
     */
    fun trim(trace: String, head: Int = 40, max: Int = 60): String {
        val collapsed = mutableListOf<String>()
        var inRun = 0
        var hidden = 0
        fun flush() {
            if (hidden > 0) collapsed += "\t… $hidden cadre${if (hidden > 1) "s" else ""} d'Android"
            hidden = 0
        }
        for (l in trace.lines()) {
            if (l.isBlank()) continue
            if (framework(l)) {
                if (++inRun <= 2) collapsed += l else hidden++
            } else {
                flush()
                inRun = 0
                collapsed += l
            }
        }
        flush()
        val out = collapsed.take(head).toMutableList()
        var dropped = 0
        for (l in collapsed.drop(head)) {
            if (out.size < max && important(l)) out += l else dropped++
        }
        if (dropped > 0) out += "\t… $dropped ligne${if (dropped > 1) "s" else ""} de plus"
        return out.joinToString("\n")
    }

    /** An ANR's dump: the screen's thread only (« "main" … » to the blank line), at most 60 lines. */
    fun anrMain(dump: String): String {
        val lines = dump.lines()
        val start = lines.indexOfFirst { it.startsWith("\"main\"") }
        if (start < 0) return lines.take(60).joinToString("\n")
        return lines.drop(start).takeWhile { it.isNotBlank() }.take(60).joinToString("\n")
    }
}
