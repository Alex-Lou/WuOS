package app.wuos.apps

import android.content.pm.PackageInstaller
import app.wuos.apps.InstallNet.Answer
import app.wuos.apps.InstallNet.Recovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallNetTest {
    @Test
    fun retriesWaitLongerEachTimeUpToACap() {
        assertEquals(0L, InstallNet.backoffMs(0))
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 15_000L), (1..6).map { InstallNet.backoffMs(it) })
        assertEquals(InstallNet.MAX_BACKOFF_MS, InstallNet.backoffMs(100))
    }

    @Test
    fun onlyAMomentsTroubleIsTriedAgain() {
        listOf(408, 429, 500, 502, 503).forEach { assertTrue("$it", InstallNet.retryable(it)) }
        listOf(200, 206, 301, 403, 404, 410).forEach { assertFalse("$it", InstallNet.retryable(it)) }
    }

    @Test
    fun aDownloadGoesOnOnlyFromBytesOfTheSameAddress() {
        assertEquals(1000L, InstallNet.resumeFrom(1000, sameUrl = true, size = 5000))
        assertEquals(1000L, InstallNet.resumeFrom(1000, sameUrl = true, size = null))
        assertEquals(0L, InstallNet.resumeFrom(1000, sameUrl = false, size = 5000))
        assertEquals(0L, InstallNet.resumeFrom(0, sameUrl = true, size = 5000))
        assertEquals(0L, InstallNet.resumeFrom(5000, sameUrl = true, size = 5000)) // all there already: never trusted, asked again
        assertEquals(0L, InstallNet.resumeFrom(6000, sameUrl = true, size = 5000))
    }

    @Test
    fun theServersAnswerDecidesWhatIsDoneWithTheBytes() {
        assertEquals(Answer.APPEND, InstallNet.answer(206, 1000, 1000))
        assertEquals(Answer.START_OVER, InstallNet.answer(206, 1000, 0)) // another part: never glued on
        assertEquals(Answer.START_OVER, InstallNet.answer(206, 0, 0))
        assertEquals(Answer.FROM_START, InstallNet.answer(200, 1000, null)) // Range ignored: the whole file
        assertEquals(Answer.FROM_START, InstallNet.answer(200, 0, null))
        assertEquals(Answer.START_OVER, InstallNet.answer(416, 1000, null))
        assertEquals(Answer.RETRY, InstallNet.answer(503, 0, null))
        assertEquals(Answer.FAIL, InstallNet.answer(404, 0, null))
    }

    @Test
    fun contentRangeIsRead() {
        assertEquals(1000L, InstallNet.rangeStart("bytes 1000-4999/5000"))
        assertEquals(0L, InstallNet.rangeStart("bytes 0-9/*"))
        assertNull(InstallNet.rangeStart("1000-4999"))
        assertNull(InstallNet.rangeStart(null))
    }

    @Test
    fun roomIsCheckedForTheFileAndAndroidsCopy() {
        val mb = 1024L * 1024
        assertTrue(InstallNet.enoughSpace(free = 200 * mb, size = 60 * mb, have = 0))
        assertFalse(InstallNet.enoughSpace(free = 150 * mb, size = 60 * mb, have = 0))
        assertTrue(InstallNet.enoughSpace(free = 150 * mb, size = 60 * mb, have = 50 * mb))
        assertFalse(InstallNet.enoughSpace(free = 10 * mb, size = null, have = 0))
        assertTrue(InstallNet.enoughSpace(free = -1, size = 60 * mb, have = 0)) // unknown: Android says it
        assertEquals(20 * mb, InstallNet.spaceNeeded(free = 150 * mb, size = 60 * mb, have = 0))
        assertEquals(0L, InstallNet.spaceNeeded(free = 500 * mb, size = 60 * mb, have = 0))
    }

    @Test
    fun oneInstallPerAppAtATime() {
        var now = 0L
        val flights = InstallNet.SingleFlight(ttlMs = 1_000, clock = { now })
        assertTrue(flights.claim("app.lumo"))
        assertFalse(flights.claim("app.lumo"))
        assertTrue(flights.claim("app.foldup")) // another app goes on
        assertTrue(flights.busy("app.lumo"))
        flights.release("app.lumo")
        assertTrue(flights.claim("app.lumo"))
        now = 2_000 // Android never answered: the claim lapses
        assertFalse(flights.busy("app.lumo"))
        assertTrue(flights.claim("app.lumo"))
    }

    @Test
    fun anInstallCutByTheAppsEndIsDroppedOrLeftToAndroid() {
        val cut = InstallNet.Record(session = 7, pid = 100, committed = false)
        val sent = cut.copy(committed = true)
        assertEquals(Recovery.KEEP, InstallNet.recovery(cut, myPid = 100, sessionThere = true)) // this very start: going on
        assertEquals(Recovery.ABANDON, InstallNet.recovery(cut, myPid = 200, sessionThere = true))
        assertEquals(Recovery.KEEP, InstallNet.recovery(sent, myPid = 200, sessionThere = true)) // Android's answer still comes
        assertEquals(Recovery.FORGET, InstallNet.recovery(sent, myPid = 200, sessionThere = false))
        assertEquals(Recovery.FORGET, InstallNet.recovery(cut, myPid = 200, sessionThere = false))
    }

    @Test
    fun aRecordIsWrittenAndReadBack() {
        val r = InstallNet.Record(42, 1234, committed = true)
        assertEquals(r, InstallNet.Record.decode(r.encode()))
        assertNull(InstallNet.Record.decode("x|1|0"))
        assertNull(InstallNet.Record.decode(null))
    }

    @Test
    fun androidsRefusalsAreSaidPlainly() {
        assertNull(Installer.failureText(PackageInstaller.STATUS_FAILURE_ABORTED, null))
        assertTrue(Installer.failureText(PackageInstaller.STATUS_FAILURE_CONFLICT, null)!!.contains("signée avec une autre clé : désinstalle l'ancienne d'abord"))
        assertTrue(Installer.failureText(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, null)!!.contains("pas compatible"))
        assertTrue(Installer.failureText(PackageInstaller.STATUS_FAILURE_STORAGE, null)!!.contains("pas assez de place"))
        assertTrue(Installer.failureText(PackageInstaller.STATUS_FAILURE_INVALID, null)!!.contains("abîmé"))
        assertTrue(Installer.failureText(PackageInstaller.STATUS_FAILURE_BLOCKED, null)!!.contains("bloqué"))
        assertTrue(Installer.failureText(8, null)!!.contains("à temps"))
        assertEquals("Pas installé. Raison d'Android", Installer.failureText(PackageInstaller.STATUS_FAILURE, "Raison d'Android"))
        assertEquals("Pas installé.", Installer.failureText(PackageInstaller.STATUS_FAILURE, null))
    }
}
