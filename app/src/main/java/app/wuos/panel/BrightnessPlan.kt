package app.wuos.panel

import kotlinx.serialization.Serializable

/**
 * Luminosité par appli, the decisions only (no Android here, so it is tested):
 * the phone's own brightness is remembered once, when an app launched from WuOS
 * changes it, and given back once when the home comes back.
 */
object BrightnessPlan {
    /** The phone's brightness: its level (0..255) and whether Android adjusted it alone. */
    @Serializable
    data class Saved(val level: Int, val auto: Boolean)

    /** What to do when an app is launched: remember [remember] (may be what was already), then set [level] (0..255). */
    data class Launch(val remember: Saved, val level: Int)

    /**
     * An app launched with its [percent] (null: none chosen). [remembered]: what is
     * already kept from an earlier launch; then the phone's [current] is not taken
     * again (it is that app's level, not the phone's own).
     */
    fun launch(remembered: Saved?, current: Saved?, percent: Int?): Launch? {
        if (percent == null) return null
        val keep = remembered ?: current ?: return null
        return Launch(keep, level(percent))
    }

    /** The home is back: what to give back (then forgotten), or null if WuOS changed nothing. */
    fun restore(remembered: Saved?): Saved? = remembered

    /** 0..100 % to Android's 1..255 (never 0: some phones turn the backlight off at 0). */
    fun level(percent: Int): Int = 1 + (percent.coerceIn(0, 100) * 254 + 50) / 100
}
