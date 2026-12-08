package app.wuos.apps

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * « Mises à jour automatiques »: our apps update themselves at night, with no
 * question. Here, in plain Kotlin (tested), what decides it: which app may
 * update silently, the small log of the last results, and the morning's words.
 * The work itself is in [AutoUpdateRun].
 */
object AutoUpdate {
    /** What is done with one app tonight. */
    enum class Verdict { UPDATE, CURRENT, MANUAL, LATER }

    /** What is known of one installed app, read just before deciding. */
    data class Facts(
        /** A newer build is out. */
        val newer: Boolean,
        /** WuOS itself: it never replaces itself at night (see [AutoUpdateRun]). */
        val self: Boolean,
        /** Installed by this app, WuOS or Wu Store (Android's « installer of record »): only then may it update without a question. */
        val ourInstall: Boolean,
        /** Android 14+: another store owns its updates (null owner, or us: fine). */
        val ownedByOther: Boolean,
        /** The phone's Android (Build.VERSION.SDK_INT). */
        val sdk: Int,
        /** Signed with our registered key (or one of ours not pinned yet). */
        val trusted: Boolean,
        /** On screen right now (or the phone is playing sound, at night): never closed under someone. */
        val inFront: Boolean,
        /** Android lets WuOS install apps (« Autoriser cette source »). */
        val canInstall: Boolean = true,
    )

    fun verdict(f: Facts): Verdict = when {
        !f.newer -> Verdict.CURRENT
        f.self -> Verdict.MANUAL
        f.sdk < SILENT_SDK || !f.canInstall || !f.ourInstall || f.ownedByOther || !f.trusted -> Verdict.MANUAL
        f.inFront -> Verdict.LATER
        else -> Verdict.UPDATE
    }

    /**
     * Why it is left to the hand (or for tomorrow), in one line; null when it
     * updates or is current. [me]: the store's app (WuOS, or Wu Store on its own).
     */
    fun why(f: Facts, me: String = "WuOS"): String? = when {
        !f.newer -> null
        f.self -> WUOS_SELF
        f.sdk < SILENT_SDK -> "Android 12 ou plus est nécessaire pour mettre à jour sans confirmation."
        !f.canInstall -> "$me n'a pas encore le droit d'installer des applis (Android le demande une fois)."
        !f.ourInstall -> "Pas installée par $me : Android demande une confirmation."
        f.ownedByOther -> "Une autre boutique gère ses mises à jour."
        !f.trusted -> "Signature inconnue : pas de mise à jour automatique."
        f.inFront -> "Utilisée à ce moment-là : ce sera la nuit prochaine."
        else -> null
    }

    /** WuOS never replaces itself at night (in Wu Store on its own, its host says its own words). */
    const val WUOS_SELF = "WuOS se met à jour par sa propre notification (l'accueil ne se remplace pas tout seul la nuit)."

    /** Android 12: the first able to install without a question (USER_ACTION_NOT_REQUIRED). */
    const val SILENT_SDK = 31

    /**
     * The lowest target SDK the new APK may have for Android [sdk] to install it
     * silently (Android's documentation of setRequireUserAction): below it,
     * Android asks, so the app is left to the hand.
     */
    fun silentTargetFloor(sdk: Int): Int = when {
        sdk <= 32 -> 29
        sdk == 33 -> 30
        sdk == 34 -> 31
        sdk == 35 -> 33
        else -> sdk - 2
    }

    fun targetOk(sdk: Int, target: Int): Boolean = target >= silentTargetFloor(sdk)

    /** Said by Android when it wanted a confirmation anyway: that install was dropped, left to the hand. */
    const val ASKS = "Android demande une confirmation."

    /** The new APK targets too old an Android to install without a question. */
    const val OLD_TARGET = "Cette version vise un Android trop ancien pour une mise à jour sans confirmation."

    /** A failure that only means « do it by hand », not a fault. */
    fun isManual(why: String?) = why == ASKS || why == OLD_TARGET

    // ------------------------------------------------------------ the log

    enum class Outcome { UPDATED, FAILED, MANUAL, LATER }

