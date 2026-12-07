package app.wuos.panel

import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer

/**
 * Son boosté: Android's loudness effect and equalizer on the phone's whole
 * output (audio session 0). Many phones refuse it, or only some apps' sound
 * goes through it: then everything is let go and [ToolsState] says so.
 */
object SoundBoost {
    /** +6 dB, never more: louder saturates, tires the ears and the speaker. */
    const val MAX_GAIN_MB = 600

    private var loud: LoudnessEnhancer? = null
    private var eq: Equalizer? = null

    val running get() = loud != null || eq != null

    /** On, or its settings changed. False: not supported here (everything let go). */
    fun apply(gainMb: Int, profile: EqProfile): Boolean = try {
        val l = loud ?: LoudnessEnhancer(0).also { loud = it }
        l.setTargetGain(gainMb.coerceIn(0, MAX_GAIN_MB))
        l.enabled = true
        val e = eq ?: Equalizer(0, 0).also { eq = it }
        val bands = e.numberOfBands.toInt()
        val range = e.bandLevelRange
        val centers = IntArray(bands) { e.getCenterFreq(it.toShort()) / 1000 }
        levels(profile, centers, range[0].toInt(), range[1].toInt()).forEachIndexed { b, level -> e.setBandLevel(b.toShort(), level.toShort()) }
        e.enabled = profile != EqProfile.NORMAL
        true
    } catch (e: Throwable) {
        // Unsupported (or taken by the phone's own effects): nothing half-made is left.
        release()
        false
    }

    fun release() {
        runCatching { loud?.release() }
        runCatching { eq?.release() }
        loud = null
        eq = null
    }

    /** Each band's level (millibels) for [profile], from the bands' centre frequencies (Hz), within [min]..[max]. */
    fun levels(profile: EqProfile, centersHz: IntArray, min: Int, max: Int): IntArray = IntArray(centersHz.size) { b ->
        val f = centersHz[b]
        val mb = when (profile) {
            EqProfile.NORMAL -> 0
            EqProfile.BASS -> when { f <= 150 -> 600; f <= 400 -> 350; f <= 1000 -> 100; else -> 0 }
            EqProfile.VOICE -> when { f <= 200 -> -300; f < 1000 -> 150; f <= 4000 -> 450; f <= 8000 -> 100; else -> -100 }
            // Quiet listening (late, others asleep): less rumble and less hiss, the voices kept.
            EqProfile.NIGHT -> when { f <= 250 -> -500; f >= 6000 -> -300; else -> 0 }
        }
        mb.coerceIn(min, max)
    }
}
