package app.wuos.call

import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import app.wuos.apps.Installed

/**
 * Android hands WuOS every call once WuOS is the phone app (Réglages →
 * Téléphone et messages): WuOS shows its own call screen. Android still rings
 * (with the contact's ringtone), writes the call log and does the call itself.
 */
class WuCallService : InCallService() {
    override fun onCallAdded(call: Call) {
        Calls.service = this
        Calls.add(call)
        CallNotifications.update(this)
        // Who calls (the contact's name), for the notification too.
        val number = Calls.number(call)
        Thread { CallerCache.lookup(applicationContext, number); android.os.Handler(mainLooper).post { CallNotifications.update(this) } }.start()
        // The call screen at once (Android lets the phone app open it, even locked).
        Installed.start(applicationContext, Intent(this, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onCallRemoved(call: Call) {
        Calls.remove(call)
        CallNotifications.update(this)
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        Calls.audio = audioState
    }

    override fun onDestroy() {
        if (Calls.service === this) Calls.service = null
        CallNotifications.update(this)
        super.onDestroy()
    }
}
