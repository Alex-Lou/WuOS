package app.wuos.keyboard

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectBudgetTest {
    private val hz60 = 1000f / 60f

    /** [ms] of animation at 60 Hz where [slowEvery]th frame takes [slowMs] (0: all smooth). */
    private fun EffectBudget.run(ms: Int, slowEvery: Int = 0, slowMs: Float = 40f) {
        var t = 0f
        var i = 0
        while (t < ms) {
            val d = if (slowEvery > 0 && i % slowEvery == 0) slowMs else hz60
            onFrame(d, hz60)
            t += d; i++
        }
    }

    @Test
    fun startsAsChosenAndStaysThereWhenSmooth() {
        val b = EffectBudget()
        b.run(20_000)
        assertEquals(0, b.level)
        assertEquals(1f, b.factor)
    }

    @Test
    fun degradesUnderSustainedJank() {
        val b = EffectBudget()
        b.run(1_500, slowEvery = 3) // a third of the frames missed
        assertTrue(b.level >= 1)
        assertTrue(b.factor < 1f)
    }

    @Test
    fun ignoresASingleHiccup() {
        val b = EffectBudget()
        b.run(500)
        b.onFrame(400f, hz60) // one long stall (a GC, the app paused)
        b.run(3_000)
        assertEquals(0, b.level)
    }

    @Test
    fun aFewSlowFramesAreNotJank() {
        val b = EffectBudget()
        b.run(5_000, slowEvery = 10) // about 7 % of the frames slow
        assertEquals(0, b.level)
    }

    @Test
    fun recoversSlowlyOneLevelAtATime() {
        val b = EffectBudget()
        b.run(1_200, slowEvery = 2)
        val low = b.level
        assertTrue(low >= 1)
        b.run(3_000)
        assertEquals("not back after a few smooth seconds", low, b.level)
        b.run(4_000)
        assertEquals("one level back after enough smooth animation", low - 1, b.level)
        b.run(60_000)
        assertEquals(0, b.level)
        assertEquals(1f, b.factor)
    }

    @Test
    fun boundsAreRespected() {
        val b = EffectBudget()
        b.run(60_000, slowEvery = 1, slowMs = 50f)
        assertEquals(EffectBudget.LEVELS.lastIndex, b.level)
        assertEquals(0f, b.factor)
        b.run(600_000)
        assertEquals(0, b.level)
        assertEquals(0, EffectBudget(-3).level)
        assertEquals(EffectBudget.LEVELS.lastIndex, EffectBudget(99).level)
    }

    @Test
    fun nonsenseFramesAreIgnored() {
        val b = EffectBudget()
        repeat(1_000) { b.onFrame(Float.NaN, hz60); b.onFrame(-5f, hz60); b.onFrame(50f, 0f) }
        assertEquals(0, b.level)
    }

    @Test
    fun aFasterDisplayIsJudgedByItsOwnInterval() {
        val b = EffectBudget()
        val hz120 = 1000f / 120f
        repeat(200) { b.onFrame(hz60, hz120) } // 60 fps on a 120 Hz screen: every frame missed
        assertTrue(b.level >= 1)
    }

    @Test
    fun initialLevelFollowsTheDevice() {
        assertEquals(0, EffectBudget.initialLevel(lowRam = false, cores = 8))
        assertEquals(1, EffectBudget.initialLevel(lowRam = false, cores = 4))
        assertEquals(2, EffectBudget.initialLevel(lowRam = true, cores = 8))
        assertEquals(2, EffectBudget.initialLevel(lowRam = true, cores = 2))
    }

    @Test
    fun aModestPhoneStartsAtTheLowRamLevel() {
        val b = EffectBudget(0, modest = true)
        assertEquals(EffectBudget.MODEST_LEVEL, b.level)
        assertEquals(0.45f, b.factor)
        assertEquals(EffectBudget.initialLevel(lowRam = true, cores = 8), b.level)
    }

    @Test
    fun aModestPhoneNeverClimbsAboveItsCap() {
        val b = EffectBudget(0, modest = true)
        b.run(120_000)
        assertEquals(EffectBudget.MODEST_LEVEL, b.level)
    }

    @Test
    fun aModestPhoneIsJudgedMoreStrictly() {
        // About 12 % of frames slow: tolerated on a real phone, cut on the modest one.
        val real = EffectBudget()
        val modest = EffectBudget(0, modest = true)
        real.run(5_000, slowEvery = 8)
        modest.run(5_000, slowEvery = 8)
        assertEquals(0, real.level)
        assertTrue(modest.level > EffectBudget.MODEST_LEVEL)
        // A frame 1.4 intervals long: not slow for a real phone, slow for the modest one.
        val nearly = EffectBudget()
        val strict = EffectBudget(0, modest = true)
        repeat(200) { nearly.onFrame(hz60 * 1.4f, hz60); strict.onFrame(hz60 * 1.4f, hz60) }
        assertEquals(0, nearly.level)
        assertTrue(strict.level > EffectBudget.MODEST_LEVEL)
    }

    @Test
    fun switchingModestOffGoesBackToThisPhone() {
        val b = EffectBudget(1)
        b.setModest(true)
        assertTrue(b.modest)
        assertEquals(EffectBudget.MODEST_LEVEL, b.level)
        b.run(1_500, slowEvery = 2)
        b.setModest(false)
        assertFalse(b.modest)
        assertEquals(1, b.level)
        b.run(60_000)
        assertEquals(0, b.level)
    }

    @Test
    fun noBudgetMeansNoParticles() {
        val s = Sparks().apply { budget = 0f }
        s.burst(Fx.CONFETTI, Color.White, 100f, 100f, 40f, 50f, 400f, emptyList(), 1f, 1f, 1_000L)
        assertFalse(s.alive)
    }

    @Test
    fun aLowerBudgetKeepsFewerAlive() {
        val full = Sparks()
        val low = Sparks().apply { budget = 0.25f }
        repeat(30) {
            for (s in listOf(full, low)) s.burst(Fx.GRIND, Color.White, 100f, 100f, 40f, 50f, 400f, emptyList(), 1f, 1f, 1_000L)
        }
        assertTrue(low.count < full.count)
        assertTrue(full.count <= Sparks.MAX)
        // Lowered mid-way: the next step trims to the new cap.
        full.budget = 0.25f
        full.step(1f, null, 400f, 300f, 1f, 1f, 1_000L)
        assertTrue(full.count <= Sparks.MAX / 4 + 24)
    }
}
