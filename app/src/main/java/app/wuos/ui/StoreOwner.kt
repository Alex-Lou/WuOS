package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.apps.InstallFlow
import app.wuos.apps.OwnerTools
import app.wuos.apps.StoreModel

/**
 * The owner's small « ⋯ » menu (WuOS only: nothing is drawn when the store's
 * host has no owner tools): share or copy the link of one build, and, for an
 * APK, save it in Downloads.
 */
@Composable
internal fun OwnerMenu(store: StoreModel, pkg: String?, target: OwnerTools.Target) {
    if (!store.ownerTools) return
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            "⋯", color = Wu.text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.press("Outils") { open = true }.clip(CircleShape).background(Wu.elev2).padding(horizontal = 12.dp, vertical = 2.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.background(Wu.elev1)) {
            Item("Partager le lien") { open = false; store.shareLink(context, target) }
            Item("Copier le lien") { open = false; store.copyLink(context, target) }
            if (pkg != null && target.canSave) Item("Télécharger l'APK") { open = false; store.saveApk(pkg, target) }
        }
    }
}

@Composable
private fun Item(text: String, onClick: () -> Unit) =
    DropdownMenuItem(text = { Text(text, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp) }, onClick = onClick)

/** The APK being saved: progress like the install card, then « Ouvrir dans Fold-Up » and « Partager le fichier ». */
@Composable
internal fun GrabCard(store: StoreModel) {
    val grab = store.grab ?: return
    val flow = grab.flow
    val context = LocalContext.current
    StoreBox {
        Text("Télécharger l'APK : ${grab.file}", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        when (flow.phase) {
            InstallFlow.Phase.DONE -> {
                StoreNote("Enregistré dans Téléchargements / WuOS APKs (pas installé).")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WideButton("Ouvrir dans Fold-Up", Modifier.weight(1f)) { store.grabOpenInFoldUp(context) }
                    WideButton("Partager le fichier", Modifier.weight(1f), quiet = true) { store.grabShareFile(context) }
                }
                WideButton("Fermer", quiet = true) { store.closeGrab() }
            }
            InstallFlow.Phase.FAILED -> {
                Text(flow.error ?: "Échec.", color = Wu.danger, fontFamily = Fonts.body, fontSize = 13.sp)
                WideButton("Fermer", quiet = true) { store.closeGrab() }
            }
            else -> {
                val p = flow.percent
                if (p != null) LinearProgressIndicator(progress = { p / 100f }, Modifier.fillMaxWidth(), color = Wu.teal, trackColor = Wu.elev2)
                else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Wu.teal, trackColor = Wu.elev2)
                val size = if (flow.total > 0) "${InstallFlow.bytes(flow.done)} / ${InstallFlow.bytes(flow.total)}" else InstallFlow.bytes(flow.done)
                StoreNote(if (flow.phase == InstallFlow.Phase.VERIFY) "Vérification de l'empreinte…" else "Téléchargement : $size")
            }
        }
    }
}
