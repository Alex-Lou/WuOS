package app.wuos.apps

import app.wuos.apps.InstallFlow.Check
import app.wuos.apps.InstallFlow.Mark
import app.wuos.apps.InstallFlow.Phase
import app.wuos.apps.InstallFlow.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallFlowTest {
    private val fresh = InstallFlow("app.foldup", "Fold-Up", from = "1.3.0", to = "1.4.2")

    @Test
    fun goesThroughEachStepInOrder() {
        var f = fresh.downloaded(0, 1000, now = 0)
        assertEquals(Mark.ACTIVE, f.mark(Step.DOWNLOAD))
        assertEquals(Mark.WAITING, f.mark(Step.VERIFY))
        f = f.verifying()
        assertEquals(Mark.DONE, f.mark(Step.DOWNLOAD))
        assertEquals(Mark.ACTIVE, f.mark(Step.VERIFY))
        f = f.checked(Check.OK, Check.OK).installing()
        assertEquals(Phase.INSTALL, f.phase)
        assertEquals(Mark.ACTIVE, f.mark(Step.INSTALL))
        f = f.finished(true)
        assertEquals(Phase.DONE, f.phase)
        Step.entries.forEach { assertEquals(Mark.DONE, f.mark(it)) }
    }

    @Test
    fun neverGoesBackNorChangesOnceEnded() {
        val installing = fresh.verifying().installing()
        assertEquals(Phase.INSTALL, installing.downloaded(10, 100, 5).phase)
        assertEquals(Phase.INSTALL, installing.verifying().phase)
        val done = installing.finished(true)
        assertSame(done, done.fail("trop tard"))
        assertSame(done, done.checked(Check.BAD, Check.BAD))
        val failed = fresh.fail("Pas de réseau")
        assertSame(failed, failed.installing())
        assertSame(failed, failed.finished(true))
    }

    @Test
    fun aRefusedCheckFailsAtTheVerification() {
        val sha = fresh.verifying().checked(Check.BAD, Check.WAITING)
        assertEquals(Phase.FAILED, sha.phase)
        assertEquals(Mark.DONE, sha.mark(Step.DOWNLOAD))
        assertEquals(Mark.FAILED, sha.mark(Step.VERIFY))
        assertEquals(Mark.WAITING, sha.mark(Step.INSTALL))
        val cert = fresh.verifying().checked(Check.OK, Check.BAD)
        assertEquals(Phase.FAILED, cert.phase)
        assertTrue(cert.error!!.contains("signé"))
        // Nothing announced, no key registered: it goes on.
        assertEquals(Phase.VERIFY, fresh.verifying().checked(Check.NONE, Check.NONE).phase)
    }

    @Test
    fun androidsRefusalSaysWhy() {
        val f = fresh.verifying().installing()
        assertEquals("Pas installée : annulée ou refusée.", f.finished(false).error)
        assertEquals("Pas signé pareil", f.finished(false, "Pas signé pareil").error)
        assertEquals(Mark.FAILED, f.finished(false).mark(Step.INSTALL))
    }

    @Test
    fun allowComesFirstThenTheDownload() {
        val asked = fresh.needsAllow()
        assertEquals(Phase.ALLOW, asked.phase)
        Step.entries.forEach { assertEquals(Mark.WAITING, asked.mark(it)) }
        assertEquals(Phase.DOWNLOAD, asked.downloaded(1, 10, 0).phase)
    }

    @Test
    fun speedIsMeasuredEveryHalfSecondAndSmoothed() {
        var f = fresh.downloaded(0, 10_000_000, now = 0)
        assertEquals(0L, f.speed)
        f = f.downloaded(100_000, 10_000_000, now = 200) // too soon: not measured
        assertEquals(0L, f.speed)
        assertEquals(100_000L, f.done)
        f = f.downloaded(1_000_000, 10_000_000, now = 1000) // 1 MB in 1 s
        assertEquals(1_000_000L, f.speed)
        f = f.downloaded(1_500_000, 10_000_000, now = 2000) // then 0.5 MB/s: smoothed between
        assertEquals(800_000L, f.speed)
        assertEquals(15, f.percent)
    }

    @Test
    fun percentUnknownWithoutASize() {
        assertNull(fresh.downloaded(500, -1, 0).percent)
        assertEquals(100, fresh.downloaded(2000, 1000, 0).percent)
    }

    @Test
    fun versionsFromTags() {
        assertEquals("1.4.2", InstallFlow.version("v1.4.2"))
        assertEquals("2.0.1", InstallFlow.version("messenger-v2.0.1"))
        assertEquals("0.9-beta", InstallFlow.version("v0.9-beta"))
        assertEquals("latest", InstallFlow.version("latest"))
        assertNull(InstallFlow.version(null))
        assertEquals("1.3.0 → 1.4.2", InstallFlow.versions("1.3.0", "1.4.2"))
        assertEquals("Nouvelle : 1.4.2", InstallFlow.versions(null, "1.4.2"))
    }

    @Test
    fun sizesAndSpeedInFrench() {
        assertEquals("512 o", InstallFlow.bytes(512))
        assertEquals("860 Ko", InstallFlow.bytes(860L * 1024))
        assertEquals("12,4 Mo", InstallFlow.bytes((12.4 * 1024 * 1024).toLong()))
        assertEquals("1,2 Mo/s", InstallFlow.speed((1.2 * 1024 * 1024).toLong()))
        assertEquals("", InstallFlow.speed(0))
        assertEquals("3,0 Mo sur 12,0 Mo · 1,0 Mo/s", InstallFlow.progress(3L shl 20, 12L shl 20, 1L shl 20))
        assertEquals("3,0 Mo", InstallFlow.progress(3L shl 20, -1, 0))
    }
}
