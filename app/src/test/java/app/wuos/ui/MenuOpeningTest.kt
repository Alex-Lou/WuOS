package app.wuos.ui

import app.wuos.home.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MenuOpeningTest {
    @Test
    fun theThemeChoosesUnlessOneIsForced() {
        assertEquals(Passage.JELLY, passageFor(Prefs(theme = Prefs.Theme.OCEAN)))
        assertEquals(Passage.ORIGAMI, passageFor(Prefs(theme = Prefs.Theme.PAPER)))
        assertEquals(Passage.HOLE, passageFor(Prefs(theme = Prefs.Theme.GALAXY)))
        assertEquals(Passage.SILK, passageFor(Prefs(theme = Prefs.Theme.BRAISE)))
        assertEquals(Passage.HOLE, passageFor(Prefs(theme = Prefs.Theme.OCEAN, menuOpening = Prefs.MenuOpening.HOLE)))
        assertNull(passageFor(Prefs(menuOpening = Prefs.MenuOpening.SLIDE)))
    }

    @Test
    fun theAnimatedBackgroundComesFirst() {
        assertEquals(Passage.JELLY, passageFor(Prefs(theme = Prefs.Theme.PAPER, liveScene = Prefs.LiveScene.MEDUSES)))
    }
}
