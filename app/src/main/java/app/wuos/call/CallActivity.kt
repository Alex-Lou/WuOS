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
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.scale
import app.wuos.phone.Numbers
import app.wuos.phone.PhoneData
import app.wuos.ui.SimChip
import app.wuos.ui.simShort
import app.wuos.ui.Avatar
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import app.wuos.ui.WuBackground
import app.wuos.ui.WuTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * WuOS's call screen (once WuOS is the phone app): who calls, Répondre /
 * Refuser (with the country, the line and a telemarketing warning for an
 * unknown number, and the SIM it rings on), then Raccrocher, micro, haut-parleur,
 * clavier, attente. Shown over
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
                    // The last number heard and not in the contacts: offered to save or block once the call is over.
                    var unknown by remember { mutableStateOf<String?>(null) }
                    var after by remember { mutableStateOf<String?>(null) }
                    LaunchedEffect(call == null) {
                        if (call != null) { after = null; return@LaunchedEffect }
                        delay(800)
                        if (Calls.main != null) return@LaunchedEffect
                        // Not over the lock screen: whoever holds a locked phone must not change its contacts.
                        val locked = getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked ?: true
                        val n = unknown
                        if (n == null || locked) finish() else after = n
                    }
                    when {
                        call != null -> CallScreen(call, onUnknown = { unknown = it }) { ear(it) }
                        after != null -> AfterCall(after!!) { finish() }
                    }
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
private fun CallScreen(call: Call, onUnknown: (String?) -> Unit, onEar: (Boolean) -> Unit) {
    val context = LocalContext.current
    Calls.changes // follow every change of the call
    val state = Calls.stateOf(call)
    val number = Calls.number(call)
    val caller by produceState(CallerCache.get(number), number) { value = withContext(Dispatchers.IO) { CallerCache.lookup(context, number) } }
    val name = caller?.name ?: Numbers.format(number).ifEmpty { "Numéro masqué" }
    LaunchedEffect(number, caller) { onUnknown(if (number.isNotBlank() && caller?.name == null) number else null) }
    // What the number says by itself (country, line, telemarketing), and the SIM it rings on (with two SIMs).
    val info = remember(number) { Numbers.read(number) }
    val sim by produceState<String?>(null, call) {
        value = withContext(Dispatchers.IO) {
            val sims = PhoneData.sims(context)
            simShort(sims, call.details?.accountHandle?.id)
        }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state) { while (state == Call.STATE_ACTIVE) { now = System.currentTimeMillis(); delay(1000) } }
    var pad by remember { mutableStateOf(false) }
    LaunchedEffect(state, Calls.speaker) { onEar(state == Call.STATE_ACTIVE && !Calls.speaker) }
    val others = Calls.list.filter { it != call }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(48.dp))
        Box(contentAlignment = Alignment.Center) {
            // Ringing: a soft ring breathes around the face.
            if (state == Call.STATE_RINGING) {
                val pulse by rememberInfiniteTransition(label = "ring").animateFloat(1f, 1.18f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "ring")
                Box(Modifier.size(128.dp).scale(pulse).clip(CircleShape).border(2.dp, (if (info.telemarketing) Wu.danger else Wu.teal).copy(alpha = 0.45f), CircleShape))
            }
            Avatar(name, caller?.photo, 112.dp)
        }
        Text(name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 28.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
        if (caller?.name != null) Text(Numbers.format(number), color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp)
        // Who it may be, without any contact: the country and the kind of line, a warning for the telemarketing ranges.
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            info.country?.let { c ->
                Text(c.flag + "  " + c.name + (info.kind?.let { " · $it" } ?: ""), color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
            }
            sim?.let { Spacer(Modifier.width(8.dp)); SimChip(it) }
        }
        if (info.telemarketing && caller?.name == null) Text(
            "Démarchage probable : numéro réservé au démarchage (ARCEP)",
            color = Wu.danger, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(14.dp)).background(Wu.danger.copy(alpha = 0.14f)).padding(horizontal = 14.dp, vertical = 8.dp),
        )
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
                Paw("Refuser", pawHangUp, hangUp = true, pulse = false) { Calls.decline(call) }
                Paw("Répondre", pawAnswer, hangUp = false, pulse = true, sim = sim) { Calls.answer(call) }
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
            Paw("Raccrocher", pawHangUp, hangUp = true, pulse = false) { Calls.hangUp(call) }
        }
        Spacer(Modifier.height(24.dp))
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

/**
 * Once a call with an unknown number is over: save it as a contact, block it,
 * or close. Closes by itself after a while if nothing is touched.
 */
@Composable
private fun AfterCall(number: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var creating by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    // Blocked or not, as Android says (WuOS is the phone app here).
    var blockState by app.wuos.ui.rememberBlockState(number)
    var blocking by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(creating) { if (!creating) { delay(12_000); onClose() } }
    if (creating) {
        app.wuos.ui.ContactEditor(null, number) { onClose() }
        return
    }
    val info = remember(number) { Numbers.read(number) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(72.dp))
        Text("Appel terminé", color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp)
        Text(Numbers.format(number), color = Wu.text, fontFamily = Fonts.digits, fontSize = 30.sp, modifier = Modifier.padding(top = 8.dp))
        info.country?.let { c ->
            Text(c.flag + "  " + c.name + (info.kind?.let { " · $it" } ?: ""), color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
        }
        said?.let { Text(it, color = Wu.teal, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 16.dp)) }
        Box(Modifier.weight(1f))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AfterButton("+  Créer le contact", Wu.teal) { creating = true }
            AfterButton(app.wuos.phone.BlockSheet.label(if (blocking) null else blockState, long = true), Wu.danger) {
                val before = blockState
                if (before != null && !blocking) {
                    blocking = true
                    scope.launch {
                        val (after, text) = app.wuos.ui.toggleBlock(context, number, before)
                        blockState = after
                        said = text
                        blocking = false
                    }
                }
            }
            AfterButton("Fermer", Wu.text2, onClose)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun AfterButton(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label, color = color, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 14.dp),
    )
}
