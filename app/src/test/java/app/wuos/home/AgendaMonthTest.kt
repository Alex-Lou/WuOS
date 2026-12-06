package app.wuos.home

import app.wuos.home.Upcoming.Event
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class AgendaMonthTest {
    private val zone = ZoneId.of("Europe/Paris")
    private fun at(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()

    @Test fun monthGridFromMondayToSunday() {
        val cells = AgendaMonth.cells(YearMonth.of(2026, 12)) // starts on a Tuesday
        assertEquals(LocalDate.of(2026, 11, 30), cells.first())
        assertEquals(DayOfWeek.SUNDAY, cells.last().dayOfWeek)
        assertEquals(35, cells.size)
        assertEquals(42, AgendaMonth.cells(YearMonth.of(2026, 8)).size) // Saturday 1st: six weeks
        assertEquals(28, AgendaMonth.cells(YearMonth.of(2027, 2)).size) // Monday 1st, 28 days
    }

    @Test fun eventsOnEachDayTheyCoverAllDayFirst() {
        val dentist = Event(1, "Dentiste", at(LocalDateTime.of(2026, 12, 8, 14, 30)), at(LocalDateTime.of(2026, 12, 8, 15, 15)), false, 0)
        val trip = Event(
            2, "Lyon", LocalDate.of(2026, 12, 8).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            LocalDate.of(2026, 12, 10).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(), true, 0,
        )
        val days = AgendaMonth.byDay(listOf(dentist, trip), zone)
        assertEquals(listOf("Lyon", "Dentiste"), days[LocalDate.of(2026, 12, 8)]?.map { it.title })
        assertEquals(listOf("Lyon"), days[LocalDate.of(2026, 12, 9)]?.map { it.title })
        assertEquals(null, days[LocalDate.of(2026, 12, 10)]) // ends at midnight: not on the 10th
    }

    @Test fun remindersOfferedAndNamed() {
        assertEquals(listOf(null, 0, 10, 30, 60, 1440), AgendaMonth.reminders(30))
        assertEquals(listOf(null, 0, 10, 15, 30, 60, 1440), AgendaMonth.reminders(15))
        assertEquals("Non", AgendaMonth.reminderLabel(null))
        assertEquals("À l'heure", AgendaMonth.reminderLabel(0))
        assertEquals("30 min", AgendaMonth.reminderLabel(30))
        assertEquals("1 h", AgendaMonth.reminderLabel(60))
        assertEquals("1 h 30", AgendaMonth.reminderLabel(90))
        assertEquals("La veille", AgendaMonth.reminderLabel(1440))
        assertEquals("2 jours avant", AgendaMonth.reminderLabel(2880))
    }

    @Test fun reminderTitles() {
        val now = at(LocalDateTime.of(2026, 12, 8, 14, 0))
        val begin = at(LocalDateTime.of(2026, 12, 8, 14, 30))
        assertEquals("Dentiste dans 30 min", AgendaMonth.alertTitle("Dentiste", begin, false, now, zone))
        assertEquals("Dentiste maintenant", AgendaMonth.alertTitle("Dentiste", begin, false, begin, zone))
        assertEquals("Dîner à 19:00", AgendaMonth.alertTitle("Dîner", at(LocalDateTime.of(2026, 12, 8, 19, 0)), false, now, zone))
        assertEquals("Dîner demain à 19:00", AgendaMonth.alertTitle("Dîner", at(LocalDateTime.of(2026, 12, 9, 19, 0)), false, now, zone))
        val christmas = LocalDate.of(2026, 12, 9).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals("Noël demain", AgendaMonth.alertTitle("Noël", christmas, true, now, zone))
    }

    @Test fun reminderText() {
        val b = at(LocalDateTime.of(2026, 12, 8, 14, 30))
        val e = at(LocalDateTime.of(2026, 12, 8, 15, 15))
        assertEquals("14:30 – 15:15 · Cabinet Dr Martin", AgendaMonth.alertText(b, e, false, "Cabinet Dr Martin", zone))
        assertEquals("Toute la journée", AgendaMonth.alertText(b, e, true, "", zone))
    }

    @Test fun monthTitle() = assertEquals("Décembre 2026", AgendaMonth.title(YearMonth.of(2026, 12)))
}
