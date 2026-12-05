package app.wuos.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class WaterStringTest {
    private val dt = 1 / 60f

    /** The edge going up at [speed] dp/s for [frames], held at [thumb] or let go. */
    private fun WaterString.run(frames: Int, speed: Float, held: Boolean = false, thumb: Float = 0.5f, start: Float = 800f): Float {
        var y = start
        repeat(frames) { y -= speed * dt; step(dt, y, 400f, moving = true, held = held, thumb = thumb, dir = 1) }
        return y
    }

    @Test
    fun aStillCurtainStaysFlat() {
        val s = WaterString(Random(1))
        repeat(120) { s.step(dt, 500f, 400f, moving = false, held = false, thumb = 0.5f, dir = 1) }
        assertTrue(s.calm)
    }

    @Test
    fun goingUpTheEdgeLagsBelowAndStaysWithinBounds() {
        val s = WaterString(Random(1))
        s.run(30, 900f)
        assertTrue("lags behind (down)", s.d[WaterString.N / 2] > 1f)
        assertTrue(s.d.all { abs(it) <= WaterString.MAX + 5f })
    }

    @Test
    fun theThumbLeads() {
        val s = WaterString(Random(1))
        s.run(30, 900f, held = true, thumb = 0.5f)
        assertTrue("under the thumb less behind than at the sides", s.d[WaterString.N / 2] < s.d[2])
    }

    @Test
    fun turningBackFoldsItOverTheOtherWay() {
        val s = WaterString(Random(1))
        val y = s.run(40, 900f, held = true)
        assertTrue(s.d[2] > 5f)
        s.run(60, -900f, held = true, start = y)
        assertTrue("now hanging above", s.d[2] < -5f)
    }

    @Test
    fun letGoItSettlesFlat() {
        val s = WaterString(Random(1))
        val y = s.run(30, 1200f)
        repeat(60 * 8) { s.step(dt, y, 400f, moving = false, held = false, thumb = 0.5f, dir = 1) }
        assertTrue(s.calm)
    }

    @Test
    fun dropsOnlyWhenFastAndNeverTooMany() {
        val slow = WaterString(Random(1))
        slow.run(60, 150f)
        assertTrue(slow.drops.isEmpty())
        val fast = WaterString(Random(1))
        fast.run(90, 2500f)
        assertTrue(fast.drops.isNotEmpty())
        assertTrue(fast.drops.size <= WaterString.MAX_DROPS)
    }
}
