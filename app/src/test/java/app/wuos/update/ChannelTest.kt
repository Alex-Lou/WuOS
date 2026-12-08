package app.wuos.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelTest {
    private val sha = "a".repeat(64)

    private fun file(extra: String = "") =
        """{ "version": "1.0.312", "build": 312, "apk": "WuPad-312.apk", "sha256": "$sha", "size": 1234$extra }"""

    @Test fun anOldLatestJsonStillReads() {
        val info = Channel.parse(file())!!
        assertEquals(312, info.build)
        assertEquals("WuPad-312.apk", info.apk)
        assertNull(info.notBefore)
        assertEquals(Channel.Mode.NOTIFIED, info.mode)
        assertTrue(Channel.isDue(info, 0))
    }

    @Test fun notBeforeAndMode() {
        val info = Channel.parse(file(""", "notBefore": "2026-12-08T20:00:00Z", "mode": "silencieux", "notes": "Corrige le clavier", "rollbackOf": 305"""))!!
        val at = java.time.Instant.parse("2026-12-08T20:00:00Z").toEpochMilli()
        assertEquals(at, info.notBefore)
        assertEquals(Channel.Mode.SILENT, info.mode)
        assertEquals("Corrige le clavier", info.notes)
        assertEquals(305, info.rollbackOf)
        assertFalse(Channel.isDue(info, at - 1))
        assertTrue(Channel.isDue(info, at))
        // With an offset, as promote.yml may be given it.
        assertEquals(at, Channel.time("2026-12-08T21:00:00+01:00"))
    }

    @Test fun aBrokenTimeOrModeIsAtOnceAndAsBefore() {
        val info = Channel.parse(file(""", "notBefore": "ce soir", "mode": "notifié""""))!!
        assertNull(info.notBefore)
        assertEquals(Channel.Mode.NOTIFIED, info.mode)
        assertEquals(Channel.Mode.SILENT, Channel.modeOf(" Silencieux "))
    }

    @Test fun anApkThatCannotBeCheckedIsNeverTaken() {
        assertNull(Channel.parse("""{ "build": 3, "apk": "WuPad-3.apk", "size": 10 }"""))
        assertNull(Channel.parse("""{ "build": 3, "apk": "../x.apk", "sha256": "$sha", "size": 10 }"""))
        assertNull(Channel.parse("""{ "build": 3, "apk": "builds/x.apk", "sha256": "$sha", "size": 10 }"""))
        assertNull(Channel.parse("""{ "build": 0, "apk": "x.apk", "sha256": "$sha", "size": 10 }"""))
        assertNull(Channel.parse("not json"))
        assertNull(Channel.parse(""))
    }

    @Test fun theIndexNewestFirstWithoutBrokenLines() {
        val list = Channel.parseList("""[ ${file()}, { "build": "x" }, 4, { "build": 320, "apk": "WuPad-320.apk", "sha256": "$sha", "size": 9 } ]""")
        assertEquals(listOf(320, 312), list.map { it.build })
        assertEquals(emptyList<Channel.Info>(), Channel.parseList("{}"))
    }
}
