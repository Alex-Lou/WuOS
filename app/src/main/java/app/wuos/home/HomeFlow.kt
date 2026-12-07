package app.wuos.home

/**
 * The home's flow: its widgets and its sections of apps, in her order (a widget is moved with a long
 * press, between sections too), and each widget's size, snapped: SMALL (half the width, two side by side),
 * WIDE (the whole width), BIG (the whole width, taller). Pure Kotlin: what is shown stays decided by the
 * widgets' own switches (Prefs.show…, the weather's).
 */
object HomeFlow {
    const val WEATHER = "w:weather"
    const val WORD = "w:word"
    const val AGENDA = "w:agenda"
    const val SECURITY = "w:security"
    const val ALARM = "w:alarm"
    const val STORAGE = "w:storage"
    const val FAVORITES = "favorites"
    const val FREQUENT = "frequent"
    const val FREE = "free"
    const val SHELVES = "shelves"

    /** As the home was before it could be changed. */
    val DEFAULT = listOf(WEATHER, WORD, AGENDA, SECURITY, ALARM, STORAGE, FAVORITES, FREQUENT, FREE, SHELVES)

    enum class Size { SMALL, WIDE, BIG }

    /** The sizes each widget can take (the first: its own). */
    private val SIZES = mapOf(
        WEATHER to listOf(Size.WIDE, Size.BIG, Size.SMALL),
        WORD to listOf(Size.WIDE, Size.SMALL),
        AGENDA to listOf(Size.WIDE, Size.BIG),
        SECURITY to listOf(Size.WIDE),
        ALARM to listOf(Size.SMALL, Size.WIDE),
        STORAGE to listOf(Size.SMALL, Size.WIDE),
    )

    fun isWidget(id: String) = id.startsWith("w:")

    /** Her order, with anything new since (a widget added in an update) where it is by default. */
    fun order(saved: List<String>): List<String> {
        val known = saved.filter { it in DEFAULT }.distinct()
        if (known.isEmpty()) return DEFAULT
        val out = known.toMutableList()
        for ((i, id) in DEFAULT.withIndex()) if (id !in out) out.add(minOf(i, out.size), id)
        return out
    }

    /** [order] with [id] moved to [to] (an index in the result). */
    fun move(order: List<String>, id: String, to: Int): List<String> {
        val out = order.toMutableList()
        if (!out.remove(id)) return order
        out.add(to.coerceIn(0, out.size), id)
        return out
    }

    /** The sizes [id] can take; one only: it can't be resized. */
    fun sizes(id: String): List<Size> = SIZES[id] ?: listOf(Size.WIDE)

    fun sizeOf(saved: Map<String, String>, id: String): Size {
        val allowed = sizes(id)
        return saved[id]?.let { s -> allowed.firstOrNull { it.name == s } } ?: allowed.first()
    }

    /** One step bigger (+1) or smaller (-1), among the sizes [id] can take; it stays if there is none. */
    fun resized(id: String, now: Size, step: Int): Size {
        val ladder = listOf(Size.SMALL, Size.WIDE, Size.BIG).filter { it in sizes(id) }
        val i = ladder.indexOf(now).coerceAtLeast(0)
        return ladder[(i + step).coerceIn(0, ladder.size - 1)]
    }

    /**
     * The flow in rows: two SMALL widgets in a row side by side, everything else alone. [shown]: what is
     * shown now (a widget switched off, or with nothing to say, is left out).
     */
    fun rows(order: List<String>, shown: (String) -> Boolean, size: (String) -> Size): List<List<String>> {
        val out = ArrayList<List<String>>()
        var pending: String? = null
        for (id in order) {
            if (!shown(id)) continue
            if (isWidget(id) && size(id) == Size.SMALL) {
                val p = pending
                if (p == null) pending = id else { out += listOf(p, id); pending = null }
            } else {
                pending?.let { out += listOf(it); pending = null }
                out += listOf(id)
            }
        }
        pending?.let { out += listOf(it) }
        return out
    }
}
