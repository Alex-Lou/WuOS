package app.wuos.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KdeTest {
    @Test fun identityIsOneLineOfJson() {
        val line = Kde.identity("abcdef0123456789abcdef0123456789", "WuOS · Pixel", 1716)
        assertTrue(line.endsWith("\n") && line.count { it == '\n' } == 1)
        val peer = Kde.peer(Kde.parse(line)!!)!!
        assertEquals("abcdef0123456789abcdef0123456789", peer.id)
        assertEquals("WuOS · Pixel", peer.name)
        assertEquals(8, peer.version)
        assertEquals(1716, peer.tcpPort)
    }

    @Test fun pairCarriesTheTime() {
        val body = Json.parseToJsonElement(Kde.pair(true, 1_700_000_000)).jsonObject["body"]!!.jsonObject
        assertEquals("true", body["pair"]!!.jsonPrimitive.content)
        assertEquals(1_700_000_000, body["timestamp"]!!.jsonPrimitive.int)
        assertNull(Json.parseToJsonElement(Kde.pair(false)).jsonObject["body"]!!.jsonObject["timestamp"])
    }

    @Test fun readsWhatThePcSends() {
        // As KDE Connect 23.08 sent them (ids as strings, commandList a JSON string).
        val run = Kde.parse("""{"body":{"canAddCommand":true,"commandList":"{\"a1\":{\"name\":\"Verrouiller\",\"command\":\"lock\"}}"},"id":"1","type":"kdeconnect.runcommand"}""")!!
        assertEquals(listOf("a1" to "Verrouiller"), Kde.commands(run.body))
        val empty = Kde.parse("""{"body":{"canAddCommand":true,"commandList":"{}"},"id":"1","type":"kdeconnect.runcommand"}""")!!
        assertEquals(emptyList<Pair<String, String>>(), Kde.commands(empty.body))

        val list = Kde.parse("""{"body":{"playerList":["Spotify","VLC"]},"id":1,"type":"kdeconnect.mpris"}""")!!
        assertEquals(listOf("Spotify", "VLC"), Kde.players(list.body))
        val first = Kde.playing(Kde.parse("""{"body":{"player":"VLC","title":"Song","isPlaying":true,"volume":40},"type":"kdeconnect.mpris"}""")!!.body, null)!!
        assertEquals(Kde.Playing("VLC", "Song", "", true, 40), first)
        // Only what changed comes next: the rest is kept.
        val next = Kde.playing(Kde.parse("""{"body":{"player":"VLC","isPlaying":false},"type":"kdeconnect.mpris"}""")!!.body, first)!!
        assertEquals(first.copy(playing = false), next)
    }

    @Test fun notAPacket() {
        assertNull(Kde.parse("hello"))
        assertNull(Kde.peer(Kde.parse("""{"type":"kdeconnect.identity","body":{}}""")!!))
    }

    @Test fun keyCombosCarryOnlyTheModifiersPressed() {
        val copy = Kde.keyBody(text = "c", ctrl = true)
        assertEquals("""{"key":"c","ctrl":true}""", copy.toString())
        val esc = Kde.keyBody(key = Kde.Key.ESCAPE)
        assertEquals("""{"specialKey":14}""", esc.toString())
        val all = Kde.keyBody(text = "a", ctrl = true, alt = true, shift = true, win = true)
        assertEquals("""{"key":"a","ctrl":true,"alt":true,"shift":true,"super":true}""", all.toString())
    }

    @Test fun keyframeAsksWithAnEmptyBody() {
        val p = Kde.parse(Kde.packet(Kde.KEYFRAME))!!
        assertEquals("wulink.keyframe", p.type)
        assertTrue(p.body.isEmpty())
    }
}
