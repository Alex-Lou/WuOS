package app.wuos.home

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The agenda card's choices, without Android: which events come next, in
 * what order, and how their day and time read ("Demain · 9:30").
 */
object Upcoming {
    /** One event of the phone's agenda (one occurrence of it, for a repeating one). */
    data class Event(
        val id: Long,
        val title: String,
        val begin: Long,
        val end: Long,
        val allDay: Boolean,
        /** The colour of its calendar (ARGB). */
        val color: Int,
        /** From the agenda of birthdays (Google's "Anniversaires"…). */
        val birthday: Boolean = false,
        /** It has a reminder (the Agenda shows a small bell). */
        val hasAlarm: Boolean = false,
    )

    /**
     * The day an event starts. All-day events are stored at midnight UTC:
     * their day is read in UTC, else they would slip to the day before in Spain.
     */
    fun dayOf(e: Event, zone: ZoneId): LocalDate =
        if (e.allDay) Instant.ofEpochMilli(e.begin).atOffset(ZoneOffset.UTC).toLocalDate()
        else Instant.ofEpochMilli(e.begin).atZone(zone).toLocalDate()

    /** Still to come or going on at [now] (an all-day event lasts until the end of its last day). */
    fun notOver(e: Event, now: LocalDateTime, zone: ZoneId): Boolean =
        if (e.allDay) Instant.ofEpochMilli(e.end).atOffset(ZoneOffset.UTC).toLocalDate() > now.toLocalDate()
        else e.end > now.atZone(zone).toInstant().toEpochMilli()

    /** The next [max] events: by day, the all-day ones first in their day, then by time. */
    fun next(events: List<Event>, now: LocalDateTime, zone: ZoneId, max: Int = 3): List<Event> =
        events.filter { notOver(it, now, zone) && it.title.isNotBlank() }
            .sortedWith(compareBy<Event>({ maxOf(dayOf(it, zone), now.toLocalDate()) }, { !it.allDay }, { it.begin }))
            .take(max)

    private val time = DateTimeFormatter.ofPattern("H:mm", Locale.FRENCH)
    private val date = DateTimeFormatter.ofPattern("EEEE d MMM", Locale.FRENCH)

    /** "Aujourd'hui · 14:30", "Demain · toute la journée", "Jeudi 5 déc. · 9:00", "En cours · jusqu'à 15:00". */
    fun whenOf(e: Event, now: LocalDateTime, zone: ZoneId): String {
        val today = now.toLocalDate()
        val start = maxOf(dayOf(e, zone), today)
        val day = when (start) {
            today -> "Aujourd'hui"
            today.plusDays(1) -> "Demain"
            else -> start.format(date).replaceFirstChar { it.titlecase(Locale.FRENCH) }
        }
        if (e.allDay) return "$day · toute la journée"
        val begin = Instant.ofEpochMilli(e.begin).atZone(zone).toLocalDateTime()
        if (begin <= now) {
            val end = Instant.ofEpochMilli(e.end).atZone(zone).toLocalDateTime()
            return "En cours · jusqu'à ${end.format(time)}"
        }
        return "$day · ${begin.format(time)}"
    }
}
