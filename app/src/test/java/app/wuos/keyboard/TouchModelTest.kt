package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchModelTest {
    private fun teach(t: TouchModel, c: Char, dx: Float, dy: Float, times: Int) = repeat(times) { t.touched(c, dx, dy); t.settle() }

    @Test fun nothingMovesWhileLittleIsKnown() {
        val t = TouchModel()
        teach(t, 'e', 0.3f, 0.3f, TouchModel.GLOBAL_FROM - 1)
        assertEquals(Pair(0f, 0f), t.offset('e'))
        assertEquals(Pair(0f, 0f), t.overall())
    }

    @Test fun aSteadyHabitIsLearnedAndBounded() {
        val t = TouchModel()
        teach(t, 'e', 0.25f, 0.2f, 200)
        val (dx, dy) = t.offset('e')
        assertTrue(dx > 0.18f && dx <= TouchModel.MAX)
        assertTrue(dy > 0.14f && dy <= TouchModel.MAX)
        // Never more than a third of a key, whatever the touches.
        val far = TouchModel()
        teach(far, 'a', 0.5f, -0.5f, 300)
        assertTrue(far.offset('a').first <= TouchModel.MAX && far.offset('a').second >= -TouchModel.MAX)
    }

    @Test fun aSlipErasedIsNotLearned() {
        val t = TouchModel()
        teach(t, 'e', 0f, 0f, 100)
        repeat(100) { t.touched('e', 0.5f, 0.5f); t.erased() } // each one erased just after
        t.settle()
        assertEquals(0f, t.offset('e').first, 0.01f)
    }

    @Test fun aTouchFarFromTheCentreIsNotLearned() {
        val t = TouchModel()
        teach(t, 'e', 0.9f, 0f, 100) // beyond FAR: perhaps another key meant
        assertEquals(Pair(0f, 0f), t.overall())
    }

    @Test fun keptAndReadBack() {
        val t = TouchModel()
        teach(t, 'r', -0.2f, 0.1f, 80)
        val back = TouchModel.read(t.write())
        assertEquals(t.offset('r').first, back.offset('r').first, 0.0001f)
        assertEquals(t.overall().second, back.overall().second, 0.0001f)
        // A damaged file reads as nothing learned, never a crash.
        assertEquals(Pair(0f, 0f), TouchModel.read("*\tNaN\tx\t3\nzz\t1\t1\t1\n").overall())
    }

    @Test fun theAimFollowsTheHabit() {
        // AZERTY, 1000 px: a touch just inside « r », right by « e ». With a learned habit of
        // landing a third to the right of « e », the same touch is read as « e ».
        val placed = Keys.place(Keys.rows(Keys.Page.LETTERS), 1000f, 100f)
        val e = placed.first { it.key.text == "e" }
        val r = placed.first { it.key.text == "r" }
        val x = r.left + 6f
        val y = e.centerY
        assertEquals("r", Keys.aim(placed, x, y, 0f, likely = { null })?.key?.text)
        val habit = { c: Char -> if (c == 'e') Pair(0.3f, 0f) else Pair(0f, 0f) }
        assertEquals("e", Keys.aim(placed, x, y, 0f, likely = { null }, offset = habit)?.key?.text)
    }
}
