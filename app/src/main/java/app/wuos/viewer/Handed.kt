package app.wuos.viewer

/**
 * What another app hands the viewer, and what it gets back. Fold-Up opens it with
 * [ACTION_VIEW_IMAGES]: the folder's images as content links (the intent's ClipData,
 * read permission granted), the one touched ([EXTRA_INDEX]) and their paths
 * ([EXTRA_PATHS], same order). The viewer never deletes a file: « Supprimer » only
 * takes the image out of the list, and the paths to delete go back in the result
 * ([EXTRA_DELETE]), for Fold-Up to put in its own trash (with its « Annuler »).
 * Any other app opens it with Android's ACTION_VIEW (one image, no « Supprimer »).
 */
object Handed {
    const val ACTION_VIEW_IMAGES = "app.wuos.action.VIEW_IMAGES"
    const val EXTRA_INDEX = "app.wuos.extra.INDEX"
    const val EXTRA_PATHS = "app.wuos.extra.PATHS"
    const val EXTRA_DELETE = "app.wuos.extra.DELETE"

    /** Never more than this many images in one viewer (Fold-Up sends at most ~500). */
    const val MAX = 1000

    /** One image: its link, and its path when the app that sent it gave one (Fold-Up). */
    data class Shown(val uri: String, val path: String?)

    /** The images to show and the one to start on. */
    data class Opened(val items: List<Shown>, val start: Int)

    /**
     * The list from [uris] (in order; blanks, repeats and links other than content:// and
     * file:// left out), their [paths] only when
     * there is exactly one per link and each is absolute (else none at all: never a path
     * matched to the wrong image), at most [max] around the one at [index].
     */
    fun build(uris: List<String?>, paths: List<String?>?, index: Int, max: Int = MAX): Opened {
        val pathsOk = paths != null && paths.size == uris.size && paths.all { it != null && it.startsWith("/") && "/../" !in it && !it.endsWith("/..") }
        val seen = HashSet<String>()
        var start = 0
        val all = ArrayList<Shown>()
        uris.forEachIndexed { i, u ->
            if (u.isNullOrBlank() || !readable(u) || !seen.add(u)) return@forEachIndexed
            if (i <= index) start = all.size
            all += Shown(u, if (pathsOk) paths!![i] else null)
        }
        if (all.isEmpty()) return Opened(emptyList(), 0)
        val at = start.coerceIn(0, all.lastIndex)
        if (all.size <= max) return Opened(all, at)
        val from = (at - max / 2).coerceIn(0, all.size - max)
        return Opened(all.subList(from, from + max).toList(), at - from)
    }

    /** Only links the viewer can read: a content provider's, or a file. */
    fun readable(uri: String): Boolean = uri.startsWith("content://") || uri.startsWith("file:///")

    /** The paths to send back for the images taken out ([deleted]: their links), in the list's order. */
    fun toDelete(items: List<Shown>, deleted: Collection<String>): ArrayList<String> =
        ArrayList(items.filter { it.uri in deleted }.mapNotNull { it.path }.distinct())
}
