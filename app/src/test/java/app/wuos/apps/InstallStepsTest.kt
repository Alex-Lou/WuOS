package app.wuos.apps

import org.junit.Assert.assertEquals
import org.junit.Test

class InstallStepsTest {
    @Test
    fun androidsWindowThenTheScanThenTheInstall() {
        val s = InstallSteps().apply { asked() }
        assertEquals(InstallSteps.Step.CONFIRM, s.step)
        s.focus(false) // Android's window, warnings, fingerprint
        assertEquals(InstallSteps.Step.CONFIRM, s.step)
        s.focus(true) // its window closed: the scan is next
        assertEquals(InstallSteps.Step.SCAN, s.step)
        s.focus(false) // Mi Protect, then « Sauter le scan ? »
        s.focus(true)
        assertEquals(InstallSteps.Step.INSTALL, s.step)
        assertEquals("3/3 Installation…", s.text())
    }

    @Test
    fun aNewInstallStartsAgainAtOne() {
        val s = InstallSteps().apply { asked(); focus(false); focus(true) }
        s.asked()
        assertEquals("1/3 Confirme dans Android", s.text())
    }
}
