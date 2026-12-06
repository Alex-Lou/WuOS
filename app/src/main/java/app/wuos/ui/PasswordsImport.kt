package app.wuos.ui

import android.net.Uri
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

private class Source(val name: String, val steps: String, val link: String? = null)

/**
 * Android lets no app read another app's passwords (Google's, Chrome's…): each
 * one exports them to a file, WuOS reads that file. So: how, for each.
 */
private val sources = listOf(
    Source("Google (Android, Chrome)", "Sur passwords.google.com : ⚙ Paramètres › Exporter les mots de passe. Le fichier arrive dans Téléchargements.", "https://passwords.google.com/options"),
    Source("Chrome sur un ordinateur", "⋮ › Mots de passe et saisie automatique › Gestionnaire de mots de passe Google › Paramètres › Exporter. Puis mettez le fichier sur le téléphone."),
    Source("Firefox", "Menu › Mots de passe › ⋯ › Exporter les mots de passe."),
    Source("Bitwarden, Proton Pass, KeePass, LastPass…", "Dans leurs réglages : Exporter, au format CSV."),
    Source("Nyx", "Bientôt : Nyx donnera ses mots de passe directement à WuOS, sans fichier."),
)

@Composable
internal fun ImportSources(onPick: () -> Unit, onOpen: (String) -> Unit, onCancel: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Importer vos mots de passe", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.semantics { heading() })
        }
        item {
            Text(
                "Android ne laisse aucune appli lire les mots de passe d'une autre. Chacune sait les exporter dans un fichier : WuOS le lit, vous choisissez ce qui entre, puis le fichier est supprimé.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp,
            )
        }
        items(sources, key = { it.name }) { s ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(s.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(s.steps, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                if (s.link != null) TextButton(onClick = { onOpen(s.link) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Ouvrir passwords.google.com", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item {
            Text("Le fichier est lu sur ce téléphone seulement, jamais envoyé.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
        }
        item { ImportButton("Choisir le fichier exporté", onClick = onPick) }
        item {
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) }
        }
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
        "Nyx : une mise à jour de Nyx est nécessaire pour que WuOS remplisse ses pages. Elle est prévue."

@Composable
private fun ImportButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(if (enabled) Wu.teal else Wu.elev3)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}
