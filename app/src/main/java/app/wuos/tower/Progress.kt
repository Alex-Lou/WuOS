package app.wuos.tower

import app.wuos.update.Channel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Where a « Tour de contrôle » action stands, honestly: « Demande envoyée »,
 * « Compilation » (a rollback only), « Envoi sur le serveur », then « Vérifié en
 * ligne » only once our server really shows it. The plain Kotlin of it (tested);
 * [TowerWatch] reads GitHub and our server and keeps the actions.
 */
object Progress {
    enum class Kind { SEND, ROLLBACK, TAKE, GIVE, RENAME }

    enum class Stage(val words: String) {
        ASKED("Demande envoyée"),
        BUILDING("Compilation"),
        SENDING("Envoi sur le serveur"),
        DONE("Vérifié en ligne"),
        FAILED("Échec"),
    }

    /** No answer from our server after this long: said plainly, not « en ligne ». */
    const val GIVE_UP_MS = 90 * 60_000L

    @Serializable
    data class Pending(
        val id: String,
        val kind: Kind,
        /** [Tower.App.key]. */
        val app: String,
        /** The build sent, brought back (rollback) or renamed; 0 for the control actions. */
        val build: Int = 0,
        val channel: String = "famille",
        /** The new name (rename). */
        val title: String? = null,
        val askedAt: Long,
        val stage: Stage = Stage.ASKED,
        val stageAt: Long = askedAt,
        /** The run of [workflowOf] that is ours, once seen. */
        val runId: Long? = null,
        val runUrl: String? = null,
        /** The step that run is at (GitHub's name). */
        val step: String? = null,
        val failure: String? = null,
    ) {
        val finished get() = stage == Stage.DONE || stage == Stage.FAILED
        val appOf get() = Tower.App.entries.firstOrNull { it.key == app }
    }

    /** The workflow an action starts. */
    fun workflowOf(kind: Kind) = if (kind == Kind.ROLLBACK) "rollback.yml" else "promote.yml"

    /** The stages it goes through, in order. */
    fun stagesOf(kind: Kind): List<Stage> =
        if (kind == Kind.ROLLBACK) listOf(Stage.ASKED, Stage.BUILDING, Stage.SENDING, Stage.DONE) else listOf(Stage.ASKED, Stage.SENDING, Stage.DONE)

    /** Our run: the oldest run of its workflow started since it was asked (GitHub's clock may be a little off). */
    fun runFor(p: Pending, runs: List<Tower.Run>): Tower.Run? =
        p.runId?.let { id -> runs.firstOrNull { it.id == id } }
            ?: runs.filter { it.workflow == workflowOf(p.kind) && it.startedAt >= p.askedAt - 60_000 }.minByOrNull { it.startedAt }

    /** What our server shows now, for [online]. */
    data class Seen(val family: Channel.Info?, val test: Channel.Info?, val builds: List<Channel.Info>, val controlled: Boolean)

    /** Does our server really show what was asked? */
    fun online(p: Pending, seen: Seen): Boolean = when (p.kind) {
        Kind.SEND -> (if (p.channel == "test") seen.test else seen.family)?.build == p.build
        Kind.ROLLBACK -> seen.family?.rollbackOf == p.build
        Kind.TAKE -> seen.controlled
        Kind.GIVE -> !seen.controlled
        Kind.RENAME -> seen.builds.any { it.build == p.build && it.title == p.title }
    }

