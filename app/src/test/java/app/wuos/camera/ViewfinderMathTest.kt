package app.wuos.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The timer, the level, the formats and sharpening: the viewfinder's pure parts. */
class ViewfinderMathTest {
    @Test fun timerCyclesOffThreeTen() {
        assertEquals(Delay.S3, Delay.OFF.next())
        assertEquals(Delay.S10, Delay.S3.next())
        assertEquals(Delay.OFF, Delay.S10.next())
        assertEquals(Delay.OFF, Delay.of("nope"))
        assertEquals(Delay.S10, Delay.of("S10"))
    }

    @Test fun countdownTicksDownToTheShot() {
        assertEquals(listOf(3, 2, 1), Countdown.steps(Delay.S3))
        assertEquals(10, Countdown.steps(Delay.S10).size)
        assertTrue(Countdown.steps(Delay.OFF).isEmpty())
        var c = Countdown(3)
        val seen = mutableListOf<Int>()
        while (!c.done) { seen += c.left; c = c.tick() }
        assertEquals(listOf(3, 2, 1), seen)
        assertTrue(Countdown(0).done)
        assertEquals(0, Countdown(0).tick().left)
    }

    @Test fun levelReadsTheHorizon() {
        // Upright, screen upright: straight.
        assertEquals(0f, Level.angle(0f, 9.8f, 0f, 0)!!, 0.01f)
        // Turned 10° clockwise: gravity leans to −x.
        val r = Math.toRadians(10.0)
        assertEquals(10f, Level.angle((-9.8 * Math.sin(r)).toFloat(), (9.8 * Math.cos(r)).toFloat(), 0f, 0)!!, 0.01f)
        // On its side with the screen turned along (landscape): straight again.
        assertEquals(0f, Level.angle(9.8f, 0f, 0f, 90)!!, 0.01f)
        assertEquals(0f, Level.angle(-9.8f, 0f, 0f, 270)!!, 0.01f)
        // Lying flat: no horizon.
        assertNull(Level.angle(0.3f, 0.2f, 9.8f, 0))
        assertNull(Level.angle(0f, 0f, 0f, 0))
        assertNotNull(Level.angle(0f, 7f, 6f, 0))
    }

    @Test fun straightIsNearAQuarterTurn() {
        assertTrue(Level.straight(0.5f))
        assertTrue(Level.straight(89.4f))
        assertTrue(Level.straight(-179.6f))
        assertFalse(Level.straight(3f))
        assertEquals(-2f, Level.offStraight(88f), 0.001f)
    }

    @Test fun formatsCycleAndSquareIsTakenIn43() {
        assertEquals(Shape.R16_9, Shape.R4_3.next())
        assertEquals(Shape.SQUARE, Shape.R16_9.next())
        assertEquals(Shape.R4_3, Shape.SQUARE.next())
        assertFalse(Shape.SQUARE.wide)
        assertEquals(Shape.R4_3, Shape.of(null))
    }

    @Test fun sharpenLeavesFlatAreasAlone() {
        val grey = 0xFF808080.toInt()
        val row = IntArray(5) { grey }
        val out = IntArray(5)
        Sharpen.row(row, row, row, out, 5, 0.8f)
        out.forEach { assertEquals(grey, it) }
    }

    @Test fun sharpenSteepensAnEdgeAndSoftenSmoothsIt() {
        val dark = 0xFF404040.toInt(); val light = 0xFFC0C0C0.toInt()
        val row = intArrayOf(dark, dark, light, light)
        val out = IntArray(4)
        Sharpen.row(row, row, row, out, 4, 0.5f)
        assertTrue((out[1] and 0xFF) < 0x40)
        assertTrue((out[2] and 0xFF) > 0xC0)
        // Alpha kept.
        assertEquals(0xFF, out[1] ushr 24)
        Sharpen.row(row, row, row, out, 4, -0.2f)
        assertTrue((out[1] and 0xFF) > 0x40)
        assertTrue((out[2] and 0xFF) < 0xC0)
    }

    @Test fun sharpenWholeImageRowByRow() {
        val w = 4; val h = 3
        val img = Array(h) { IntArray(w) { 0xFF808080.toInt() } }
        img[1][1] = 0xFFFFFFFF.toInt()
        val before = img.map { it.copyOf() }
        Sharpen.image(w, h, 0f, { y, r -> img[y].copyInto(r) }, { y, r -> r.copyInto(img[y]) })
        for (y in 0 until h) assertTrue(before[y].contentEquals(img[y]))
        Sharpen.image(w, h, 0.5f, { y, r -> img[y].copyInto(r) }, { y, r -> r.copyInto(img[y]) })
        // Its neighbours, read before they were written: darkened by the bright pixel next to them.
        assertTrue((img[0][1] and 0xFF) < 0x80)
        assertTrue((img[2][1] and 0xFF) < 0x80)
    }
}