    /** One result: [at] epoch millis, [from] → [to] the versions, [why] for anything but UPDATED. */
    @Serializable
    data class Line(
        val at: Long,
        val pkg: String,
        val name: String,
        val outcome: Outcome,
        val from: String? = null,
        val to: String? = null,
        val why: String? = null,
    )

    const val KEEP = 20

    /**
     * The log with [added] at its head (newest first), [KEEP] lines at most. An
     * older line saying the same thing again (same app, result, version and
     * reason: « à la main » every night) goes, so the log is not filled with it.
     */
    fun keep(log: List<Line>, added: List<Line>, max: Int = KEEP): List<Line> {
        fun same(a: Line, b: Line) = a.pkg == b.pkg && a.outcome == b.outcome && a.to == b.to && a.why == b.why
        val older = log.filter { old -> added.none { same(it, old) } }
        return (added.sortedByDescending { it.at } + older).take(max)
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val lines = ListSerializer(Line.serializer())

    fun encode(log: List<Line>): String = json.encodeToString(lines, log)

    /** Never throws: an unreadable log is an empty one. */
    fun decode(text: String?): List<Line> =
        text?.let { runCatching { json.decodeFromString(lines, it) }.getOrNull() }.orEmpty()

    // ------------------------------------------------------------ the morning's words

    /** Is [hour] (0..23) at night? The summary then says « cette nuit », else « aujourd'hui ». */
    fun isNight(hour: Int) = hour >= 21 || hour < 8

    /** « 3 apps mises à jour cette nuit », « 1 app mise à jour… », or the failures when none was. Null: nothing to say. */
    fun title(run: List<Line>, hour: Int): String? {
        val moment = if (isNight(hour)) "cette nuit" else "aujourd'hui"
        val done = run.count { it.outcome == Outcome.UPDATED }
        val failed = run.count { it.outcome == Outcome.FAILED }
        return when {
            done == 1 -> "1 app mise à jour $moment"
            done > 1 -> "$done apps mises à jour $moment"
            failed == 1 -> "1 mise à jour n'a pas pu se faire $moment"
            failed > 1 -> "$failed mises à jour n'ont pas pu se faire $moment"
            else -> null
        }
    }

    /** The notification's line: « Lumo, Fold-Up · 1 échec (Nyx) · 2 à la main ». */
    fun text(run: List<Line>): String {
        val done = run.filter { it.outcome == Outcome.UPDATED }.map { it.name }
        val failed = run.filter { it.outcome == Outcome.FAILED }.map { it.name }
        val manual = run.count { it.outcome == Outcome.MANUAL }
        return listOfNotNull(
            done.takeIf { it.isNotEmpty() }?.joinToString(", "),
            failed.takeIf { it.isNotEmpty() }?.let { "${it.size} échec${if (it.size > 1) "s" else ""} (${it.joinToString(", ")})" },
            manual.takeIf { it > 0 }?.let { "$it à la main" },
        ).joinToString(" · ")
    }

    /** One line of the log, as Wu Store shows it. */
    fun lineText(l: Line): String {
        val versions = InstallFlow.versions(l.from, l.to)
        return when (l.outcome) {
            Outcome.UPDATED -> "${l.name} : $versions"
            Outcome.FAILED -> "${l.name} : échec. ${l.why.orEmpty()}".trim()
            Outcome.MANUAL -> "${l.name} : à mettre à jour à la main. ${l.why.orEmpty()}".trim()
            Outcome.LATER -> "${l.name} : ${l.why ?: "la nuit prochaine."}"
        }
    }

    /** The notification is posted only when something was done or went wrong (never for « à la main » alone, every night). */
    fun worthTelling(run: List<Line>) = run.any { it.outcome == Outcome.UPDATED || it.outcome == Outcome.FAILED }

    /**
     * Which package is on screen, from Android's usage events (oldest first):
     * the last one resumed and not paused since. Null: none, or unknown.
     */
    fun front(events: List<Pair<String, Boolean>>): String? {
        var front: String? = null
        events.forEach { (pkg, resumed) ->
            if (resumed) front = pkg else if (pkg == front) front = null
        }
        return front
    }
}
