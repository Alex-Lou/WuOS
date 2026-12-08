package app.wuos.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TapsTest {
    @Test fun countsMapToActions() {
        assertEquals("click", Taps.action(1))
        assertEquals("doubleclick", Taps.action(2))
        assertEquals("rightclick", Taps.action(3))
        assertEquals("rightclick", Taps.action(5))
    }

    @Test fun aTapJoinsOnlyIfSoonAndNear() {
        assertTrue(Taps.joins(1, 200, 10f, 8f))
        assertTrue(Taps.joins(2, Taps.WINDOW, 0f, 8f))
        assertFalse(Taps.joins(1, Taps.WINDOW + 1, 0f, 8f))
        assertFalse(Taps.joins(1, 100, 100f, 8f))
        assertFalse(Taps.joins(0, 100, 0f, 8f))
        assertFalse(Taps.joins(3, 100, 0f, 8f))
    }

    @Test fun threeTapsAreFinal() {
        assertFalse(Taps.final(2))
        assertTrue(Taps.final(3))
    }
}

class TapRowTest {
    private val click = TapRow.Out.Click(1)
    private val double = TapRow.Out.Click(2)
    private val down = TapRow.Out.Down
    private val up = TapRow.Out.Up

    @Test fun aTapClicksOnceNothingMoreComes() {
        val row = TapRow()
        assertEquals(emptyList<TapRow.Out>(), row.land(0, 10f, 10f, 8f))
        assertEquals(emptyList<TapRow.Out>(), row.tap(80))
        assertEquals(listOf(click), row.flush())
        assertEquals(emptyList<TapRow.Out>(), row.flush())
    }

    @Test fun tapThenQuickTapDoubleClicks() {
        val row = TapRow()
        row.land(0, 10f, 10f, 8f); row.tap(80)
        assertTrue(row.land(200, 12f, 10f, 8f).isEmpty())
        assertTrue(row.canDrag)
        assertTrue(row.tap(260).isEmpty())
        assertEquals(listOf(double), row.flush())
    }

    @Test fun tapThenTouchAndSlideDragsWithoutTheFirstClick() {
        val row = TapRow()
        row.land(0, 10f, 10f, 8f); row.tap(80)
        row.land(200, 10f, 10f, 8f)
        assertEquals(listOf(down), row.slide()) // no click before the button goes down
        assertTrue(row.dragging)
        assertEquals(emptyList<TapRow.Out>(), row.flush())
        assertEquals(listOf(up), row.lift())
        assertFalse(row.dragging)
        assertEquals(emptyList<TapRow.Out>(), row.lift())
    }

    @Test fun tapThenTouchAndStayDragsToo() {
        val row = TapRow()
        row.land(0, 10f, 10f, 8f); row.tap(80)
        row.land(200, 10f, 10f, 8f)
        assertEquals(listOf(down), row.hold())
        assertEquals(listOf(up), row.lift())
    }

    @Test fun aSlideWithoutATapBeforeOnlyMoves() {
        val row = TapRow()
        row.land(0, 10f, 10f, 8f)
        assertFalse(row.canDrag)
        assertEquals(emptyList<TapRow.Out>(), row.slide())
        assertFalse(row.dragging)
        assertEquals(emptyList<TapRow.Out>(), row.lift())
    }

    @Test fun aTouchTooLateOrTooFarSendsTheTapThenOnlyMoves() {
        val late = TapRow(window = 200)
        late.land(0, 10f, 10f, 8f); late.tap(80)
        assertEquals(listOf(click), late.land(300, 10f, 10f, 8f))
        assertFalse(late.canDrag)
        assertEquals(emptyList<TapRow.Out>(), late.slide())

        val far = TapRow()
        far.land(0, 10f, 10f, 8f); far.tap(80)
        assertEquals(listOf(click), far.land(150, 500f, 10f, 8f))
        assertFalse(far.canDrag)
    }

    @Test fun theWindowIsTheOwners() {
        val row = TapRow(window = 400)
        row.land(0, 0f, 0f, 8f); row.tap(50)
        assertTrue(row.land(420, 0f, 0f, 8f).isEmpty()) // 370 ms: still joins
        assertTrue(row.canDrag)
        assertEquals(150L, Taps.clampWindow(10)); assertEquals(400L, Taps.clampWindow(9000))
    }

    @Test fun threeTapsRightClickAtOnceAndTwoTapsCannotDrag() {
        val row = TapRow()
        row.land(0, 0f, 0f, 8f); row.tap(50)
        row.land(100, 0f, 0f, 8f); row.tap(150)
        row.land(200, 0f, 0f, 8f)
        assertFalse(row.canDrag) // a drag comes only right after a single tap
        assertEquals(listOf(TapRow.Out.Click(3)), row.tap(250))
    }

    @Test fun heldLongAfterTapsSendsThemThenDrags() {
        val row = TapRow()
        row.land(0, 0f, 0f, 8f); row.tap(50)
        row.land(100, 0f, 0f, 8f); row.tap(150)
        row.land(200, 0f, 0f, 8f)
        assertEquals(listOf(double, down), row.hold())
        assertEquals(listOf(up), row.lift())
    }

    @Test fun withoutTapToClickTapsDoNothingAndNeverDrag() {
        val row = TapRow(tapToClick = false)
        row.land(0, 0f, 0f, 8f)
        assertTrue(row.tap(50).isEmpty())
        assertTrue(row.flush().isEmpty())
        row.land(100, 0f, 0f, 8f)
        assertFalse(row.canDrag)
        assertTrue(row.slide().isEmpty())
        // Held still then slid: still a drag.
        row.land(500, 0f, 0f, 8f)
        assertEquals(listOf(down), row.hold())
        assertEquals(listOf(up), row.lift())
    }
}
