package app.wuos.tower

import app.wuos.update.Channel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * « Tour de contrôle »: the owner decides, from his phone, which build of
 * WuPad and WuOS goes to whom, when and how. The truth stays elsewhere: our
 * server's channel files (written only by CI: promote.yml, rollback.yml) and
 * GitHub's issues (the « à réparer » marks). This is the plain Kotlin of it
 * (tested): what to ask GitHub, and how to read its answers.
 */
object Tower {
    /** The repository the workflows and the issues live in. */
    const val REPO = "Alex-Lou/WuOS"
    const val BRANCH = "main"

    /**
     * Our apps on our server: their folder, their name, where they are built ([source]).
     * [always]: always « sous contrôle » (its latest.json only ever comes from promote.yml).
     * [pc]: WuLink, whose « famille » is the PCs' updater (its signed latest.json).
     */
    enum class App(val key: String, val label: String, val source: String, val always: Boolean = false, val pc: Boolean = false) {
        WUPAD("wupad", "WuPad", "WuOS CI", always = true),
        WUOS("wuos", "WuOS", "WuOS CI"),
        WUSTORE("wustore", "Wu Store", "WuOS CI", always = true),
        WUTORRENT("wutorrent", "WuTorrent", "dépôt WuTorrent + miroir"),
        WUCINE("wucine", "WuCiné", "dépôt WuCine + miroir"),
        FOLDUP("foldup", "Fold-Up", "dépôt Fold-Up + miroir"),
        WULINK("wulink", "WuLink", "dépôt WuLink + miroir", pc = true),
        ;

        /** Who « famille » is for this app, in a button. */
        val familyName get() = when (this) {
            WUPAD -> "Anya"
            WULINK -> "les PC"
            else -> "la famille"
        }
    }

    /** « WuPad — Clavier plus précis »: a build as the owner reads it (its title, else its version). */
    fun nameOf(app: App, info: Channel.Info): String =
        "${app.label} — " + (info.title ?: info.notes?.take(40) ?: info.version ?: "build ${info.build}")

    /** What a build brings, never empty. */
    fun changesOf(info: Channel.Info): List<String> = info.changes.ifEmpty { listOfNotNull(info.title ?: info.notes).ifEmpty { listOf("Petites corrections") } }

    /**
     * Everything the builds after [after] up to [upTo] bring, oldest first, each line
     * once: « Ce qu'Anya va recevoir » (after = her build, upTo = the one sent), and for
     * a rollback « Ce qui sera retiré » (after = the build brought back, upTo = hers).
     */
    fun between(builds: List<Channel.Info>, after: Int?, upTo: Int): List<String> =
        builds.filter { (after == null || it.build > after) && it.build <= upTo }.sortedBy { it.build }
            .flatMap(::changesOf).distinctBy { it.lowercase() }

    /** « il y a 2 h », « il y a 5 min », « à l'instant », « il y a 3 j ». */
    fun ago(now: Long, then: Long): String {
        val min = (now - then).coerceAtLeast(0) / 60_000
        return when {
            min < 1 -> "à l'instant"
            min < 60 -> "il y a $min min"
            min < 24 * 60 -> "il y a ${min / 60} h"
            else -> "il y a ${min / (24 * 60)} j"
        }
    }

    /** The build a channel file names, even WuLink's signed one (no APK in it). */
    fun buildOf(text: String): Int? =
        runCatching { (json.parseToJsonElement(text) as JsonObject).text("build")?.toIntOrNull() }.getOrNull()

    /** promote.yml's control actions: « prendre le contrôle » ([take]) or « rendre la main ». */
    fun controlInputs(app: App, take: Boolean): Map<String, String> =
        mapOf("app" to app.key, "action" to if (take) "prendre le contrôle" else "rendre la main")

    /** promote.yml's « renommer »: the owner's name for a build. */
    fun renameInputs(app: App, build: Int, title: String): Map<String, String> =
        mapOf("app" to app.key, "build" to build.toString(), "action" to "renommer", "title" to title.trim().take(60))

    /** What can be wrong with a build, as the « Signaler » sheet offers it (also the issue's labels). */
    val AREAS = listOf("Clavier", "Correcteur", "Effets", "Vibrations", "Thème", "Mail", "Télécommande", "Installateur", "Autre")

    /** The label of every « à réparer » issue. */
    const val BAD = "bad-build"

    /** The label naming the build: « wupad-312 ». */
    fun buildLabel(app: App, build: Int) = "${app.key}-$build"

    // ---- « Signaler »: the issue

