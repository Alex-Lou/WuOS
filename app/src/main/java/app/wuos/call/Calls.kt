package app.wuos.call

import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The calls Android hands to WuOS (once WuOS is the phone app), for the call
 * screen: the one shown first is the ringing one, else the active, else the
 * others. Changed on the main thread only (Android's callbacks come there).
 */
object Calls {
    var list by mutableStateOf<List<Call>>(emptyList()); private set
    /** Counts every change of a call (state, details): the screen reads it to follow. */
    var changes by mutableIntStateOf(0); private set
    var audio by mutableStateOf<CallAudioState?>(null)
    internal var service: WuCallService? = null

    private val follow = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) { changes++; CallNotifications.update() }
        override fun onDetailsChanged(call: Call, details: Call.Details) { changes++ }
    }

    internal fun add(call: Call) { call.registerCallback(follow); list = list + call; changes++ }
    internal fun remove(call: Call) { call.unregisterCallback(follow); list = list - call; changes++ }

    fun stateOf(call: Call): Int = if (Build.VERSION.SDK_INT >= 31) call.details.state else @Suppress("DEPRECATION") call.state

    fun number(call: Call): String = call.details?.handle?.schemeSpecificPart.orEmpty()

    /** The call to show: ringing first, then active, then any. */
    val main: Call? get() = list.firstOrNull { stateOf(it) == Call.STATE_RINGING }
        ?: list.firstOrNull { stateOf(it) == Call.STATE_ACTIVE } ?: list.firstOrNull()

    fun answer(call: Call) = call.answer(VideoProfile.STATE_AUDIO_ONLY)
    fun decline(call: Call) = call.reject(false, null)
    fun hangUp(call: Call) = if (stateOf(call) == Call.STATE_RINGING) decline(call) else call.disconnect()

    fun setMuted(on: Boolean) = service?.setMuted(on)

    @Suppress("DEPRECATION")
    fun setSpeaker(on: Boolean) = service?.setAudioRoute(if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_WIRED_OR_EARPIECE)

    val muted get() = audio?.isMuted == true
    val speaker get() = audio?.route == CallAudioState.ROUTE_SPEAKER

    /** A keypad touch during a call (a menu « press 1 »…). */
    fun tone(call: Call, key: Char) { call.playDtmfTone(key); call.stopDtmfTone() }
}
