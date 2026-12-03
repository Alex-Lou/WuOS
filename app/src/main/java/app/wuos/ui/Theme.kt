package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.wuos.R

/*
 * CybWu's design tokens (the same as cybwu.com): night surfaces, turquoise
 * accent. Screens use these names, never a raw colour.
 */
object Wu {
    val bg = Color(0xFF0A0E14)
    val elev1 = Color(0xFF0F141C)
    val elev2 = Color(0xFF161D28)
    val elev3 = Color(0xFF1E2733)
    val surface = Color(0xFF131A24)
    val text = Color(0xFFE8EDF4)
    val text2 = Color(0xFF93A1B5)
    val muted = Color(0xFF5E6B7E)
    val teal = Color(0xFF2DE2C0)
    val cyan = Color(0xFF36C7FF)
    val onTeal = Color(0xFF04130F)
    val danger = Color(0xFFFF5C6C)

    /** The drawers' colours; a drawer stores an index in this list. */
    val drawerColors = listOf(
        teal, cyan, Color(0xFFF5B65C), Color(0xFFFF3D9A), Color(0xFFA855F7),
        Color(0xFF3DDC84), danger, Color(0xFF93A1B5),
    )

    fun drawerColor(i: Int) = drawerColors[Math.floorMod(i, drawerColors.size)]

    val tealGlow = Brush.linearGradient(listOf(teal, cyan))
}

object Fonts {
    val body = FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
    )
    val display = FontFamily(Font(R.font.space_grotesk_medium, FontWeight.Medium), Font(R.font.space_grotesk_bold, FontWeight.Bold))
    val mono = FontFamily.Monospace
}

@Composable
fun WuTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Wu.teal, onPrimary = Wu.onTeal, secondary = Wu.cyan,
            background = Wu.bg, surface = Wu.surface, onSurface = Wu.text, onBackground = Wu.text,
            surfaceVariant = Wu.elev2, onSurfaceVariant = Wu.text2, outline = Wu.elev3, error = Wu.danger,
            surfaceContainerHigh = Wu.elev2, surfaceContainerHighest = Wu.elev3, surfaceContainerLow = Wu.elev1,
            surfaceContainer = Wu.elev1,
        ),
        typography = MaterialTheme.typography.copy(
            bodyLarge = TextStyle(fontFamily = Fonts.body, fontSize = 16.sp),
            bodyMedium = TextStyle(fontFamily = Fonts.body, fontSize = 14.sp),
            labelLarge = TextStyle(fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
        ),
        content = content,
    )
}

/** Night with a turquoise halo at the top and a faint grid of lines, as on cybwu.com. */
@Composable
fun WuBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .background(Wu.bg)
            .drawBehind {
                val line = Wu.teal.copy(alpha = 0.035f)
                val step = 22 * density
                var y = 0f
                while (y < size.height) {
                    drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = density)
                    y += step
                }
                drawRect(Brush.radialGradient(listOf(Wu.teal.copy(alpha = 0.15f), Color.Transparent), Offset(size.width / 2, -size.height * 0.05f), size.width * 0.95f))
                drawRect(Brush.radialGradient(listOf(Wu.cyan.copy(alpha = 0.08f), Color.Transparent), Offset(size.width * 1.05f, size.height * 0.7f), size.width * 0.8f))
            },
        content = content,
    )
}
