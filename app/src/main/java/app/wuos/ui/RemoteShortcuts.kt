package app.wuos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.remote.GameKeys
import app.wuos.remote.Remote
import app.wuos.remote.Shortcut
import app.wuos.remote.Shortcuts

/**
 * « ✎ »: the shortcut keys over the picture. Each row: touched to change it,
 * ↑ ↓ to move it, ✕ to remove it; « + Ajouter », « Réinitialiser ».
 * Every change is kept at once.
 */
@Composable
fun ShortcutEditor(remote: Remote, onDone: () -> Unit) {
    val list = remote.shortcuts
    /** The row being changed (its index), or -1 for a new one; null: none. */
    var editing by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = Wu.elev1,
        title = { Text("Raccourcis", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (list.isEmpty()) Text("Aucun raccourci.", color = Wu.text2, fontFamily = Fonts.body)
                list.forEachIndexed { i, s ->
                    ShortcutRow(
                        s.label,
                        onEdit = { editing = i },
                        onUp = { remote.shortcuts(Shortcuts.move(list, i, i - 1)) }.takeIf { i > 0 },
                        onDown = { remote.shortcuts(Shortcuts.move(list, i, i + 1)) }.takeIf { i < list.lastIndex },
                        onRemove = { remote.shortcuts(list.filterIndexed { j, _ -> j != i }) },
                    )
                }
            }
        },
        confirmButton = {
            Row {
                if (list.size < Shortcuts.MAX) TextButton(onClick = { editing = -1 }) { Text("+ Ajouter", color = Wu.teal, fontWeight = FontWeight.Bold) }
                TextButton(onClick = onDone) { Text("Terminé", color = Wu.teal, fontWeight = FontWeight.Bold) }
            }
        },
        dismissButton = { TextButton(onClick = { remote.shortcuts(Shortcuts.DEFAULT) }) { Text("Réinitialiser", color = Wu.text2) } },
    )
    editing?.let { i ->
        val old = list.getOrNull(i)
        ShortcutDialog(
            old ?: Shortcut(GameKeys.named("A")!!.action, ctrl = true),
            onSave = { s ->
                remote.shortcuts(if (old == null) list + s else list.mapIndexed { j, o -> if (j == i) s else o })
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

/** One shortcut in the list: its name (touched to change it), ↑, ↓, ✕. */
@Composable
private fun ShortcutRow(label: String, onEdit: () -> Unit, onUp: (() -> Unit)?, onDown: (() -> Unit)?, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).clickable(role = Role.Button, onClick = onEdit).padding(vertical = 10.dp),
        )
        SmallKey("↑", onUp)
        SmallKey("↓", onDown)
        SmallKey("✕", onRemove)
    }
}

/** A small text key; greyed and inert without [onClick]. */
@Composable
private fun SmallKey(text: String, onClick: (() -> Unit)?) {
    TextButton(onClick = { onClick?.invoke() }, enabled = onClick != null) {
        Text(text, color = if (onClick != null) Wu.teal else Wu.text2.copy(alpha = 0.4f), fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

/**
 * One shortcut: Ctrl, Alt, Maj, Win to hold (for a key) and the key or
 * mouse action itself, from the gamepad's own picker.
 */
@Composable
private fun ShortcutDialog(initial: Shortcut, onSave: (Shortcut) -> Unit, onDismiss: () -> Unit) {
    var s by remember { mutableStateOf(initial) }
    var picking by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev1,
        title = { Text(s.label, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.isKey) {
                    Text("Tenir en même temps", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PickChip("Ctrl", s.ctrl) { s = s.copy(ctrl = !s.ctrl) }
                        PickChip("Alt", s.alt) { s = s.copy(alt = !s.alt) }
                        PickChip("Maj", s.shift) { s = s.copy(shift = !s.shift) }
                        PickChip("Win", s.win) { s = s.copy(win = !s.win) }
                    }
                }
                Text("Touche ou souris", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                PickChip(s.action.label, on = true) { picking = true }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(Shortcuts.sane(listOf(s)).firstOrNull() ?: s) }) { Text("OK", color = Wu.teal, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2) } },
    )
    if (picking) KeyPicker(s.action, wheel = true, onPick = { s = s.copy(action = it); picking = false }, onDismiss = { picking = false })
}
