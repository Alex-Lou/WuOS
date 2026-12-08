package app.wuos.system

/**
 * Android's logs for a crash report, kept short: only warnings and errors
 * (W, E, F) of the process that crashed, in the [BEFORE_MS] before it (and a
 * second after), without the tags that only make noise on these phones; at
 * most [MAX] lines. Read with « logcat -v threadtime -v epoch »: each line
 * starts « 1700000000.123  1234  1250 E Tag: message ». Plain Kotlin, tested.
 */
object CrashLogs {
    const val MAX = 25
    const val BEFORE_MS = 10_000L
    private const val AFTER_MS = 1_000L

    /** Tags (or their start) that say nothing about WuOS: drawing, the vendor's skins, the camera, codecs… */
    private val NOISY = listOf(
        "HWUI", "SKIA", "IconCustomizer", "AssetManager2", "cr_", "CameraInjector", "InsetsSource",
        "libMEOW", "VideoCapabilities", "AndroidRuntime", "auditd", "audit",
    )

    private val LINE = Regex("""^\s*(\d+)(?:\.(\d{1,3}))?\s+(\d+)\s+(\d+)\s+([VDIWEFA])\s+(.*?)\s*:\s(.*)$""")

    data class Line(val at: Long, val pid: Int, val level: Char, val tag: String, val text: String)

    fun parse(line: String): Line? {
        val m = LINE.matchEntire(line) ?: return null
        val (sec, ms, pid, _, level, tag, text) = m.destructured
        val millis = sec.toLongOrNull()?.times(1000)?.plus(ms.padEnd(3, '0').take(3).toLongOrNull() ?: 0) ?: return null
        return Line(millis, pid.toIntOrNull() ?: return null, level[0], tag.trim(), text)
    }

    fun noisy(l: Line): Boolean =
        NOISY.any { l.tag.startsWith(it, ignoreCase = true) } ||
            "avc: denied" in l.text || "avc:  denied" in l.text

    /** The lines worth reading: [pid]'s W/E/F around [at] (ms), not noisy, the last [max] of them. */
    fun keep(logs: String, pid: Int, at: Long, max: Int = MAX): List<String> =
        logs.lineSequence()
            .mapNotNull { raw -> parse(raw)?.let { it to raw.trim() } }
            .filter { (l, _) -> l.pid == pid && l.level in "WEF" && l.at in (at - BEFORE_MS)..(at + AFTER_MS) && !noisy(l) }
            .map { it.second.take(300) }
            .toList()
            .takeLast(max)
}
