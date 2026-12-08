package app.wustore

import android.content.Context
import android.database.Cursor
import android.net.Uri
import androidx.compose.ui.graphics.Color
import app.wuos.apps.FamilyTrust
import app.wuos.home.Prefs
import app.wuos.look.Look
import app.wuos.ui.Fonts
import app.wuos.ui.Palette
import app.wuos.ui.Palettes
import app.wuos.ui.Wu
import app.wuos.ui.applyLook

/**
 * Wu Store's look: WuOS's default (Braise, its fonts), or, when WuOS is on the
 * phone and really ours (signed with its registered key, [FamilyTrust]), the
 * look chosen in WuOS, read as our other apps read it (content://app.wuos.look,
 * contract v1, [Look]). Anything that does not read: the default, never a crash.
 */
object BorrowedLook {
    private const val LOOK = "content://app.wuos.look/look"
    private const val WUOS = "app.wuos"

    /** The look, read again (on each return to the screen: it may have changed in WuOS). */
    fun apply(context: Context) {
        val row = runCatching { if (FamilyTrust.isFamily(context, WUOS)) read(context) else null }.getOrNull()
        val look = row?.let(::look)
        if (look == null) {
            applyLook(Prefs())
            return
        }
        Wu.palette = look.palette
        Fonts.body = Fonts.of(look.font, look.boost, forText = true)
        Fonts.digits = Fonts.of(look.digits, look.boost)
    }

    /** WuOS's look as read: its colours, its two fonts and their thickness. */
    data class Borrowed(val palette: Palette, val font: Prefs.FontChoice, val digits: Prefs.FontChoice, val boost: Int)

    /**
     * One row of WuOS's look (column → value, [Look.COLUMNS]) as Wu Store's
     * look. Null when it is not that (another version, a colour missing).
     * Plain Kotlin (tested).
     */
    fun look(row: Map<String, Any?>): Borrowed? {
        val version = (row["version"] as? Number)?.toInt() ?: return null
        if (version < 1) return null
        fun color(name: String) = (row[name] as? Number)?.toInt()?.let { Color(it) }
        fun argb(name: String) = (row[name] as? Number)?.toInt()?.toLong()?.and(0xFFFFFFFFL)
        val needed = Look.COLORS - "bg2"
        if (needed.any { color(it) == null }) return null
        // Its halos and drawers made from its colours, then its exact colours over them.
        val made = Palettes.made(argb("bg")!!, argb("bg2"), argb("accent")!!, argb("accent2")!!)
        val palette = made.copy(
            bg = color("bg")!!, elev1 = color("elev1")!!, elev2 = color("elev2")!!, elev3 = color("elev3")!!, surface = color("surface")!!,
            text = color("text")!!, text2 = color("text2")!!, muted = color("muted")!!,
            accent = color("accent")!!, accent2 = color("accent2")!!, onAccent = color("onAccent")!!, danger = color("danger")!!,
            line = color("line")!!, light = (row["light"] as? Number)?.toInt() == 1,
            bg2 = color("bg2")?.takeIf { it != color("bg") },
        )
        fun font(name: String, default: Prefs.FontChoice) =
            (row[name] as? String)?.let { n -> Prefs.FontChoice.entries.firstOrNull { it.name == n } } ?: default
        return Borrowed(palette, font("font", Prefs().font), font("digits", Prefs().digits), ((row["weightBoost"] as? Number)?.toInt() ?: 0).coerceIn(0, 300))
    }

    private fun read(context: Context): Map<String, Any?>? =
        context.contentResolver.query(Uri.parse(LOOK), null, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            (0 until c.columnCount).associate { i ->
                c.getColumnName(i) to when (c.getType(i)) {
                    Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                    Cursor.FIELD_TYPE_STRING -> c.getString(i)
                    else -> null
                }
            }
        }
}
