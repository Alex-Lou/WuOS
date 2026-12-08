package app.wuos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.wuos.remote.PadType
import app.wuos.remote.ProfileStore
import app.wuos.remote.Remote

/** What the profile section has open. */
private enum class ProfileAsk { RENAME, NEW, DELETE }

/**
 * The top of the game's ⚙: the profiles (one touch picks one), and the one
 * in use renamed, copied, removed (never the last), or a new one added
 * (« Clavier-souris » or « Manette Xbox »). Kept at once.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileSection(remote: Remote) {
    val all = remote.profiles
    val now = remote.profile
    var ask by remember { mutableStateOf<ProfileAsk?>(null) }
    PanelText("Profil : ${now.name} (${now.padType.label})")
    FlowRow(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        all.list.forEach { p -> PanelAction(p.name, strong = p.id == now.id) { remote.profiles(ProfileStore.choose(remote.profiles, p.id)) } }
    }
    FlowRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PanelAction("Renommer", strong = false) { ask = ProfileAsk.RENAME }
        if (all.list.size < ProfileStore.MAX) {
            PanelAction("Dupliquer", strong = false) { remote.profiles(ProfileStore.duplicate(remote.profiles, now.id)) }
            PanelAction("+ Nouveau", strong = false) { ask = ProfileAsk.NEW }
        }
        if (all.list.size > 1) PanelAction("Supprimer", strong = false) { ask = ProfileAsk.DELETE }
    }
    when (ask) {
        ProfileAsk.RENAME -> RenameDialog(now.name, onDismiss = { ask = null }) {
            remote.profiles(ProfileStore.rename(remote.profiles, now.id, it)); ask = null
        }
        ProfileAsk.NEW -> NewProfileDialog(onDismiss = { ask = null }) {
            remote.profiles(ProfileStore.add(remote.profiles, it)); ask = null
        }
        ProfileAsk.DELETE -> DeleteDialog(now.name, onDismiss = { ask = null }) {
            remote.profiles(ProfileStore.delete(remote.profiles, now.id)); ask = null
        }
        null -> {}
    }
}

@Composable
private fun RenameDialog(old: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var name by remember { mutableStateOf(old) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev1,
        title = { Text("Nom du profil", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { OutlinedTextField(name, { name = it.take(ProfileStore.NAME_MAX) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onRename(name) }) { Text("OK", color = Wu.teal, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2) } },
    )
}

@Composable
private fun NewProfileDialog(onDismiss: () -> Unit, onPick: (PadType) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev1,
        title = { Text("Nouveau profil", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PickChip("Clavier-souris : touches du PC, caméra à la souris", on = false) { onPick(PadType.KEYS) }
                PickChip("Manette Xbox : vraie manette sur le PC (pilote ViGEmBus)", on = false) { onPick(PadType.XBOX) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2) } },
    )
}

@Composable
private fun DeleteDialog(name: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev1,
        title = { Text("Supprimer « $name » ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { Text("Sa disposition et ses réglages seront perdus.", color = Wu.text2, fontFamily = Fonts.body) },
        confirmButton = { TextButton(onClick = onDelete) { Text("Supprimer", color = Wu.danger, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2) } },
    )
}
