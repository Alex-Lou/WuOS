package app.wuos.security

import java.time.Duration
import java.time.Instant

/**
 * The labyrinth seen from above: which door stopped each attempt. Plain
 * Kotlin (tested); the drawing is in ui/SecurityMaze.kt.
 */
object Maze {
    /** The attempt got in (a sign-in that worked). */
    const val IN = -1

    /**
     * Where [e] stopped among the doors [gateIds] (in order, the outermost
     * first): the index of its door; [gateIds].size for the last one, the
     * sign-in itself (wrong password, unknown name…); [IN] when it got in.
     * The event names its door; without one, its kind hints at it.
     */
    fun stopOf(e: Event, gateIds: List<String>): Int {
        if (e.result == "success") return IN
        val hints = listOfNotNull(e.door) + when (e.kind) {
            "IP_BANNED", "BANNED", "BAN_HIT" -> listOf("ban", "sentinel")
            "TRAP" -> listOf("trap")
            "RATE_LIMITED", "LOCKED", "NAME_LOCKED" -> listOf("limit", "lock")
            else -> emptyList()
        }
        return hints.firstNotNullOfOrNull { h -> gateIds.indexOf(h).takeIf { it >= 0 } } ?: gateIds.size
    }

    /** The attempts of the last 24 h to draw, the newest first, at most [max]. */
    fun recent(events: List<Event>, now: Instant, max: Int = 12): List<Event> =
        events.filter { e -> Feed.instant(e.at)?.let { Duration.between(it, now) <= Duration.ofHours(24) } == true }.take(max)
}
