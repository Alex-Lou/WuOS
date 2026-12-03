package app.wuos.home

import app.wuos.home.Upcoming.Event
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class UpcomingTest {
    private val zone = ZoneId.of("Europe/Madrid")
    private val now = LocalDateTime.of(2026, 12, 3, 10, 0) // a Thursday

    private fun at(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()
    private fun timed(id: Long, title: String, begin: LocalDateTime, hours: Long = 1) = Event(id, title, at(begin), at(begin.plusHours(hours)), false, 0)
    private fun allDay(id: Long, title: String, day: LocalDate, days: Long = 1) = Event(
        id, title,
        day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        day.plusDays(days).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        true, 0,
    )

    @Test fun pastEventsGoAndTheNextThreeComeInOrder() {
        val events = listOf(
            timed(1, "Fini", now.minusHours(3)),
            timed(2, "Dentiste", now.plusDays(1).withHour(9)),
            timed(3, "Café", now.withHour(15)),
            allDay(4, "Anniversaire de Léa", now.toLocalDate().plusDays(1)),
            timed(5, "Plus tard", now.plusDays(6)),
        )
        assertEquals(listOf(3L, 4L, 2L), Upcoming.next(events, now, zone).map { it.id })
    }

    @Test fun anAllDayEventIsOnItsOwnDayEvenInSpain() {
        val e = allDay(1, "Congés", now.toLocalDate())
        assertEquals(now.toLocalDate(), Upcoming.dayOf(e, zone))
        assertEquals("Aujourd'hui · toute la journée", Upcoming.whenOf(e, now, zone))
        // Over at midnight, not before.
        assertEquals(1, Upcoming.next(listOf(e), now.withHour(23), zone).size)
        assertEquals(0, Upcoming.next(listOf(e), now.plusDays(1).withHour(0), zone).size)
    }

    @Test fun aLongAllDayEventStartedBeforeShowsAsToday() {
        val e = allDay(1, "Vacances", now.toLocalDate().minusDays(2), days = 5)
        assertEquals("Aujourd'hui · toute la journée", Upcoming.whenOf(e, now, zone))
    }

    @Test fun howTheDaysRead() {
        assertEquals("Aujourd'hui · 15:00", Upcoming.whenOf(timed(1, "a", now.withHour(15)), now, zone))
        assertEquals("Demain · 9:30", Upcoming.whenOf(timed(1, "a", now.plusDays(1).withHour(9).withMinute(30)), now, zone))
        assertEquals("Samedi 5 déc. · 18:00", Upcoming.whenOf(timed(1, "a", now.plusDays(2).withHour(18)), now, zone))
        assertEquals("En cours · jusqu'à 11:30", Upcoming.whenOf(Event(1, "a", at(now.minusMinutes(30)), at(now.plusMinutes(90)), false, 0), now, zone))
    }

    @Test fun eventsWithoutTitleAreLeftOut() {
        assertEquals(0, Upcoming.next(listOf(timed(1, " ", now.plusHours(1))), now, zone).size)
    }
}
