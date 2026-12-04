package app.wuos.dash

import app.wuos.dash.Journal.Entry
import app.wuos.dash.Journal.Level
import org.junit.Assert.assertEquals
import org.junit.Test

class JournalTest {
    @Test fun aLineReadsBackAsItWasWritten() {
        val e = Entry(1_700_000_000_000, Level.WARN, "SMS", "Envoi échoué")
        assertEquals(listOf(e), Journal.read(Journal.line(e)))
    }

    @Test fun tabsAndLineBreaksInTheTextStayOnOneLine() {
        val e = Entry(1, Level.ERROR, "Plantage", "a\tb\nc")
        assertEquals(listOf(e.copy(text = "a b c")), Journal.read(Journal.line(e)))
    }

    @Test fun brokenLinesAreSkipped() {
        val good = Journal.line(Entry(2, Level.INFO, "Appel", "ok"))
        assertEquals(1, Journal.read("nonsense\n12\tNOPE\tx\ty\n$good\n").size)
    }

    @Test fun onlyTheLastOnesAreKept() {
        val text = (1..Journal.MAX + 20).joinToString("") { Journal.line(Entry(it.toLong(), Level.INFO, "s", "t")) }
        val read = Journal.read(text)
        assertEquals(Journal.MAX, read.size)
        assertEquals(21L, read.first().at)
    }
}
