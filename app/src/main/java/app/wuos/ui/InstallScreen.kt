package app.wuos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.apps.InstallFlow
import app.wuos.apps.InstallFlow.Check
import app.wuos.apps.InstallFlow.Mark
import app.wuos.apps.InstallFlow.Phase
import app.wuos.apps.InstallFlow.Step
import app.wuos.apps.Installed
import app.wuos.apps.Installer

/**
 * Installing or updating one of our apps, from WuOS: its icon, name and
 * versions, then each step as it comes (download, verification, Android's
 * install) and the result. Drawn inside WuOS's window, never as a dialog:
 * Android's own window waits for WuOS to have the focus ([WuModel.ask]).
 */
@Composable
fun InstallScreen(model: WuModel, pkg: String) {
    val flow = model.flows[pkg] ?: return
    val context = LocalContext.current
    BackHandler { model.hideInstall() }
    // Back from Android's page « Installer des applis inconnues », allowed: on at once.
    LifecycleResumeEffect(flow.phase) {
        if (flow.phase == Phase.ALLOW && Installer.allowed(context)) model.install(context, pkg)
        onPauseOrDispose { }
    }
    InstallPanel(
        flow = flow,
        icon = {
            val app = model.ours.firstOrNull { it.pkg == pkg }
            if (model.isInstalled(pkg) || app == null) AppIcon(pkg, 56.dp, badge = false) else FamilyIcon(app, 56.dp)
        },
        step = model.installStep(pkg),
        onAllow = { Installed.start(context, Installer.allowIntent(context)) },
        onOpen = { model.open(context, pkg); model.hideInstall() },
        onRetry = { model.retryInstall(context, pkg) },
        onClose = { model.hideInstall() },
    ) {
        // Android's window closed without an answer: open it again, or drop this install.
        if (model.unanswered == pkg) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WideButton("Rouvrir", Modifier.weight(1f)) { model.reopenAsk() }
            WideButton("Annuler", Modifier.weight(1f), quiet = true) { model.cancelAsk() }
        }
    }
}
