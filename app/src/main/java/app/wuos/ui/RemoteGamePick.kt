package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.remote.GameKeys
import app.wuos.remote.PadAction

/**
 * « Quelle touche ? »: the mouse's buttons (and the wheel, if [wheel]),
 * then the keyboard's keys by group, named as on a French keyboard. The
 * one in use now ([current]) is lit; a touch picks.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeyPicker(current: PadAction, wheel: Boolean, onPick: (PadAction) -> Unit, onDismiss: () -> Unit) {
    val mouse = PadAction.mouseChoices.filter { wheel || it.holdable }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev1,
        title = { Text("Quelle touche ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PickGroup("Souris", mouse.map { it.label to it }, current, onPick)
                GameKeys.groups.forEach { (title, keys) -> PickGroup(title, keys.map { it.label to it.action }, current, onPick) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Annuler", color = Wu.text2) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickGroup(title: String, choices: List<Pair<String, PadAction>>, current: PadAction, onPick: (PadAction) -> Unit) {
    Text(title, color = Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.forEach { (label, action) -> PickChip(label, on = action == current) { onPick(action) } }
    }
}

@Composable
private fun PickChip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label, color = if (on) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        textAlign = TextAlign.Center, maxLines = 1,
        modifier = Modifier.widthIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Wu.teal else Wu.elev2)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
    )
}
