package app.wuos.look

import androidx.compose.ui.graphics.toArgb
import app.wuos.home.Prefs
import app.wuos.ui.Palettes
import app.wuos.ui.sceneTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTokensTest {
    private fun token(css: String, name: String) = Regex("--nyx-$name:([^;}]+)").find(css)!!.groupValues[1]
    private fun hex(c: Int) = "#%06x".format(c and 0xFFFFFF)

    @Test fun `every token the scenes read is there, opaque hex`() {
        val css = sceneTokens(Palettes.of(Prefs.Theme.BRAISE))
        assertTrue(css.startsWith(":root{") && css.endsWith("}"))
        assertEquals("1", token(css, "themed"))
        for (n in listOf("bg", "bg2", "text", "art-a", "art-b", "art-mid", "art-hi", "art-shadow", "art-leaf", "art-line", "art-glow")) {
            assertTrue(n, Regex("#[0-9a-f]{6}").matches(token(css, n)))
        }
    }

    @Test fun `dark theme keeps its colours, light theme says so`() {
        val dark = Palettes.of(Prefs.Theme.BRAISE)
        val css = sceneTokens(dark)
        assertEquals("0", token(css, "light"))
        assertEquals(hex(dark.bg.toArgb()), token(css, "bg"))
        assertTrue(token(css, "art-line") != hex(dark.text.toArgb())) // the line seen on the background, not opaque text
        assertEquals("1", token(sceneTokens(Palettes.of(Prefs.Theme.PAPER)), "light"))
    }

    @Test fun `on a light theme the drawing is darker than the background`() {
        val paper = Palettes.of(Prefs.Theme.PAPER)
        val css = sceneTokens(paper)
        val a = token(css, "art-a").drop(1).toInt(16)
        fun lum(c: Int) = ((c shr 16) and 255) * 0.2126 + ((c shr 8) and 255) * 0.7152 + (c and 255) * 0.0722
        assertTrue(lum(a) < lum(paper.bg.toArgb() and 0xFFFFFF))
    }
}
