package app.wuos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.wuos.remote.GameKeys
import app.wuos.remote.PadButton
import app.wuos.remote.PadGeometry
import app.wuos.remote.PadMode
import app.wuos.remote.PadSetup
import app.wuos.remote.PadStore
import app.wuos.remote.Remote
import app.wuos.remote.StickKeys

/**
 * « Personnaliser la manette » (« Modifier la disposition »): the buttons
 * where they are, to drag elsewhere; a touch chooses one, and its panel
 * sets its name, what it does (a key, a mouse button, the wheel), how
 * (appui, maintenu, bascule) and its size (or pinch anywhere). « + Bouton »
 * adds one, « Joystick » sets its keys, « Réinitialiser » puts all back.
 * Nothing goes to the PC meanwhile; all is kept on « Terminé » (or Back).
 */
@Composable
fun PadEditor(remote: Remote, onDone: () -> Unit) {
    var draft by remember { mutableStateOf(remote.pad) }
    var chosen by remember { mutableStateOf<String?>(null) }
    var stick by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    fun done() { remote.pad(PadStore.sane(draft)); onDone() }
    fun change(b: PadButton) { draft = draft.copy(buttons = draft.buttons.map { if (it.id == b.id) b else it }) }
    BackHandler {
        when {
            chosen != null -> chosen = null
            stick -> stick = false
            else -> done()
        }
    }
    val selected = draft.buttons.firstOrNull { it.id == chosen }
    val current by rememberUpdatedState(selected)

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            // On the empty screen: a touch lets go of the chosen button, a pinch resizes it.
            .pointerInput(Unit) { detectTapGestures { chosen = null; stick = false } }
            .pointerInput(Unit) { pinch({ current }, ::change) },
    ) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        StickZone()
        draft.buttons.forEach { b ->
            key(b.id) {
                MovableButton(b, w, h, selected = b.id == chosen, onChoose = { chosen = b.id; stick = false }, onChange = ::change)
            }
        }
        EditBar(
            canAdd = draft.buttons.size < PadSetup.MAX_BUTTONS,
            onAdd = {
                val b = PadButton(PadStore.newId(draft.buttons.map { it.id }), "F", GameKeys.named("F")!!.action, PadMode.HOLD.id, 0.6f, 0.5f, 60f)
                draft = draft.copy(buttons = draft.buttons + b)
                chosen = b.id; stick = false
            },
            onStick = { stick = !stick; chosen = null },
            onReset = { resetting = true },
            onDone = ::done,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
        )
        val side = Modifier.align(Alignment.CenterStart).padding(start = 8.dp, top = 60.dp, bottom = 8.dp)
        selected?.let { b ->
            ButtonPanel(
                b, onChange = ::change,
                onDelete = { draft = draft.copy(buttons = draft.buttons - b); chosen = null },
                onClose = { chosen = null }, modifier = side,
            )
        }
        if (stick) StickPanel(draft.stick, onChange = { draft = draft.copy(stick = it) }, onClose = { stick = false }, modifier = side)
    }
    if (resetting) AlertDialog(
        onDismissRequest = { resetting = false },
        containerColor = Wu.elev1,
        title = { Text("Réinitialiser la manette ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = { Text("Les boutons et les touches du joystick reviennent comme au début.", color = Wu.text2, fontFamily = Fonts.body) },
        confirmButton = {
            TextButton(onClick = {
                draft = draft.copy(buttons = PadSetup.DEFAULT_BUTTONS, stick = StickKeys())
                chosen = null; stick = false; resetting = false
            }) { Text("Réinitialiser", color = Wu.danger, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = { resetting = false }) { Text("Annuler", color = Wu.text2) } },
    )
}

/**
 * Two fingers pinching anywhere resize the chosen button ([chosen] read
 * as the gesture starts, its size then followed here: the screen may not
 * have caught up between two moves).
 */
private suspend fun PointerInputScope.pinch(chosen: () -> PadButton?, onChange: (PadButton) -> Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        val b = chosen()
        var size = b?.size ?: 0f
        while (true) {
            val e = awaitPointerEvent()
            if (e.changes.none { it.pressed }) break
            if (b == null || e.changes.count { it.pressed } < 2) continue
            val zoom = e.calculateZoom()
            if (zoom != 1f) {
                size = (size * zoom).coerceIn(PadSetup.MIN_SIZE, PadSetup.MAX_SIZE)
                onChange(b.copy(size = size))
                e.changes.forEach { it.consume() }
            }
        }
    }
}

/** Where the joystick lives (the left 40 %): shown, so buttons are not put there by mistake. */
@Composable
private fun StickZone() {
    Box(Modifier.fillMaxHeight().fillMaxWidth(0.4f).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
        PanelText("Joystick", Modifier.padding(8.dp))
    }
}

/** A button that a finger drags elsewhere; a touch chooses it. */
@Composable
private fun MovableButton(b: PadButton, w: Float, h: Float, selected: Boolean, onChoose: () -> Unit, onChange: (PadButton) -> Unit) {
    val now by rememberUpdatedState(b)
    val change by rememberUpdatedState(onChange)
    val choose by rememberUpdatedState(onChoose)
    PadDisc(
        b.label, b.size, lit = selected,
        modifier = Modifier.padPlace(b, w, h)
            .pointerInput(Unit) { detectTapGestures { choose() } }
            .pointerInput(w, h) {
                // From where it showed when the finger landed (kept whole on the screen), by all the finger's way since.
                var r = 0f
                var from = Offset.Zero
                var way = Offset.Zero
                detectDragGestures(onDragStart = {
                    choose()
                    r = now.size.dp.toPx() / 2
                    from = Offset(PadGeometry.inside(PadGeometry.toPx(now.x, w), r, w), PadGeometry.inside(PadGeometry.toPx(now.y, h), r, h))
                    way = Offset.Zero
                }) { c, drag ->
                    c.consume()
                    way += drag
                    val x = PadGeometry.inside(from.x + way.x, r, w)
                    val y = PadGeometry.inside(from.y + way.y, r, h)
                    change(now.copy(x = PadGeometry.toShare(x, w), y = PadGeometry.toShare(y, h)))
                }
            },
        ring = if (selected) Wu.teal else Color.White.copy(alpha = 0.6f),
    )
}

@Composable
private fun EditBar(canAdd: Boolean, onAdd: () -> Unit, onStick: () -> Unit, onReset: () -> Unit, onDone: () -> Unit, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (canAdd) PanelAction("+ Bouton", strong = false, onClick = onAdd)
        PanelAction("Joystick", strong = false, onClick = onStick)
        PanelAction("Réinitialiser", strong = false, onClick = onReset)
        PanelAction("Terminé", onClick = onDone)
    }
}

