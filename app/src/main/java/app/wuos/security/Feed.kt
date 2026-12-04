package app.wuos.security

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The console's choices, without Android: how the journal and the bans change, and how things read. */
object Feed {
    /** The journal with [more] added: each event once, the newest first. */
    fun merge(events: List<Event>, more: List<Event>): List<Event> =
        (more + events).distinctBy { it.id }.sortedByDescending { it.id }

    /** A ban arrives (new or changed): it replaces the one of the same address, at the top. */
    fun withBan(bans: List<Ban>, ban: Ban): List<Ban> = listOf(ban) + bans.filter { it.ip != ban.ip }

    /** A ban lifted: it stays in the list, over. */
    fun withoutBan(bans: List<Ban>, ip: String): List<Ban> = bans.map { if (it.ip == ip) it.copy(active = false) else it }

    fun stateName(state: String) = when (state) {
        "alert" -> "Alerte"
        "watch" -> "Vigilance"
        else -> "Calme"
    }

    /** What happened, in words; a kind not known yet reads plainly from its result. */
    fun kindName(e: Event): String = when (e.kind) {
        "LOGIN_OK" -> "Connexion réussie"
        "LOGIN_FAILED" -> "Mot de passe refusé"
        "UNKNOWN_USER" -> "Nom inconnu"
        "LOCKED" -> "Compte verrouillé"
        "PASSWORD_CHANGED" -> "Mot de passe changé"
        "PASSWORD_CHANGE_FAILED" -> "Changement de mot de passe refusé"
        "LOGOUT_ALL" -> "Tout déconnecter"
        "IP_BANNED" -> "Adresse bannie"
        "TRAP" -> "Tombé dans un piège"
        "HONEYTOKEN" -> "Faux identifiant utilisé"
        else -> when (e.result) {
            "success" -> "Réussi"
            "blocked" -> "Bloqué"
            else -> "Refusé"
        }
    }

    fun resultName(result: String) = when (result) {
        "success" -> "réussi"
        "blocked" -> "bloqué"
        else -> "refusé"
    }

    fun doorName(door: String?) = when (door) {
        "password" -> "mot de passe"
        "lock" -> "verrou"
        "sentinel" -> "sentinelle"
        "trap" -> "piège"
        "token" -> "jeton"
        "device" -> "appareil"
        null -> null
        else -> door
    }

    fun instant(at: String?): Instant? = at?.let { runCatching { Instant.parse(it) }.getOrNull() }

    private val time = DateTimeFormatter.ofPattern("H:mm", Locale.FRENCH)
    private val date = DateTimeFormatter.ofPattern("d MMM · H:mm", Locale.FRENCH)

    /** "à l'instant", "il y a 4 min", "il y a 2 h", "hier · 23:10", "3 déc. · 14:02". */
    fun ago(at: String?, now: Instant, zone: ZoneId): String {
        val then = instant(at) ?: return ""
        val d = Duration.between(then, now)
        val local = then.atZone(zone)
        return when {
            d.seconds < 45 -> "à l'instant"
            d.toMinutes() < 60 -> "il y a ${maxOf(1, d.toMinutes())} min"
            d.toHours() < 6 -> "il y a ${d.toHours()} h"
            local.toLocalDate() == now.atZone(zone).toLocalDate() -> "aujourd'hui · ${local.format(time)}"
            local.toLocalDate() == now.atZone(zone).toLocalDate().minusDays(1) -> "hier · ${local.format(time)}"
            else -> local.format(date)
        }
    }

    /** "jusqu'au 10 déc. · 14:00", or "définitif". */
    fun until(ban: Ban, zone: ZoneId): String =
        instant(ban.until)?.let { "jusqu'au " + it.atZone(zone).format(date) } ?: "définitif"
}
