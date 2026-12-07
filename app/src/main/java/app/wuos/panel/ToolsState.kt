package app.wuos.panel

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wuos.home.JsonStore
import java.util.concurrent.Executors

/**
 * The tools' one source of truth, watched by the panel, the tiles and the
 * service: what is on now (never saved: after a restart all is off) and the
 * settings ([ToolsPrefs], tools.json). Every change ends in [changed], which
 * starts or stops [ToolsService] and refreshes the tiles.
 */
object ToolsState {
    var night by mutableStateOf(false); private set
    var boost by mutableStateOf(false); private set
    /** The last thing that went wrong, in French, for the panel (null: nothing). */
    var message by mutableStateOf<String?>(null)

    private var prefs by mutableStateOf<ToolsPrefs?>(null)
    private var store: JsonStore<ToolsPrefs>? = null
    private val saving = Executors.newSingleThreadExecutor()

    /** Something keeps the tools' service on (the steady torch needs nothing). */
    val anyOn get() = Torch.playing != null || night || boost

    fun prefs(context: Context): ToolsPrefs = prefs ?: run {
        val s = JsonStore(context.applicationContext, "tools.json", ToolsPrefs.serializer()).also { store = it }
        (runCatching { s.load() }.getOrNull() ?: ToolsPrefs()).also { prefs = it }
    }

    /** [persist] false: in memory only (a slider being dragged), written once it is let go. */
    fun savePrefs(context: Context, next: ToolsPrefs, persist: Boolean = true) {
        prefs(context)
        prefs = next
        val s = store?.takeIf { persist } ?: return
        saving.execute { runCatching { s.save(next) } }
    }

    fun setNight(context: Context, on: Boolean) {
        if (on) {
            val p = prefs(context)
            if (!NightScreen.allowed(context)) {
                message = "Autorise d'abord WuOS à s'afficher par-dessus les autres applis."
                night = false
            } else {
                night = NightScreen.show(context, p.nightDim, p.nightWarmth)
                if (!night) message = "Android a refusé le voile de l'écran nuit."
            }
        } else {
            NightScreen.hide(context)
            night = false
        }
        changed(context)
    }

    /** The veil's shade, after its sliders moved. */
    fun nightChanged(context: Context) {
        val p = prefs(context)
        if (night) NightScreen.show(context, p.nightDim, p.nightWarmth)
    }

    fun setBoost(context: Context, on: Boolean) {
        if (on) {
            val p = prefs(context)
            boost = SoundBoost.apply(p.boostGain, p.eq)
            if (!boost) message = UNSUPPORTED_SOUND
        } else {
            SoundBoost.release()
            boost = false
        }
        changed(context)
    }

    /** Gain or profile moved: felt at once when on. */
    fun boostChanged(context: Context) {
        if (boost) setBoost(context, true)
    }

    /** « Tout arrêter » (the notification) and anything that must end it all. */
    fun stopAll(context: Context) {
        Torch.off(context)
        NightScreen.hide(context)
        night = false
        SoundBoost.release()
        boost = false
        changed(context)
    }

    /** After every change: the service on only while something needs it, and the tiles told. */
    fun changed(context: Context) {
        val app = context.applicationContext
        ToolsService.sync(app)
        for (tile in listOf(TorchTile::class.java, NightTile::class.java, BoostTile::class.java)) {
            runCatching { TileService.requestListeningState(app, ComponentName(app, tile)) }
        }
    }

    /** What is on, for the notification: « Lampe SOS · Écran nuit ». */
    fun summary(): String = listOfNotNull(
        Torch.playing?.let { "Lampe ${it.label}" },
        if (night) "Écran nuit" else null,
        if (boost) "Son boosté" else null,
    ).joinToString(" · ")

    const val UNSUPPORTED_SOUND = "Pas pris en charge sur ce téléphone (ou pas dans toutes les applis)"
}
