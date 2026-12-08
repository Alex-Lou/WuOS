package app.wuos.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import app.wuos.home.AppInfo
import app.wuos.home.Prefs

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
     * [wuStyle] ("Icônes WuOS"): the app's monochrome drawing in [accent]
     * on a [tile] of the theme (Android 13+, apps that have one); otherwise
     * its own icon, a little smaller, on the same tile. Colours as ARGB.
     */
    fun icon(context: Context, pkg: String, sizePx: Int, wuStyle: Boolean = false, tile: Int = 0, accent: Int = 0): ImageBitmap? {
        val key = iconKey(pkg, sizePx, wuStyle, tile, accent)
        icons.get(key)?.let { return it }
        return try {
            val drawable = context.packageManager.getApplicationIcon(pkg)
            val bitmap = if (wuStyle) wuTile(drawable, sizePx, tile, accent) else drawable.toBitmap(sizePx, sizePx)
            bitmap.asImageBitmap().also { icons.put(key, it) }
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    /** The icon if it is already loaded (no waiting: fine on the main thread). */
    fun cachedIcon(pkg: String, sizePx: Int, wuStyle: Boolean, tile: Int, accent: Int): ImageBitmap? =
        icons.get(iconKey(pkg, sizePx, wuStyle, tile, accent))

    private fun iconKey(pkg: String, sizePx: Int, wuStyle: Boolean, tile: Int, accent: Int) =
        if (wuStyle) "$pkg|$sizePx|wu|$tile|$accent" else "$pkg|$sizePx"

    private fun wuTile(icon: Drawable, size: Int, tile: Int, accent: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(tile)
        // A faint glow of the accent from the top, as on the home.
        val glow = (accent and 0x00FFFFFF) or 0x33000000
        canvas.drawRect(
            0f, 0f, size.toFloat(), size.toFloat(),
            Paint().apply { shader = RadialGradient(size / 2f, 0f, size.toFloat(), glow, 0, Shader.TileMode.CLAMP) },
        )
        val mono = if (Build.VERSION.SDK_INT >= 33 && icon is AdaptiveIconDrawable) icon.monochrome else null
        if (mono != null) {
            // An adaptive layer is 108 units wide and only its middle 72 show: draw it 1.5× and centred.
            val pad = size / 4
            mono.mutate().apply { colorFilter = PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN); setBounds(-pad, -pad, size + pad, size + pad) }.draw(canvas)
        } else {
            val inset = (size * 0.14f).toInt()
            icon.mutate().apply { setBounds(inset, inset, size - inset, size - inset) }.draw(canvas)
        }
        return bitmap
    }

    /**
     * The app in its bubble: the [shape] filled with [color] (ARGB), or with
     * the app's own background if null, and the app's drawing in its spot.
     * [wuStyle]: the monochrome drawing in [accent] on the theme's [tile].
     * Cached; off the main thread.
     */
    fun bubble(context: Context, pkg: String, sizePx: Int, shape: Prefs.Shape, color: Long?, wuStyle: Boolean, tile: Int, accent: Int): ImageBitmap? {
        val key = bubbleKey(pkg, sizePx, shape, color, wuStyle, tile, accent)
        icons.get(key)?.let { return it }
        return try {
            val drawable = context.packageManager.getApplicationIcon(pkg)
            drawBubble(drawable, sizePx, shape, color, wuStyle, tile, accent).asImageBitmap().also { icons.put(key, it) }
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    fun cachedBubble(pkg: String, sizePx: Int, shape: Prefs.Shape, color: Long?, wuStyle: Boolean, tile: Int, accent: Int): ImageBitmap? =
        icons.get(bubbleKey(pkg, sizePx, shape, color, wuStyle, tile, accent))

    private fun bubbleKey(pkg: String, sizePx: Int, shape: Prefs.Shape, color: Long?, wuStyle: Boolean, tile: Int, accent: Int) =
        "$pkg|$sizePx|b|$shape|$color|" + (if (wuStyle) "wu|$tile|$accent" else "")

    private fun drawBubble(icon: Drawable, size: Int, shape: Prefs.Shape, color: Long?, wuStyle: Boolean, tile: Int, accent: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val adaptive = if (Build.VERSION.SDK_INT >= 26 && icon is AdaptiveIconDrawable) icon else null
        val mono = if (wuStyle && Build.VERSION.SDK_INT >= 33) adaptive?.monochrome else null

        // The shape, then its filling drawn only inside it (soft edges, unlike a clip).
        canvas.drawPath(BubbleShapes.path(shape, size.toFloat()), Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = AndroidColor.BLACK })
        val inside = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) }
        val fill = when {
            color != null -> color.toInt()
            mono != null -> tile
            else -> null
        }
        if (fill != null) {
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), Paint().apply { this.color = fill; xfermode = inside.xfermode })
        } else if (adaptive == null) {
            // An old-style icon, in the app's own colours: the whole icon, filling the shape.
            canvas.saveLayer(null, inside)
            icon.mutate().apply { setBounds(0, 0, size, size) }.draw(canvas)
            canvas.restore()
            return bitmap
        } else {
            canvas.saveLayer(null, inside)
            // The background layer, 108 units wide, stretched over the whole bubble.
            val pad = size / 4
            adaptive!!.background.mutate().apply { setBounds(-pad, -pad, size + pad, size + pad) }.draw(canvas)
            canvas.restore()
        }

        // The drawing, in the shape's spot.
        val spot = BubbleShapes.spot(shape)
        val cx = spot.x * size
        val cy = spot.y * size
        val glyph = mono?.mutate()?.apply { colorFilter = PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN) } ?: adaptive?.foreground?.mutate()
        if (glyph != null && mono == null && fill != null && tooClose(glyph, fill)) {
            // The drawing would vanish on the chosen colour (white on white): the whole app, round, in the spot.
            val half = spot.size * size / 2f
            canvas.saveLayer(null, null)
            canvas.drawCircle(cx, cy, half, Paint(Paint.ANTI_ALIAS_FLAG))
            canvas.saveLayer(null, inside)
            icon.mutate().apply { setBounds((cx - half * 1.5f).toInt(), (cy - half * 1.5f).toInt(), (cx + half * 1.5f).toInt(), (cy + half * 1.5f).toInt()) }.draw(canvas)
            canvas.restore()
            canvas.restore()
        } else if (glyph != null) {
            // An adaptive layer's drawing stays in its middle 66 of 108 units: that part fills the spot.
            val half = spot.size * size * 108f / 66f / 2f
            glyph.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
            glyph.draw(canvas)
        } else {
            val half = spot.size * size / 2f
            icon.mutate().apply { setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt()) }.draw(canvas)
        }
        return bitmap
    }

    /** Whether [drawing]'s colours are too near [color] to be seen on it (by brightness). */
    private fun tooClose(drawing: Drawable, color: Int): Boolean {
        val small = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        drawing.setBounds(-8, -8, 32, 32) // its middle, where the drawing is
        drawing.draw(Canvas(small))
        var sum = 0.0
        var n = 0
        for (x in 0 until 24) for (y in 0 until 24) {
            val p = small.getPixel(x, y)
            if (AndroidColor.alpha(p) > 128) { sum += luminance(p); n++ }
        }
        small.recycle()
        if (n == 0) return false
        return Math.abs(sum / n - luminance(color)) < 0.25
    }

    private fun luminance(c: Int) = (0.299 * AndroidColor.red(c) + 0.587 * AndroidColor.green(c) + 0.114 * AndroidColor.blue(c)) / 255.0

    /** An app was updated: its icon may have changed. */
    fun forgetIcon(pkg: String) {
        icons.snapshot().keys.filter { it.startsWith("$pkg|") }.forEach(icons::remove)
    }

    /** Opens the app. False if it cannot be opened (uninstalled meanwhile). */
    fun launch(context: Context, pkg: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return start(context, intent)
    }

    /**
     * Android's page for the app (storage, permissions, uninstall), else its
     * list of apps, else its settings ([AndroidPage]). False if none opened.
     */
    fun details(context: Context, pkg: String) = AndroidPage.showNow(context, pkg)

    /** Asks Android to uninstall the app (Android shows its own confirmation). */
    fun uninstall(context: Context, pkg: String) =
        start(context, Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))

    fun openUrl(context: Context, url: String) = start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    /**
     * Starts [intent] in a task of its own. False if Android refused (no app
     * for it, not allowed, or any other error of the phone's maker): never a crash.
     */
    fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: RuntimeException) { // ActivityNotFoundException, SecurityException, a maker's own…
        false
    }
}
