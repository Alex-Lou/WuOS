package app.wuos.home

import java.time.LocalDateTime
import java.time.MonthDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsTest {
    @Test fun theWordStaysTheSameAllThroughAMoment() {
        assertEquals(Words.of(LocalDateTime.of(2026, 5, 12, 7, 0)), Words.of(LocalDateTime.of(2026, 5, 12, 10, 59)))
    }

    @Test fun theWordChangesWithTheMomentOfTheDay() {
        val day = (0..23).map { Words.of(LocalDateTime.of(2026, 5, 12, it, 0)) }.toSet()
        assertTrue("only ${day.size} words in a day", day.size >= 4)
    }

    @Test fun theWordChangesFromDayToDay() {
        val week = (1..7).map { Words.of(LocalDateTime.of(2026, 5, it, 8, 0)) }.toSet()
        assertTrue("only ${week.size} words in a week of mornings", week.size >= 4)
    }

    @Test fun christmasHasItsOwnWord() {
        assertEquals("Joyeux Noël ! 🎁", Words.of(LocalDateTime.of(2026, 12, 25, 15, 0)))
        assertNotEquals(Words.of(LocalDateTime.of(2026, 12, 25, 15, 0)), Words.of(LocalDateTime.of(2026, 12, 26, 15, 0)))
    }

    @Test fun momentsAndSeasons() {
        assertEquals(Words.Moment.NIGHT, Words.momentOf(3))
        assertEquals(Words.Moment.MORNING, Words.momentOf(5))
        assertEquals(Words.Moment.LATE, Words.momentOf(23))
        assertEquals(Words.Season.WINTER, Words.seasonOf(MonthDay.of(1, 10)))
        assertEquals(Words.Season.SUMMER, Words.seasonOf(MonthDay.of(8, 1)))
        assertEquals(Words.Season.WINTER, Words.seasonOf(MonthDay.of(12, 22)))
    }

    @Test fun everyWordOfAYearIsShortEnoughForTheCard() {
        var t = LocalDateTime.of(2026, 1, 1, 0, 0)
        while (t.year == 2026) {
            val w = Words.of(t)
            assertTrue("too long: $w", w.length <= 70)
            t = t.plusHours(3)
        }
    }
}