    /**
     * The next state of [p]: [run] its run (null: not seen yet), [seen] our server
     * (null: not read). A run that failed is the end; « Vérifié en ligne » only from [seen].
     */
    fun next(p: Pending, run: Tower.Run?, seen: Seen?, now: Long): Pending {
        if (p.finished) return p
        val withRun = if (run != null) p.copy(runId = run.id, runUrl = run.url ?: p.runUrl) else p
        fun at(stage: Stage, failure: String? = null) =
            if (stage == withRun.stage && failure == null) withRun else withRun.copy(stage = stage, stageAt = now, failure = failure)
        if (seen != null && online(p, seen)) return at(Stage.DONE).copy(step = null)
        if (run != null && run.done && run.conclusion != "success") {
            return at(Stage.FAILED, "${Tower.whatRuns(run.workflow)} : ${Tower.stateOf(run).lowercase()} sur GitHub.")
        }
        if (now - p.askedAt > GIVE_UP_MS) return at(Stage.FAILED, "Toujours pas visible sur apps.memocat.fr après 1 h 30.")
        return when {
            run == null -> withRun
            // A rollback: its run starts the build (here or in the app's repository), then the mirror sends it.
            p.kind == Kind.ROLLBACK -> at(if (run.done) Stage.SENDING else Stage.BUILDING)
            else -> at(Stage.SENDING)
        }
    }

    /** The median of [durations], or null when there are none. */
    fun median(durations: List<Long>): Long? {
        if (durations.isEmpty()) return null
        val s = durations.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** « encore ~12 min » from the usual duration and the time already spent; « bientôt » past it; null when unknown. */
    fun eta(median: Long?, elapsed: Long): String? {
        median ?: return null
        val left = median - elapsed
        if (left < 60_000) return "bientôt"
        return "encore ~${(left + 59_999) / 60_000} min"
    }

    /** « 3 min 05 », the time a stage has taken. */
    fun elapsed(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        return if (s < 60) "$s s" else "${s / 60} min %02d".format(s % 60)
    }

    /** What the action is, in words. */
    fun what(p: Pending): String {
        val label = p.appOf?.label ?: p.app
        val who = p.appOf?.familyName ?: "la famille"
        return when (p.kind) {
            Kind.SEND -> "$label ${p.build} → ${if (p.channel == "test") "test" else who}"
            Kind.ROLLBACK -> "$label : retour à la build ${p.build}"
            Kind.TAKE -> "$label : prise de contrôle"
            Kind.GIVE -> "$label : rendue libre"
            Kind.RENAME -> "$label ${p.build} : « ${p.title} »"
        }
    }

    /**
     * A block to paste in WuShell to see for oneself, each command after a line
     * saying what it does. Only public addresses: never a token.
     */
    fun shellBlock(p: Pending): String = buildString {
        val base = "https://apps.memocat.fr/${p.app}"
        append("# Ce que reçoit la famille en ce moment (latest.json)\n")
        append("curl -s $base/latest.json\n")
        append("# Ce que reçoit le canal test\n")
        append("curl -s $base/channels/test.json\n")
        append("# Les versions gardées sur le serveur (les plus récentes d'abord)\n")
        append("curl -s $base/builds/index.json | head -c 3000\n")
        append("# Sous contrôle ? (200 = oui, 404 = libre)\n")
        append("curl -s -o /dev/null -w '%{http_code}\\n' $base/channels/controlled\n")
        p.runUrl?.let {
            append("# Le passage sur GitHub (à ouvrir dans le navigateur)\n")
            append("echo $it\n")
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** GitHub's « jobs of a run » answer → the name of the step in progress. */
    fun currentStep(text: String): String? = runCatching {
        val jobs = (json.parseToJsonElement(text) as JsonObject)["jobs"] as JsonArray
        jobs.mapNotNull { it as? JsonObject }.flatMap { (it["steps"] as? JsonArray).orEmpty() }.mapNotNull { it as? JsonObject }
            .firstOrNull { it["status"]?.jsonPrimitive?.contentOrNull == "in_progress" }?.get("name")?.jsonPrimitive?.contentOrNull
    }.getOrNull()

    fun encode(list: List<Pending>): String = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Pending.serializer()), list)

    fun decode(text: String?): List<Pending> =
        text?.let { runCatching { json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Pending.serializer()), it) }.getOrNull() }.orEmpty()
}
