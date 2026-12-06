package app.wuos.ui

import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.content.Intent
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.passwords.Fresh
import app.wuos.passwords.Plain

/** Where the import stands: which manager it comes from, then what to bring. */
internal sealed interface ImportStep {
    data object Sources : ImportStep
    /** The logins read from [file] (in memory only), each against the vault. */
    class Choose(val items: List<Pair<Plain, Fresh>>, val file: Uri?) : ImportStep
}

/**
 * Google's password manager itself, where this phone lets it be opened directly (its screen in Google
 * Play services: not a public door, so it may be closed on some phones); else « Services Google »
 * (Google's own settings screen, where the manager is); else Android's settings, where « Google » is a
 * line. False when nothing opened.
 */
internal fun openGoogle(context: Context): Boolean {
    fun start(intent: Intent) = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    val manager = Intent().setClassName("com.google.android.gms", "com.google.android.gms.credential.manager.PasswordManagerActivity")
    return start(manager) ||
        start(Intent("com.google.android.gms.settings.GOOGLE_SETTINGS").setPackage("com.google.android.gms")) ||
        start(Intent(Settings.ACTION_SETTINGS))
}

/** The way to Google's « Exporter », in the words the phone shows (big: read by anyone, not only the techies). */
private val googleSteps = listOf(
    "Touchez « Ouvrir Google » ci-dessous.",
    "En haut, touchez « Tous les services ».",
    "Touchez « Saisie automatique avec Google », puis « Gestionnaire de mots de passe Google ».",
    "Touchez ⚙ en haut, puis « Exporter les mots de passe » et « Exporter ».",
    "Le téléphone demande où l'envoyer : choisissez « WuOS ». C'est fini, WuOS s'ouvre tout seul.",
)

/**
 * Bringing the passwords in: Google's way only (Chrome's, passwords.google.com's… all lead to the same
 * manager), in five big steps; any other manager's file in one line below. Nyx's come by themselves.
 */
@Composable
internal fun ImportSources(onPick: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Text("Vos mots de passe Google", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, modifier = Modifier.semantics { heading() })
        }
        googleSteps.forEachIndexed { i, step ->
            item(key = "step$i") {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Wu.teal), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    }
                    Text(step, color = Wu.text, fontFamily = Fonts.body, fontSize = 18.sp, lineHeight = 25.sp, modifier = Modifier.weight(1f).padding(top = 4.dp))
                }
            }
        }
        item {
            ImportButton("Ouvrir Google") {
                if (!openGoogle(context)) android.widget.Toast.makeText(context, "Ouvrez les Paramètres du téléphone, puis « Google »", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        item {
            Text("Les mots de passe de Nyx arrivent tout seuls dans WuOS.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 16.sp, lineHeight = 22.sp)
        }
        item {
            TextButton(onClick = onPick, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Un autre gestionnaire (Firefox, Bitwarden…) ? Choisir son fichier", color = Wu.teal, fontFamily = Fonts.body, fontSize = 16.sp)
            }
        }
        item {
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Fermer", color = Wu.text2, fontFamily = Fonts.body, fontSize = 16.sp) }
        }
    }
}

/** In the list, always in sight: big while the vault is nearly empty, one line after. */
@Composable
internal fun ImportCard(big: Boolean, onImport: () -> Unit) {
    if (!big) {
        TextButton(onClick = onImport, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Importer mes mots de passe Google", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
        return
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Wu.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Vos mots de passe Google, en 2 minutes", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.semantics { heading() })
        Text("WuOS vous guide pas à pas. Ceux de Nyx arrivent tout seuls.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 16.sp)
        ImportButton("Importer mes mots de passe", onClick = onImport)
    }
}

/**
 * What the file holds, to tick: new ones ticked, those with another password
 * than WuOS's not (WuOS's may be the newer), those already here only counted.
 */
@Composable
internal fun ImportChoose(items: List<Pair<Plain, Fresh>>, onCancel: () -> Unit, onImport: (List<Plain>) -> Unit) {
    val offered = remember(items) { items.filter { it.second != Fresh.SAME } }
    val ticked = remember(items) { offered.map { it.second == Fresh.NEW }.toMutableStateList() }
    val already = items.size - offered.size
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    val shown = offered.indices.filter { i -> q.isEmpty() || offered[i].first.let { p -> listOf(p.title, p.site, p.app, p.username).any { q in it.lowercase() } } }
    val count = ticked.count { it }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("Que voulez-vous importer ?", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.semantics { heading() })
            }
            item {
                val news = offered.count { it.second == Fresh.NEW }
                val other = offered.size - news
                Text(
                    listOfNotNull(
                        "$news nouveau${if (news > 1) "x" else ""}",
                        if (other > 0) "$other avec un autre mot de passe que celui de WuOS" else null,
                        if (already > 0) "$already déjà dans WuOS (ignoré${if (already > 1) "s" else ""})" else null,
                    ).joinToString(" · "),
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp,
                )
            }
            if (offered.size > 8) item { SearchField(query, { query = it }, "Rechercher dans le fichier…") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { shown.forEach { ticked[it] = true } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tout cocher", color = Wu.teal, fontFamily = Fonts.body) }
                    TextButton(onClick = { shown.forEach { ticked[it] = false } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tout décocher", color = Wu.teal, fontFamily = Fonts.body) }
                }
            }
            items(shown, key = { it }) { i ->
                val (p, fresh) = offered[i]
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).background(Wu.surface)
                        .toggleable(value = ticked[i], role = Role.Checkbox, onValueChange = { ticked[i] = it })
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(checked = ticked[i], onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = Wu.teal, checkmarkColor = Wu.onTeal, uncheckedColor = Wu.text2))
                    Column(Modifier.weight(1f)) {
                        Text(p.title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(p.username.ifEmpty { p.site.ifEmpty { p.app } }, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (fresh == Fresh.CHANGED) Text("Autre mot de passe que celui de WuOS : cochez pour le remplacer", color = Wu.cyan, fontFamily = Fonts.body, fontSize = 12.sp)
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(Wu.bg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ImportButton(if (count == 0) "Rien de coché" else "Importer $count mot${if (count > 1) "s" else ""} de passe", enabled = count > 0) {
                onImport(offered.indices.filter { ticked[it] }.map { offered[it].first })
            }
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) }
        }
    }
}

/** Filling in Chrome and in Nyx: what each needs, besides WuOS chosen in Android. */
internal const val BROWSERS_HELP =
    "Applis : rien à faire, WuOS propose vos mots de passe dès qu'il est choisi à la place de Google.\n\n" +
        "Chrome : ⋮ › Paramètres › Services de saisie automatique › « Saisie automatique avec un autre service », puis redémarrez Chrome. (Le nom exact peut varier selon la version.)\n\n" +
        "Nyx : rien à faire depuis sa version 0.19.2 ; il laisse WuOS remplir ses pages dès que WuOS est choisi à la place de Google."

@Composable
private fun ImportButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(if (enabled) Wu.teal else Wu.elev3)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 17.sp) }
}
