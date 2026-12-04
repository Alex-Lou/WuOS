package app.wuos.call

import android.telecom.Call

/** The words of the call screen (plain Kotlin, tested: CallTextTest). */
object CallText {
    fun state(state: Int): String = when (state) {
        Call.STATE_RINGING -> "Appel entrant"
        Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_NEW, Call.STATE_SELECT_PHONE_ACCOUNT -> "Appel en cours…"
        Call.STATE_ACTIVE -> "En communication"
        Call.STATE_HOLDING -> "En attente"
        Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> "Appel terminé"
        else -> ""
    }

    /** « 0:07 », « 12:34 », « 1:02:03 ». */
    fun duration(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }
}
