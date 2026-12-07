package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.apps.Family
import app.wuos.apps.Installed
import app.wuos.home.FAVORITES_MAX
import app.wuos.home.addDrawer
import app.wuos.home.deleteDrawer
import app.wuos.home.drawerOf
import app.wuos.home.editDrawer
import app.wuos.home.moveApp
import app.wuos.home.shiftDrawer
import app.wuos.home.toggleDock
import app.wuos.home.DOCK_MAX
import app.wuos.home.toggleFavorite
import app.wuos.home.toggleFree
import app.wuos.home.toggleHidden

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WuSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Wu.elev1,
        contentColor = Wu.text,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding()) {
            content()
        }
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(text, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(bottom = 14.dp))
}

/** A full-width action line. [selected] shows a turquoise dot. */
@Composable
private fun Action(text: String, enabled: Boolean = true, selected: Boolean = false, color: Color = Wu.text, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 8.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = if (enabled) color else Wu.muted, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (selected) Box(Modifier.size(9.dp).clip(CircleShape).background(Wu.teal))
    }
}

/** « Ranger »: an app carried off the home, and which drawer of the Commode it goes back to (its own, chosen already). */
@Composable
fun StoreSheet(model: WuModel, pkg: String, onDismiss: () -> Unit) {
    val app = model.apps.firstOrNull { it.pkg == pkg }
    if (app == null) {
        LaunchedEffect(pkg) { onDismiss() }
        return
    }
    val layout = model.layout
    WuSheet(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
            AppIcon(pkg)
            Text("Ranger ${app.label} dans…", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 19.sp, modifier = Modifier.padding(start = 14.dp))
        }
        if (pkg in model.ourPackages) {
            Text("Elle a quitté l'accueil et retrouve nos apps, à leur place.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp, bottom = 10.dp))
            Action("OK", color = Wu.teal) { onDismiss() }
        } else {
            Text("Elle a quitté l'accueil. Touche son tiroir, ou choisis-en un autre.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp, bottom = 10.dp))
            val current = drawerOf(layout, pkg)?.id
            layout.drawers.forEach { d ->
                Action(d.name, selected = d.id == current, color = Wu.drawerColor(d.color)) { model.update(moveApp(layout, pkg, d.id)); onDismiss() }
            }
            Action("Tout le reste", selected = current == null, color = Wu.text2) { model.update(moveApp(layout, pkg, null)); onDismiss() }
        }
    }
}

/** Long-press on an app: put it in a drawer, in the dock, or see its page (« Applications »). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AppSheet(model: WuModel, pkg: String, onInfo: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = model.apps.firstOrNull { it.pkg == pkg }
    if (app == null) { // uninstalled meanwhile
        LaunchedEffect(pkg) { onDismiss() }
        return
    }
    val layout = model.layout
    WuSheet(onDismiss) {
        val current = drawerOf(layout, pkg)
        val inDock = pkg in layout.dock
        val favorite = pkg in layout.favorites
        val free = pkg in layout.free
        val hidden = pkg in layout.hidden
        val ours = pkg in model.ourPackages
        // Who it is, and where it is at a glance.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 16.dp)) {
            AppIcon(pkg)
            Column(Modifier.padding(start = 14.dp)) {
                Text(app.label, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                val where = listOfNotNull(
                    if (ours) "Nos applis" else current?.name ?: "Tout le reste",
                    "dans le dock".takeIf { inDock }, "favori".takeIf { favorite }, "zone libre".takeIf { free }, "masquée".takeIf { hidden },
                ).joinToString(" · ")
                Text(where, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        var customizing by remember(pkg) { mutableStateOf(false) }
        var brightness by remember(pkg) { mutableStateOf(false) }
        if (customizing) {
            AppBubbleEditor(model, pkg)
            Action("Terminé", color = Wu.teal) { customizing = false }
        } else if (brightness) {
            AppBrightnessEditor(pkg)
            Action("Terminé", color = Wu.teal) { brightness = false }
        } else {
            // 1. On the home: four switches, lit when on (the sheet stays, the change is seen).
            Group("Sur l'accueil")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val dockFull = !inDock && layout.dock.size >= DOCK_MAX
                val favFull = !favorite && layout.favorites.size >= FAVORITES_MAX
                PlaceTile(WuIcons.home, "Dock", inDock, if (dockFull) "plein" else null, Modifier.weight(1f)) { model.update(toggleDock(model.layout, pkg, DOCK_MAX)) }
                PlaceTile(WuIcons.heart, "Favoris", favorite, if (favFull) "plein" else null, Modifier.weight(1f)) { model.update(toggleFavorite(model.layout, pkg)) }
                PlaceTile(WuIcons.sparkle, "Zone libre", free, null, Modifier.weight(1f)) { model.update(toggleFree(model.layout, pkg)) }
                PlaceTile(WuIcons.hidden, "Masquer", hidden, null, Modifier.weight(1f)) { model.update(toggleHidden(model.layout, pkg)); if (!hidden) onDismiss() }
            }
            if (hidden) Text("Masquée : elle reste trouvable par la recherche.", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
            // 2. Its category: one pill each, in its colour; the one it is in, filled.
            if (!ours) {
                Group("Ranger dans")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    layout.drawers.forEach { d ->
                        DrawerPill(d.name, Wu.drawerColor(d.color), d.id == current?.id) { model.update(moveApp(model.layout, pkg, d.id)) }
                    }
                    DrawerPill("Tout le reste", Wu.text2, current == null) { model.update(moveApp(model.layout, pkg, null)) }
                }
            }
            // 3. The app itself.
            Group("Cette appli")
            if (pkg in model.updates) {
                val progress = model.installing[pkg]
                Action(
                    when {
                        progress == null -> "Mettre à jour"
                        progress >= 100 -> "Installation…"
                        else -> "Téléchargement… ${progress.coerceAtLeast(0)} %"
                    },
                    enabled = progress == null || progress >= 100,
                    color = Wu.teal,
                ) { model.install(context, pkg); onDismiss() }
            }
            Action("Personnaliser (bulle, icône)") { customizing = true }
            if (pkg !in Family.ownScreens && pkg != context.packageName) Action("Luminosité pour cette appli") { brightness = true }
            // Its page in WuOS (size, use, permissions…); Android's own is one touch further.
            Action("Infos de l'app") { onInfo(); onDismiss() }
            if (pkg !in Family.ownScreens && pkg != context.packageName) {
                Box(Modifier.padding(vertical = 8.dp).fillMaxWidth().size(1.dp).background(Wu.elev3))
                Action("Désinstaller", color = Wu.danger) { Installed.uninstall(context, pkg); onDismiss() }
            }
        }
    }
}

/** A group's title in a sheet: small capitals, with room above. */
@Composable
private fun Group(text: String) = MonoLabel(text, Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp))

