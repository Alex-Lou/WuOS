package app.wuos.apps

import app.wuos.apps.AutoUpdate.Facts
import app.wuos.apps.AutoUpdate.Line
import app.wuos.apps.AutoUpdate.Outcome
import app.wuos.apps.AutoUpdate.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoUpdateTest {
    private val ready = Facts(newer = true, self = false, ourInstall = true, ownedByOther = false, sdk = 34, trusted = true, inFront = false)

    // ------------------------------------------------------------ eligibility

    @Test
    fun aNewerTrustedAppWuOsInstalledUpdates() {
        assertEquals(Verdict.UPDATE, AutoUpdate.verdict(ready))
        assertNull(AutoUpdate.why(ready))
    }

    @Test
    fun nothingNewerIsNothingToDo() {
        val f = ready.copy(newer = false, ourInstall = false, inFront = true)
        assertEquals(Verdict.CURRENT, AutoUpdate.verdict(f))
        assertNull(AutoUpdate.why(f))
    }

    @Test
    fun onlyWhatWuOsInstalledUpdatesSilently() {
        assertEquals(Verdict.MANUAL, AutoUpdate.verdict(ready.copy(ourInstall = false)))
        assertEquals(Verdict.MANUAL, AutoUpdate.verdict(ready.copy(ownedByOther = true)))
        assertTrue(AutoUpdate.why(ready.copy(ourInstall = false))!!.contains("Pas installée par WuOS"))
    }

    @Test
    fun beforeAndroid12ItIsByHand() {
        assertEquals(Verdict.MANUAL, AutoUpdate.verdict(ready.copy(sdk = 30)))
        assertEquals(Verdict.UPDATE, AutoUpdate.verdict(ready.copy(sdk = 31)))
    }

    @Test
    fun anUnknownSignatureOrNoRightToInstallIsByHand() {
        assertEquals(Verdict.MANUAL, AutoUpdate.verdict(ready.copy(trusted = false)))
        assertEquals(Verdict.MANUAL, AutoUpdate.verdict(ready.copy(canInstall = false)))
    }

    @Test
    fun anAppInUseWaitsForTheNextNight() {
        val f = ready.copy(inFront = true)
        assertEquals(Verdict.LATER, AutoUpdate.verdict(f))
        assertTrue(AutoUpdate.why(f)!!.contains("nuit prochaine"))
    }

    @Test
    fun wuOsNeverReplacesItselfAtNight() {
        val f = ready.copy(self = true)
        assertEquals(Verdict.MANUAL, AutoUpdate.verdict(f))
        assertTrue(AutoUpdate.why(f)!!.startsWith("WuOS"))
    }

    @Test
    fun theNewApkMustTargetARecentEnoughAndroid() {
        assertTrue(AutoUpdate.targetOk(31, 29))
        assertFalse(AutoUpdate.targetOk(31, 28))
        assertFalse(AutoUpdate.targetOk(33, 29))
        assertTrue(AutoUpdate.targetOk(34, 31))
        assertFalse(AutoUpdate.targetOk(35, 32))
        assertTrue(AutoUpdate.targetOk(35, 35))
        assertTrue(AutoUpdate.targetOk(36, 34))
    }

    @Test
    fun androidAskingAnywayIsByHandNotAFault() {
        assertTrue(AutoUpdate.isManual(AutoUpdate.ASKS))
        assertTrue(AutoUpdate.isManual(AutoUpdate.OLD_TARGET))
        assertFalse(AutoUpdate.isManual("Pas installé."))
        assertFalse(AutoUpdate.isManual(null))
    }

    @Test
    fun theAppOnScreenIsTheLastResumedNotPaused() {
        assertEquals("b", AutoUpdate.front(listOf("a" to true, "a" to false, "b" to true)))
        assertNull(AutoUpdate.front(listOf("a" to true, "a" to false)))
        assertEquals("b", AutoUpdate.front(listOf("b" to true, "a" to false)))
        assertNull(AutoUpdate.front(emptyList()))
    }

    // ------------------------------------------------------------ the log

    private fun line(at: Long, pkg: String = "p$at", outcome: Outcome = Outcome.UPDATED, to: String? = "1.$at", why: String? = null) =
        Line(at, pkg, pkg.uppercase(), outcome, "1.0", to, why)

    @Test
    fun theLogKeepsTheTwentyNewest() {
        var log = emptyList<Line>()
        (1L..25L).forEach { log = AutoUpdate.keep(log, listOf(line(it))) }
        assertEquals(20, log.size)
        assertEquals(25L, log.first().at)
        assertEquals(6L, log.last().at)
    }

    @Test
    fun aRunIsAddedNewestFirst() {
        val log = AutoUpdate.keep(listOf(line(1)), listOf(line(5), line(7)))
        assertEquals(listOf(7L, 5L, 1L), log.map { it.at })
    }

    @Test
    fun theSameByHandLineEveryNightIsKeptOnce() {
        val night1 = line(1, "app.lumo", Outcome.MANUAL, "2.0", "x")
        val night2 = line(2, "app.lumo", Outcome.MANUAL, "2.0", "x")
        val log = AutoUpdate.keep(AutoUpdate.keep(emptyList(), listOf(night1)), listOf(night2))
        assertEquals(listOf(2L), log.map { it.at })
    }

    @Test
    fun theLogSurvivesItsTextAndABadOneIsEmpty() {
        val log = listOf(line(3, why = "pourquoi"), line(2, outcome = Outcome.FAILED))
        assertEquals(log, AutoUpdate.decode(AutoUpdate.encode(log)))
        assertEquals(emptyList<Line>(), AutoUpdate.decode("pas du json"))
        assertEquals(emptyList<Line>(), AutoUpdate.decode(null))
    }

    // ------------------------------------------------------------ the morning's words

    @Test
    fun theTitleCountsWhatWasUpdated() {
        val run = listOf(line(1), line(2), line(3), line(4, outcome = Outcome.MANUAL))
        assertEquals("3 apps mises à jour cette nuit", AutoUpdate.title(run, 3))
        assertEquals("1 app mise à jour cette nuit", AutoUpdate.title(listOf(line(1)), 23))
        assertEquals("1 app mise à jour aujourd'hui", AutoUpdate.title(listOf(line(1)), 14))
    }

    @Test
    fun failuresAloneAreSaidAndNothingIsNotTold() {
        assertEquals("2 mises à jour n'ont pas pu se faire cette nuit", AutoUpdate.title(listOf(line(1, outcome = Outcome.FAILED), line(2, outcome = Outcome.FAILED)), 4))
        val byHand = listOf(line(1, outcome = Outcome.MANUAL), line(2, outcome = Outcome.LATER))
        assertNull(AutoUpdate.title(byHand, 4))
        assertFalse(AutoUpdate.worthTelling(byHand))
        assertTrue(AutoUpdate.worthTelling(byHand + line(3, outcome = Outcome.FAILED)))
    }

    @Test
    fun theTextNamesTheAppsAndTheFailures() {
        val run = listOf(
            Line(1, "app.lumo", "Lumo", Outcome.UPDATED),
            Line(2, "app.foldup", "Fold-Up", Outcome.UPDATED),
            Line(3, "io.nyx.browser", "Nyx", Outcome.FAILED, why = "Pas installé."),
            Line(4, "app.wushell", "WuShell", Outcome.MANUAL),
        )
        assertEquals("Lumo, Fold-Up · 1 échec (Nyx) · 1 à la main", AutoUpdate.text(run))
        assertEquals("", AutoUpdate.text(emptyList()))
    }

    @Test
    fun aLogLineSaysWhatChanged() {
        assertEquals("Lumo : 1.0 → 1.2", AutoUpdate.lineText(Line(1, "app.lumo", "Lumo", Outcome.UPDATED, "1.0", "1.2")))
        assertEquals("Nyx : échec. Pas installé.", AutoUpdate.lineText(Line(1, "n", "Nyx", Outcome.FAILED, why = "Pas installé.")))
        assertTrue(AutoUpdate.lineText(Line(1, "w", "WuShell", Outcome.MANUAL, why = "x")).contains("à la main"))
    }
}
