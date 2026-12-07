package app.wuos.panel

/**
 * « Internet coupé », pure Kotlin (tested without Android): the Bouclier
 * answers « no such name » to every DNS question from an app the person cut.
 * Which app asked comes from Android (the uid owning the query's socket);
 * when Android can't tell (-1, too old, an error), the question goes on as
 * usual: never blocked by mistake.
 */
object ShieldCut {
    /** Below this, a uid is Android itself (root, system, the DNS resolver...): never cut. */
    const val FIRST_APP_UID = 10000

    /** The question from [uid] gets the blocked answer. */
    fun blocks(uid: Int, cut: Set<Int>) = uid >= FIRST_APP_UID && uid in cut

    /**
     * The uids of the cut [packages] ([uidOf] asks Android; an app gone since is
     * skipped). Apps sharing a uid share its fate: cutting one cuts them all.
     * WuOS's own uid is never in it.
     */
    fun uids(packages: Set<String>, ownUid: Int, uidOf: (String) -> Int): Set<Int> =
        packages.mapNotNull { runCatching { uidOf(it) }.getOrNull() }.filter { it >= FIRST_APP_UID && it != ownUid }.toSet()
}
