package app.wuos.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.wuos.control.Control
import app.wuos.control.ControlDevice
import app.wuos.control.Qr
import kotlinx.coroutines.launch

/**
 * « Rejoindre la Tour » (docs/controle-urgence.md), the same in WuOS, WuPad and
 * Wu Store, opened from a hidden place only (the owner shows it): the QR code
 * the owner scans in his Tower, then the owners' fingerprint to compare, and
 * only on « Rejoindre » does this phone start obeying signed orders. No way
 * out here: leaving takes a signed order (« Oublier ») or a reinstall.
 */
@Composable
fun JoinTowerDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val text = remember { ControlDevice.joinText(context) }
    val qr = remember(text) { Qr.bitmap(text)?.asImageBitmap() }
    var enrolled by remember { mutableStateOf(ControlDevice.enrolled(context)) }
    var read by remember { mutableStateOf<ControlDevice.Read?>(null) }
    var busy by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Wu.elev1).border(1.dp, Wu.line, RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Rejoindre la Tour", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.fillMaxWidth())
            JoinNote(
                "Cet appareil suivra les ordres signés de la Tour de contrôle : mettre en pause les mises à jour et les installations, " +
                    "fermer le Store. Jamais d'effacement ; le clavier et l'accueil marchent toujours.",
            )
            if (qr != null) {
                Image(qr, contentDescription = "Code QR à scanner dans la Tour", filterQuality = FilterQuality.None,
                    modifier = Modifier.size(240.dp).clip(RoundedCornerShape(12.dp)).background(Color.White))
            }
            Text(text, color = Wu.text2, fontFamily = Fonts.mono, fontSize = 11.sp, modifier = Modifier.fillMaxWidth())
            JoinButton("Copier", quiet = true) { copy(context, text) }

            if (enrolled) {
                JoinNote("Inscrit. Empreinte des propriétaires : ${ControlDevice.fingerprint(context).orEmpty()} · ordre n° ${ControlDevice.seq(context)}.")
                JoinNote("Pour quitter la Tour : un ordre signé (« Oublier » dans la Tour), ou réinstaller l'appli.")
            } else {
                when (val r = read) {
                    null -> JoinButton(if (busy) "Lecture…" else "Lire la Tour", enabled = !busy) {
                        busy = true
                        scope.launch { read = ControlDevice.fetch(); busy = false }
                    }
                    is ControlDevice.Read.None -> JoinNote("La Tour n'est pas encore prête : aucun fichier de contrôle publié. Rien ne change.")
                    is ControlDevice.Read.Failed -> {
                        JoinNote("Lecture impossible (${r.why}). Rien ne change.")
                        JoinButton("Réessayer", quiet = true) { read = null }
                    }
                    is ControlDevice.Read.Found -> {
                        JoinNote("Empreinte des propriétaires : ${Control.fingerprint(r.doc.owners)}. Compare-la avec celle de la Tour, sur le téléphone d'Alex.")
                        JoinButton("Les empreintes sont les mêmes : rejoindre") {
                            if (ControlDevice.join(context, r.doc)) enrolled = true
                            else Toast.makeText(context, "Fichier de la Tour pas signé : rien n'est fait.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            JoinButton("Fermer", quiet = true, onClick = onDismiss)
        }
    }
}

/** The calm line of the Store, Réglages and WuPad when the Tower restricted this device; nothing otherwise. */
@Composable
fun TowerRestrictedBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val text = remember { ControlDevice.banner(context) } ?: return
    Text(
        text, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.elev2)
            .border(1.dp, Wu.line, RoundedCornerShape(12.dp)).padding(12.dp),
    )
}

private fun copy(context: Context, text: String) {
    runCatching {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Tour", text))
        Toast.makeText(context, "Copié", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun JoinNote(text: String) = Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.fillMaxWidth())

@Composable
private fun JoinButton(text: String, enabled: Boolean = true, quiet: Boolean = false, onClick: () -> Unit) {
    Text(
        text, color = if (!enabled) Wu.muted else if (quiet) Wu.text else Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (quiet || !enabled) Wu.elev2 else Wu.teal)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
    )
}
