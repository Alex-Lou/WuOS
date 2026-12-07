package app.wuos.panel

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Android's quick settings tiles for the panel's tools: the same
 * switches as the panel ([ToolsState]), so both always agree.
 */
abstract class ToolTile : TileService() {
    abstract val isOn: Boolean
    abstract fun flip()

    override fun onStartListening() {
        super.onStartListening()
        show()
    }

    /** After a touch: as it now is (the torch says so a moment later, so it is guessed there). */
    open fun after(wasOn: Boolean) = isOn

    override fun onClick() {
        super.onClick()
        val was = isOn
        runCatching { flip() }
        show(after(was))
    }

    protected fun show(on: Boolean = isOn) = runCatching {
        val t = qsTile ?: return@runCatching
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.updateTile()
    }

    /** Opens Android's page [intent] (a permission to give WuOS), the shade closed. */
    @SuppressLint("StartActivityAndCollapseDeprecated")
    protected fun openPage(intent: Intent) = runCatching {
        val i = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}

class TorchTile : ToolTile() {
    override val isOn get() = Torch.init(this).let { Torch.lit }
    override fun flip() {
        Torch.init(this)
        if (!Torch.available) return
        Torch.toggle(this)
    }
    override fun after(wasOn: Boolean) = if (Torch.available) !wasOn else false
}

class NightTile : ToolTile() {
    override val isOn get() = ToolsState.night
    override fun flip() {
        if (!ToolsState.night && !NightScreen.allowed(this)) {
            // Android's « par-dessus les autres applis » page for WuOS: once allowed, a touch here works.
            openPage(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        ToolsState.setNight(this, !ToolsState.night)
    }
}

class BoostTile : ToolTile() {
    override val isOn get() = ToolsState.boost
    override fun flip() = ToolsState.setBoost(this, !ToolsState.boost)
}

class ShieldTile : ToolTile() {
    override val isOn get() = ShieldState.running
    override fun flip() {
        if (ShieldState.running) return ShieldState.turnOff(this)
        // Android's consent first (its own dialog): once given, a touch here switches it on.
        val ask = ShieldState.consent(this)
        if (ask != null) {
            ShieldState.message = "Accepte la demande d'Android, puis touche à nouveau « Bouclier »."
            openPage(ask)
            return
        }
        ShieldState.turnOn(this)
    }
    override fun after(wasOn: Boolean) = !wasOn && ShieldState.consent(this) == null
}
