package app.wuos.keyboard

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SparksTest {
    private fun Sparks.tap(fx: Fx, strength: Float) =
        burst(fx, Color.White, 100f, 100f, 40f, 50f, 400f, emptyList(), strength, 1f, 1_000L)

    @Test
    fun eachStyleThrowsItsBurstAtATouch() {
        for (fx in Fx.entries - Fx.NONE) {
            val s = Sparks()
            s.tap(fx, 1f)
            assertTrue("$fx", s.alive)
        }
    }

    @Test
    fun noEffectThrowsNothing() {
        val off = Sparks().apply { tap(Fx.PETALS, 0f) }
        assertFalse(off.alive)
        val none = Sparks().apply { tap(Fx.NONE, 1f) }
        assertFalse(none.alive)
    }

    @Test
    fun theBurstEndsAndThenNothingIsLeftToDraw() {
        val s = Sparks()
        s.tap(Fx.GRIND, 1f)
        repeat(200) { s.step(1f, null, 400f, 300f, 1f, 1f, 1_000L + it * 16L) }
        assertFalse(s.alive)
    }

    @Test
    fun theDriftStopsSoonAfterTheLastTouch() {
        val s = Sparks()
        s.tap(Fx.PETALS, 1f)
        // Long after the last touch, petals stop coming and the last ones fall away.
        repeat(2_000) { s.step(1f, Drift.PETALS, 400f, 300f, 1f, 1f, 1_000L + Sparks.DRIFT_MS + 1 + it * 16L) }
        assertFalse(s.alive)
    }
}
