package app.wuos.system

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnScreenTest {
    @Test
    fun theHomeComingBackBeforeTheAppLeavesKeepsItOn() {
        val s = OnScreen()
        s.take("app/mail")
        s.take("home") // the home in front first (resumeWhilePausing)…
        assertFalse(s.leave("app/mail")) // …then Mail's « gone »: not stopped
        assertTrue(s.leave("home"))
    }

    @Test
    fun theOneInFrontLeavingStopsIt() {
        val s = OnScreen()
        s.take("home")
        assertTrue(s.leave("home"))
        assertFalse(s.leave("home")) // already off (the rescue screen's pause, say)
    }
}
