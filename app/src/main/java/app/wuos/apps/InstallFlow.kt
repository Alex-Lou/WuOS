package app.wuos.apps

import java.util.Locale

/**
 * One install or update of our apps, as the install screen shows it:
 * permission (once), download, verification, Android's install, then the
 * result. Plain Kotlin (tested). It only moves forward; once ended (done or
 * failed) nothing changes it: « Réessayer » starts a new one.
 *
 * [from]: the version on the phone (null: a first install); [to]: the new one.
 */
data class InstallFlow(
    val pkg: String,
    val name: String,
    val from: String?,
    val to: String?,
    val phase: Phase = Phase.DOWNLOAD,
    /** Bytes downloaded, and the whole size (-1 while unknown). */
    val done: Long = 0,
    val total: Long = -1,
    /** Download speed, bytes per second (0 until measured). */
    val speed: Long = 0,
    val sha: Check = Check.WAITING,
    val cert: Check = Check.WAITING,
    /** Why it failed, in one line, and at which step. */
    val error: String? = null,
    val failedAt: Phase? = null,
    /** Where the speed was last measured. */
    private val sampleAt: Long = -1,
    private val sampleBytes: Long = 0,
) {
    enum class Phase { ALLOW, DOWNLOAD, VERIFY, INSTALL, DONE, FAILED }

    /** One check of the verification: not yet, passed, nothing to check against, or refused. */
    enum class Check { WAITING, OK, NONE, BAD }

    /** The three steps shown in a row, and where each is. */
    enum class Step { DOWNLOAD, VERIFY, INSTALL }
    enum class Mark { WAITING, ACTIVE, DONE, FAILED }

    val ended get() = phase == Phase.DONE || phase == Phase.FAILED

    /** 0..100, or null while the size is unknown. */
    val percent: Int? get() = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else null

    /** Android must first allow WuOS to install apps: only before anything was downloaded. */
    fun needsAllow() = if (ended || phase.ordinal > Phase.DOWNLOAD.ordinal || done > 0) this else copy(phase = Phase.ALLOW)

    /** [bytes] of [size] downloaded at [now] (ms). The speed is smoothed, measured every half second at most. */
    fun downloaded(bytes: Long, size: Long, now: Long): InstallFlow {
        val on = to(Phase.DOWNLOAD)
        if (on.phase != Phase.DOWNLOAD) return on
        if (on.sampleAt < 0) return on.copy(done = bytes, total = size, sampleAt = now, sampleBytes = bytes)
        val elapsed = now - on.sampleAt
        if (elapsed < 500) return on.copy(done = bytes, total = size)
        val measured = (bytes - on.sampleBytes).coerceAtLeast(0) * 1000 / elapsed
        val smooth = if (on.speed == 0L) measured else (on.speed * 6 + measured * 4) / 10
        return on.copy(done = bytes, total = size, speed = smooth, sampleAt = now, sampleBytes = bytes)
    }

    fun verifying() = to(Phase.VERIFY)

    /** The fingerprint and the signature, checked: either refused ends it. */
    fun checked(sha: Check, cert: Check): InstallFlow {
        if (ended) return this
        val next = copy(sha = sha, cert = cert)
        return when {
            sha == Check.BAD -> next.fail("Fichier refusé : il ne correspond pas à la version annoncée.")
            cert == Check.BAD -> next.fail("Fichier refusé : il n'est pas signé par nous.")
            else -> next
        }
    }

    fun installing() = to(Phase.INSTALL)

    /** Android's answer: installed ([ok]), or not, and why. */
    fun finished(ok: Boolean, why: String? = null) =
        if (ok) to(Phase.DONE) else fail(why ?: "Pas installée : annulée ou refusée.")

    fun fail(why: String): InstallFlow = if (ended) this else copy(phase = Phase.FAILED, error = why, failedAt = phase)

    /** Where [step] is. */
    fun mark(step: Step): Mark {
        val at = when (phase) {
            Phase.ALLOW -> -1
            Phase.DOWNLOAD -> 0
            Phase.VERIFY -> 1
            Phase.INSTALL -> 2
            Phase.DONE -> 3
            Phase.FAILED -> when (failedAt) { Phase.VERIFY -> 1; Phase.INSTALL -> 2; Phase.ALLOW -> -1; else -> 0 }
        }
        return when {
            step.ordinal < at -> Mark.DONE
            step.ordinal > at -> Mark.WAITING
            phase == Phase.FAILED -> Mark.FAILED
            else -> Mark.ACTIVE
        }
    }

    /** Forward only, never once ended. */
    private fun to(next: Phase): InstallFlow = if (ended || next.ordinal < phase.ordinal) this else copy(phase = next)

    companion object {
        /** « 1.4.2 » from a release's tag (« v1.4.2 », « messenger-v1.4.2 »); the tag itself if it has no number. */
        fun version(tag: String?): String? {
            if (tag.isNullOrBlank()) return null
            return Regex("""\d[\w.\-]*$""").find(tag)?.value ?: tag
        }

        /** « 1.3.0 → 1.4.2 », « Nouvelle : 1.4.2 », or « Mise à jour » when nothing is known. */
        fun versions(from: String?, to: String?): String = when {
            from != null && to != null -> "$from → $to"
            from != null -> "$from → nouvelle version"
            to != null -> "Nouvelle : $to"
            else -> "Dernière version"
        }

        /** « 12,4 Mo », « 860 Ko », « 512 o ». */
        fun bytes(b: Long): String = when {
            b >= 1L shl 30 -> String.format(Locale.FRANCE, "%.1f Go", b / (1L shl 30).toDouble())
            b >= 1L shl 20 -> String.format(Locale.FRANCE, "%.1f Mo", b / (1L shl 20).toDouble())
            b >= 1L shl 10 -> "${b shr 10} Ko"
            else -> "$b o"
        }

        /** « 1,2 Mo/s », or empty while not measured. */
        fun speed(bps: Long): String = if (bps <= 0) "" else bytes(bps) + "/s"

        /** « 3,4 Mo sur 12,4 Mo · 1,2 Mo/s » (the size and speed only when known). */
        fun progress(done: Long, total: Long, bps: Long): String {
            val amount = if (total > 0) "${bytes(done)} sur ${bytes(total)}" else bytes(done)
            val s = speed(bps)
            return if (s.isEmpty()) amount else "$amount · $s"
        }
    }
}
