package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import app.wuos.BuildConfig
import app.wuos.apps.Family
import app.wuos.apps.Installed
import app.wuos.home.DOCK_SIZE
import app.wuos.home.addDrawer
import app.wuos.home.deleteDrawer
import app.wuos.home.drawerOf
import app.wuos.home.editDrawer
import app.wuos.home.moveApp
import app.wuos.home.shiftDrawer
import app.wuos.home.toggleDock
import app.wuos.system.Device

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
    Text(text, color = Wu.text, fontFamily = Fonts.display, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(bottom = 14.dp))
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

/** Long-press on an app: put it in a drawer, in the dock, or see Android's page for it. */
@Composable
fun AppSheet(model: WuModel, pkg: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = model.apps.firstOrNull { it.pkg == pkg }
    if (app == null) { // uninstalled meanwhile
        LaunchedEffect(pkg) { onDismiss() }
        return
    }
    val layout = model.layout
    WuSheet(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 14.dp)) {
            AppIcon(pkg)
            Text(app.label, color = Wu.text, fontFamily = Fonts.display, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(start = 14.dp))
        }
        if (pkg !in Family.packages) {
            MonoLabel("Ranger dans", Modifier.padding(start = 8.dp, bottom = 4.dp))
            val current = drawerOf(layout, pkg)?.id
            layout.drawers.forEach { d ->
                Action(d.name, selected = d.id == current, color = Wu.drawerColor(d.color)) { model.update(moveApp(layout, pkg, d.id)); onDismiss() }
            }
            Action("Tout le reste", selected = current == null, color = Wu.text2) { model.update(moveApp(layout, pkg, null)); onDismiss() }
            Box(Modifier.padding(vertical = 8.dp).fillMaxWidth().size(1.dp).background(Wu.elev3))
        }
        val inDock = pkg in layout.dock
        Action(
            when {
                inDock -> "Retirer du dock"
                layout.dock.size >= DOCK_SIZE -> "Dock plein ($DOCK_SIZE apps) : retires-en une d'abord"
                else -> "Mettre dans le dock"
            },
            enabled = inDock || layout.dock.size < DOCK_SIZE,
        ) { model.update(toggleDock(layout, pkg)); onDismiss() }
        Action("Infos de l'app (Android)") { Installed.details(context, pkg); onDismiss() }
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
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.elev2).border(1.dp, Wu.elev3, RoundedCornerShape(14.dp)).padding(14.dp),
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

/** Tap on the wolf: home screen option, version. */
@Composable
fun SettingsSheet(onDismiss: () -> Unit, onBecomeHome: () -> Unit) {
    val context = LocalContext.current
    val isHome = remember { Device.isHome(context) }
    WuSheet(onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
            WolfMark(Modifier.size(40.dp))
            Column(Modifier.padding(start = 12.dp)) {
                WordMark(24)
                Text("by CybWu · build ${BuildConfig.BUILD_NUMBER}", color = Wu.muted, fontFamily = Fonts.mono, fontSize = 11.sp)
            }
        }
        MonoLabel("Écran d'accueil", Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp))
        if (isHome) {
            Text(
                "WuOS est ton écran d'accueil. Le bouton Accueil du téléphone ramène ici.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(8.dp),
            )
            Action("Revenir à l'accueil d'origine") { Installed.start(context, Device.homeSettings); onDismiss() }
        } else {
            Text(
                "WuOS peut remplacer l'écran d'accueil du téléphone. Android te demande de confirmer, " +
                    "et tu peux revenir à l'accueil d'origine quand tu veux. Rien d'autre n'est changé.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(8.dp),
            )
            Action("Utiliser WuOS comme écran d'accueil", color = Wu.teal) { onBecomeHome(); onDismiss() }
        }
    }
}
