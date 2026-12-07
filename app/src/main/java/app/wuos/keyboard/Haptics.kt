package app.wuos.keyboard

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * How strongly the keys vibrate (Personnaliser › Clavier, and the keyboard's own panel): one of
 * Android's own touch effects each ([hint] says which), or Android's choice ([SYSTEM]).
 */
enum class Vibration(val label: String, val hint: String) {
    OFF("Aucune", ""), LIGHT("Légère", "tic"), MEDIUM("Moyenne", "clic"), STRONG("Forte", "clic fort"), SYSTEM("Android", "son réglage")
}

/**
 * The keys' feel, always through Android's own touch feedback (the view's haptics), as before the
 * levels existed: Android plays it itself, at once, every time. Driving the vibrator from the keyboard
 * instead (to set a strength) let Android drop some: it may ignore an app's vibrations when it doesn't
 * count it as in front, and a keyboard often isn't. So each level is one of Android's own effects:
 * a tick, a click, a heavy click. Nothing on failure.
 */
object Haptics {
    enum class Kind { KEY, LONG, TICK }

    fun feel(view: View, level: Vibration, kind: Kind = Kind.KEY) {
        if (level == Vibration.OFF) return
        val effect = when (kind) {
            Kind.LONG -> HapticFeedbackConstants.LONG_PRESS
            Kind.TICK -> HapticFeedbackConstants.CLOCK_TICK
            Kind.KEY -> when (level) {
                Vibration.LIGHT -> HapticFeedbackConstants.CLOCK_TICK
                Vibration.STRONG -> HapticFeedbackConstants.LONG_PRESS
                else -> HapticFeedbackConstants.KEYBOARD_TAP
            }
        }
        // Chosen in WuOS (not « Android »): felt even if Android's own touch vibration is off (honoured up to Android 12).
        @Suppress("DEPRECATION")
        val flags = if (level != Vibration.SYSTEM && Build.VERSION.SDK_INT < 33) HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING else 0
        runCatching { view.performHapticFeedback(effect, flags) }
    }
}
