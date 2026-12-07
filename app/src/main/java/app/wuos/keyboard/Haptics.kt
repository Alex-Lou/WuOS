package app.wuos.keyboard

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

/** How strongly the keys vibrate (Personnaliser › Clavier, and the keyboard's own panel). */
enum class Vibration(val label: String, val strength: Float) {
    OFF("Aucune", 0f), LIGHT("Légère", .35f), MEDIUM("Moyenne", .65f), STRONG("Forte", 1f), SYSTEM("Comme Android", -1f)
}

/**
 * The keys' feel: Android's own touch feedback (« Comme Android »: its settings decide), or the phone's
 * vibrator at the strength she chose. A key: a short tick; a long press: a firmer one. Nothing on failure.
 */
object Haptics {
    enum class Kind { KEY, LONG, TICK }

    private fun systemOf(kind: Kind) = when (kind) {
        Kind.KEY -> HapticFeedbackConstants.KEYBOARD_TAP
        Kind.LONG -> HapticFeedbackConstants.LONG_PRESS
        Kind.TICK -> HapticFeedbackConstants.CLOCK_TICK
    }

    fun feel(view: View, level: Vibration, kind: Kind = Kind.KEY) {
        when (level) {
            Vibration.OFF -> return
            Vibration.SYSTEM -> { view.performHapticFeedback(systemOf(kind)); return }
            else -> runCatching { vibrate(view.context, level.strength, kind) }
        }
    }

    private fun vibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    private fun vibrate(context: Context, strength: Float, kind: Kind) {
        val v = vibrator(context)?.takeIf { it.hasVibrator() } ?: return
        val s = (strength * if (kind == Kind.LONG) 1.4f else if (kind == Kind.TICK) .6f else 1f).coerceIn(.05f, 1f)
        // Best: the phone's own crisp « click », scaled (Android 11+, when the motor knows it)
        if (Build.VERSION.SDK_INT >= 30) {
            val p = if (kind == Kind.LONG) VibrationEffect.Composition.PRIMITIVE_THUD else VibrationEffect.Composition.PRIMITIVE_CLICK
            if (v.areAllPrimitivesSupported(p)) { v.vibrate(VibrationEffect.startComposition().addPrimitive(p, s).compose()); return }
        }
        // Else a short pulse: its strength if the motor can, else its length
        val ms = if (kind == Kind.LONG) 30L else 12L
        val effect = if (v.hasAmplitudeControl()) VibrationEffect.createOneShot(ms, (s * 255).toInt().coerceIn(1, 255))
        else VibrationEffect.createOneShot((ms * (.5f + s)).toLong().coerceAtLeast(4), VibrationEffect.DEFAULT_AMPLITUDE)
        v.vibrate(effect)
    }
}
