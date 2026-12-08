package app.wuos.tower

import app.wuos.tower.Tower.App
import app.wuos.update.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressTest {
    private fun info(build: Int, changes: List<String> = emptyList(), title: String? = null, rollbackOf: Int? = null) =
        Channel.Info(build, "1.0.$build", "WuPad-$build.apk", "a".repeat(64), 10, title = title, changes = changes, rollbackOf = rollbackOf)

    private fun run(id: Long, wf: String, at: Long, status: String = "in_progress", conclusion: String? = null) =
        Tower.Run(id, wf, "t", status, conclusion, at, at, "https://github.com/run/$id")

    @Test fun namesAndChanges() {
        assertEquals("WuPad — Clavier plus précis", Tower.nameOf(App.WUPAD, info(3, title = "Clavier plus précis")))
        assertEquals(listOf("Petites corrections"), Tower.changesOf(info(3)))
        val builds = listOf(info(5, listOf("Thème", "Effets")), info(4, listOf("Clavier", "thème")), info(3, listOf("Ancien")))
        // What Anya (at 3) receives with 5: 4 then 5, each line once.
        assertEquals(listOf("Clavier", "thème", "Effets"), Tower.between(builds, 3, 5))
        // Back to 4 from 5: what is taken away.
        assertEquals(listOf("Thème", "Effets"), Tower.between(builds, 4, 5))
        assertEquals(listOf("Ancien", "Clavier", "thème", "Effets"), Tower.between(builds, null, 5))
    }

    @Test fun ago() {
        assertEquals("à l'instant", Tower.ago(100_000, 90_000))
        assertEquals("il y a 5 min", Tower.ago(5 * 60_000L, 0))
        assertEquals("il y a 2 h", Tower.ago(2 * 3_600_000L + 10, 0))
        assertEquals("il y a 3 j", Tower.ago(3 * 86_400_000L, 0))
    }

    @Test fun eta() {
        assertNull(Progress.median(emptyList()))
        assertEquals(5L, Progress.median(listOf(9, 1, 5)))
        assertEquals(4L, Progress.median(listOf(2, 6, 1, 9)))
        assertEquals("encore ~12 min", Progress.eta(15 * 60_000L, 3 * 60_000L))
        assertEquals("bientôt", Progress.eta(60_000L, 50_000L))
        assertNull(Progress.eta(null, 0))
        assertEquals("3 min 05", Progress.elapsed(185_000))
    }

    @Test fun sendGoesAskedSendingThenOnlyDoneWhenSeen() {
        val p = Progress.Pending("x", Progress.Kind.SEND, "wupad", 12, "famille", null, askedAt = 1_000_000)
        val seenOld = Progress.Seen(info(11), info(12), emptyList(), true)
        assertEquals(Progress.Stage.ASKED, Progress.next(p, null, seenOld, 1_010_000).stage)
        val r = run(7, "promote.yml", 1_005_000)
        val sending = Progress.next(p, Progress.runFor(p, listOf(r, run(6, "promote.yml", 0))), seenOld, 1_020_000)
        assertEquals(Progress.Stage.SENDING, sending.stage)
        assertEquals(7L, sending.runId)
        // The run succeeded, but the server does not show it yet: never « done ».
        val ok = run(7, "promote.yml", 1_005_000, "completed", "success")
        assertEquals(Progress.Stage.SENDING, Progress.next(sending, ok, seenOld, 1_030_000).stage)
        val done = Progress.next(sending, ok, Progress.Seen(info(12), info(12), emptyList(), true), 1_040_000)
        assertEquals(Progress.Stage.DONE, done.stage)
        assertTrue(done.finished)
    }

    @Test fun failureAndGivingUp() {
        val p = Progress.Pending("x", Progress.Kind.ROLLBACK, "wupad", 9, askedAt = 0)
        val building = Progress.next(p, run(3, "rollback.yml", 1000), null, 2000)
        assertEquals(Progress.Stage.BUILDING, building.stage)
        val failed = Progress.next(building, run(3, "rollback.yml", 1000, "completed", "failure"), null, 3000)
        assertEquals(Progress.Stage.FAILED, failed.stage)
        assertTrue(failed.failure!!.contains("échec"))
        assertEquals(Progress.Stage.FAILED, Progress.next(p, null, null, Progress.GIVE_UP_MS + 1).stage)
    }

    @Test fun onlineCheck() {
        val seen = Progress.Seen(info(14, rollbackOf = 9), info(15), listOf(info(15, title = "Nouveau nom")), controlled = true)
        fun p(kind: Progress.Kind, build: Int = 0, channel: String = "famille", title: String? = null) = Progress.Pending("x", kind, "wupad", build, channel, title, 0)
        assertTrue(Progress.online(p(Progress.Kind.SEND, 15, "test"), seen))
        assertFalse(Progress.online(p(Progress.Kind.SEND, 15), seen))
        assertTrue(Progress.online(p(Progress.Kind.ROLLBACK, 9), seen))
        assertTrue(Progress.online(p(Progress.Kind.TAKE), seen))
        assertFalse(Progress.online(p(Progress.Kind.GIVE), seen))
        assertTrue(Progress.online(p(Progress.Kind.RENAME, 15, title = "Nouveau nom"), seen))
        assertFalse(Progress.shellBlock(p(Progress.Kind.SEND, 15)).contains("github_pat"))
        val kept = listOf(p(Progress.Kind.SEND, 15))
        assertEquals(kept, Progress.decode(Progress.encode(kept)))
        assertEquals("Build the APK", Progress.currentStep("""{"jobs":[{"steps":[{"name":"Checkout","status":"completed"},{"name":"Build the APK","status":"in_progress"}]}]}"""))
    }

    @Test fun controlAndRenameInputs() {
        assertEquals(mapOf("app" to "wucine", "action" to "prendre le contrôle"), Tower.controlInputs(App.WUCINE, true))
        assertEquals("renommer", Tower.renameInputs(App.WULINK, 4, " Liaison ")["action"])
        assertEquals("Liaison", Tower.renameInputs(App.WULINK, 4, " Liaison ")["title"])
        assertEquals(App.WULINK to 4, Tower.builtOf("wulink-4"))
        assertEquals(5, Tower.buildOf("""{"build":5,"sig":"x"}"""))
    }
}
