package app.wuos.call

import android.telecom.Call
import org.junit.Assert.assertEquals
import org.junit.Test

class CallTextTest {
    @Test fun durations() {
        assertEquals("0:07", CallText.duration(7_400))
        assertEquals("12:34", CallText.duration((12 * 60 + 34) * 1000L))
        assertEquals("1:02:03", CallText.duration((3600 + 2 * 60 + 3) * 1000L))
        assertEquals("0:00", CallText.duration(-5))
    }

    @Test fun states() {
        assertEquals("Appel entrant", CallText.state(Call.STATE_RINGING))
        assertEquals("En attente", CallText.state(Call.STATE_HOLDING))
        assertEquals("Appel terminé", CallText.state(Call.STATE_DISCONNECTED))
    }
}
