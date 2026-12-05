package app.wuos.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallStepsTest {
    @Test
    fun androidThenTheFingerprintThenTheScanThenDone() {
        val s = InstallSteps().apply { asked() }
        assertEquals("1/4 Touche « Installer »", s.text())
        s.focus(false) // Android's window
        assertEquals(InstallSteps.Step.CONFIRM, s.step)
        s.focus(true)
        assertEquals(InstallSteps.Step.PRINT, s.step)
        s.focus(false) // the warning, the fingerprint
        s.focus(true)
        assertEquals("3/4 Scan : touche « Sauter »", s.text())
        s.focus(false) // the scan
        s.focus(true)
        assertEquals(InstallSteps.Step.INSTALL, s.step)
    }

    @Test
    fun androidsYesMeansTheScanMayStillCome() {
        // Both of Android's screens in one go (ours never in front between): the yes says the scan is next.
        val s = InstallSteps().apply { asked(); focus(false) }
        s.installed()
        assertEquals(InstallSteps.Step.SCAN, s.step)
        s.finished()
        assertEquals("4/4 Installation…", s.text())
    }

    @Test
    fun neverGoesBack() {
        val s = InstallSteps().apply { asked(); focus(false); focus(true); focus(false); focus(true) }
        s.installed()
        assertEquals(InstallSteps.Step.SCAN, s.step)
        s.focus(true)
        assertEquals(InstallSteps.Step.SCAN, s.step)
    }

    @Test
    fun aNewInstallStartsAgainAtOne() {
        val s = InstallSteps().apply { asked(); focus(false); focus(true) }
        s.asked()
        assertEquals("1/4 Touche « Installer »", s.text())
    }

    @Test
    fun theTimelineSaysWhatCameAndWhen() {
        var now = 1_000L
        val s = InstallSteps { now }.apply { asked() }
        now += 1_500; s.focus(false)
        now += 4_000; s.installed()
        val t = s.timeline()
        assertTrue(t, t.startsWith("0.0 s fenêtre demandée"))
        assertTrue(t, "1.5 s couvert (1)" in t)
        assertTrue(t, "5.5 s Android : oui" in t)
    }
}
