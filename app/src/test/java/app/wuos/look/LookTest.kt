package app.wuos.look

import app.wuos.home.Prefs
import org.junit.Assert.assertEquals
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.junit.Test

class LookTest {
    @Test fun theRowFollowsTheColumns() {
        val row = Look.row(Prefs(theme = Prefs.Theme.PAPER, font = Prefs.FontChoice.ROUND, weight = Prefs.Weight.BOLD))
        assertEquals(Look.COLUMNS.size, row.size)
        val byName = Look.COLUMNS.zip(row).toMap()
        assertEquals(1, byName["version"])
        assertEquals("PAPER", byName["theme"])
        assertEquals(1, byName["light"])
        assertEquals(0xFFE2CDC3.toInt(), byName["bg"])
        assertEquals("ROUND", byName["font"])
        assertEquals(150, byName["weightBoost"])
    }

    @Test fun everyThemeIsMadeAndReadable() {
        for (theme in Prefs.Theme.entries) {
            val row = Look.COLUMNS.zip(Look.row(Prefs(theme = theme))).toMap()
            val bg = androidx.compose.ui.graphics.Color(row["bg"] as Int)
            val text = androidx.compose.ui.graphics.Color(row["text"] as Int)
            val light = (row["light"] == 1)
            // Text reads on its page: dark on a light theme, light on a dark one.
            assertEquals(theme.name, light, text.luminance() < bg.luminance())
        }
    }

    @Test fun mineAndDuosAreShared() {
        val mine = Prefs.Mine(bg = 0xFFFFE8D6, bg2 = 0xFFFFD1DC, accent = 0xFFE0707F, accent2 = 0xFFF29E6D)
        val row = Look.COLUMNS.zip(Look.row(Prefs(theme = Prefs.Theme.MINE, mine = mine))).toMap()
        assertEquals(1, row["light"])
        // The gradient is shared, tinted like every light page.
        assertEquals(app.wuos.ui.Palettes.mine(mine).bg2!!.toArgb(), row["bg2"])
        assert(androidx.compose.ui.graphics.Color(row["bg2"] as Int).luminance() < androidx.compose.ui.graphics.Color(0xFFFFD1DC).luminance())
        val duo = Look.COLUMNS.zip(Look.row(Prefs(accent = 0xFF2DE2C0, accent2 = 0xFF36C7FF))).toMap()
        assertEquals(0xFF36C7FF.toInt(), duo["accent2"])
    }

    @Test fun theChosenMainColourIsShared() {
        val row = Look.COLUMNS.zip(Look.row(Prefs(accent = 0xFF36C7FF))).toMap()
        assertEquals(0xFF36C7FF.toInt(), row["accent"])
    }
}
