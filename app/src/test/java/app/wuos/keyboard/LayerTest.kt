package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class LayerTest {
    private val start = KeyboardChoice()

    @Test
    fun aStyleChangesEveryLayer() {
        val c = Layer.change(1, start, start.copy(style = KeyboardStyle.NEON))
        assertEquals(setOf(Layer.BACKGROUND, Layer.KEYS, Layer.LETTERS, Layer.EFFECTS), c.layers)
        assertEquals(setOf(0), c.parts)
    }

    @Test
    fun theEffectsOnlyTheirLayer() {
        val c = Layer.change(2, start, start.copy(particles = Particles.STRONG))
        assertEquals(setOf(Layer.EFFECTS), c.layers)
        assertEquals(setOf(1), c.parts)
    }

    @Test
    fun myColoursLightWhatTheyChange() {
        val mine = start.copy(colours = ColourMode.MINE)
        assertEquals(setOf(Layer.KEYS), Layer.change(3, mine, mine.copy(own = mine.own.copy(keys = 0xFFFFFFFF))).layers)
        assertEquals(setOf(Layer.BACKGROUND), Layer.change(4, mine, mine.copy(own = mine.own.copy(backdrop = Backdrop.SOLID))).layers)
        assertEquals(setOf(2), Layer.change(5, mine, mine.copy(own = mine.own.copy(particles = 0xFFFFFFFF))).parts)
    }
}
