package app.wuos.look

import app.wuos.home.Prefs
import org.junit.Assert.assertEquals
import org.junit.Test

class LookTest {
    @Test fun theRowFollowsTheColumns() {
        val row = Look.row(Prefs(theme = Prefs.Theme.PAPER, font = Prefs.FontChoice.ROUND, weight = Prefs.Weight.BOLD))
        assertEquals(Look.COLUMNS.size, row.size)
        val byName = Look.COLUMNS.zip(row).toMap()
        assertEquals(1, byName["version"])
        assertEquals("PAPER", byName["theme"])
        assertEquals(1, byName["light"])
        assertEquals(0xFFF2E9DA.toInt(), byName["bg"])
        assertEquals("ROUND", byName["font"])
        assertEquals(150, byName["weightBoost"])
    }

    @Test fun theChosenMainColourIsShared() {
        val row = Look.COLUMNS.zip(Look.row(Prefs(accent = 0xFF36C7FF))).toMap()
        assertEquals(0xFF36C7FF.toInt(), row["accent"])
    }
}
