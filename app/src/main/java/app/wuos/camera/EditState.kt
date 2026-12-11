package app.wuos.camera

/** The Studio's « Réglages », one slider each, all −100…+100 around 0. */
enum class Tool(val label: String) {
    LIGHT("Lumière"), CONTRAST("Contraste"), SATURATION("Saturation"), WARMTH("Chaleur"), SHARPNESS("Netteté"), VIGNETTE("Vignette")
}

/**
 * Everything the Studio did to a photo, as plain numbers: the original is never
 * touched, and the same state draws the small preview and the full-size copy.
 * Applied in this order: geometry (quarter turns, straighten, crop) → one colour
 * matrix ([colorMatrix]) → sharpness → vignette.
 */
data class EditState(
    val light: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val sharpness: Float = 0f,
    val vignette: Float = 0f,
    val filter: String = Filters.NATURAL,
    /** The filter's intensity, 0…1. */
    val amount: Float = 1f,
    /** « Améliorer »'s levels: what becomes black and white (0…255). */
    val levelsLo: Float = 0f,
    val levelsHi: Float = 255f,
    val quarter: Int = 0,
    /** Straighten, −45…+45 degrees, clockwise. */
    val straighten: Float = 0f,
    val crop: Crop = Crop.FULL,
    val ratio: Ratio = Ratio.FREE,
) {
    fun get(tool: Tool): Float = when (tool) {
        Tool.LIGHT -> light
        Tool.CONTRAST -> contrast
        Tool.SATURATION -> saturation
        Tool.WARMTH -> warmth
        Tool.SHARPNESS -> sharpness
        Tool.VIGNETTE -> vignette
    }

    /** [tool] set to [value], kept within −100…+100. */
    fun with(tool: Tool, value: Float): EditState {
        val v = value.coerceIn(-100f, 100f)
        return when (tool) {
            Tool.LIGHT -> copy(light = v)
            Tool.CONTRAST -> copy(contrast = v)
            Tool.SATURATION -> copy(saturation = v)
            Tool.WARMTH -> copy(warmth = v)
            Tool.SHARPNESS -> copy(sharpness = v)
            Tool.VIGNETTE -> copy(vignette = v)
        }
    }

    fun withAmount(value: Float) = copy(amount = value.coerceIn(0f, 1f))
    fun withStraighten(value: Float) = copy(straighten = value.coerceIn(-45f, 45f))

    /** A quarter turn clockwise: the crop turns along. */
    fun turned() = copy(quarter = Math.floorMod(quarter + 1, 4), crop = crop.turned())

    /** The picture's size once turned ([quarter]), for a [w] × [h] original. */
    fun turnedSize(w: Int, h: Int): Pair<Int, Int> = if (quarter % 2 == 0) w to h else h to w

    val hasGeometry get() = quarter != 0 || straighten != 0f || crop != Crop.FULL

    /** The sharpening kernel's weight ([Sharpen]): above 0 sharper, below softer. */
    val sharpenWeight: Float get() {
        val s = sharpness.coerceIn(-100f, 100f) / 100f
        return if (s >= 0f) s * 0.8f else s * 0.2f
    }

    /** The edge darkening (above 0) or lightening (below), −1…1, the filter's own included. */
    val vignetteTotal: Float get() =
        (vignette.coerceIn(-100f, 100f) / 100f + Filters.byId(filter).vignette * amount.coerceIn(0f, 1f)).coerceIn(-1f, 1f)

    /** Levels → light → contrast → saturation → warmth → the filter at its intensity, as one matrix. */
    fun colorMatrix(): FloatArray {
        fun k(v: Float) = v.coerceIn(-100f, 100f) / 100f
        val steps = ArrayList<FloatArray>(6)
        if (levelsLo > 0f || levelsHi < 255f) steps += Colors.levels(levelsLo.coerceIn(0f, 254f), levelsHi.coerceIn(1f, 255f))
        if (light != 0f) steps += Colors.scaleOffset(1f + 0.15f * k(light), 60f * k(light))
        if (contrast != 0f) steps += Colors.contrast(1f + 0.5f * k(contrast))
        if (saturation != 0f) steps += Colors.saturation(1f + k(saturation))
        if (warmth != 0f) steps += Colors.warmth(k(warmth))
        val f = Filters.byId(filter)
        if (!f.natural && amount > 0f) steps += f.at(amount)
        return Colors.chain(*steps.toTypedArray())
    }
}