    /** « [WuPad 312] Clavier, Correcteur » (the areas in the sheet's order; none: « À vérifier »). */
    fun issueTitle(app: App, build: Int, areas: Collection<String>): String =
        "[${app.label} $build] " + ordered(areas).ifEmpty { listOf("À vérifier") }.joinToString(", ")

    /** bad-build, <app>-<build>, then each area. */
    fun issueLabels(app: App, build: Int, areas: Collection<String>): List<String> =
        listOf(BAD, buildLabel(app, build)) + ordered(areas)

    fun issueBody(app: App, build: Int, version: String?, note: String): String = buildString {
        append("${app.label} build $build")
        if (!version.isNullOrBlank()) append(" (version $version)")
        append(" marquée « à réparer » depuis la Tour de contrôle.\n\n")
        append(note.trim().ifEmpty { "(pas de note)" })
        append("\n\nTant que ce ticket est ouvert, cette build n'est envoyée à personne (sauf « force »). La fermer = « réparé ».")
    }

    private fun ordered(areas: Collection<String>) = AREAS.filter { it in areas } + areas.filter { it !in AREAS }.distinct()

    // ---- the marks: open issues labelled bad-build + <app>-<build>

    data class Mark(val number: Int, val title: String, val app: App, val build: Int)

    private val json = Json { ignoreUnknownKeys = true }

    /** The marks in GitHub's list of open issues (pull requests and other issues left out). */
    fun marks(issues: String): List<Mark> {
        val list = runCatching { json.parseToJsonElement(issues) as JsonArray }.getOrNull() ?: return emptyList()
        return list.mapNotNull { it as? JsonObject }.flatMap { o ->
            if (o.containsKey("pull_request")) return@flatMap emptyList()
            if (o.text("state") != null && o.text("state") != "open") return@flatMap emptyList()
            val number = o.text("number")?.toIntOrNull() ?: return@flatMap emptyList()
            val labels = (o["labels"] as? JsonArray).orEmpty().mapNotNull { l ->
                (l as? JsonObject)?.text("name") ?: runCatching { l.jsonPrimitive.contentOrNull }.getOrNull()
            }
            if (BAD !in labels) return@flatMap emptyList()
            labels.mapNotNull { name -> builtOf(name)?.let { (app, build) -> Mark(number, o.text("title").orEmpty(), app, build) } }
        }
    }

    /** « wupad-312 » → (WUPAD, 312); anything else → null. */
    fun builtOf(label: String): Pair<App, Int>? {
        val app = App.entries.firstOrNull { label.startsWith(it.key + "-") } ?: return null
        val build = label.removePrefix(app.key + "-").takeIf { it.all(Char::isDigit) }?.toIntOrNull() ?: return null
        return app to build
    }

    // ---- what to send and when

    /**
     * May [build] go to « famille », which has [family] now? Only a newer one: an older
     * build would never install over it (Android refuses a lower version), that is
     * « Revenir à cette version ». The same build: already there.
     */
    fun canSend(build: Int, family: Int?): Boolean = family == null || build > family

    /** « Revenir à cette version »: only to a build older than what « famille » has. */
    fun canRollBack(build: Int, family: Int?): Boolean = family != null && build < family

    /** « Ce soir à [hour]:[minute] »: today at that time, or tomorrow if it has passed. */
    fun tonight(now: ZonedDateTime, hour: Int, minute: Int = 0): ZonedDateTime {
        val at = now.truncatedTo(ChronoUnit.MINUTES).withHour(hour).withMinute(minute)
        return if (at.isAfter(now)) at else at.plusDays(1)
    }

