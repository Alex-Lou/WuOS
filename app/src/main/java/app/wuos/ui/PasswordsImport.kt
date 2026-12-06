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

/** What a guide's button opens. */
private enum class Opens { PASSWORD_SETTINGS, NYX_SEND, NYX_GOOGLE, NYX, CHROME, WEB }

private class Source(val name: String, val steps: List<String>, val button: String? = null, val opens: Opens? = null, val best: Boolean = false)

/**
 * Android lets no app read another app's passwords (Google's, Chrome's…): each one exports them, and
 * on the phone their « Exporter » hands the file to « Partager », where WuOS is: the list to tick then
 * opens here by itself. So, for each, the shortest way to « Exporter ».
 */
private val sources = listOf(
    Source(
        "Google, sur ce téléphone", best = true,
        steps = listOf(
            "Touchez « Ouvrir » : « Services Google » s'ouvre (sinon : Paramètres du téléphone › Google).",
            "En haut, touchez « Tous les services ».",
            "Descendez jusqu'à « Saisie automatique et mots de passe », puis touchez « Saisie automatique avec Google ».",
            "Touchez « Gestionnaire de mots de passe Google ».",
            "Touchez ⚙ (Paramètres, en haut), puis « Exporter les mots de passe » › « Exporter ». Le téléphone demande votre empreinte ou votre code.",
            "Dans la liste « Partager », choisissez « WuOS · Mots de passe » : la liste à cocher s'ouvre ici.",
        ),
        button = "Ouvrir Services Google", opens = Opens.PASSWORD_SETTINGS,
    ),
    Source(
        "Les mots de passe gardés par Nyx",
        steps = listOf("Un toucher : Nyx vous demande, chez lui, s'il peut les envoyer à WuOS. Ceux que WuOS a déjà ne bougent pas."),
        button = "Récupérer depuis Nyx", opens = Opens.NYX_SEND,
    ),
    Source(
        "Google, dans Nyx",
        steps = listOf(
            "Touchez « Ouvrir dans Nyx » : la page des mots de passe de Google s'ouvre dans Nyx (connectez-vous à Google si elle le demande).",
            "⚙ Paramètres › « Exporter les mots de passe » › « Exporter ».",
            "Nyx propose « Partager » : choisissez « WuOS · Mots de passe ».",
        ),
        button = "Ouvrir dans Nyx", opens = Opens.NYX_GOOGLE,
    ),
    Source(
        "Chrome, sur ce téléphone",
        steps = listOf(
            "Chrome › ⋮ › Paramètres › Gestionnaire de mots de passe Google › ⚙ Paramètres.",
            "« Exporter les mots de passe », puis « Exporter ».",
            "Dans « Partager », choisissez « WuOS · Mots de passe ».",
        ),
        button = "Ouvrir Chrome", opens = Opens.CHROME,
    ),
    Source(
        "passwords.google.com dans Chrome",
        steps = listOf(
            "⚙ Paramètres › Exporter. Le fichier arrive dans Téléchargements : touchez ensuite « Choisir le fichier exporté ».",
        ),
        button = "Ouvrir dans Chrome", opens = Opens.WEB,
    ),
    Source("Firefox", listOf("Menu › Mots de passe › ⋯ › Exporter les mots de passe, puis « Choisir le fichier exporté ».")),
    Source("Bitwarden, Proton Pass, KeePass, LastPass…", listOf("Dans leurs réglages : Exporter au format CSV, puis « Choisir le fichier exporté »."))
    ,
)

/** Opens the place a guide points to; false when the phone has none (the steps still say how). */
private fun open(context: Context, opens: Opens): Boolean {
    fun start(intent: Intent?) = intent != null && runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    val google = Uri.parse("https://passwords.google.com/options")
    return when (opens) {
        // « Services Google » (Google's own settings screen), where its password manager is; else Android's
        // settings, where « Google » is a line.
        Opens.PASSWORD_SETTINGS -> start(Intent("com.google.android.gms.settings.GOOGLE_SETTINGS").setPackage("com.google.android.gms")) ||
            start(Intent(Settings.ACTION_SETTINGS))
        // Nyx, our browser, straight on Google's export page (it hands the file to « Partager »).
        Opens.NYX_GOOGLE -> start(Intent(Intent.ACTION_VIEW, google).setPackage(app.wuos.apps.Family.BROWSER))
        Opens.NYX -> start(context.packageManager.getLaunchIntentForPackage(app.wuos.apps.Family.BROWSER))
        Opens.NYX_SEND -> false // asked by the screen itself (it waits for Nyx's answer): see onFromNyx
        Opens.CHROME -> start(context.packageManager.getLaunchIntentForPackage("com.android.chrome"))
        Opens.WEB -> start(Intent(Intent.ACTION_VIEW, google).setPackage("com.android.chrome")) || start(Intent(Intent.ACTION_VIEW, google))
    }
}

/**
 * Asking Nyx for its passwords: Nyx shows its own small window (« Envoyer vos mots de passe à WuOS ? »),
 * sends them to WuOS's provider ([app.wuos.passwords.NyxProvider]) and answers with how many ([NYX_ADDED]).
 */
internal const val NYX_SEND_ACTION = "io.nyx.action.SEND_PASSWORDS_TO_WUOS"
internal const val NYX_ADDED = "added"
internal const val NYX_ERROR = "error"

/** What to say when [opens] found nothing to open. */
private fun missing(opens: Opens) = when (opens) {
    Opens.NYX_GOOGLE, Opens.NYX, Opens.NYX_SEND -> "Nyx n'est pas installé (Applications › Nyx)"
    Opens.CHROME -> "Chrome n'est pas installé"
    else -> "Impossible de l'ouvrir : suivez les étapes"
}

@Composable
internal fun ImportSources(onPick: () -> Unit, onFromNyx: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Importer vos mots de passe", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.semantics { heading() })
        }
        item {
            Text(
                "Aucune appli ne peut lire les mots de passe d'une autre : on les exporte, et WuOS les reçoit. Vous choisissez ensuite lesquels entrer.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp,
            )
        }
        items(sources, key = { it.name }) { s ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (s.best) Wu.teal.copy(alpha = 0.10f) else Wu.surface).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    if (s.best) Text("Le plus simple", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
                s.steps.forEachIndexed { i, step ->
                    Text(if (s.steps.size > 1) "${i + 1}. $step" else step, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
                }
                if (s.button != null && s.opens != null) TextButton(onClick = {
                    if (s.opens == Opens.NYX_SEND) onFromNyx()
                    else if (!open(context, s.opens)) android.widget.Toast.makeText(context, missing(s.opens), android.widget.Toast.LENGTH_LONG).show()
                }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(s.button, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item {
            Text("Le fichier est lu sur ce téléphone seulement, jamais envoyé. WuOS propose de le supprimer ensuite.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
        }
        item { ImportButton("Choisir le fichier exporté", onClick = onPick) }
        item {
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Fermer", color = Wu.text2, fontFamily = Fonts.body) }
        }
    }
}

/** In the list, always in sight: big while the vault is nearly empty, one line after. */
@Composable
internal fun ImportCard(big: Boolean, onImport: () -> Unit) {
    if (!big) {
        TextButton(onClick = onImport, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Importer des mots de passe (Google, Chrome, Nyx…)", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
        return
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Wu.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Vos mots de passe de Google, en 2 minutes", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.semantics { heading() })
        Text("WuOS vous guide jusqu'à « Exporter », reçoit le fichier, et vous choisissez ce qui entre.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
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
    ) { Text(text, color = if (enabled) Wu.onTeal else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}
