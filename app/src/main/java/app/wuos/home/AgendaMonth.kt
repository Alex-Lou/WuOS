package app.wuos.home

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** The Agenda's month and reminders, without Android. */
object AgendaMonth {
    /** The days of [month]'s grid: from the Monday of its first week to the Sunday of its last (5 or 6 weeks). */
    fun cells(month: YearMonth): List<LocalDate> {
        val first = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val last = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
    }

    /** [events] by their day (an event over several days on each of them), all-day ones first, then by time. */
    fun byDay(events: List<Upcoming.Event>, zone: ZoneId): Map<LocalDate, List<Upcoming.Event>> {
        val days = mutableMapOf<LocalDate, MutableList<Upcoming.Event>>()
        events.forEach { e ->
            val start = Upcoming.dayOf(e, zone)
            // The last day it covers: an end at midnight belongs to the day before.
            val endZone = if (e.allDay) java.time.ZoneOffset.UTC else zone
            val end = Instant.ofEpochMilli(maxOf(e.begin, e.end - 1)).atZone(endZone).toLocalDate()
            var d = start
            var n = 0
            while (!d.isAfter(end) && n < 62) { days.getOrPut(d) { mutableListOf() } += e; d = d.plusDays(1); n++ }
        }
        return days.mapValues { (_, list) -> list.sortedWith(compareBy({ !it.allDay }, { it.begin })) }
    }

    /** The reminders offered (minutes before; null: none), with [current] when it is another one (15 min from elsewhere…). */
    fun reminders(current: Int?): List<Int?> {
        val base = listOf(null, 0, 10, 30, 60, 1440)
        return if (current in base) base else (base + current).sortedBy { it ?: -1 }
    }

    fun reminderLabel(minutes: Int?): String = when {
        minutes == null -> "Non"
        minutes == 0 -> "À l'heure"
        minutes == 1440 -> "La veille"
        minutes % 1440 == 0 -> "${minutes / 1440} jours avant"
        minutes % 60 == 0 -> "${minutes / 60} h"
        minutes > 60 -> "${minutes / 60} h ${minutes % 60}"
        else -> "$minutes min"
    }

    private val hours = DateTimeFormatter.ofPattern("HH:mm", Locale.FRENCH)

    /** The reminder's title: « Dentiste dans 30 min », « Dentiste à 14:30 », « Noël demain »… */
    fun alertTitle(title: String, begin: Long, allDay: Boolean, now: Long, zone: ZoneId): String {
        val name = title.ifBlank { "Évènement" }
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        if (allDay) {
            val day = Instant.ofEpochMilli(begin).atZone(java.time.ZoneOffset.UTC).toLocalDate()
            return name + when (day) {
                today -> " aujourd'hui"
                today.plusDays(1) -> " demain"
                else -> " le " + day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH))
            }
        }
        val minutes = Math.round((begin - now) / 60_000.0)
        val at = Instant.ofEpochMilli(begin).atZone(zone)
        return name + when {
            minutes <= 0 -> " maintenant"
            minutes < 60 -> " dans $minutes min"
            at.toLocalDate() == today -> " à " + at.format(hours)
            at.toLocalDate() == today.plusDays(1) -> " demain à " + at.format(hours)
            else -> " le " + at.format(DateTimeFormatter.ofPattern("EEEE d MMMM 'à' HH:mm", Locale.FRENCH))
        }
    }

    /** « 14:30 – 15:15 · Cabinet Dr Martin », « Toute la journée ». */
    fun alertText(begin: Long, end: Long, allDay: Boolean, place: String, zone: ZoneId): String {
        val time = if (allDay) "Toute la journée"
        else Instant.ofEpochMilli(begin).atZone(zone).format(hours) + " – " + Instant.ofEpochMilli(end).atZone(zone).format(hours)
        return if (place.isBlank()) time else "$time · $place"
    }

    /** « Décembre 2026 ». */
    fun title(month: YearMonth): String =
        month.atDay(1).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)).replaceFirstChar { it.titlecase(Locale.FRENCH) }
}
