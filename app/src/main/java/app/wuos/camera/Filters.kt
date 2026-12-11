package app.wuos.camera

/**
 * A look: a colour matrix ([Colors]), plus a darkened edge ([vignette], 0…1)
 * drawn after it. [id] is what the settings and the Studio keep (never the
 * label, which may change).
 */
class Filter(val id: String, val label: String, val matrix: FloatArray, val vignette: Float = 0f) {
    val natural get() = id == Filters.NATURAL

    /** The matrix at [amount] (0…1) of its strength: the Studio's « Intensité ». */
    fun at(amount: Float): FloatArray = Colors.lerp(matrix, amount)
}

/**
 * The filters of the viewfinder's strip and of the Studio, in their order.
 * Each is built from plain steps (contrast, saturation, warmth…), so they stay
 * readable and tested.
 */
object Filters {
    const val NATURAL = "naturel"

    val all: List<Filter> = listOf(
        Filter(NATURAL, "Naturel", Colors.IDENTITY),
        Filter("doux", "Doux", Colors.chain(Colors.saturation(0.78f), Colors.contrast(0.88f), Colors.scaleOffset(1f, 10f))),
        Filter("vif", "Vif", Colors.chain(Colors.saturation(1.5f), Colors.contrast(1.12f))),
        Filter("chaud", "Chaud", Colors.chain(Colors.warmth(1f), Colors.saturation(1.15f))),
        Filter("froid", "Froid", Colors.chain(Colors.warmth(-1f), Colors.saturation(0.9f), Colors.scaleOffset(1f, 4f))),
        Filter("film", "Film", Colors.chain(Colors.saturation(0.8f), Colors.contrast(1.1f), Colors.warmth(0.35f), Colors.fade(0.35f)), vignette = 0.25f),
        Filter("nb", "N&B", Colors.chain(Colors.saturation(0f), Colors.contrast(1.1f))),
        Filter("noir", "Noir", Colors.chain(Colors.saturation(0f), Colors.contrast(1.45f), Colors.scaleOffset(1f, -8f)), vignette = 0.35f),
        Filter("sepia", "Sépia", Colors.chain(Colors.sepia(), Colors.contrast(1.05f))),
        Filter("pastel", "Pastel", Colors.chain(Colors.saturation(0.7f), Colors.fade(0.5f), Colors.scaleOffset(1.04f, 6f))),
        Filter("cine", "Ciné", Colors.chain(Colors.contrast(1.15f), Colors.channels(1.04f, 1f, 0.94f, 4f, 0f, 10f), Colors.saturation(0.9f)), vignette = 0.3f),
        Filter("eclat", "Éclat", Colors.chain(Colors.scaleOffset(1.06f, 8f), Colors.saturation(1.25f), Colors.contrast(1.05f))),
    )

    /** The one kept under [id]; Naturel for anything unknown (an old or broken setting). */
    fun byId(id: String?): Filter = all.firstOrNull { it.id == id } ?: all[0]
}
