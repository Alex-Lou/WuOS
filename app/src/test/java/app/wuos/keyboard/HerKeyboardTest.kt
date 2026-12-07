package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HerKeyboardTest {
    // His own keyboard, as unlike hers as it gets.
    private val his = KeyboardChoice(
        style = KeyboardStyle.NEON, particles = Particles.LOW, colours = ColourMode.MINE,
        own = OwnColours(Backdrop.GRADIENT, 1, 2, GradientWay.ACROSS, keys = 3, particles = 4, outline = 5),
        vibration = Vibration.STRONG,
    )

    @Test
    fun onWearsHersAndKeepsHisAside() {
        val (state, worn) = HerKeyboard.turnOn(HerKeyboard(), his)
        assertTrue(state.on)
        assertEquals(his, state.mine)
        assertEquals(KeyboardStyle.PAWS, worn.style)
        assertEquals("Patounes", worn.style.label)
        assertEquals(Particles.STRONG, worn.particles)
        assertEquals(ColourMode.THEME, worn.colours)
        assertEquals(OwnColours(), worn.own)
        // Her vibration is not known: his stays.
        assertEquals(Vibration.STRONG, worn.vibration)
    }

    @Test
    fun offGivesHisBackExactly_evenAfterTryingThings() {
        val (on, hers) = HerKeyboard.turnOn(HerKeyboard(), his)
        val tried = hers.copy(style = KeyboardStyle.WOLF, particles = Particles.NONE, vibration = Vibration.OFF)
        val (off, back) = HerKeyboard.turnOff(on, tried)
        assertEquals(his, back)
        assertFalse(off.on)
        assertNull(off.mine)
    }

    @Test
    fun onTwiceNeverSavesHersOverHis() {
        val (on, hers) = HerKeyboard.turnOn(HerKeyboard(), his)
        val (again, worn) = HerKeyboard.turnOn(on, hers)
        assertEquals(his, again.mine)
        assertEquals(hers, worn)
        assertEquals(his, HerKeyboard.turnOff(again, worn).second)
    }

    @Test
    fun offWithNothingKeptLeavesTheKeyboardAsItIs() {
        assertEquals(his, HerKeyboard.turnOff(HerKeyboard(on = true, mine = null), his).second)
        assertEquals(his, HerKeyboard.turnOff(HerKeyboard(), his).second)
    }

    @Test
    fun theSavedSlotSurvivesJson() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val (on, _) = HerKeyboard.turnOn(HerKeyboard(), his)
        val read = json.decodeFromString(HerKeyboard.serializer(), json.encodeToString(HerKeyboard.serializer(), on))
        assertEquals(on, read)
    }
}
