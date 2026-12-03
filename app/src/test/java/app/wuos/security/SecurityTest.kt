package app.wuos.security

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityTest {
    private val zone = ZoneId.of("Europe/Madrid")

    @Test fun theContractReadsAndUnknownThingsDoNotBreakIt() {
        val overview = SecurityJson.decodeFromString(Overview.serializer(), """
            {"state":"watch","summary":"11 essais repoussés en 24 h · 2 adresses bannies","lastEventAt":null,
             "last24h":{"success":3,"refused":9,"blocked":2},"repelled30d":47,
             "now":{"bannedIps":2,"lockedNames":1,"trustedDevices":null,"pendingRequests":null},
             "gates":[{"id":"tunnel","name":"Tunnel chiffré","detail":"HTTPS forcé","status":"on","figure":"actif"}],
             "somethingNew":{"x":1}}
        """)
        assertEquals("watch", overview.state)
        assertEquals(9, overview.last24h.refused)
        assertNull(overview.now.trustedDevices)
        assertEquals("Tunnel chiffré", overview.gates.single().name)

        val page = SecurityJson.decodeFromString(EventsPage.serializer(), """
            {"items":[{"id":1234,"at":"2026-12-03T19:42:10.123Z","kind":"SOMETHING_NEW","severity":"warning","result":"blocked",
              "door":"trap","username":"sam","account":null,"ip":"203.0.113.7","device":"Chrome sur Android","userAgent":"Mozilla/5.0",
              "detail":"piège /wp-login.php · récidive n°2"}],"nextBefore":1180}
        """)
        val e = page.items.single()
        assertEquals(1180L, page.nextBefore)
        assertNull(e.account)
        // A kind not known yet reads plainly from its result.
        assertEquals("Bloqué", Feed.kindName(e))
        assertEquals("Mot de passe refusé", Feed.kindName(e.copy(kind = "LOGIN_FAILED")))

        val bans = SecurityJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Ban.serializer()), """
            [{"ip":"198.51.100.66","bannedAt":"2026-12-03T10:00:00Z","until":null,"reason":"piège /wp-login.php",
              "failures":1,"attempts":3,"strikes":1,"active":true}]
        """)
        assertEquals("définitif", Feed.until(bans.single(), zone))
    }

    @Test fun livePushesApply() {
        val push = SecurityJson.decodeFromString(Push.serializer(), """{"type":"unban","data":{"ip":"1.2.3.4"}}""")
        val ip = SecurityJson.decodeFromJsonElement(Unban.serializer(), push.data).ip
        val bans = listOf(Ban("1.2.3.4"), Ban("5.6.7.8"))
        val after = Feed.withoutBan(bans, ip)
        assertFalse(after[0].active)
        assertTrue(after[1].active)
        // A ban again: at the top, once.
        assertEquals(listOf("1.2.3.4", "5.6.7.8"), Feed.withBan(after, Ban("1.2.3.4", strikes = 2)).map { it.ip })
    }

    @Test fun theJournalKeepsEachEventOnceNewestFirst() {
        val e = { id: Long -> Event(id, "2026-12-03T19:42:10Z") }
        assertEquals(listOf(5L, 4L, 3L, 1L), Feed.merge(listOf(e(4), e(3), e(1)), listOf(e(5), e(4))).map { it.id })
    }

    @Test fun howLongAgoReads() {
        val now = Instant.parse("2026-12-03T19:42:10Z")
        assertEquals("à l'instant", Feed.ago("2026-12-03T19:42:00Z", now, zone))
        assertEquals("il y a 4 min", Feed.ago("2026-12-03T19:38:00Z", now, zone))
        assertEquals("il y a 2 h", Feed.ago("2026-12-03T17:30:00Z", now, zone))
        assertEquals("hier · 23:10", Feed.ago("2026-12-02T22:10:00Z", now, zone))
        assertEquals("", Feed.ago("nonsense", now, zone))
    }

    @Test fun stompFramesGoAndCome() {
        val connect = Stomp.connect("memocat.fr", "abc.def")
        assertEquals("CONNECT\naccept-version:1.2\nhost:memocat.fr\nAuthorization:Bearer abc.def\nheart-beat:10000,30000\n\n\u0000", connect)
        assertTrue(Stomp.subscribe("security", "/user/queue/security").startsWith("SUBSCRIBE\nid:security\ndestination:/user/queue/security\n"))

        // A heart-beat, then two frames in one message.
        val frames = Stomp.parse("\nCONNECTED\nversion:1.2\nheart-beat:30000,10000\n\n\u0000\nMESSAGE\ndestination:/user/queue/security\ncontent-type:application/json\n\n{\"type\":\"event\"}\u0000")
        assertEquals(listOf("CONNECTED", "MESSAGE"), frames.map { it.command })
        assertEquals("1.2", frames[0].headers["version"])
        assertEquals("{\"type\":\"event\"}", frames[1].body)
        assertTrue(Stomp.parse("\n").isEmpty())
        // Escaped colons in a header.
        assertEquals("a:b", Stomp.parse("ERROR\nmessage:a\\cb\n\nboom\u0000").single().headers["message"])
    }
}
