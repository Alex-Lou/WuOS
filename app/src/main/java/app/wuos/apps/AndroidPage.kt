package app.wuos.apps

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Process
import android.provider.Settings

/**
 * Android's own page for an app (« Infos de l'appli »: stop it, empty its
 * cache, take a permission back). Several ways are tried, best first:
 *
 * 1. [Way.LAUNCHER]: the home screens' own door (LauncherApps), the one
 *    Android's launcher uses for « Infos sur l'appli ».
 * 2. [Way.DETAILS]: the usual address, ACTION_APPLICATION_DETAILS_SETTINGS.
 * 3. [Way.ALL_APPS]: Android's list of apps (the user picks the app).
 * 4. [Way.SETTINGS]: Android's settings themselves.
 *
 * Some phones (Xiaomi's) drop a page asked by an app without a word, no
 * error at all: so a way only counts once WuOS has really left the screen.
 */
object AndroidPage {
    enum class Way { LAUNCHER, DETAILS, ALL_APPS, SETTINGS }

    /**
     * Which package the page is about. WuOS's own screens shown as apps
     * (Mail, Agenda…, « wuos.mail ») are no package Android knows: their
     * page is WuOS's own.
     */
    fun target(pkg: String, self: String): String = if (pkg in Family.ownScreens) self else pkg

    /** The ways to try, in order (the launcher's door only for an app with an icon). */
    fun ways(hasIcon: Boolean): List<Way> =
        listOfNotNull(Way.LAUNCHER.takeIf { hasIcon }, Way.DETAILS, Way.ALL_APPS, Way.SETTINGS)

    /** One line to say where the user landed, when it is not the app's own page ([way] null: nothing opened). */
    fun note(way: Way?, label: String): String? = when (way) {
        Way.LAUNCHER, Way.DETAILS -> null
        Way.ALL_APPS -> "Android n'ouvre pas la page de $label : voici sa liste d'applis, touche $label."
        Way.SETTINGS -> "Android n'ouvre pas la page de $label : dans ses Paramètres, va dans Applications → $label."
        null -> "Android n'a ouvert aucune page. Ouvre ses Paramètres → Applications → $label."
    }

    /**
     * Tries each way until one takes WuOS off the screen. [left]: waits a
     * moment and says whether WuOS left the screen (the page opened). The way
     * that worked, or null.
     */
    suspend fun show(context: Context, pkg: String, left: suspend () -> Boolean): Way? {
        val target = target(pkg, context.packageName)
        for (way in ways(hasIcon(context, target))) {
            if (open(context, target, way) && left()) return way
        }
        return null
    }

    /** The same without watching the screen (an Android error is the only failure seen). False if none opened. */
    fun showNow(context: Context, pkg: String): Boolean {
        val target = target(pkg, context.packageName)
        return ways(hasIcon = false).any { open(context, target, it) }
    }

    /** Asks Android for the page one [way]. False if Android refused at once (never a crash). */
    fun open(context: Context, pkg: String, way: Way): Boolean = when (way) {
        Way.LAUNCHER -> runCatching {
            val component = context.packageManager.getLaunchIntentForPackage(pkg)?.component ?: return false
            context.getSystemService(LauncherApps::class.java)?.startAppDetailsActivity(component, Process.myUserHandle(), null, null)
                ?: return false
            true
        }.getOrDefault(false)
        Way.DETAILS -> Installed.start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
        Way.ALL_APPS -> Installed.start(context, Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))
        Way.SETTINGS -> Installed.start(context, Intent(Settings.ACTION_SETTINGS))
    }

    private fun hasIcon(context: Context, pkg: String): Boolean =
        runCatching { context.packageManager.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false)
}
