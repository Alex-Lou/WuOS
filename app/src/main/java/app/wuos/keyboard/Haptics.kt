package app.wuos.keyboard

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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

    private val main = Handler(Looper.getMainLooper())
    /** When the vibration under way ends (uptime ms): a new one waits for it instead of cutting it off. */
    private var busyUntil = 0L

    /**
     * Each key its own pulse. Two thumbs typing fast land two keys within a few ms: a new vibration cancels
     * the one playing, often before the motor even moved, and a key goes unfelt. So the next one waits for
     * the end of the last (a few ms), and is dropped rather than felt late (past [LATE] ms).
     */
    private fun vibrate(context: Context, strength: Float, kind: Kind) {
        val v = vibrator(context)?.takeIf { it.hasVibrator() } ?: return
        val s = (strength * if (kind == Kind.LONG) 1.4f else if (kind == Kind.TICK) .6f else 1f).coerceIn(.05f, 1f)
        val ms = when (kind) { Kind.LONG -> 32L; Kind.TICK -> 8L; Kind.KEY -> 14L }
        // A plain short pulse: every motor plays it (the « click » compositions of Android 11+ are skipped
        // by some phones when they follow each other fast). Its strength if the motor can, else its length.
        val effect = if (v.hasAmplitudeControl()) VibrationEffect.createOneShot(ms, (s * 255).toInt().coerceIn(1, 255))
        else VibrationEffect.createOneShot((ms * (.5f + s)).toLong().coerceAtLeast(5), VibrationEffect.DEFAULT_AMPLITUDE)
        val now = SystemClock.uptimeMillis()
        val start = maxOf(now, busyUntil)
        if (start - now > LATE) return
        busyUntil = start + ms + GAP
        if (start <= now) v.vibrate(effect) else main.postAtTime({ runCatching { v.vibrate(effect) } }, start)
    }

    /** Between two pulses, so the motor stops and starts again (felt as two). */
    private const val GAP = 6L
    /** Later than this after its key, a pulse is no longer felt as that key's: dropped. */
    private const val LATE = 120L
}
