package app.wuos.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class DaysTest {
    private val today = LocalDate.of(2026, 12, 5)

    @Test fun titles() {
        assertEquals("Aujourd'hui", Days.title(today, today))
        assertEquals("Hier", Days.title(today.minusDays(1), today))
        assertEquals("Jeudi 3 décembre", Days.title(LocalDate.of(2026, 12, 3), today))
        assertEquals("Lundi 4 mars 2024", Days.title(LocalDate.of(2024, 3, 4), today))
    }

    @Test fun byDayKeepsOrder() {
        val utc: ZoneId = ZoneOffset.UTC
        val day = 86_400_000L
        val at = listOf(3 * day + 5, 3 * day + 1, 2 * day + 9, 0L)
        val groups = Days.byDay(at, utc) { it }
        assertEquals(listOf(2, 1, 1), groups.map { it.second.size })
        assertEquals(LocalDate.of(1970, 1, 4), groups.first().first)
    }

    @Test fun albumNames() {
        assertEquals("Vacances été", Days.albumName("  Vacances été "))
        assertEquals("a b", Days.albumName("a/b"))
        assertEquals("cache", Days.albumName("..cache"))
        assertNull(Days.albumName(" / "))
    }

    @Test fun renamedKeepsTheParent() {
        assertEquals("DCIM/Vacances/", Days.renamed("DCIM/Camera/", "Vacances"))
        assertEquals("Pictures/Noël/", Days.renamed("Pictures/Screenshots/", "Noël"))
    }

    @Test fun words() {
        assertEquals("0:07", Days.length(7_400))
        assertEquals("1:02:03", Days.length(3_723_000))
        assertEquals("1 photo", Days.count(1, 0))
        assertEquals("3 vidéos", Days.count(0, 3))
        assertEquals("5 éléments", Days.count(2, 3))
        assertEquals("2,4 Mo", Days.size(2_400_000))
    }
}
