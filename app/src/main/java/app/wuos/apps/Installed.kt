package app.wuos.apps

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import app.wuos.home.AppInfo

/** The apps that have an icon in Android's app list, and what WuOS does with them. */
object Installed {
    /** Every app with a launcher icon, WuOS itself excepted. Takes a moment: call it off the main thread. */
    fun load(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { r ->
                AppInfo(
                    pkg = r.activityInfo.packageName,
                    label = r.loadLabel(pm).toString(),
                    category = r.activityInfo.applicationInfo.category,
                )
            }
    }

    private val icons = LruCache<String, ImageBitmap>(160)

    /** The app's own icon (as Android draws it), cached. Null if it is gone. Off the main thread. */
    fun icon(context: Context, pkg: String, sizePx: Int): ImageBitmap? {
        icons.get(pkg)?.let { return it }
        return try {
            context.packageManager.getApplicationIcon(pkg).toBitmap(sizePx, sizePx).asImageBitmap().also { icons.put(pkg, it) }
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    /** An app was updated: its icon may have changed. */
    fun forgetIcon(pkg: String) {
        icons.remove(pkg)
    }

    /** Opens the app. False if it cannot be opened (uninstalled meanwhile). */
    fun launch(context: Context, pkg: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return start(context, intent)
    }

    /** Android's page for the app (storage, permissions, uninstall). */
    fun details(context: Context, pkg: String) =
        start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))

    fun openUrl(context: Context, url: String) = start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
