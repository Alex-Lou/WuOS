package app.wuos.panel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import app.wuos.apps.Installed

/**
 * Luminosité par appli, only for the apps launched from WuOS (Android tells a
 * launcher nothing about the app in front afterwards, and watching it would
 * need far more). Needs « Modifier les paramètres système » (WRITE_SETTINGS).
 */
object AppBrightness {
    fun canWrite(context: Context): Boolean = runCatching { Settings.System.canWrite(context) }.getOrDefault(false)

    /** Android's page where WuOS is allowed to change the brightness. */
    fun openPermission(context: Context) {
        if (!Installed.start(context, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + context.packageName)))) {
            Installed.start(context, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS))
        }
    }

    /** [pkg] chosen level (in %), or null: as the phone. */
    fun of(context: Context, pkg: String): Int? = ToolsState.prefs(context).appBrightness[pkg]

    fun set(context: Context, pkg: String, percent: Int?) {
        val p = ToolsState.prefs(context)
        val map = if (percent == null) p.appBrightness - pkg else p.appBrightness + (pkg to percent.coerceIn(0, 100))
        ToolsState.savePrefs(context, p.copy(appBrightness = map))
    }

    /** WuOS has just launched [pkg]: its level, the phone's own kept first (once). */
    fun launched(context: Context, pkg: String) = runCatching {
        val p = ToolsState.prefs(context)
        val percent = p.appBrightness[pkg] ?: return@runCatching
        if (!canWrite(context)) return@runCatching
        val plan = BrightnessPlan.launch(p.brightnessBefore, read(context), percent) ?: return@runCatching
        if (plan.remember != p.brightnessBefore) ToolsState.savePrefs(context, p.copy(brightnessBefore = plan.remember))
        write(context, BrightnessPlan.Saved(plan.level, auto = false))
    }

    /** The home is back: the phone's own brightness again, if an app's had replaced it. */
    fun homeBack(context: Context) = runCatching {
        val p = ToolsState.prefs(context)
        val back = BrightnessPlan.restore(p.brightnessBefore) ?: return@runCatching
        // Forgotten even if writing fails (permission taken back): never stuck on an old value.
        ToolsState.savePrefs(context, p.copy(brightnessBefore = null))
        if (canWrite(context)) write(context, back)
    }

    private fun read(context: Context): BrightnessPlan.Saved? = runCatching {
        val r = context.contentResolver
        BrightnessPlan.Saved(
            Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS),
            Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
        )
    }.getOrNull()

    private fun write(context: Context, s: BrightnessPlan.Saved) {
        val r = context.contentResolver
        // Manual first: in automatic mode Android ignores (or rescales) the level.
        runCatching { Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) }
        runCatching { Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, s.level.coerceIn(0, 255)) }
        if (s.auto) runCatching { Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) }
    }
}
