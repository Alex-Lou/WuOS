package app.wuos.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.wuos.dav.DavAccount
import app.wuos.dav.DavStatus
import app.wuos.dav.GoogleMove
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Réglages › Contacts et agenda: the contacts on our own server (memocat.fr),
 * with the WuMail account, synced by Android both ways. « Déplacer depuis
 * Google » copies Google's once (Google keeps its own); three weeks later,
 * once, the offer to stop Google's sync. The agenda comes next.
 */
@Composable
internal fun ContactsSettings(open: Boolean, onToggle: () -> Unit) {
    val context = LocalContext.current
    var email by remember { mutableStateOf<String?>(null) }
    var on by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(granted(context)) }
    var last by remember { mutableStateOf<DavStatus.Last?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var google by remember { mutableIntStateOf(0) }
    var ask by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    val move by GoogleMove.state.collectAsState()
    val prefs = remember { context.getSharedPreferences("dav", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    // Read again every few seconds while open (the sync runs in its own process).
    LaunchedEffect(open, tick) {
        do {
            withContext(Dispatchers.IO) {
                allowed = granted(context)
                email = DavAccount.email(context)
                on = DavAccount.account(context) != null
                last = DavStatus.read(context)
                syncing = DavAccount.syncing(context)
                google = if (allowed) GoogleMove.count(context) else 0
            }
            delay(3000)
        } while (open)
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed = granted(context); tick++ }

    val summary = when {
        on -> "Sur ton serveur · ${email ?: ""}"
        google > 0 -> "Chez Google"
        else -> "Sur le téléphone"
    }
    Category(WuIcons.calendar, "Contacts et agenda", summary, open, onToggle) {
        val mail = email
        when {
            mail == null -> DavNote("Connecte d'abord ton compte memocat.fr dans WuMail : c'est lui qui garde tes contacts, rien d'autre à taper.")
            !allowed -> {
                DavNote("WuOS a besoin de lire et d'écrire les contacts du téléphone pour les mettre sur ton serveur.")
                DavLine("Autoriser les contacts", Wu.teal) { permissions.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)) }
            }
            !on -> {
                DavNote("Tes contacts sur ton serveur memocat.fr, plus chez Google. Toutes les applis les voient. Le compte de WuMail suffit, rien à retaper.")
                DavLine("Mettre mes contacts sur $mail", Wu.teal) {
                    scope.launch {
                        withContext(Dispatchers.IO) { if (DavAccount.turnOn(context, mail) != null) DavAccount.syncNow(context) }
                        tick++
                    }
                }
            }
            else -> {
                Text(mail, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                DavNote("Ton serveur · Canada")
                val l = last
                val state = when {
                    syncing -> "Synchro en cours…"
                    l == null -> "Première synchro en attente"
                    l.ok -> "À jour · " + DateUtils.getRelativeTimeSpanString(l.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                    else -> l.message
                }
                Text(state, color = if (l != null && !l.ok && !syncing) Wu.danger else Wu.teal, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                Row2("Contacts", "${l?.contacts ?: 0} fiches")
                Row2("Agenda", "bientôt")
                DavLine("Synchroniser maintenant") { DavAccount.syncNow(context); syncing = true }

                when (val m = move) {
                    is GoogleMove.State.Running -> {
                        DavTitle("Copie en cours…")
                        Row2("Contacts", if (m.total == 0) "…" else "${m.done} / ${m.total}")
                        LinearProgressIndicator(
                            progress = { if (m.total == 0) 0f else m.done.toFloat() / m.total },
                            color = Wu.teal, trackColor = Wu.elev2, modifier = Modifier.fillMaxWidth().padding(8.dp),
                        )
                        DavNote("Tu peux quitter cet écran : la copie continue, une notification dit quand c'est fini.")
                    }
                    is GoogleMove.State.Done -> {
                        DavTitle("C'est fait")
                        Row2("Contacts copiés", "${m.copied}")
                        if (m.merged > 0) Row2("Doublons fusionnés", "${m.merged}")
                        if (m.failed > 0) Row2("Restés chez Google", "${m.failed}")
                        DavNote("Une fiche qui ne passe pas reste chez Google, jamais perdue.")
                        DavLine("Terminé", Wu.teal) { GoogleMove.reset() }
                    }
                    is GoogleMove.State.Failed -> {
                        DavNote(m.message)
                        DavLine("D'accord") { GoogleMove.reset() }
                    }
                    GoogleMove.State.Idle -> {
                        val movedAt = GoogleMove.movedAt(context)
                        if (google > 0 && movedAt == 0L) {
                            DavTitle("Encore chez Google ?")
                            DavNote("Tes $google contacts Google peuvent venir ici en un toucher.")
                            DavLine("Déplacer depuis Google", Wu.teal) { ask = true }
                        } else if (google > 0 && cutDue(prefs, movedAt)) {
                            CutGoogle(
                                onOpen = {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_SYNC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                    prefs.edit().putBoolean("cutShown", true).apply(); tick++
                                },
                                onLater = { prefs.edit().putLong("cutLater", System.currentTimeMillis() + 7 * DAY).apply(); tick++ },
                            )
                        } else if (google > 0) DavLine("Copier à nouveau depuis Google", Wu.text2) { ask = true }
                    }
                }
                DavNote("Synchro toute seule : à chaque changement, et toutes les 15 minutes. Les deux sens : un contact ajouté ailleurs (PC, autre appli) arrive ici.")
            }
        }
    }

    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        containerColor = Wu.elev1,
        title = { Text("Copier vers ton serveur", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("WuOS a trouvé sur ce téléphone, dans ton compte Google :", color = Wu.text2, fontFamily = Fonts.body)
                Row2("Contacts", "$google fiches")
                Text(
                    "Google garde les siens pour l'instant. Rien n'est effacé, les doublons sont fusionnés.\n\nChacun son carnet, sur son propre compte memocat.fr.",
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                ask = false
                DavAccount.account(context)?.let { GoogleMove.start(context, it) }
            }) { Text("Copier vers ${email ?: "mon serveur"}", color = Wu.teal, fontFamily = Fonts.body) }
        },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("Annuler", color = Wu.text2, fontFamily = Fonts.body) } },
    )
}

