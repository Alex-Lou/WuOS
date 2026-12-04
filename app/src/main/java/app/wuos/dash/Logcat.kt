package app.wuos.dash

/**
 * Android's logs (logcat), for Dash's « Android » tab. Read only while the tab
 * is on screen. Without READ_LOGS (given once with adb:
 * `adb shell pm grant app.wuos android.permission.READ_LOGS`), Android shows
 * WuOS its own lines only. The parsing is plain Kotlin, tested (LogcatTest).
 */
object Logcat {
    data class Line(val at: Long, val pid: Int, val level: Char, val tag: String, val message: String)

    const val GRANT = "adb shell pm grant app.wuos android.permission.READ_LOGS"

    /** The command: the last [last] lines, then live, with the time in milliseconds since 1970. */
    fun command(last: Int = 300) = arrayOf("logcat", "-v", "epoch", "-T", last.toString())

    private val format = Regex("""^\s*(\d+)\.(\d{3})\s+(\d+)\s+\d+\s+([VDIWEF])\s+(.*?)\s*:\s?(.*)$""")

    /** « 1700000000.123  1234  1240 I Tag: message », or null (a separator, a broken line). */
    fun parse(line: String): Line? {
        val m = format.matchEntire(line) ?: return null
        val (sec, ms, pid, level, tag, msg) = m.destructured
        return Line(sec.toLong() * 1000 + ms.toLong(), pid.toInt(), level[0], tag, msg)
    }

    /** V D I W E F, from the least to the most serious. */
    fun rank(level: Char) = "VDIWEF".indexOf(level)
}
