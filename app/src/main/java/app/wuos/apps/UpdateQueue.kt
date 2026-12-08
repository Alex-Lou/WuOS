package app.wuos.apps

/**
 * « Tout mettre à jour » from the home's pill: the order apps are updated in,
 * and what is said at the end. Pure, so it is tested without Android.
 */
object UpdateQueue {
    /** No repeats, the ones given first in their order, [own] (WuOS restarts when it is replaced) last. */
    fun order(pkgs: List<String>, own: String): List<String> {
        val all = pkgs.distinct()
        return all.filter { it != own } + all.filter { it == own }
    }

    /** What the run knows so far: who went in, who did not (a failure never stops the others). */
    data class Run(val total: Int, val done: List<String> = emptyList(), val failed: List<String> = emptyList()) {
        fun record(pkg: String, ok: Boolean): Run =
            if (pkg in done || pkg in failed) this
            else if (ok) copy(done = done + pkg) else copy(failed = failed + pkg)

        /** Everyone answered. */
        val over: Boolean get() = done.size + failed.size >= total
    }

    /** « 3 apps mises à jour », « 2 sur 3 mises à jour · pas installée : Lumo », or null for a run of one app (its own screen says it). */
    fun summary(run: Run, nameOf: (String) -> String): String? {
        if (run.total <= 1) return null
        val n = run.done.size
        return when {
            run.failed.isEmpty() -> "$n apps mises à jour"
            n == 0 -> "Aucune app mise à jour · pas installée : " + run.failed.joinToString(", ", transform = nameOf)
            else -> "$n sur ${run.total} mises à jour · pas installée${if (run.failed.size > 1) "s" else ""} : " +
                run.failed.joinToString(", ", transform = nameOf)
        }
    }
}
