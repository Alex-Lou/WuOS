package app.wuos.gallery

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The gallery's sorting and words, without Android (DaysTest). */
object Days {
    private val fr = Locale.FRANCE
    private val sameYear = DateTimeFormatter.ofPattern("EEEE d MMMM", fr)
    private val otherYear = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", fr)

    fun day(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    /** « Aujourd'hui », « Hier », « Mardi 3 décembre », « Lundi 4 mars 2024 ». */
    fun title(day: LocalDate, today: LocalDate): String = when (day) {
        today -> "Aujourd'hui"
        today.minusDays(1) -> "Hier"
        else -> (if (day.year == today.year) sameYear else otherYear).format(day).replaceFirstChar { it.titlecase(fr) }
    }

    /** [items] (newest first) cut into days, in order. */
    fun <T> byDay(items: List<T>, zone: ZoneId = ZoneId.systemDefault(), at: (T) -> Long): List<Pair<LocalDate, List<T>>> {
        val out = ArrayList<Pair<LocalDate, MutableList<T>>>()
        for (it in items) {
            val d = day(at(it), zone)
            if (out.lastOrNull()?.first == d) out.last().second.add(it) else out.add(d to mutableListOf(it))
        }
        return out
    }

    /** A new album's name made safe for a folder: no « / », no leading dot, not empty; null when nothing is left. */
    fun albumName(raw: String): String? =
        raw.replace('/', ' ').replace('\\', ' ').trim().trimStart('.').trim().take(60).ifEmpty { null }

    /** The folder an album renamed to [name] ends in: same parent, new last part. « DCIM/Camera/ » → « DCIM/Vacances/ ». */
    fun renamed(relPath: String, name: String): String {
        val parts = relPath.trim('/').split('/')
        return (parts.dropLast(1) + name).joinToString("/") + "/"
    }

    /** « 0:07 », « 12:40 », « 1:02:03 » for a video's length. */
    fun length(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** « 2,4 Mo », « 830 Ko ». */
    fun size(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> "%.1f Go".format(fr, bytes / 1e9)
        bytes >= 1_000_000 -> "%.1f Mo".format(fr, bytes / 1e6)
        else -> "${(bytes / 1000).coerceAtLeast(1)} Ko"
    }

    /** « 1 photo », « 3 vidéos », « 5 éléments ». */
    fun count(photos: Int, videos: Int): String = when {
        videos == 0 -> if (photos > 1) "$photos photos" else "$photos photo"
        photos == 0 -> if (videos > 1) "$videos vidéos" else "$videos vidéo"
        else -> "${photos + videos} éléments"
    }
}
