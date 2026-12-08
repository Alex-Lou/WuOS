package app.wuos.backup

import app.wuos.remote.Kde
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Calendar
import java.util.TimeZone

class PcBackupTest {
    private val paris = TimeZone.getTimeZone("Europe/Paris")
    private fun body(json: String) = Json.parseToJsonElement(json).jsonObject

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        Calendar.getInstance(paris).apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    // ---- names

    @Test fun fileNameIsPlainAndDated() {
        val name = PcBackup.fileName("Pixel 8 Pro", at(2026, 12, 8, 1, 30), paris)
        assertEquals("Pixel-8-Pro-20261208-0130.wuosbk", name)
        assertTrue(PcBackup.nameOk(name))
        assertEquals("WuOS-20261208-0130.wuosbk", PcBackup.fileName("../ ", at(2026, 12, 8, 1, 30), paris))
        assertTrue(PcBackup.nameOk(PcBackup.fileName("Galaxy S24 «Ultra»/é", 0, paris)))
    }

    @Test fun onlyPlainNamesAreTaken() {
        for (bad in listOf("../x.wuosbk", "a/b.wuosbk", "a\\b.wuosbk", ".x.wuosbk", "x.zip", "é.wuosbk", "a..b.wuosbk", "", ".wuosbk")) {
            assertFalse(bad, PcBackup.nameOk(bad))
        }
    }

    // ---- packets

    @Test fun putPacketSaysNameSizeAndFingerprint() {
        val bytes = "chiffré".toByteArray()
        val p = Kde.parse(PcBackup.put("a.wuosbk", bytes.size.toLong(), PcBackup.sha256(bytes)))!!
        assertEquals(Kde.BACKUP, p.type)
        val put = p.body["put"]!!.jsonObject
        assertEquals("a.wuosbk", put["name"]!!.jsonPrimitive.content)
        assertEquals(bytes.size.toLong(), put["size"]!!.jsonPrimitive.long)
        assertEquals(64, put["sha256"]!!.jsonPrimitive.content.length)
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", PcBackup.sha256(ByteArray(0)))
        assertEquals("true", Kde.parse(PcBackup.list())!!.body["list"].toString())
        assertEquals("a.wuosbk", Kde.parse(PcBackup.get("a.wuosbk"))!!.body["get"]!!.jsonPrimitive.content)
    }

    @Test fun answersAreRead() {
        assertEquals(PcBackup.Answer.Port(50123), PcBackup.answer(body("""{"port":50123}""")))
        val sha = "AB".repeat(32)
        assertEquals(PcBackup.Answer.Port(4000, 12, sha.lowercase()), PcBackup.answer(body("""{"port":4000,"size":12,"sha256":"$sha"}""")))
        assertEquals(PcBackup.Answer.Done("a.wuosbk"), PcBackup.answer(body("""{"done":"a.wuosbk"}""")))
        assertEquals(PcBackup.Answer.Error("space"), PcBackup.answer(body("""{"error":"space"}""")))
        val files = PcBackup.answer(body("""{"files":[{"name":"old.wuosbk","size":10,"date":1},{"name":"../evil.wuosbk","size":1,"date":9},{"name":"new.wuosbk","size":20,"date":5}]}"""))
        assertEquals(PcBackup.Answer.Files(listOf(PcBackup.PcFile("new.wuosbk", 20, 5), PcBackup.PcFile("old.wuosbk", 10, 1))), files)
        // Nonsense: ignored, never a crash.
        for (bad in listOf("""{}""", """{"port":0}""", """{"port":70000}""", """{"port":"x"}""", """{"port":1,"size":-1}""", """{"port":1,"sha256":"zz"}""", """{"files":"no"}""")) {
            val a = PcBackup.answer(body(bad))
            assertTrue(bad, a == null || a == PcBackup.Answer.Files(emptyList()))
        }
        assertNull(PcBackup.answer(JsonObject(emptyMap())))
        assertTrue(PcBackup.errorText("space").contains("place"))
        assertTrue(PcBackup.errorText("weird").contains("weird"))
    }

    // ---- the bytes on the side port

    @Test fun uploadIsTheBytesAsTheyAre() {
        val data = ByteArray(200_000) { (it * 31).toByte() }
        val out = ByteArrayOutputStream()
        var seen = 0L
        PcBackup.send(out, data) { seen = it }
        assertArrayEquals(data, out.toByteArray())
        assertEquals(data.size.toLong(), seen)
        // What the PC checks: the same bytes, the same fingerprint.
        assertEquals(PcBackup.sha256(data), PcBackup.sha256(out.toByteArray()))
    }

    @Test fun downloadTakesExactlyTheSize() {
        val data = ByteArray(100_000) { it.toByte() }
        // A stream that gives little at a time, and more than asked.
        val trickle = object : InputStream() {
            val inner = ByteArrayInputStream(data + byteArrayOf(9, 9, 9))
            override fun read() = inner.read()
            override fun read(b: ByteArray, off: Int, len: Int) = inner.read(b, off, minOf(len, 777))
        }
        assertArrayEquals(data, PcBackup.receive(trickle, data.size.toLong()))
        try { PcBackup.receive(ByteArrayInputStream(data), data.size + 1L); fail("cut short") } catch (e: IOException) {}
        try { PcBackup.receive(ByteArrayInputStream(data), PcBackup.MAX_RESTORE + 1L); fail("too big") } catch (e: IOException) {}
    }

    // ---- the nightly job

    @Test fun jobDecides() {
        val now = at(2026, 12, 8, 1, 30)
        fun d(auto: Boolean = true, pc: Boolean = true, pw: Boolean = true, hour: Int = 1, lastOk: Long = 0) =
            PcBackup.decide(auto, pc, pw, hour, now, lastOk)
        assertEquals(PcBackup.Decision.Run, d())
        assertEquals(PcBackup.Decision.Run, d(hour = 23))
        assertEquals(PcBackup.Decision.Run, d(lastOk = now - 20 * 3600_000L))
        assertTrue(d(auto = false) is PcBackup.Decision.Stop)
        assertTrue(d(pc = false) is PcBackup.Decision.Stop)
        assertTrue(d(pw = false) is PcBackup.Decision.Stop)
        // Charged in the day: waits for the night.
        assertTrue(d(hour = 14) is PcBackup.Decision.Later)
        assertTrue(d(hour = 7) is PcBackup.Decision.Later)
        // Already done tonight.
        assertTrue(d(lastOk = now - 3600_000L) is PcBackup.Decision.Later)
        // A clock put back (last success « in the future »): not stuck forever.
        assertEquals(PcBackup.Decision.Run, d(lastOk = now + 3600_000L))
    }

    @Test fun nextNightIsAtOneOClock() {
        assertEquals(at(2026, 12, 9, 1, 0) - at(2026, 12, 8, 14, 0), PcBackup.untilNight(at(2026, 12, 8, 14, 0), paris))
        assertEquals(at(2026, 12, 8, 1, 0) - at(2026, 12, 7, 23, 30), PcBackup.untilNight(at(2026, 12, 7, 23, 30), paris))
        // Right at (or just before) 1:00: the next night, never a job due at once in a loop.
        assertEquals(at(2026, 12, 9, 1, 0) - at(2026, 12, 8, 1, 0), PcBackup.untilNight(at(2026, 12, 8, 1, 0), paris))
        assertTrue(PcBackup.untilNight(at(2026, 12, 8, 0, 59), paris) > 60_000)
    }
}
