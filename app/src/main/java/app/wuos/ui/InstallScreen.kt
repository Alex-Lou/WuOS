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

/**
 * The install card over a dimmed screen (also the card of « Mettre à jour »
 * asked by one of our apps, [app.wuos.apps.UpdateActivity]). [step]: what
 * Android is at, once handed over. [onOpen] null: no « Ouvrir ». [extra]:
 * more buttons under the steps. [closeLabel]: the button while it goes on.
 */
@Composable
fun InstallPanel(
    flow: InstallFlow,
    icon: @Composable () -> Unit,
    step: String,
    onAllow: () -> Unit,
    onOpen: (() -> Unit)?,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    closeLabel: String = "Masquer (ça continue)",
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    // The screen under it stays dimmed and untouched.
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.navigationBarsPadding().padding(12.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Wu.elev1).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Heading(flow, icon)
            if (flow.phase == Phase.ALLOW) Allow(onAllow, onClose) else {
                Steps(flow, step)
                if (flow.from == null && !flow.ended) FirstTime()
                extra()
                Outcome(flow, onOpen, onRetry, onClose, closeLabel)
            }
        }
    }
}

/** Icon, name, « 1.3.0 → 1.4.2 » and the size. */
@Composable
private fun Heading(flow: InstallFlow, icon: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        icon()
        Column(Modifier.padding(start = 14.dp)) {
            Text(flow.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text(InstallFlow.versions(flow.from, flow.to), color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
            if (flow.total > 0) Text(InstallFlow.bytes(flow.total), color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp)
        }
    }
}

/** Unknown sources: Android asks once to let WuOS install apps. */
@Composable
private fun Allow(onAllow: () -> Unit, onClose: () -> Unit) {
    Text("Une autorisation d'abord", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    Text(
        "Android demande, une seule fois, de permettre à WuOS d'installer nos applis. Sur la page qui s'ouvre, " +
            "active « Autoriser cette source », puis reviens ici : l'installation continue toute seule.",
        color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WideButton("Autoriser", Modifier.weight(1f), onClick = onAllow)
        WideButton("Plus tard", Modifier.weight(1f), quiet = true, onClick = onClose)
    }
}

@Composable
private fun Steps(flow: InstallFlow, step: String) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StepRow("Téléchargement", flow.mark(Step.DOWNLOAD)) {
            if (flow.mark(Step.DOWNLOAD) == Mark.ACTIVE) {
                val p = flow.percent
                val bar = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                if (p != null) LinearProgressIndicator(progress = { p / 100f }, modifier = bar, color = Wu.teal, trackColor = Wu.elev2)
                else LinearProgressIndicator(modifier = bar, color = Wu.teal, trackColor = Wu.elev2)
                StepNote(if (flow.done == 0L) "Connexion…" else InstallFlow.progress(flow.done, flow.total, flow.speed))
            }
        }
        StepRow("Vérification", flow.mark(Step.VERIFY)) {
            if (flow.mark(Step.VERIFY) != Mark.WAITING) {
                StepNote(shaText(flow.sha))
                StepNote(certText(flow.cert))
            }
        }
        StepRow("Installation", flow.mark(Step.INSTALL)) {
            if (flow.mark(Step.INSTALL) == Mark.ACTIVE) StepNote(step)
        }
    }
}

private fun shaText(c: Check) = when (c) {
    Check.WAITING -> "Empreinte SHA-256…"
    Check.OK -> "Empreinte SHA-256 ✓ conforme à l'annonce"
    Check.NONE -> "Empreinte : pas annoncée (version prise sur GitHub)"
    Check.BAD -> "Empreinte ✕ différente de l'annonce"
}

private fun certText(c: Check) = when (c) {
    Check.WAITING -> "Signature…"
    Check.OK -> "Signature ✓ notre clé pour cette appli"
    Check.NONE -> "Signature : clé pas encore enregistrée (Android vérifie à la mise à jour)"
    Check.BAD -> "Signature ✕ pas la nôtre"
}

/** One step: its mark (waiting, going on, done, failed), its name, and what it shows under. */
@Composable
private fun StepRow(label: String, mark: Mark, under: @Composable ColumnScope.() -> Unit) {
    Row {
        Box(Modifier.width(26.dp).padding(top = 1.dp), contentAlignment = Alignment.TopCenter) {
            when (mark) {
                Mark.ACTIVE -> PawSpinner(16.dp, after = 0)
                Mark.DONE -> Text("✓", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Mark.FAILED -> Text("✕", color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Mark.WAITING -> Box(Modifier.padding(top = 5.dp).size(8.dp).clip(RoundedCornerShape(4.dp)).background(Wu.elev3))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                label, fontFamily = Fonts.body, fontSize = 15.sp,
                color = if (mark == Mark.WAITING) Wu.muted else Wu.text,
                fontWeight = if (mark == Mark.ACTIVE) FontWeight.Bold else FontWeight.Normal,
            )
            under()
        }
    }
}

/** Said on a first install only: Android's own window can't be avoided, the next updates are silent. */
@Composable
private fun FirstTime() {
    Text(
        "Première installation : Android montre sa propre fenêtre pour confirmer, on ne peut pas l'éviter. " +
            "Les mises à jour suivantes se feront sans rien te demander.",
        color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.elev2).padding(12.dp),
    )
}

/** Installed (« Ouvrir »), failed (why, « Réessayer »), or still going (« Masquer »: it goes on behind). */
@Composable
private fun Outcome(flow: InstallFlow, onOpen: (() -> Unit)?, onRetry: () -> Unit, onClose: () -> Unit, closeLabel: String) {
    when (flow.phase) {
        Phase.DONE -> {
            Text(if (flow.from == null) "Installé ✓" else "Mis à jour ✓", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onOpen != null) WideButton("Ouvrir", Modifier.weight(1f), onClick = onOpen)
                WideButton("Fermer", Modifier.weight(1f), quiet = true, onClick = onClose)
            }
        }
        Phase.FAILED -> {
            Text(flow.error.orEmpty(), color = Wu.danger, fontFamily = Fonts.body, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WideButton("Réessayer", Modifier.weight(1f), onClick = onRetry)
                WideButton("Fermer", Modifier.weight(1f), quiet = true, onClick = onClose)
            }
        }
        else -> WideButton(closeLabel, quiet = true, onClick = onClose)
    }
}

@Composable
private fun StepNote(text: String) = Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
