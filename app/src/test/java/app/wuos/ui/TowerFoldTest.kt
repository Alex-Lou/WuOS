package app.wuos.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TowerFoldTest {
    @Test
    fun runningAndAlertsOpenOnlyWhenTheyHaveSomething() {
        assertFalse(TowerFold.defaultOpen(TowerFold.Group.RUNNING, 0, 0, true))
        assertTrue(TowerFold.defaultOpen(TowerFold.Group.RUNNING, 1, 0, true))
        assertFalse(TowerFold.defaultOpen(TowerFold.Group.ALERTS, 3, 0, true))
        assertTrue(TowerFold.defaultOpen(TowerFold.Group.ALERTS, 0, 2, true))
    }

    @Test
    fun tokenOpensOnlyWhileMissingAndOthersStayAsPlanned() {
        assertTrue(TowerFold.defaultOpen(TowerFold.Group.TOKEN, 0, 0, false))
        assertFalse(TowerFold.defaultOpen(TowerFold.Group.TOKEN, 0, 0, true))
        assertTrue(TowerFold.defaultOpen(TowerFold.Group.APPS, 0, 0, true))
        assertFalse(TowerFold.defaultOpen(TowerFold.Group.PC, 0, 0, true))
        assertFalse(TowerFold.defaultOpen(TowerFold.Group.URGENCE, 0, 0, true))
        assertTrue(TowerFold.appDefaultOpen(1))
        assertFalse(TowerFold.appDefaultOpen(0))
    }

    @Test
    fun theOwnersChoiceBeatsTheDefault() {
        assertTrue(TowerFold.resolve(true, false))
        assertFalse(TowerFold.resolve(false, true))
        assertTrue(TowerFold.resolve(null, true))
    }

    @Test
    fun summaries() {
        assertEquals("3 apps sous contrôle · 1 à réparer", TowerFold.appsSummary(3, 0, 1))
        assertEquals("1 app sous contrôle · 2 libres", TowerFold.appsSummary(1, 2, 0))
        assertEquals("Lecture du serveur…", TowerFold.appsSummary(0, 0, 0))
        assertEquals("Rien à signaler", TowerFold.alertsSummary(0, 0, false))
        assertEquals("1 échec · 2 à réparer · 1 erreur", TowerFold.alertsSummary(1, 2, true))
        assertEquals("Rien en cours", TowerFold.runningSummary(0, 0, 0))
        assertEquals("2 actions en cours · 1 terminée", TowerFold.runningSummary(2, 1, 0))
        assertEquals("WuLink libre · 1 à réparer", TowerFold.pcSummary("WuLink", false, 1))
        assertEquals("WuLink : pas de réponse", TowerFold.pcSummary("WuLink", null, 0))
    }

    @Test
    fun appFoldedToOneLine() {
        assertEquals("WuPad · chez Anya: build 311 · test: 318", TowerFold.appLine("WuPad", "chez Anya", true, 311, 318))
        assertEquals("WuOS · famille: rien · test: rien", TowerFold.appLine("WuOS", "famille", true, null, null))
        assertEquals("WuOS · pas de réponse du serveur", TowerFold.appLine("WuOS", "famille", false, 1, 2))
    }

    @Test
    fun urgenceLines() {
        assertEquals("Propriétaires · téléphone ✓ · papier ✗ · PC ✗", TowerFold.keysLine(true, false, false))
        assertEquals("Fichier de contrôle · ordre n° 7", TowerFold.fileLine(7, ""))
        assertEquals("Fichier de contrôle · serveur muet", TowerFold.fileLine(null, "serveur muet"))
        assertEquals("Appareils · aucun", TowerFold.devicesLine(0, 0, 0))
        assertEquals("Appareils · 3 appareils · 1 restreint · 1 en quarantaine", TowerFold.devicesLine(3, 1, 1))
    }

    @Test
    fun corruptSavedStateFallsBackToDefaults() {
        val all = mapOf("f.g.apps" to false, "f.app.wupad" to "oops", "other" to true, "f.x" to 5)
        assertEquals(mapOf("g.apps" to false), TowerFold.clean(all))
        assertEquals(emptyMap<String, Boolean>(), TowerFold.clean(null))
    }

    @Test
    fun allKeysCoverGroupsAppsAndUrgence() {
        val keys = TowerFold.allKeys(listOf("wupad", "wuos"))
        assertTrue("g.urgence" in keys && "app.wupad" in keys && "urg.keys" in keys && "urg.gh.5" in keys)
        assertEquals(keys.size, keys.toSet().size)
    }
}
