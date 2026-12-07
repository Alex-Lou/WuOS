package app.wuos.ui.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class MikoEngineTest {
    @Test fun aSpringSettles() {
        val s = Spring(0f); s.t = 10f
        repeat(600) { s.step(1f / 60) }
        assertEquals(10f, s.v, .05f)
    }

    @Test fun legsReachOrStretchTowardsTheirFoot() {
        val near = ik(0f, 0f, 10f, 10f, 10f, 10f, 1f)
        assertEquals(10f, near[2], .01f); assertEquals(10f, near[3], .01f)
        val far = ik(0f, 0f, 100f, 0f, 10f, 10f, 1f) // too far: stretched, never longer
        assertTrue(hypot(far[2], far[3]) <= 20f)
    }

    @Test fun eachSurfaceMapsBothWays() {
        val e = MikoEngine(); e.resize(1080f, 2200f, 1900f, 4f)
        val a = CompanionApp("x", 100f, 800f, 260f, 960f)
        for (f in listOf(e.floorFrame(), e.wallFrame(1), e.wallFrame(-1), e.ceilFrame(), e.perchFrame(a))) {
            val w = f.toWorld(123f, 1850f); val l = f.toLocal(w[0], w[1])
            assertEquals(123f, l[0], .01f); assertEquals(1850f, l[1], .01f)
        }
    }

    @Test fun aLongLifeOfHisStaysSane() {
        val e = MikoEngine(kotlin.random.Random(3)); e.resize(1080f, 2200f, 1900f, 4f)
        e.apps = listOf(CompanionApp("a", 100f, 1300f, 260f, 1460f), CompanionApp("b", 460f, 1300f, 620f, 1460f), CompanionApp("c", 800f, 1100f, 960f, 1260f))
        for (m in MikoEngine.NEXT.keys) {
            e.setMode(m)
            repeat(60 * 30) {
                e.step(1f / 60)
                assertTrue("$m: NaN", !e.x.isNaN() && !e.y.isNaN() && e.points().hx.isFinite())
            }
        }
        // a long while on his own
        e.auto = true; e.setMode("walk")
        repeat(60 * 600) { e.step(1f / 60); assertTrue(!e.x.isNaN()) }
    }

    @Test fun hisMarksHeal() {
        val e = MikoEngine(); e.resize(1080f, 2200f, 1900f, 4f)
        e.wear += Wear("a", true, .5f, 0f)
        e.auto = false; e.setMode("sit")
        repeat((60 * (MikoEngine.HEAL + 1)).toInt()) { e.step(1f / 60) }
        assertTrue(e.wear.isEmpty())
    }
}
