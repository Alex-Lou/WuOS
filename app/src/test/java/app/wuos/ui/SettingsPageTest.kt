package app.wuos.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsPageTest {
    @Test
    fun backOnReglagesClosesTheWindow() {
        assertNull(SettingsPage.MAIN.back)
    }

    @Test
    fun whatReglagesOpensGoesBackToIt() {
        for (p in listOf(SettingsPage.CUSTOMIZE, SettingsPage.SECURITY, SettingsPage.APPS, SettingsPage.TOWER)) {
            assertEquals(SettingsPage.MAIN, p.back)
        }
    }

    @Test
    fun theLabyrinthAndTheReportGoBackToTheConsole() {
        assertEquals(SettingsPage.SECURITY, SettingsPage.LABYRINTH.back)
        assertEquals(SettingsPage.SECURITY, SettingsPage.REPORT.back)
    }

    @Test
    fun everyPageEndsOnReglagesThenCloses() {
        for (start in SettingsPage.entries) {
            var p: SettingsPage? = start
            var steps = 0
            while (p != null && steps < 10) { p = p.back; steps++ }
            assertNull(p) // never a loop
        }
    }
}
