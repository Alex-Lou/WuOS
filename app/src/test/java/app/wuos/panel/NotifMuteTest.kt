package app.wuos.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotifMuteTest {
    private val own = "app.wuos"

    @Test fun anotherAppByItsPackage() {
        assertEquals("app.lumo", NotifMute.keyOf("app.lumo", "playback", own))
        assertEquals("com.memocat.messenger", NotifMute.keyOf("com.memocat.messenger", "", own))
    }

    @Test fun wuosOwnByChannel() {
        assertEquals(NotifMute.MESSAGES, NotifMute.keyOf(own, "messages", own))
        assertEquals(NotifMute.MESSAGES, NotifMute.keyOf(own, "messages_mms", own))
        assertEquals(NotifMute.MAIL, NotifMute.keyOf(own, "mail", own))
        assertEquals(NotifMute.VOICE, NotifMute.keyOf(own, "voice_wuos", own))
        assertEquals(NotifMute.BUBBLE, NotifMute.keyOf(own, "claude_bubble_wuos", own))
    }

    @Test fun callsNeverOff() {
        assertNull(NotifMute.keyOf(own, "ringing", own))
        assertNull(NotifMute.keyOf(own, "", own))
    }

    @Test fun everyOwnSourceHasItsKey() {
        assertEquals(setOf(NotifMute.MESSAGES, NotifMute.MAIL, NotifMute.VOICE, NotifMute.BUBBLE), NotifMute.own.map { it.key }.toSet())
    }
}
