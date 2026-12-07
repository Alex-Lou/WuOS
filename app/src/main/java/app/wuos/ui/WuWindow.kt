package app.wuos.ui

import android.graphics.drawable.ColorDrawable
import android.view.Window
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import app.wuos.home.Prefs

/**
 * One of WuOS's windows (the home, or one of its own apps in a window of its
 * own, see [app.wuos.OwnAppActivity]): the theme and its background, and the
 * window behind and the bars' icons following the theme (dark icons on Papier).
 */
@Composable
fun WuWindow(window: Window, content: @Composable BoxScope.() -> Unit) {
    WuTheme {
        WuBackground {
            val palette = Wu.palette
            LaunchedEffect(palette) {
                window.setBackgroundDrawable(ColorDrawable(palette.bg.toArgb()))
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = palette.light
                    isAppearanceLightNavigationBars = palette.light
                }
            }
            content()
        }
    }
}

/** Personnaliser's choices for the screens: the icons' size and style, and the text size (every text grows, the icons stay as they are). */
@Composable
fun ProvideLook(prefs: Prefs, content: @Composable () -> Unit) {
    val sizes = if (prefs.bigIcons) TileSizes.Big else TileSizes.Normal
    val density = LocalDensity.current
    val scaled = Density(density.density, density.fontScale * prefs.textSize.scale)
    CompositionLocalProvider(
        LocalTileSizes provides sizes, LocalWuIcons provides prefs.wuIcons,
        LocalLook provides prefs, LocalDensity provides scaled,
        content = content,
    )
}
