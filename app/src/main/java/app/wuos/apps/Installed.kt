package app.wuos.apps

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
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

    /**
     * The app's icon, cached. Null if it is gone. Off the main thread.
     * [wuStyle] ("Icônes WuOS"): the app's monochrome drawing in turquoise
     * on a night tile (Android 13+, apps that have one); otherwise its own
     * icon, a little smaller, on the same tile.
     */
    fun icon(context: Context, pkg: String, sizePx: Int, wuStyle: Boolean = false): ImageBitmap? {
        val key = "$pkg|$sizePx|$wuStyle"
        icons.get(key)?.let { return it }
        return try {
            val drawable = context.packageManager.getApplicationIcon(pkg)
            val bitmap = if (wuStyle) wuTile(drawable, sizePx) else drawable.toBitmap(sizePx, sizePx)
            bitmap.asImageBitmap().also { icons.put(key, it) }
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    private const val TILE = 0xFF161D28.toInt() // Wu.elev2
    private const val TEAL = 0xFF2DE2C0.toInt() // Wu.teal

    private fun wuTile(icon: Drawable, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(TILE)
        // A faint turquoise glow from the top, as on the home.
        canvas.drawRect(
            0f, 0f, size.toFloat(), size.toFloat(),
            Paint().apply { shader = RadialGradient(size / 2f, 0f, size.toFloat(), 0x332DE2C0, 0, Shader.TileMode.CLAMP) },
        )
        val mono = if (Build.VERSION.SDK_INT >= 33 && icon is AdaptiveIconDrawable) icon.monochrome else null
        if (mono != null) {
            // An adaptive layer is 108 units wide and only its middle 72 show: draw it 1.5× and centred.
            val pad = size / 4
            mono.mutate().apply { colorFilter = PorterDuffColorFilter(TEAL, PorterDuff.Mode.SRC_IN); setBounds(-pad, -pad, size + pad, size + pad) }.draw(canvas)
        } else {
            val inset = (size * 0.14f).toInt()
            icon.mutate().apply { setBounds(inset, inset, size - inset, size - inset) }.draw(canvas)
        }
        return bitmap
    }

    /** An app was updated: its icon may have changed. */
    fun forgetIcon(pkg: String) {
        icons.snapshot().keys.filter { it.startsWith("$pkg|") }.forEach(icons::remove)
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
