package app.wuos.camera

import android.content.Context
import android.content.SharedPreferences

/** The photo's format. 1:1 is taken in 4:3, then its centre square is kept on saving. */
enum class Shape(val label: String, val portraitAspect: Float, val wide: Boolean) {
    R4_3("4:3", 3f / 4f, false), R16_9("16:9", 9f / 16f, true), SQUARE("1:1", 1f, false);

    fun next(): Shape = entries[(ordinal + 1) % entries.size]

    companion object {
        fun of(name: String?): Shape = entries.firstOrNull { it.name == name } ?: R4_3
    }
}

/**
 * What the camera remembers from one time to the next (grid, level, timer,
 * format, filter, the filter strip open): its own small file, read and written
 * only by the camera's process (never the home's settings).
 */
class CamSettings(context: Context) {
    private val p: SharedPreferences? = runCatching { context.getSharedPreferences("camera", Context.MODE_PRIVATE) }.getOrNull()

    private fun put(block: SharedPreferences.Editor.() -> Unit) {
        runCatching { p?.edit()?.apply(block)?.apply() }
    }

    var grid: Boolean
        get() = p?.getBoolean("grid", false) ?: false
        set(v) = put { putBoolean("grid", v) }
    var level: Boolean
        get() = p?.getBoolean("level", true) ?: true
        set(v) = put { putBoolean("level", v) }
    var delay: Delay
        get() = Delay.of(p?.getString("delay", null))
        set(v) = put { putString("delay", v.name) }
    var shape: Shape
        get() = Shape.of(p?.getString("shape", null))
        set(v) = put { putString("shape", v.name) }
    var filter: String
        get() = Filters.byId(p?.getString("filter", null)).id
        set(v) = put { putString("filter", v) }
    var strip: Boolean
        get() = p?.getBoolean("strip", false) ?: false
        set(v) = put { putBoolean("strip", v) }
}
