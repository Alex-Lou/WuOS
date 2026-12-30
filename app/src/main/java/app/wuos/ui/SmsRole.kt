package app.wuos.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.system.Device

/**
 * Which app Android gives the SMS to: WuOS ([ours]) or another ([holder], its name). Not the phone app: Android
 * chooses the two apart. [ask] puts Android's question, or opens its « Applis par défaut » when it no longer asks.
 */
class SmsRole(val ours: Boolean, val holder: String?, val ask: () -> Unit)

/** Read again each time the screen comes back (changed in Android's settings, or by another app). */
@Composable
fun rememberSmsRole(): SmsRole {
    val context = LocalContext.current
    var pkg by remember { mutableStateOf(Device.defaultSms(context)) }
    LifecycleResumeEffect(Unit) { pkg = Device.defaultSms(context); onPauseOrDispose { } }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var askedAt by remember { mutableStateOf(0L) }
    fun settings() {
        android.widget.Toast.makeText(context, "Choisis WuOS dans « ${Device.DEFAULT_SMS_PATH} »", android.widget.Toast.LENGTH_LONG).show()
        Device.openDefaultApps(context)
    }
    val question = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        pkg = Device.defaultSms(context)
        if (pkg == context.packageName) {
            if (android.os.Build.VERSION.SDK_INT >= 33) notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else if (android.os.SystemClock.elapsedRealtime() - askedAt < UNASKED_MS) settings()
    }
    return SmsRole(pkg == context.packageName, remember(pkg) { pkg?.let { appName(context, it) } }) {
        pkg?.takeIf { it != context.packageName }?.let {
            context.getSharedPreferences("wuos", Context.MODE_PRIVATE).edit().putString("smsBefore", it).apply()
        }
        val intent = Device.becomeSmsIntent(context)
        askedAt = android.os.SystemClock.elapsedRealtime()
        if (intent == null || runCatching { question.launch(intent) }.isFailure) settings()
    }
}

/** Answered « no » faster than anyone can: Android did not show its question (refused twice before, it never asks again). */
private const val UNASKED_MS = 600L

fun appName(context: Context, pkg: String): String? =
    runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()

/** Above the conversations while another app receives the SMS: which one, and one touch to change it. */
@Composable
fun SmsRoleCard(role: SmsRole) {
    if (role.ours) return
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(Wu.surface)
            .clickable(role = Role.Button, onClickLabel = "Choisir WuOS pour les SMS", onClick = role.ask).padding(14.dp),
    ) {
        Text("Tes SMS arrivent dans ${role.holder ?: "une autre appli"}", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            "Ici, tu peux les lire et en envoyer, mais pas les supprimer. Pour Android, l'appli SMS se choisit à part de l'appli Téléphone. Tes messages restent où ils sont : rien n'est déplacé.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp),
        )
        Text("Utiliser WuOS pour les SMS", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
    }
}