/** One place on the home (dock, favourites…): lit when the app is there; [full] says why it can't go. */
@Composable
private fun PlaceTile(icon: WuIcon, label: String, on: Boolean, full: String?, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.clip(shape)
            .background(if (on) Wu.teal.copy(alpha = 0.16f) else Wu.surface)
            .border(1.dp, if (on) Wu.teal else Wu.line, shape)
            .clickable(enabled = full == null, role = Role.Switch, onClickLabel = label) { onClick() }
            .semantics { selected = on }
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WuIconImage(icon, 22.dp, line = if (on) Wu.teal else if (full != null) Wu.muted else Wu.text2, fill = if (on) Wu.teal.copy(alpha = 0.25f) else Color.Transparent)
        Text(label, color = if (on) Wu.teal else if (full != null) Wu.muted else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
        Text(if (on) "✓" else full ?: " ", color = if (on) Wu.teal else Wu.muted, fontFamily = Fonts.body, fontSize = 11.sp, maxLines = 1)
    }
}

/** A category to put the app in: its colour's dot and name; the one it is in, filled and ticked. */
@Composable
private fun DrawerPill(name: String, color: Color, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.clip(shape)
            .background(if (on) color.copy(alpha = 0.18f) else Wu.surface)
            .border(if (on) 1.5.dp else 1.dp, if (on) color else Wu.line, shape)
            .clickable(role = Role.RadioButton, onClickLabel = name) { onClick() }
            .semantics { selected = on }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(name, color = if (on) color else Wu.text, fontFamily = Fonts.body, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, fontSize = 14.sp, modifier = Modifier.padding(start = 7.dp))
        if (on) Text(" ✓", color = color, fontFamily = Fonts.body, fontSize = 13.sp)
    }
}

/** New drawer ([id] null) or long-press on a drawer: name, colour, order, remove. */
@Composable
fun DrawerSheet(model: WuModel, id: String?, onDismiss: () -> Unit) {
    val layout = model.layout
    val drawer = id?.let { i -> layout.drawers.firstOrNull { it.id == i } }
    if (id != null && drawer == null) { // removed meanwhile
        LaunchedEffect(id) { onDismiss() }
        return
    }
    var name by remember { mutableStateOf(drawer?.name ?: "") }
    var color by remember { mutableIntStateOf(drawer?.color ?: (layout.drawers.size % Wu.drawerColors.size)) }
    var confirmDelete by remember { mutableStateOf(false) }

    WuSheet(onDismiss) {
        SheetTitle(if (drawer == null) "Nouveau tiroir" else "Modifier le tiroir")
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.elev2).border(1.dp, Wu.line, RoundedCornerShape(14.dp)).padding(14.dp),
        ) {
            if (name.isEmpty()) Text("Nom du tiroir", color = Wu.muted, fontFamily = Fonts.body, fontSize = 15.sp)
            BasicTextField(
                value = name,
                onValueChange = { name = it.take(30) },
                singleLine = true,
                textStyle = TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp),
                cursorBrush = SolidColor(Wu.teal),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(Modifier.padding(vertical = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Wu.drawerColors.forEachIndexed { i, c ->
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(c)
                        .border(3.dp, if (i == color) Wu.text else Color.Transparent, CircleShape)
                        .clickable(role = Role.RadioButton) { color = i }
                        .semantics { selected = i == color; contentDescription = "Couleur ${i + 1}" },
                )
            }
        }
        Action(if (drawer == null) "Créer" else "Enregistrer", enabled = name.isNotBlank(), color = Wu.teal) {
            model.update(if (drawer == null) addDrawer(layout, name, color) else editDrawer(layout, drawer.id, name, color))
            onDismiss()
        }
        if (drawer != null) {
            Action("Monter d'un cran") { model.update(shiftDrawer(model.layout, drawer.id, -1)) }
            Action("Descendre d'un cran") { model.update(shiftDrawer(model.layout, drawer.id, 1)) }
            if (!confirmDelete) {
                Action("Supprimer le tiroir", color = Wu.danger) { confirmDelete = true }
            } else {
                Text(
                    "Ses apps retournent dans « Tout le reste ». Rien n'est désinstallé.",
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(8.dp),
                )
                Action("Oui, supprimer « ${drawer.name} »", color = Wu.danger) { model.update(deleteDrawer(model.layout, drawer.id)); onDismiss() }
            }
        }
    }
}