/** The dark panel on the left that the button's or the joystick's settings sit in. */
@Composable
private fun SidePanel(modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.width(300.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.85f))
            .pointerInput(Unit) { detectTapGestures { } }
            .verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** The chosen button: its name, what it does, how, its size; or away with it. */
@Composable
private fun ButtonPanel(b: PadButton, onChange: (PadButton) -> Unit, onDelete: () -> Unit, onClose: () -> Unit, modifier: Modifier) {
    var picking by remember { mutableStateOf(false) }
    SidePanel(modifier) {
        OutlinedTextField(
            b.label, { onChange(b.copy(label = it.take(PadStore.LABEL_MAX))) }, singleLine = true, label = { Text("Nom") },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Wu.teal,
                focusedBorderColor = Wu.teal, unfocusedBorderColor = Color.White.copy(alpha = 0.4f),
                focusedLabelColor = Wu.teal, unfocusedLabelColor = Color.White.copy(alpha = 0.7f),
            ),
        )
        ChoiceRow("Fait", b.action.label) { picking = true }
        if (b.action.holdable) {
            PanelText("Mode")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PadMode.entries.forEach { m ->
                    PanelAction(m.label, strong = b.padMode == m) { onChange(b.copy(mode = m.id)) }
                }
            }
            PanelText(
                when (b.padMode) {
                    PadMode.TAP -> "Un appui bref, même si le doigt reste."
                    PadMode.HOLD -> "Tenu tant que le doigt reste dessus."
                    PadMode.TOGGLE -> "Un appui tient, l'appui suivant lâche."
                },
                Modifier.padding(bottom = 4.dp),
            )
        } else PanelText("La molette tourne d'un cran à chaque appui.")
        PanelText("Taille")
        Slider(
            b.size, { onChange(b.copy(size = it)) }, valueRange = PadSetup.MIN_SIZE..PadSetup.MAX_SIZE,
            colors = SliderDefaults.colors(thumbColor = Wu.teal, activeTrackColor = Wu.teal),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelAction("Supprimer", color = Wu.danger, onClick = onDelete)
            PanelAction("Fermer", strong = false, onClick = onClose)
        }
    }
    if (picking) KeyPicker(b.action, wheel = true, onPick = { a ->
        // A name left as the old key's follows the new one.
        val label = if (b.label == b.action.label.take(PadStore.LABEL_MAX)) a.label.take(PadStore.LABEL_MAX) else b.label
        onChange(b.copy(action = a, label = label)); picking = false
    }, onDismiss = { picking = false })
}

/** The joystick's keys: the four ways, and sprint at its edge. */
@Composable
private fun StickPanel(keys: StickKeys, onChange: (StickKeys) -> Unit, onClose: () -> Unit, modifier: Modifier) {
    var picking by remember { mutableStateOf<String?>(null) }
    val ways = listOf(
        "Avancer" to keys.up, "Gauche" to keys.left, "Reculer" to keys.down, "Droite" to keys.right, "Courir" to keys.sprint,
    )
    SidePanel(modifier) {
        PanelText("Touches du joystick")
        ways.forEach { (name, a) -> ChoiceRow(name, a.label) { picking = name } }
        PanelSwitch("Courir au bord du joystick", keys.sprintOn) { onChange(keys.copy(sprintOn = it)) }
        PanelAction("Fermer", strong = false, onClick = onClose)
    }
    picking?.let { name ->
        val now = ways.first { it.first == name }.second
        KeyPicker(now, wheel = false, onPick = { a ->
            onChange(
                when (name) {
                    "Avancer" -> keys.copy(up = a)
                    "Gauche" -> keys.copy(left = a)
                    "Reculer" -> keys.copy(down = a)
                    "Droite" -> keys.copy(right = a)
                    else -> keys.copy(sprint = a)
                },
            )
            picking = null
        }, onDismiss = { picking = null })
    }
}

/** « [name] : [value] », touched to change the value. */
@Composable
private fun ChoiceRow(name: String, value: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PanelText(name, Modifier.weight(1f))
        PanelAction(value, strong = false, onClick = onClick)
    }
}
