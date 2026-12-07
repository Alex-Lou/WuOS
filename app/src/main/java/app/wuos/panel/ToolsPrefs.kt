package app.wuos.panel

import kotlinx.serialization.Serializable

/**
 * The panel's « Outils » settings (tools.json, its own file: Prefs.kt is shared
 * with WuPad, which has none of these tools). Only settings: whether a tool is
 * on right now lives in [ToolsState], so a restart never switches anything on.
 */
@Serializable
data class ToolsPrefs(
    val torchMode: TorchMode = TorchMode.CONTINUOUS,
    /** The torch's strength (1..the phone's max); 0: the max, whatever it is. */
    val torchStrength: Int = 0,
    /** Écran nuit: how dark (0..[NightScreen.MAX_DIM] %) and how warm (0..100 %). */
    val nightDim: Int = 40,
    val nightWarmth: Int = 50,
    val nightScheduled: Boolean = false,
    /** Minutes since midnight: 22:00 to 07:00 by default. */
    val nightFrom: Int = 22 * 60,
    val nightTo: Int = 7 * 60,
    /** Son boosté: extra gain in millibels (0..[SoundBoost.MAX_GAIN_MB]). */
    val boostGain: Int = 0,
    val eq: EqProfile = EqProfile.NORMAL,
    /** The warning about a louder sound was read once. */
    val boostWarned: Boolean = false,
    /** Luminosité par appli: package → screen brightness in % (0..100). */
    val appBrightness: Map<String, Int> = emptyMap(),
    /** The phone's brightness before an app launched from WuOS changed it, to give back on the home. */
    val brightnessBefore: BrightnessPlan.Saved? = null,
)

enum class TorchMode(val label: String) { CONTINUOUS("Continu"), SOS("SOS"), STROBE("Stroboscope doux"), CANDLE("Bougie") }

enum class EqProfile(val label: String) { NORMAL("Normal"), BASS("Basses"), VOICE("Voix"), NIGHT("Nuit") }