    /** promote.yml's inputs (all strings, as GitHub takes them). [notBefore]: null for « maintenant ». */
    fun promoteInputs(app: App, build: Int, notBefore: ZonedDateTime?, silent: Boolean, force: Boolean, channel: String = "famille"): Map<String, String> =
        mapOf(
            "app" to app.key,
            "build" to build.toString(),
            "channel" to channel,
            "not_before" to (notBefore?.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME) ?: ""),
            "mode" to if (silent) "silencieux" else "notifié",
            "force" to force.toString(),
        )

    fun rollbackInputs(app: App, build: Int): Map<String, String> =
        mapOf("app" to app.key, "build" to build.toString(), "channel" to "famille")

    /**
     * A pasted token, without any space, line break or invisible character a copy may
     * carry (GitHub's mobile page, some keyboards); null when it is plainly not a token.
     */
    fun cleanToken(pasted: String): String? =
        pasted.filterNot { it.isWhitespace() || it == '\u200B' || it == '\uFEFF' || it == '\u00A0' }
            .takeIf { (it.startsWith("github_pat_") || it.startsWith("ghp_")) && it.length >= 30 && it.all { c -> c.isLetterOrDigit() || c == '_' } }

    /** Why a paste is refused, without showing it: its first 4 characters and its length only. */
    fun whyNotToken(pasted: String): String {
        val t = pasted.filterNot { it.isWhitespace() }
        return when {
            t.isEmpty() -> "Rien n'a été collé. Appui long dans le champ, puis « Coller »."
            t.startsWith("github_pat_", ignoreCase = true) && !t.startsWith("github_pat_") ->
                "Le début a été changé en majuscule (« ${t.take(4)}… ») : colle-le par appui long › « Coller »."
            !t.startsWith("github_pat_") && !t.startsWith("ghp_") ->
                "Ce n'est pas un jeton GitHub : ce qui a été collé commence par « ${t.take(4)}… » (${t.length} caractères). Un jeton commence par github_pat_."
            t.length < 30 -> "Le jeton semble coupé (${t.length} caractères seulement) : recopie-le en entier."
            else -> "Le jeton contient un caractère inattendu : recopie-le avec le bouton de copie de GitHub."
        }
    }

    // ---- the runs (GitHub Actions)

    data class Run(
        val id: Long,
        /** The workflow's file: android.yml, promote.yml… */
        val workflow: String,
        val title: String,
        val status: String,
        val conclusion: String?,
        val startedAt: Long,
        val updatedAt: Long,
        val url: String?,
    ) {
        val done get() = status == "completed"
    }

    /** GitHub's « workflow runs » answer, newest first. */
    fun runs(text: String): List<Run> {
        val o = runCatching { json.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return emptyList()
        return (o["workflow_runs"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { r ->
            Run(
                id = r["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null,
                workflow = r.text("path")?.substringAfterLast('/') ?: return@mapNotNull null,
                title = r.text("display_title") ?: r.text("name").orEmpty(),
                status = r.text("status") ?: return@mapNotNull null,
                conclusion = r.text("conclusion"),
                startedAt = time(r.text("run_started_at") ?: r.text("created_at")),
                updatedAt = time(r.text("updated_at")),
                url = r.text("html_url"),
            )
        }.sortedByDescending { it.startedAt }
    }

    /** The runs to show: those not finished, and those finished in the last [recentMs]. */
    fun shown(runs: List<Run>, now: Long, recentMs: Long = 10 * 60_000L): List<Run> =
        runs.filter { !it.done || now - it.updatedAt < recentMs }

    /** A workflow, in words. */
    fun whatRuns(workflow: String): String = when (workflow) {
        "android.yml" -> "Construction"
        "promote.yml" -> "Envoi"
        "rollback.yml" -> "Retour à une version"
        "mirror-wulink.yml" -> "Copie de WuLink"
        "mirror-apks.yml" -> "Copie des apps"
        "control.yml" -> "Contrôle d'urgence"
        else -> workflow.removeSuffix(".yml")
    }

    /** Where a run stands, in words. */
    fun stateOf(run: Run): String = when {
        run.status == "queued" || run.status == "waiting" || run.status == "pending" || run.status == "requested" -> "En attente"
        !run.done -> "En cours"
        run.conclusion == "success" -> "Terminé"
        run.conclusion == "cancelled" -> "Annulé"
        run.conclusion == "skipped" -> "Sauté"
        else -> "Échec"
    }

    // ---- errors, in plain words

    /** What went wrong with GitHub: [code] its HTTP answer, null when it could not be reached. */
    fun explain(code: Int?): String = when (code) {
        null -> "Pas de connexion à GitHub. Réessaie quand le téléphone est en ligne."
        401 -> "GitHub refuse le jeton (expiré ou révoqué). Oublie-le et colles-en un nouveau."
        403 -> "Le jeton n'a pas ce droit. Il lui faut, sur Alex-Lou/WuOS : Actions et Issues en lecture et écriture, Contents en lecture."
        404 -> "Introuvable : le jeton ne voit pas Alex-Lou/WuOS, ou ce workflow n'est pas encore sur main."
        422 -> "GitHub a refusé la demande (une valeur qu'il n'accepte pas)."
        else -> "GitHub répond mal en ce moment (erreur $code). Réessaie dans un moment."
    }

    private fun JsonObject.text(key: String): String? =
        runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun time(iso: String?): Long = Channel.time(iso) ?: 0L
}
