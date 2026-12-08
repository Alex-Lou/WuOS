package app.wuos.system

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.ui.Category
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import app.wuos.ui.WuIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** How many serious entries are new: a dot on Réglages (the home's button, and the journal's line). */
object HealthBadge {
    var unseen by mutableIntStateOf(0)
        private set

    /** Off the screen's thread (it reads the journal's folder). */
    fun refresh(context: Context) {
        val n = CrashJournal.unseen(context)
        // Compose's state written from any thread is fine for a plain Int.
        unseen = n
    }
}

/** The small red dot, at the top right of what it is put in. */
@Composable
fun HealthDot(modifier: Modifier = Modifier) {
    if (HealthBadge.unseen > 0) Box(modifier.size(10.dp).clip(CircleShape).background(Wu.danger))
}

/**
 * Réglages › « Journal de santé »: the last crashes, exits, slow moments and
 * settings repaired, each on a line (date and why); a touch shows it all.
 * « Copier » and « Partager » only when touched: nothing ever leaves by itself.
 */
@Composable
fun HealthJournal(open: Boolean, onToggle: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<CrashJournal.Entry>>(emptyList()) }
    var shown by remember { mutableStateOf<Pair<CrashJournal.Entry, String>?>(null) }
    var asked by remember { mutableStateOf(false) }

    LaunchedEffect(open) {
        entries = withContext(Dispatchers.IO) {
            CrashJournal.entries(context).also {
                if (open) CrashJournal.markSeen(context)
                HealthBadge.refresh(context)
            }
        }
    }

    val summary = when {
        HealthBadge.unseen > 0 -> "${HealthBadge.unseen} nouveau${if (HealthBadge.unseen > 1) "x" else ""} problème${if (HealthBadge.unseen > 1) "s" else ""}"
        entries.isEmpty() -> "Rien à signaler"
        else -> "${entries.size} entrée${if (entries.size > 1) "s" else ""}"
    }
    Box {
        Category(WuIcons.heart, "Journal de santé", summary, open, onToggle) {
            if (entries.isEmpty()) {
                Small("Aucun plantage ni lenteur noté. WuOS garde ici les derniers, sur le téléphone seulement.")
            } else {
                Small("Touche une ligne pour le détail. Rien n'est envoyé : « Copier » ou « Partager », seulement si tu le demandes.")
                entries.forEach { e ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) {
                                scope.launch { shown = e to withContext(Dispatchers.IO) { readable(CrashJournal.text(context, e)) } }
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(
                            short(e.at) + " · " + e.kind.label,
                            color = if (e.kind.serious) Wu.danger else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        )
                        Text(e.cause, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { scope.launch { copy(context, all(context, entries)) } }) { Text("Copier", color = Wu.teal) }
                    TextButton(onClick = { scope.launch { share(context, all(context, entries)) } }) { Text("Partager", color = Wu.teal) }
                    TextButton(onClick = { asked = true }) { Text("Effacer", color = Wu.danger) }
                }
            }
        }
        if (!open) HealthDot(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp))
    }

    shown?.let { (e, text) ->
        AlertDialog(
            onDismissRequest = { shown = null },
            title = { Text(e.kind.label + " · " + short(e.at)) },
            text = {
                Text(
                    text, fontFamily = Fonts.mono, fontSize = 11.sp,
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = { TextButton(onClick = { copy(context, text) }) { Text("Copier") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { share(context, text) }) { Text("Partager") }
                    TextButton(onClick = { shown = null }) { Text("Fermer") }
                }
            },
        )
    }

    if (asked) AlertDialog(
        onDismissRequest = { asked = false },
        title = { Text("Effacer le journal de santé ?") },
        text = { Text("Les plantages et lenteurs notés seront oubliés.") },
        confirmButton = {
            TextButton(onClick = {
                asked = false
                scope.launch {
                    withContext(Dispatchers.IO) { CrashJournal.clear(context); HealthBadge.refresh(context) }
                    entries = emptyList()
                }
            }) { Text("Effacer", color = Wu.danger) }
        },
        dismissButton = { TextButton(onClick = { asked = false }) { Text("Annuler") } },
    )
}

@Composable
private fun Small(text: String) {
    Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
}

private fun short(at: Long) = SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(Date(at))

/** Without the journal's own first line (for the list only). */
private fun readable(text: String) = text.substringAfter('\n')

private suspend fun all(context: Context, entries: List<CrashJournal.Entry>): String = withContext(Dispatchers.IO) {
    entries.joinToString("\n\n") { readable(CrashJournal.text(context, it)) }
}

private fun copy(context: Context, text: String) {
    runCatching {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Journal de santé WuOS", text))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copié", Toast.LENGTH_SHORT).show()
    }
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Journal de santé WuOS")
        .putExtra(Intent.EXTRA_TEXT, text.take(90_000))
    runCatching { context.startActivity(Intent.createChooser(send, "Partager le journal").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
