package app.wuos.panel

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The torch's modes and the equalizer's profiles (no Android in them). */
class ToolsPureTest {
    @Test fun sosIsThreeShortThreeLongThreeShort() {
        val lit = TorchSteps.SOS.filter { it.first }.map { it.second }
        assertEquals(listOf(1, 1, 1, 3, 3, 3, 1, 1, 1), lit)
        assertEquals(7, TorchSteps.SOS.last().second)
        val steps = TorchSteps(TorchMode.SOS, 5)
        assertEquals(TorchSteps.Step(5, 200), steps.next())
        assertEquals(TorchSteps.Step(0, 200), steps.next())
    }

    @Test fun strobeNeverAboveTwoHertz() {
        val steps = TorchSteps(TorchMode.STROBE, 1)
        repeat(20) { assertTrue(steps.next().ms >= 250) }
    }

    @Test fun candleStaysGentle() {
        val wavering = TorchSteps(TorchMode.CANDLE, 10, Random(1))
        repeat(200) { val s = wavering.next(); assertTrue(s.level in 4..10) }
        val onOff = TorchSteps(TorchMode.CANDLE, 1, Random(1))
        repeat(200) { assertTrue(onOff.next().ms >= 300) }
    }

    @Test fun equalizerWithinTheBandsRange() {
        val centers = intArrayOf(60, 230, 910, 3600, 14000)
        assertArrayEquals(IntArray(5), SoundBoost.levels(EqProfile.NORMAL, centers, -1500, 1500))
        assertArrayEquals(intArrayOf(300, 300, 100, 0, 0), SoundBoost.levels(EqProfile.BASS, centers, -300, 300))
        val night = SoundBoost.levels(EqProfile.NIGHT, centers, -1500, 1500)
        assertTrue(night[0] < 0 && night[4] < 0 && night[2] == 0)
    }
}
