package app.wuos.ui

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.apps.Installed
import app.wuos.home.AppInfo
import app.wuos.panel.ShieldListJob
import app.wuos.panel.ShieldPrefs
import app.wuos.panel.ShieldState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The Bouclier's settings under its chip: on/off (Android's consent the
 * first time), what it blocked, its list, the « DNS privé » warning and the
 * apps left outside or cut from Internet.
 */
@Composable
internal fun ShieldControls() {
    val context = LocalContext.current
    val p = ShieldState.prefs(context)
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK && ShieldState.consent(context) == null) ShieldState.turnOn(context)
        else ShieldState.message = "Sans ton accord, Android ne laisse pas le bouclier filtrer. Rien n'a changé."
    }
    // The counts are read once a second, only while this shows: nothing ticks when the panel is closed.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    // Checked again on coming back from Android's settings.
    var privateDns by remember { mutableStateOf(ShieldState.privateDnsOn(context)) }
    LifecycleResumeEffect(Unit) { privateDns = ShieldState.privateDnsOn(context); onPauseOrDispose { } }
    var allRecent by rememberSaveable { mutableStateOf(false) }
    var apps by rememberSaveable { mutableStateOf(false) }
    var cut by rememberSaveable { mutableStateOf(false) }

    val on = ShieldState.running
    ToolChip(if (on) "Éteindre" else "Allumer", lit = on) {
        ShieldState.message = null
        if (on) return@ToolChip ShieldState.turnOff(context)
        val ask = ShieldState.consent(context)
        if (ask == null) ShieldState.turnOn(context)
        else runCatching { consent.launch(ask) }.onFailure { ShieldState.message = "Android n'a pas pu ouvrir sa demande d'accord pour le bouclier." }
    }
    Small("Bloque les pubs et les pisteurs dans toutes les applis, par le DNS. Le reste du trafic ne passe jamais par WuOS.")
    if (privateDns) Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Wu.danger.copy(alpha = 0.12f)).border(1.dp, Wu.danger, RoundedCornerShape(10.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "Le « DNS privé » d'Android est actif : les applis passent alors à côté du bouclier. Pour qu'il agisse, choisis Désactivé ou Automatique dans Paramètres › Réseau et Internet › DNS privé.",
            color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp,
        )
        ToolChip("Ouvrir les réglages", lit = true) {
            if (!Installed.start(context, Intent(Settings.ACTION_WIRELESS_SETTINGS))) Installed.start(context, Intent(Settings.ACTION_SETTINGS))
        }
    }
    val (today, total, names) = remember(tick, on) { Triple(ShieldState.blockedToday(), ShieldState.blockedTotal(), ShieldState.list?.size) }
    Small("Bloqués aujourd'hui : $today · depuis l'activation : $total")
    Small(
        if (p.listUpdatedAt == 0L) "Liste OISD : pas encore téléchargée"
        else "Liste OISD du ${day.format(Instant.ofEpochMilli(p.listUpdatedAt).atZone(ZoneId.systemDefault()))}" + (names?.let { " · $it noms" } ?: ""),
    )
    ToolChip(if (ShieldState.updating) "Mise à jour…" else "Mettre à jour la liste") { ShieldListJob.updateNow(context) }
    val recent = remember(tick, on) { ShieldState.recent() }
    if (recent.isNotEmpty()) {
        Small("Derniers bloqués")
        val shown = if (allRecent) recent else recent.take(5)
        shown.forEach { Text(it, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (recent.size > shown.size) ToolChip("Tout voir (${recent.size})") { allRecent = true }
    }
    ToolChip("Applis hors du bouclier (${p.excluded.size})", open = apps) { apps = !apps }
    if (apps) Exceptions(p)
    ToolChip("Internet coupé (${p.cut.size})", open = cut) { cut = !cut }
    if (cut) {
        Small("Coupe Internet à une app. Une app qui connaît déjà l'adresse de son serveur peut passer (rare). Le Bouclier doit être allumé.")
        Small("Couper une appli la remet dans le bouclier ; la mettre hors du bouclier lui rend Internet.")
        // Kept while off, never started behind the person's back: said plainly instead.
        if (!on && p.cut.isNotEmpty()) Small("Le Bouclier est éteint : ces applis ont encore Internet. Allume-le pour les couper.")
        if (Build.VERSION.SDK_INT < 29) Small("Il faut Android 10 ou plus récent : ici, aucune appli n'est coupée.")
        Cut(p)
    }
}

private val day = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** The installed apps, each one left outside the Bouclier or not (the tunnel is rebuilt at once). */
@Composable
private fun Exceptions(p: ShieldPrefs) {
    val context = LocalContext.current
    Small("Une appli hors du bouclier voit ses pubs, mais ne dépend plus de lui. WuOS l'est toujours.")
    AppPicker { a ->
        val out = a.pkg in p.excluded
        // A cut app put outside gets Internet back: its state says so before the tap.
        val state = if (out) "Hors bouclier" else if (a.pkg in p.cut) "Coupée" else "Protégée"
        PickRow(a, state, if (out) Wu.teal else Wu.text2) { ShieldState.setExcluded(context, a.pkg, !out) }
    }
}

/** The installed apps (WuOS left out: it never cuts itself), each one cut or not (used at once). */
@Composable
private fun Cut(p: ShieldPrefs) {
    val context = LocalContext.current
    AppPicker(skip = context.packageName) { a ->
        val cut = a.pkg in p.cut
        val label = when {
            cut -> "Coupée"
            a.pkg in p.excluded -> "Hors bouclier"
            else -> "Connectée"
        }
        PickRow(a, label, if (cut) Wu.danger else Wu.text2) { ShieldState.setCut(context, a.pkg, !cut) }
    }
}

/** The installed apps with a search box, each drawn by [row]. */
@Composable
private fun AppPicker(skip: String? = null, row: @Composable (AppInfo) -> Unit) {
    val context = LocalContext.current
    var all by remember { mutableStateOf<List<AppInfo>?>(null) }
    LaunchedEffect(Unit) { all = withContext(Dispatchers.IO) { runCatching { Installed.load(context) }.getOrDefault(emptyList()).sortedBy { it.label.lowercase() } } }
    var query by rememberSaveable { mutableStateOf("") }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Wu.elev1).border(1.dp, Wu.line, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 9.dp)) {
        if (query.isEmpty()) Text("Chercher une appli", color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp, maxLines = 1)
        BasicTextField(
            query, { query = it }, singleLine = true, cursorBrush = SolidColor(Wu.teal),
            textStyle = TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp), modifier = Modifier.fillMaxWidth(),
        )
    }
    val list = all
    if (list == null) return Small("Chargement…")
    val q = query.trim().lowercase()
    val shown = list.filter { it.pkg != skip && (q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.contains(q)) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
        items(shown, key = { it.pkg }) { a -> row(a) }
    }
}

@Composable
private fun PickRow(a: AppInfo, state: String, color: Color, toggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Switch, onClick = toggle).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(a.pkg, 28.dp, badge = false)
        Text(a.label, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
        Text(state, color = color, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
    }
}
