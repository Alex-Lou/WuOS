package app.wuos.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLogsTest {
    private val at = 1_700_000_100_000L
    private fun l(secOffset: Double, pid: Int, level: Char, tag: String, text: String): String {
        val t = at / 1000.0 + secOffset
        return "%.3f  %5d  %5d %c %s: %s".format(java.util.Locale.ROOT, t, pid, pid + 3, level, tag, text)
    }

    @Test
    fun onlyTheCrashingProcessWarningsJustBeforeWithoutNoise() {
        val logs = listOf(
            l(-30.0, 100, 'E', "WuOS", "too old"),
            l(-5.0, 100, 'E', "WuOS", "keep me"),
            l(-4.0, 100, 'I', "WuOS", "info skipped"),
            l(-3.0, 100, 'W', "HWUI", "noise"),
            l(-3.0, 100, 'W', "skia", "noise"),
            l(-3.0, 100, 'W', "cr_ChromiumNet", "noise"),
            l(-3.0, 100, 'E', "IconCustomizer", "noise"),
            l(-2.5, 100, 'W', "AssetManager2", "noise"),
            l(-2.4, 100, 'W', "CameraInjector", "noise"),
            l(-2.3, 100, 'W', "InsetsSource", "noise"),
            l(-2.2, 100, 'E', "libMEOW", "noise"),
            l(-2.1, 100, 'W', "VideoCapabilities", "noise"),
            l(-2.0, 100, 'W', "wuos", "type=1400 audit(0.0:1): avc: denied { read }"),
            l(-1.0, 200, 'E', "WuOS", "the :crash process, skipped"),
            l(-0.5, 100, 'F', "libc", "fatal kept"),
            "--------- beginning of crash",
            "garbage line",
        ).joinToString("\n")
        val kept = CrashLogs.keep(logs, pid = 100, at = at)
        assertEquals(2, kept.size)
        assertTrue("keep me" in kept[0] && "fatal kept" in kept[1])
    }

    @Test
    fun atMostTwentyFiveLines() {
        val logs = (0 until 60).joinToString("\n") { l(-9.0 + it * 0.1, 100, 'E', "WuOS", "n$it") }
        val kept = CrashLogs.keep(logs, 100, at)
        assertEquals(CrashLogs.MAX, kept.size)
        assertTrue("n59" in kept.last())
    }
}
