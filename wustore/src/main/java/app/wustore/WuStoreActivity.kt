package app.wustore

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.wuos.apps.AutoUpdateRun
import app.wuos.apps.Installed
import app.wuos.apps.StoreModel
import app.wuos.ui.StoreScreen
import app.wuos.ui.Wu
import app.wuos.ui.WuBackground
import app.wuos.ui.WuTheme
import app.wuos.ui.iconShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Wu Store's one window: WuOS's store, the same screens (updates, installed,
 * to discover; each app's page; the install card), edge to edge, in WuOS's
 * look ([BorrowedLook]). Back from its home closes it.
 */
class WuStoreActivity : ComponentActivity() {
    /** The catalogue and the installs, kept while the phone turns. */
    class Keep(app: Application) : AndroidViewModel(app) {
        val store = StoreModel(app, viewModelScope, WuStoreSide)

        override fun onCleared() = store.close()
    }

    private val keep: Keep by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BorrowedLook.apply(this)
        enableEdgeToEdge()
        // The night's updates: asked once at each start (Android keeps it); refused: none, never a crash.
        Thread { runCatching { AutoUpdateRun.schedule(applicationContext) } }.start()
        askNotifications()
        setContent {
            WuTheme {
                WuBackground {
                    val palette = Wu.palette
                    LaunchedEffect(palette) {
                        runCatching {
                            window.setBackgroundDrawable(ColorDrawable(palette.bg.toArgb()))
                            WindowCompat.getInsetsController(window, window.decorView).apply {
                                isAppearanceLightStatusBars = palette.light
                                isAppearanceLightNavigationBars = palette.light
                            }
                        }
                    }
                    StoreScreen(keep.store, onBack = { finish() }, appIcon = { pkg, size -> InstalledIcon(pkg, size) }, standalone = true)
                }
            }
        }
    }

    // WuOS's look again on each return (changed in WuOS meanwhile?).
    override fun onStart() {
        super.onStart()
        BorrowedLook.apply(this)
    }

    // Back from Android's pages (an uninstall answered, an install allowed).
    override fun onResume() {
        super.onResume()
        keep.store.resumed()
    }

    /** Android's windows over it (install, the phone's scan) are steps of its install card. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        keep.store.focus(hasFocus)
    }

    /** Android 13+: the morning's summary of the night's updates needs it; asked once only. */
    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        runCatching {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
            val prefs = getSharedPreferences("wustore", MODE_PRIVATE)
            if (prefs.getBoolean("asked-notifications", false)) return
            prefs.edit().putBoolean("asked-notifications", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }
}

/** An installed app's own icon, loaded off the main thread (none while it loads, or if it is gone). */
@Composable
private fun InstalledIcon(pkg: String, size: Dp) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    var icon by remember(pkg, px) { mutableStateOf(Installed.cachedIcon(pkg, px, false, 0, 0)) }
    LaunchedEffect(pkg, px) {
        if (icon == null) icon = withContext(Dispatchers.IO) { runCatching { Installed.icon(context, pkg, px) }.getOrNull() }
    }
    Box(Modifier.size(size).clip(iconShape)) {
        icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(size)) }
    }
}
