package app.wuos.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.wuos.apps.Installed
import app.wuos.system.Device

/**
 * Réglages in its own window ([app.wuos.OwnAppActivity], wuos://app/settings), so that
 * the recent apps keep it: Réglages, and what it opens (Personnaliser, the security
 * console with its labyrinth and report, Applications, the Tour de contrôle), each with
 * Back to where it came from ([SettingsPage.back]). Back on Réglages itself: [onClose].
 * [model] is the home's own ([WuModel.shared]): what changes here shows on the home.
 */
@Composable
fun SettingsWindow(model: WuModel, onClose: () -> Unit) {
    // Opened from the recent apps in a fresh WuOS: nothing until the settings are read
    // (never the defaults shown, or saved over the real ones by a touch).
    if (!model.ready) {
        Box(Modifier.fillMaxSize())
        return
    }
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    // Dash's tab (kept when coming back from the labyrinth or the report).
    var dashTab by rememberSaveable { mutableStateOf(DashTab.MEMOCAT) }
    BackHandler(enabled = page.back != null) { page.back?.let { page = it } }

    // « Utiliser WuOS comme écran d'accueil »: Android's question (the home reads the answer when it comes back).
    val becomeHome = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    val askBecomeHome = {
        Device.becomeHomeIntent(context)?.let { intent ->
            runCatching { becomeHome.launch(intent) }.onFailure { Installed.start(context, Device.homeSettings) }
        }
        Unit
    }

    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                if (targetState != SettingsPage.MAIN) {
                    (slideInVertically { it / 3 } + fadeIn()) togetherWith fadeOut()
                } else {
                    fadeIn() togetherWith (slideOutVertically { it / 3 } + fadeOut())
                }
            },
            label = "settings",
        ) { current ->
            val back = { current.back?.let { page = it } ?: onClose() }
            when (current) {
                SettingsPage.MAIN -> SettingsScreen(
                    model, onBack = onClose, onBecomeHome = askBecomeHome,
                    onCustomize = { page = SettingsPage.CUSTOMIZE },
                    onSecurity = { dashTab = DashTab.MEMOCAT; page = SettingsPage.SECURITY },
                    onApps = { page = SettingsPage.APPS },
                    onTower = { page = SettingsPage.TOWER },
                )
                SettingsPage.CUSTOMIZE -> CustomizeScreen(model, onBack = back)
                SettingsPage.SECURITY -> DashScreen(
                    model.security, dashTab, { dashTab = it }, onBack = back,
                    onOpenLabyrinth = { page = SettingsPage.LABYRINTH }, onOpenReport = { page = SettingsPage.REPORT },
                )
                SettingsPage.LABYRINTH -> SecurityLabyrinthScreen(model.security, onBack = back)
                SettingsPage.REPORT -> SecurityReportScreen(model.security, onBack = back)
                SettingsPage.APPS -> AppsScreen(model, null, onBack = back)
                SettingsPage.TOWER -> TowerScreen(onBack = back)
            }
        }
        // Installing one of our apps from here (Applications): its screen over everything, as on the home.
        model.shownInstall?.let { InstallScreen(model, it) }
    }
}
