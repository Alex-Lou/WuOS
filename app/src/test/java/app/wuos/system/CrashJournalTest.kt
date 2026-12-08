package app.wuos.system

import app.wuos.system.CrashJournal.Exit
import app.wuos.system.CrashJournal.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashJournalTest {
    private val composeTrace = buildString {
        append("java.lang.IllegalStateException: outer\n")
        append("\tat app.wuos.ui.HomeScreen.draw(HomeScreen.kt:10)\n")
        repeat(80) { append("\tat androidx.compose.runtime.Recomposer.run(Unknown Source:$it)\n") }
        append("\tat app.wuos.MainActivity.onCreate(MainActivity.kt:5)\n")
        repeat(30) { append("\tat android.os.Looper.loop(Looper.java:$it)\n") }
        append("Caused by: java.lang.NullPointerException: inner\n")
        append("\tat app.wuos.home.Prefs.read(Prefs.kt:3)\n")
        append("\t... 12 more\n")
    }

    @Test
    fun aComposeStackIsMadeShortButKeepsWuosAndCauses() {
        val t = CrashJournal.trim(composeTrace)
        val lines = t.lines()
        assertTrue(lines.size <= 61)
        assertTrue("HomeScreen.draw" in t && "MainActivity.onCreate" in t)
        assertTrue("Caused by: java.lang.NullPointerException: inner" in t && "Prefs.read" in t)
        assertTrue("… 78 cadres d'Android" in t)
        assertEquals(2, lines.count { "Recomposer" in it })
    }

    @Test
    fun aLongStackPastTheHeadKeepsOnlyWhatMatters() {
        val trace = (listOf("java.lang.Error: x") + (1..100).flatMap { listOf("\tat app.wuos.A.f$it(A.kt:1)", "\tat java.lang.Thread.run(Thread.java:1)") }).joinToString("\n")
        val lines = CrashJournal.trim(trace).lines()
        assertTrue(lines.size <= 61)
        assertTrue(lines.last().contains("de plus"))
    }

    @Test
    fun theCauseInOneLineIsTheDeepest() {
        assertEquals("NullPointerException: inner", CrashJournal.oneLine(composeTrace))
        assertEquals("IllegalStateException: boom", CrashJournal.oneLine("java.lang.IllegalStateException: boom\n\tat x.y(z)"))
    }

    @Test
    fun theReportReadsBackAndIsCapped() {
        val r = CrashJournal.report(Kind.CRASH, 1_700_000_000_000, "IllegalState\tboom\nx", "app.wuos:keyboard", "main", "1.2 (build 3)", "15 (API 35)", "Xiaomi X", "stack")
        val e = CrashJournal.header(r.lineSequence().first(), "f.txt")!!
        assertEquals(Kind.CRASH, e.kind)
        assertEquals(1_700_000_000_000, e.at)
        assertEquals("IllegalState boom x", e.cause)
        assertTrue("app.wuos:keyboard" in r && "Xiaomi X" in r && "build 3" in r)
        assertNull(CrashJournal.header("garbage", "f.txt"))

        val big = "é".repeat(50_000) // 100 000 bytes
        val capped = CrashJournal.capBytes(big, CrashJournal.MAX_BYTES)
        assertTrue(capped.size <= CrashJournal.MAX_BYTES)
        assertTrue(String(capped).endsWith("(coupé)\n"))
        assertTrue('�' !in String(capped))
    }

    @Test
    fun onlyTheNewestTwentyStay() {
        val names = (1..25).map { CrashJournal.fileName(it * 1000L, Kind.CRASH, 7) }.shuffled() + "other.tmp"
        val gone = CrashJournal.toDelete(names, 20)
        assertEquals((1..5).map { CrashJournal.fileName(it * 1000L, Kind.CRASH, 7) }, gone)
        // Sorted by name is sorted by time, even across digit counts.
        assertTrue(CrashJournal.fileName(9_999L, Kind.ANR, 1) < CrashJournal.fileName(10_000L, Kind.ANR, 1))
    }

    @Test
    fun exitsAreMappedAndEachTakenOnce() {
        assertEquals(Kind.ANR, CrashJournal.exitKind(6))
        assertEquals(Kind.NATIVE, CrashJournal.exitKind(5))
        assertEquals(Kind.LOW_MEMORY, CrashJournal.exitKind(3))
        assertNull(CrashJournal.exitKind(4)) // a Java crash: already written by the handler
        assertNull(CrashJournal.exitKind(1)) // ended itself
        assertNull(CrashJournal.exitKind(2)) // signaled (WuOS ending after a crash)
        val exits = listOf(Exit(300, 1, 6, "p", ""), Exit(100, 2, 5, "p", ""), Exit(300, 1, 6, "p", ""), Exit(200, 3, 3, "p", ""))
        assertEquals(listOf(200L, 300L), CrashJournal.fresh(exits, after = 100).map { it.at })
        assertEquals(3, CrashJournal.fresh(exits, after = 0).size)
    }

    @Test
    fun theBadgeCountsOnlyNewSeriousOnes() {
        val list = listOf(
            CrashJournal.Entry(10, Kind.CRASH, "", "a"), CrashJournal.Entry(20, Kind.STALL, "", "b"),
            CrashJournal.Entry(30, Kind.ANR, "", "c"), CrashJournal.Entry(5, Kind.CRASH, "", "d"),
        )
        assertEquals(2, CrashJournal.unseen(list, seenAt = 6))
        assertEquals(0, CrashJournal.unseen(list, seenAt = 30))
    }

    @Test
    fun anAnrKeepsTheScreenThread() {
        val dump = "----- pid 1 -----\n\"Signal\" daemon\n  at x\n\n\"main\" prio=5 tid=1 Blocked\n  at app.wuos.A.b(A.kt:1)\n\n\"other\"\n"
        assertEquals("\"main\" prio=5 tid=1 Blocked\n  at app.wuos.A.b(A.kt:1)", CrashJournal.anrMain(dump))
    }

    @Test
    fun aSlowMomentIsWrittenOnceAndRarely() {
        assertTrue(Stall.shouldWrite(lastBeat = 0, now = 3_500, alreadyInStall = false, lastWritten = 0))
        assertTrue(!Stall.shouldWrite(0, 2_500, false, 0))
        assertTrue(!Stall.shouldWrite(0, 3_500, true, 0))
        assertTrue(!Stall.shouldWrite(1_000_000, 1_004_000, false, 1_000_000 - 60_000))
        assertTrue(Stall.shouldWrite(1_000_000, 1_004_000, false, 1_000_000 - Stall.EVERY_MS))
    }
}
