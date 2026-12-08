package app.wuos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.remote.Mouse
import app.wuos.remote.MouseSetup
import app.wuos.remote.Remote
import app.wuos.remote.Taps
import app.wuos.remote.Trackpad
import java.util.Locale
import kotlin.math.roundToLong

/** The button that opens [MouseDialog]. */
const val MOUSE_LABEL = "⚙ Souris"

/**
 * « ⚙ Souris »: how the trackpad feels. Every change is felt at once
 * (sliders kept once let go); « Par défaut » puts all back.
 */
@Composable
fun MouseDialog(remote: Remote, onDone: () -> Unit) {
    val m = remote.mouse
    /** Felt while the finger moves the slider; kept once let go. */
    fun live(new: MouseSetup) = remote.mouse(new, save = false)
    val keep = { remote.mouse(remote.mouse) }
    AlertDialog(
        onDismissRequest = { keep(); onDone() },
        containerColor = Wu.elev1,
        title = { Text("Souris", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingSlider("Vitesse du curseur : × ${times(m.speed)}", m.speed, Trackpad.GAIN_MIN..Trackpad.GAIN_MAX, keep) {
                    live(m.copy(speed = Mouse.step(it)))
                }
                SettingSwitch("Accélération (glisser vite va plus loin)", m.acceleration) { remote.mouse(m.copy(acceleration = it)) }
                if (m.acceleration) SettingSlider("Force de l'accélération : × ${times(m.accelStrength)}", m.accelStrength, Mouse.STRENGTH_MIN..Mouse.STRENGTH_MAX, keep) {
                    live(m.copy(accelStrength = Mouse.step(it)))
                }
                SettingSlider("Défilement à deux doigts : × ${times(m.scrollSpeed)}", m.scrollSpeed, Mouse.SCROLL_MIN..Mouse.SCROLL_MAX, keep) {
                    live(m.copy(scrollSpeed = Mouse.step(it)))
                }
                SettingSwitch("Défilement inversé", m.invertScroll) { remote.mouse(m.copy(invertScroll = it)) }
                SettingSwitch("Toucher pour cliquer", m.tapToClick) { remote.mouse(m.copy(tapToClick = it)) }
                if (m.tapToClick) SettingSlider(
                    "Délai du double appui : ${m.tapWindow} ms", m.tapWindow.toFloat(),
                    Taps.WINDOW_MIN.toFloat()..Taps.WINDOW_MAX.toFloat(), keep,
                ) { live(m.copy(tapWindow = (it / 10f).roundToLong() * 10)) }
                Text(
                    "Toucher, puis retoucher en gardant le doigt : glisser (le bouton reste appuyé).",
                    color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp,
                )
            }
        },
        confirmButton = { TextButton(onClick = { keep(); onDone() }) { Text("OK", color = Wu.teal, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { remote.mouse(MouseSetup()) }) { Text("Par défaut", color = Wu.text2) } },
    )
}

private fun times(v: Float) = String.format(Locale.FRANCE, "%.2f", v)

@Composable
private fun SettingSlider(text: String, value: Float, range: ClosedFloatingPointRange<Float>, onDone: () -> Unit, onChange: (Float) -> Unit) {
    Text(text, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp)
    Slider(
        value, onChange, valueRange = range, onValueChangeFinished = onDone,
        colors = SliderDefaults.colors(thumbColor = Wu.teal, activeTrackColor = Wu.teal),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SettingSwitch(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Wu.teal))
    }
}
