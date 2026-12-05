package app.wuos.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CurtainTest {
    @Test fun aThumbStillMovingDecidesByItsWay() {
        // Raised a little, then flicked back: closed; pulled a little, then flicked on: open.
        assertFalse(Curtain.endsOpen(0.6f, -900f, wasOpen = false))
        assertTrue(Curtain.endsOpen(0.05f, 900f, wasOpen = false))
        assertFalse(Curtain.endsOpen(0.95f, -900f, wasOpen = true))
    }

    @Test fun aThumbAtRestDecidesByHowFar() {
        // A short pull is enough from either side.
        assertTrue(Curtain.endsOpen(0.2f, 0f, wasOpen = false))
        assertFalse(Curtain.endsOpen(0.1f, 0f, wasOpen = false))
        assertFalse(Curtain.endsOpen(0.8f, 0f, wasOpen = true))
        assertTrue(Curtain.endsOpen(0.9f, 100f, wasOpen = true))
    }
}
