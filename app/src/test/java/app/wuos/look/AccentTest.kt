package app.wuos.look

import androidx.compose.ui.graphics.Color
import app.wuos.home.Prefs
import app.wuos.ui.Palettes
import app.wuos.ui.contrast
import app.wuos.ui.withAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentTest {
    @Test fun yellowOnPaperIsDarkenedUntilItReads() {
        val paper = Palettes.of(Prefs.Theme.PAPER)
        val p = paper.withAccent(0xFFFFD84D)
        assertTrue(contrast(p.accent, p.bg) >= 3f)
        assertTrue(p.accent != Color(0xFFFFD84D.toInt()))
    }

    @Test fun aReadableColourIsKeptAsChosen() {
        val dark = Palettes.of(Prefs.Theme.BRAISE)
        assertEquals(Color(0xFFFFD84D.toInt()), dark.withAccent(0xFFFFD84D).accent)
    }

    @Test fun aDarkColourOnADarkThemeIsLightened() {
        val dark = Palettes.of(Prefs.Theme.BRAISE)
        val p = dark.withAccent(0xFF2A1B6E)
        assertTrue(contrast(p.accent, p.bg) >= 3f)
    }

    @Test fun myThemeKeepsItsColoursReadableToo() {
        // A pale page with pale yellow and pale pink: both made readable.
        val p = Palettes.made(0xFFFAF6EE, null, 0xFFFFF0A0, 0xFFFFD6E0)
        assertTrue(contrast(p.accent, p.bg) >= 3f)
        assertTrue(contrast(p.accent2, p.bg) >= 3f)
    }
}
