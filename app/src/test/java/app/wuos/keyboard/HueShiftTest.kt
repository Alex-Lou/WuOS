package app.wuos.keyboard

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HueShiftTest {
    private fun near(a: Color, b: Color) {
        assertEquals(a.red, b.red, 0.01f); assertEquals(a.green, b.green, 0.01f); assertEquals(a.blue, b.blue, 0.01f); assertEquals(a.alpha, b.alpha, 0.01f)
    }

    @Test
    fun aColourTurnsRoundTheWheelKeepingItsLight() {
        near(Color(0xFF00FF00), hueShift(Color(0xFFFF0000), 120f))
        near(Color(0xFFFF0000), hueShift(Color(0xFF0000FF), 120f))
        near(Color(0xFF0000FF), hueShift(Color(0xFFFF0000), -120f))
        near(Color(0x80FF0000), hueShift(Color(0x80FF0000), 360f))
    }

    @Test
    fun aGreyStaysGrey() {
        near(Color(0xFF808080), hueShift(Color(0xFF808080), 200f))
        near(Color.White, hueShift(Color.White, 45f))
    }

    @Test
    fun aGreyHasNoHue() {
        assertNull(hueOf(Color(0xFF808080)))
        assertEquals(0f, hueOf(Color(0xFFFF0000))!!, 0.5f)
        assertEquals(240f, hueOf(Color(0xFF0000FF))!!, 0.5f)
    }
}