/** Screen 5 of the mockup: three weeks on, Google's sync can stop (by the user, in Android's accounts). */
@Composable
private fun CutGoogle(onOpen: () -> Unit, onLater: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(16.dp)).background(Wu.elev2).padding(12.dp)) {
        Text("Tout est sur ton serveur depuis 3 semaines", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text("Tes contacts n'ont plus besoin de Google. On coupe sa synchro ?", color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
        Text("1. Touche « Ouvrir le compte Google »\n2. Décoche « Contacts »", color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
        Text("Google garde une copie en ligne tant que tu ne l'effaces pas toi-même : tu peux revenir en arrière.", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        DavLine("Ouvrir le compte Google", Wu.teal, onOpen)
        DavLine("Plus tard", Wu.text2, onLater)
    }
}

private const val DAY = 24 * 60 * 60 * 1000L

/** Three weeks after the copy, once (« Plus tard »: a week after). */
private fun cutDue(prefs: android.content.SharedPreferences, movedAt: Long): Boolean {
    val now = System.currentTimeMillis()
    return movedAt > 0 && now - movedAt >= 21 * DAY && !prefs.getBoolean("cutShown", false) && now >= prefs.getLong("cutLater", 0)
}

private fun granted(context: Context) = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
    .all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

@Composable
private fun DavNote(text: String) =
    Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))

@Composable
private fun DavTitle(text: String) =
    Text(text, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 12.dp))

@Composable
private fun DavLine(text: String, color: Color = Wu.text, onClick: () -> Unit) = Text(
    text, color = color, fontFamily = Fonts.body, fontSize = 15.sp,
    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 13.dp),
)

@Composable
private fun Row2(left: String, right: String) = Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
    Text(left, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f))
    Text(right, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp)
}
