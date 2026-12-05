package app.wuos.security

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The labyrinth seen from above (MemoCat's docs/console-securite.md, § 7):
 * where each attempt stops, read by its kind, its mark, its colour and its
 * sentence in plain words. Plain Kotlin (tested); the drawing is in
 * ui/SecurityMaze.kt.
 */
object Maze {
    /** The places a dot can stop, from Internet (top) to the heart (bottom). */
    enum class Spot { TRAP_LEFT, TRAP_RIGHT, SAND, LOCK, PASSWORD, DEVICE, TOKEN, HEART, TUNNEL, SENTINEL }

    /** Where it stops and the mark shown there. [neutral]: a kind we don't know, shown plainly at its door. */
    data class Stop(val spot: Spot, val mark: String, val neutral: Boolean = false)

    const val CROSS = "✖"
    const val TRAP_MARK = "🪤"
    const val SAND_MARK = "⌛"
    const val LOCK_MARK = "🔒"
    const val HEART_MARK = "💗"
    const val AGAIN = "🔁"
    const val WAIT = "⏳"

    /** By kind (the table of § 7); the door only for a kind we don't know; null: nowhere to draw it. */
    fun stopOf(e: Event): Stop? = when (e.kind) {
        "TRAP" -> Stop(if (trapOnLeft(e)) Spot.TRAP_LEFT else Spot.TRAP_RIGHT, CROSS)
        "HONEYTOKEN" -> Stop(if (trapOnLeft(e)) Spot.TRAP_LEFT else Spot.TRAP_RIGHT, TRAP_MARK)
        "IP_BANNED" -> Stop(Spot.SAND, SAND_MARK)
        "LOCKED" -> Stop(Spot.LOCK, LOCK_MARK)
        "LOGIN_FAILED", "UNKNOWN_USER", "PASSWORD_CHANGE_FAILED" -> Stop(Spot.PASSWORD, CROSS)
        "LOGIN_OK", "DEVICE_APPROVED", "DEVICE_ADOPTED" -> Stop(Spot.HEART, HEART_MARK)
        "PASSWORD_CHANGED", "LOGOUT_ALL" -> Stop(Spot.TOKEN, AGAIN)
        "DEVICE_PENDING" -> Stop(Spot.DEVICE, WAIT)
        "DEVICE_REFUSED" -> Stop(Spot.DEVICE, CROSS)
        "DEVICE_REMOVED" -> Stop(Spot.DEVICE, AGAIN)
        else -> spotOfDoor(e.door)?.let { Stop(it, "•", neutral = true) }
    }

    /** A banned address trying again (the live message « stuck »): into the quicksand. */
    val STUCK = Stop(Spot.SAND, SAND_MARK)

    private fun spotOfDoor(door: String?) = when (door) {
        "tunnel" -> Spot.TUNNEL
        "trap" -> Spot.TRAP_LEFT
        "sentinel" -> Spot.SENTINEL
        "lock" -> Spot.LOCK
        "device" -> Spot.DEVICE
        "password" -> Spot.PASSWORD
        "token" -> Spot.TOKEN
        else -> null
    }

    /** The two dead ends: the WordPress-like paths on the left, the rest on the right. */
    fun trapOnLeft(e: Event): Boolean {
        val d = e.detail.orEmpty().lowercase()
        return d.startsWith("/wp") || d.startsWith("/.") || d.isEmpty() && e.id % 2 == 0L
    }

    /** The dot's colour: one of us two, a robot, or someone unknown. */
    enum class Who { US, ROBOT, UNKNOWN }

    fun whoOf(e: Event): Who = when {
        e.account != null -> Who.US
        e.device.orEmpty().startsWith("Robot") -> Who.ROBOT
        else -> Who.UNKNOWN
    }

    /** The attempts of the last 24 h to draw, the newest first, at most [max] (only those with a place). */
    fun recent(events: List<Event>, now: Instant, max: Int = 12): List<Event> =
        events.filter { e -> stopOf(e) != null && Feed.instant(e.at)?.let { Duration.between(it, now) <= Duration.ofHours(24) } == true }.take(max)

    /** The sentence of § 7 for [e], in parts (bold ones marked) — joined for plain text. */
    data class Part(val text: String, val bold: Boolean = false)

    fun sentence(e: Event): List<Part> {
        val account = e.account?.let(::shownName) ?: "?"
        val detail = e.detail.orEmpty()
        fun p(t: String) = Part(t)
        fun b(t: String) = Part(t, bold = true)
        return when (e.kind) {
            "TRAP" -> listOf(p("🤖 Un robot a ouvert la fausse porte "), b(detail.ifEmpty { "?" }), p(" → "), b("piégé"), p(", banni 7 jours"))
            "HONEYTOKEN" -> listOf(p("🪤 Un robot a utilisé un "), b("faux identifiant"), p(detail.ifEmpty { "" }.let { if (it.isEmpty()) "" else " ($it)" }), p(" → banni 1 an"))
            "IP_BANNED" -> listOf(p("🛰️ Adresse ${e.ip ?: "?"} "), b("bannie")) + (if (detail.isEmpty()) emptyList() else listOf(p(" : $detail"))) + p(" → envoyée dans les sables mouvants")
            "UNKNOWN_USER" -> listOf(p("🕵️ Quelqu'un a tenté le nom « ${e.username ?: "?"} » → "), b("refusé"), p(" au mot de passe"))
            "LOGIN_FAILED" -> listOf(p("🔑 Mauvais mot de passe pour "), b(account), p(" → refusé"))
            "PASSWORD_CHANGE_FAILED" -> listOf(p("🔑 Changement de mot de passe "), b("refusé"), p(" pour $account"))
            "LOCKED" -> listOf(p("🔒 Compte « ${e.username?.let(::shownName) ?: account} » "), b("verrouillé"), p(" : trop d'essais"))
            "LOGIN_OK" -> buildList {
                add(p("💚 ")); add(b(account)); add(p(" est entré" + (e.device?.let { " · $it" } ?: "")))
                e.location?.takeIf { it.isNotBlank() }?.let { add(p(" · 📍 $it")) }
                if (e.unusual) add(b(" · ⚠️ lieu inhabituel"))
            }
            "PASSWORD_CHANGED" -> listOf(p("🔁 Mot de passe de $account changé → "), b("c'était vous ?"))
            "LOGOUT_ALL" -> listOf(p("🔁 $account a déconnecté tous ses appareils → "), b("c'était vous ?"))
            "DEVICE_PENDING" -> listOf(p("📱 Un appareil inconnu ($detail) a donné le "), b("bon mot de passe"), p(" de $account → il attend un oui"))
            "DEVICE_APPROVED" -> listOf(p("✅ Nouvel appareil de confiance pour $account : $detail"))
            "DEVICE_REFUSED" -> listOf(p("⛔ Appareil "), b("refusé"), p(" pour $account ($detail) : si ce n'était pas elle, changez le mot de passe"))
            "DEVICE_REMOVED" -> listOf(p("🗑️ $account a retiré « $detail »"))
            "DEVICE_ADOPTED" -> listOf(p("📱 $detail de $account devient de confiance"))
            else -> listOf(p(Feed.kindName(e) + (Feed.doorName(e.door)?.let { " · porte : $it" } ?: "")))
        }
    }

    /** « coincée 20 s » sentence for a stuck address (live only, never in the journal). */
    fun stuckSentence(ip: String): List<Part> =
        listOf(Part("🛰️ Adresse $ip déjà bannie → "), Part("coincée", bold = true), Part(" dans les sables mouvants"))

    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")
    fun clock(at: String?, zone: ZoneId): String = Feed.instant(at)?.atZone(zone)?.format(hhmm).orEmpty()
}
