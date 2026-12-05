package app.wuos.security

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * The MemoCat security console's contract (v1), as MemoCat's server sends
 * it. Unknown fields are ignored and missing ones take their default, so a
 * newer server does not break WuOS.
 */
val SecurityJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

@Serializable
data class Overview(
    /** calm, watch or alert. */
    val state: String = "calm",
    val summary: String = "",
    val lastEventAt: String? = null,
    val last24h: Counts = Counts(),
    val repelled30d: Int = 0,
    val now: Now = Now(),
    val gates: List<Gate> = emptyList(),
)

@Serializable
data class Counts(val success: Int = 0, val refused: Int = 0, val blocked: Int = 0)

@Serializable
data class Now(val bannedIps: Int = 0, val lockedNames: Int = 0, val trustedDevices: Int? = null, val pendingRequests: Int? = null)

/** One door of the labyrinth: on, warn or off. */
@Serializable
data class Gate(val id: String = "", val name: String = "", val detail: String = "", val status: String = "on", val figure: String = "")

@Serializable
data class Event(
    val id: Long,
    val at: String,
    val kind: String = "",
    /** info, warning or critical. */
    val severity: String = "info",
    /** success, refused or blocked. */
    val result: String = "success",
    val door: String? = null,
    /** The name typed, in small letters, even if it does not exist. */
    val username: String? = null,
    /** The first name when it is one of our accounts. */
    val account: String? = null,
    val ip: String? = null,
    val device: String? = null,
    val userAgent: String? = null,
    val detail: String? = null,
    /** Where the server places this IP (city, country), computed server-side, or null. */
    val location: String? = null,
    /** true when the server judges this sign-in unusual (new place for this account). */
    val unusual: Boolean = false,
)

@Serializable
data class EventsPage(val items: List<Event> = emptyList(), val nextBefore: Long? = null)

@Serializable
data class Ban(
    val ip: String,
    val bannedAt: String = "",
    /** null: for good. */
    val until: String? = null,
    val reason: String = "",
    val failures: Int = 0,
    /** Tries refused since the ban. */
    val attempts: Int = 0,
    /** How many times this address was banned. */
    val strikes: Int = 0,
    /** false: over, kept 90 days for repeat offences. */
    val active: Boolean = true,
    /** When it was reported to AbuseIPDB (traps, honeytokens, decoys, repeated failures), or null. */
    val reportedAt: String? = null,
)

@Serializable
data class LoginReply(val token: String, val expiresAt: String? = null)

/**
 * The answer to signing in: the connection (200, a trusted device), or (202,
 * a device MemoCat doesn't trust yet) a number and a wait for someone's yes.
 */
@Serializable
data class LoginAnswer(
    val token: String? = null,
    val expiresAt: String? = null,
    val pending: Boolean = false,
    val code: Int? = null,
    val secret: String? = null,
    val approver: String? = null,
)

/** Asked every few seconds while waiting: waiting, approved (then [login], once), refused or expired. */
@Serializable
data class WaitAnswer(val status: String = "", val login: LoginReply? = null)

@Serializable
data class WaitAsk(val secret: String)

@Serializable
data class LoginRequest(val username: String, val password: String, val deviceKey: String, val deviceName: String)

@Serializable
data class ApiError(val status: Int = 0, val error: String = "", val message: String = "")

/** A live message: an event, a ban, or a ban lifted ({ip}). */
@Serializable
data class Push(val type: String, val data: JsonElement)

@Serializable
data class Unban(val ip: String)

/** A banned address that tried again (live message « stuck »): it sinks in the quicksand. */
@Serializable
data class Stuck(val ip: String = "", val at: String = "")

/** « Où ils s'arrêtent » over a period (1h, 24h or 7d). */
@Serializable
data class Stops(
    val period: String = "24h",
    val since: String? = null,
    val trap: Int = 0,
    val sentinel: Int = 0,
    val quicksand: Int = 0,
    val lock: Int = 0,
    val password: Int = 0,
    val inside: Int = 0,
    /** What the traps cost them: fake pages served in the endless maze. */
    val maze: Int = 0,
    /** Seconds robots spent waiting in the quicksand. */
    val drip: Int = 0,
    /** Fake credentials (honeytokens) used. */
    val honeytoken: Int = 0,
)

/**
 * The « rapport » (GET /api/security/report?period=24h|7d): a human summary
 * of a period. [figures] is sent as the server shapes it (not fixed in the
 * contract), so it stays a raw element and is rendered defensively; [sections]
 * hold plain-text lines (never HTML).
 */
@Serializable
data class Report(
    val period: String = "24h",
    val since: String? = null,
    val title: String = "",
    /** calm, watch or alert. */
    val state: String = "calm",
    val summary: String = "",
    val figures: JsonElement? = null,
    /** The three headline numbers (Réussies, Refusées, Bloquées), in that order. Absent on an older server. */
    val counts: List<Count> = emptyList(),
    val sections: List<ReportSection> = emptyList(),
    val footer: String = "",
)

/** One headline number of the report; [tone] colours it (ok green, refused amber, blocked red, else neutral). */
@Serializable
data class Count(val label: String = "", val value: Int = 0, val tone: String? = null)

/** One titled block of the report; its [lines] are plain text, shown as text. */
@Serializable
data class ReportSection(val title: String = "", val lines: List<String> = emptyList())

/** Someone waits to come in (an unknown device, or stopped at the door): yes or no, from the console. */
@Serializable
data class EntryRequest(
    val id: Long,
    val account: String = "",
    val label: String = "",
    val ip: String? = null,
    val createdAt: String = "",
    val expiresAt: String = "",
    /** null: a new device; else why she is stopped (« adresse bannie »…). */
    val reason: String? = null,
    val passwordOk: Boolean = false,
    val location: String? = null,
    val newDevice: Boolean = false,
    /** The number her screen shows (only after many wrong tries), to check it is her. */
    val check: Int? = null,
)

@Serializable
data class DevicesView(val manager: Boolean = false, val requests: List<EntryRequest> = emptyList())

/** A name of the server shown on screen: « Ilya » (the account's name on the server, kept there) is shown « Cybwu ». */
fun shownName(name: String): String = if (name.equals("Ilya", ignoreCase = true)) "Cybwu" else name
