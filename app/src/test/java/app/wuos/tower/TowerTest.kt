package app.wuos.tower

import app.wuos.tower.Tower.App
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class TowerTest {
    @Test fun theIssueTitleAndLabels() {
        assertEquals("[WuPad 312] Clavier, Correcteur", Tower.issueTitle(App.WUPAD, 312, setOf("Correcteur", "Clavier")))
        assertEquals("[WuOS 40] À vérifier", Tower.issueTitle(App.WUOS, 40, emptySet()))
        assertEquals(listOf("bad-build", "wupad-312", "Clavier", "Thème"), Tower.issueLabels(App.WUPAD, 312, listOf("Thème", "Clavier")))
        assertTrue(Tower.issueBody(App.WUPAD, 312, "1.0.312", "  ça vibre trop ").contains("ça vibre trop"))
    }

    @Test fun theMarksAreOpenBadBuildIssuesNamingABuild() {
        val issues = """[
          { "number": 7, "title": "[WuPad 312] Clavier", "state": "open", "labels": [ { "name": "bad-build" }, { "name": "wupad-312" }, { "name": "Clavier" } ] },
          { "number": 8, "title": "pas une build", "state": "open", "labels": [ { "name": "bad-build" } ] },
          { "number": 9, "title": "sans bad-build", "state": "open", "labels": [ { "name": "wuos-40" } ] },
          { "number": 10, "title": "une PR", "state": "open", "pull_request": {}, "labels": [ { "name": "bad-build" }, { "name": "wuos-41" } ] },
          { "number": 11, "title": "fermée", "state": "closed", "labels": [ { "name": "bad-build" }, { "name": "wuos-42" } ] }
        ]"""
        val marks = Tower.marks(issues)
        assertEquals(listOf(Tower.Mark(7, "[WuPad 312] Clavier", App.WUPAD, 312)), marks)
        assertEquals(emptyList<Tower.Mark>(), Tower.marks("{ \"message\": \"Bad credentials\" }"))
        assertEquals(App.WUOS to 40, Tower.builtOf("wuos-40"))
        assertNull(Tower.builtOf("wupad-3x"))
        assertNull(Tower.builtOf("Clavier"))
    }

    @Test fun onlyANewerBuildIsSentAndOnlyAnOlderOneComesBack() {
        assertTrue(Tower.canSend(312, null))
        assertTrue(Tower.canSend(312, 305))
        assertFalse(Tower.canSend(305, 305))
        assertFalse(Tower.canSend(300, 305))
        assertTrue(Tower.canRollBack(300, 305))
        assertFalse(Tower.canRollBack(305, 305))
        assertFalse(Tower.canRollBack(300, null))
    }

    @Test fun tonightIsTodayOrTomorrow() {
        val paris = ZoneId.of("Europe/Paris")
        val afternoon = ZonedDateTime.of(2026, 12, 8, 15, 12, 30, 0, paris)
        assertEquals(ZonedDateTime.of(2026, 12, 8, 21, 0, 0, 0, paris), Tower.tonight(afternoon, 21))
        val late = ZonedDateTime.of(2026, 12, 8, 22, 5, 0, 0, paris)
        assertEquals(ZonedDateTime.of(2026, 12, 9, 21, 0, 0, 0, paris), Tower.tonight(late, 21))
    }

    @Test fun promoteInputsAsTheWorkflowTakesThem() {
        val at = ZonedDateTime.of(2026, 12, 8, 21, 0, 0, 0, ZoneId.of("Europe/Paris"))
        assertEquals(
            mapOf("app" to "wupad", "build" to "312", "channel" to "famille", "not_before" to "2026-12-08T21:00:00+01:00", "mode" to "silencieux", "force" to "false"),
            Tower.promoteInputs(App.WUPAD, 312, at, silent = true, force = false),
        )
        assertEquals("", Tower.promoteInputs(App.WUOS, 40, null, silent = false, force = true)["not_before"])
        assertEquals("notifié", Tower.promoteInputs(App.WUOS, 40, null, silent = false, force = true)["mode"])
        assertEquals(mapOf("app" to "wupad", "build" to "305", "channel" to "famille"), Tower.rollbackInputs(App.WUPAD, 305))
    }

    @Test fun theRuns() {
        val json = """{ "total_count": 3, "workflow_runs": [
          { "id": 1, "path": ".github/workflows/android.yml", "display_title": "Corrige le clavier", "status": "in_progress", "conclusion": null,
            "run_started_at": "2026-12-08T10:00:00Z", "updated_at": "2026-12-08T10:03:00Z", "html_url": "https://github.com/x" },
          { "id": 2, "path": ".github/workflows/promote.yml", "display_title": "Promote a build", "status": "completed", "conclusion": "failure",
            "run_started_at": "2026-12-08T09:00:00Z", "updated_at": "2026-12-08T09:01:00Z" },
          { "id": 3, "status": "queued" }
        ] }"""
        val runs = Tower.runs(json)
        assertEquals(listOf(1L, 2L), runs.map { it.id })
        assertEquals("En cours", Tower.stateOf(runs[0]))
        assertEquals("Échec", Tower.stateOf(runs[1]))
        assertEquals("Construction", Tower.whatRuns(runs[0].workflow))
        val now = java.time.Instant.parse("2026-12-08T10:04:00Z").toEpochMilli()
        assertEquals(listOf(1L), Tower.shown(runs, now).map { it.id })
        assertEquals(listOf(1L, 2L), Tower.shown(runs, now, recentMs = 4 * 3_600_000L).map { it.id })
        assertEquals(emptyList<Tower.Run>(), Tower.runs("[]"))
    }

    @Test fun tokensAndErrorsInPlainWords() {
        assertEquals("github_pat_" + "a".repeat(30), Tower.cleanToken("  github_pat_" + "a".repeat(30) + "\n"))
        assertNull(Tower.cleanToken("hello"))
        // A space or line break slipped in by a copy is removed, not refused.
        assertEquals("github_pat_abcd" + "a".repeat(30), Tower.cleanToken("github_pat_ab cd" + "a".repeat(30)))
        assertNull(Tower.cleanToken("github_pat_ab-cd" + "a".repeat(30)))
        assertTrue(Tower.whyNotToken("Github_pat_" + "a".repeat(30)).contains("majuscule"))
        assertTrue(Tower.whyNotToken("").contains("Rien"))
        assertTrue(Tower.explain(null).contains("connexion"))
        assertTrue(Tower.explain(401).contains("jeton"))
        assertTrue(Tower.explain(403).contains("Actions"))
        assertTrue(Tower.explain(500).contains("500"))
    }
}
