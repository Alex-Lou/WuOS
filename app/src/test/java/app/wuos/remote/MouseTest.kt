package app.wuos.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MouseTest {
    private fun near(a: Float, b: Float) = assertEquals(a, b, 1e-4f)

    @Test fun defaultsAreTodaysFeel() {
        val m = MouseSetup()
        near(Trackpad.GAIN, m.speed)
        assertTrue(m.acceleration)
        near(Trackpad.BOOST, Mouse.boost(m))
        assertTrue(m.tapToClick)
        assertEquals(Taps.WINDOW, m.tapWindow)
        assertFalse(m.invertScroll)
    }

    @Test fun valuesAreKeptInTheirBounds() {
        val m = Mouse.sane(MouseSetup(speed = 9f, accelStrength = -1f, scrollSpeed = Float.NaN, tapWindow = 5))
        near(4f, m.speed); near(Mouse.STRENGTH_MIN, m.accelStrength); near(1f, m.scrollSpeed)
        assertEquals(Taps.WINDOW_MIN, m.tapWindow)
        near(0.2f, Mouse.sane(MouseSetup(speed = 0f)).speed)
        assertEquals(Taps.WINDOW_MAX, Mouse.sane(MouseSetup(tapWindow = 1000)).tapWindow)
    }

    @Test fun slidersMoveInFineSteps() {
        near(1.25f, Mouse.step(1.26f)); near(0.2f, Mouse.step(0.21f)); near(4f, Mouse.step(3.99f))
    }

    @Test fun accelerationOffAddsNothingAndStrengthScales() {
        near(0f, Mouse.boost(MouseSetup(acceleration = false, accelStrength = 3f)))
        near(Trackpad.BOOST * 2f, Mouse.boost(MouseSetup(accelStrength = 2f)))
    }

    @Test fun scrollStepsFollowSpeedAndDirection() {
        // Fingers down 50 px at 1×: two steps of 24 px, the page goes up (negative), 2 px kept.
        val (s, rest) = Mouse.scroll(0f, 50f, MouseSetup())
        assertEquals(-2, s); near(2f, rest)
        // The rest adds up with the next slide.
        assertEquals(-1, Mouse.scroll(rest, 22f, MouseSetup()).first)
        // Twice as fast: a step every 12 px.
        assertEquals(-4, Mouse.scroll(0f, 50f, MouseSetup(scrollSpeed = 2f)).first)
        // Inverted: the other way.
        assertEquals(2, Mouse.scroll(0f, 50f, MouseSetup(invertScroll = true)).first)
        // Fingers up.
        assertEquals(2, Mouse.scroll(0f, -50f, MouseSetup()).first)
        // Less than a step: nothing yet, all kept.
        val (none, kept) = Mouse.scroll(0f, 10f, MouseSetup())
        assertEquals(0, none); near(10f, kept)
    }

    @Test fun keptAndReadBackOrDefaultsWithTheOldSpeed() {
        val m = MouseSetup(speed = 2.35f, acceleration = false, accelStrength = 1.5f, scrollSpeed = 0.5f, invertScroll = true, tapToClick = false, tapWindow = 320)
        assertEquals(m, Mouse.decode(Mouse.encode(m)))
        assertEquals(MouseSetup(), Mouse.decode(null))
        near(2f, Mouse.decode(null, legacyGain = 2f).speed)
        near(2f, Mouse.decode("{oops", legacyGain = 2f).speed)
        assertEquals(MouseSetup(), Mouse.decode("""{"speed":"fast"}"""))
        near(3f, Mouse.decode("""{"speed":3,"future":true}""").speed)
    }
}
