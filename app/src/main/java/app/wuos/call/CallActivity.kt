package app.wuos.call

import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.telecom.Call
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.ui.Avatar
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import app.wuos.ui.WuBackground
import app.wuos.ui.WuTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * WuOS's call screen (once WuOS is the phone app): who calls, Répondre /
 * Refuser, then Raccrocher, micro, haut-parleur, clavier, attente. Shown over
 * the lock screen; the screen goes dark near the ear. Closes when no call is left.
 */
class CallActivity : ComponentActivity() {
    private var nearEar: PowerManager.WakeLock? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        answerIfAsked(intent)
        setContent {
            WuTheme {
                WuBackground {
                    val call = Calls.main
                    LaunchedEffect(call == null) { if (call == null) { delay(800); if (Calls.main == null) finish() } }
                    if (call != null) CallScreen(call) { ear(it) }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        answerIfAsked(intent)
    }

    /** « Répondre » in the notification opens this screen with that wish. */
    private fun answerIfAsked(intent: android.content.Intent?) {
        if (intent?.action != CallNotifications.ACTION_ANSWER) return
        Calls.list.firstOrNull { Calls.stateOf(it) == Call.STATE_RINGING }?.let { Calls.answer(it) }
    }

    /** The screen off near the ear while talking, not on speaker. */
    private fun ear(on: Boolean) {
        val power = getSystemService(PowerManager::class.java) ?: return
        if (on && nearEar == null && power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            nearEar = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "wuos:call").apply { acquire(4 * 3600 * 1000L) }
        } else if (!on) {
            nearEar?.takeIf { it.isHeld }?.release()
            nearEar = null
        }
    }

    override fun onDestroy() {
        ear(false)
        super.onDestroy()
    }
}

@Composable
private fun CallScreen(call: Call, onEar: (Boolean) -> Unit) {
    val context = LocalContext.current
    Calls.changes // follow every change of the call
    val state = Calls.stateOf(call)
    val number = Calls.number(call)
    val caller by produceState(CallerCache.get(number), number) { value = withContext(Dispatchers.IO) { CallerCache.lookup(context, number) } }
    val name = caller?.name ?: number.ifEmpty { "Numéro masqué" }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state) { while (state == Call.STATE_ACTIVE) { now = System.currentTimeMillis(); delay(1000) } }
    var pad by remember { mutableStateOf(false) }
    LaunchedEffect(state, Calls.speaker) { onEar(state == Call.STATE_ACTIVE && !Calls.speaker) }
    val others = Calls.list.filter { it != call }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(48.dp))
        Avatar(name, caller?.photo, 112.dp)
        Text(name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 28.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
        if (caller?.name != null) Text(number, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp)
        val connected = call.details.connectTimeMillis
        Text(
            if (state == Call.STATE_ACTIVE && connected > 0) CallText.duration(now - connected) else CallText.state(state),
            color = Wu.teal, fontFamily = Fonts.body, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp),
        )
        others.forEach { o ->
            Text("Autre appel : " + (CallerCache.name(Calls.number(o)) ?: Calls.number(o)) + " · " + CallText.state(Calls.stateOf(o)),
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }
        Box(Modifier.weight(1f))

        if (state == Call.STATE_RINGING) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Round("Refuser", Wu.danger) { Calls.decline(call) }
                Round("Répondre", Wu.teal) { Calls.answer(call) }
            }
        } else {
            if (pad) Keypad { Calls.tone(call, it) }
            Row(Modifier.fillMaxWidth().padding(bottom = 20.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Toggle("Micro coupé", Calls.muted) { Calls.setMuted(!Calls.muted) }
                Toggle("Haut-parleur", Calls.speaker) { Calls.setSpeaker(!Calls.speaker) }
                Toggle("Clavier", pad) { pad = !pad }
                Toggle(if (state == Call.STATE_HOLDING) "Reprendre" else "Attente", state == Call.STATE_HOLDING) {
                    if (state == Call.STATE_HOLDING) call.unhold() else call.hold()
                }
            }
            Round("Raccrocher", Wu.danger) { Calls.hangUp(call) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Round(label: String, color: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(color).clickable(role = Role.Button, onClickLabel = label, onClick = onClick))
        Text(label, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label, color = if (on) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(CircleShape).background(if (on) Wu.teal else Wu.elev2).clickable(role = Role.Switch, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

@Composable
private fun Keypad(onKey: (Char) -> Unit) {
    var typed by remember { mutableStateOf("") }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 16.dp)) {
        Text(typed.ifEmpty { " " }, color = Wu.text, fontFamily = Fonts.digits, fontSize = 26.sp)
        listOf("123", "456", "789", "*0#").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 8.dp)) {
                row.forEach { k ->
                    Box(Modifier.size(60.dp).clip(CircleShape).background(Wu.elev2).clickable(role = Role.Button) { typed += k; onKey(k) },
                        contentAlignment = Alignment.Center) { Text(k.toString(), color = Wu.text, fontFamily = Fonts.digits, fontSize = 24.sp) }
                }
            }
        }
    }
}
