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

class KdeAudioTest {
    private fun body(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun opusHeadIs19BytesInTheRightOrder() {
        val h = Kde.opusHead(2, 48000)
        assertEquals(19, h.size)
        assertEquals("OpusHead", String(h, 0, 8, Charsets.US_ASCII))
        assertEquals(1, h[8].toInt())
        assertEquals(2, h[9].toInt())
        assertEquals(0, h[10].toInt()); assertEquals(0, h[11].toInt()) // pre-skip
        assertEquals(48000, (h[12].toInt() and 255) or ((h[13].toInt() and 255) shl 8) or ((h[14].toInt() and 255) shl 16) or ((h[15].toInt() and 255) shl 24))
        assertEquals(0, h[16].toInt()); assertEquals(0, h[17].toInt()) // gain
        assertEquals(0, h[18].toInt()) // mapping
    }

    @Test fun timesAreLittleEndian() {
        assertEquals(List(8) { 0.toByte() }, Kde.nanos(0).toList())
        val pre = Kde.nanos(Kde.OPUS_PRE_ROLL_NS)
        assertEquals(8, pre.size)
        assertEquals(0x00, pre[0].toInt()); assertEquals(0xB4, pre[1].toInt() and 255); assertEquals(0xC4, pre[2].toInt() and 255); assertEquals(0x04, pre[3].toInt())
    }

    @Test fun readsTheOffer() {
        assertEquals(Kde.AudioOffer(5000, 48000, 2), Kde.audio(body("""{"port":5000,"rate":48000,"channels":2}""")))
        assertEquals(Kde.AudioOffer(5000, 48000, 2), Kde.audio(body("""{"port":5000}""")))
        assertNull(Kde.audio(body("""{"rate":48000}""")))
        assertNull(Kde.audio(body("""{"port":0}""")))
        assertNull(Kde.audio(body("""{"port":5000,"channels":6}""")))
    }

    @Test fun dropsOnlyWhenMoreThan100msWait() {
        assertEquals(0, Kde.queuedMs(1000, 0))
        assertEquals(100, Kde.queuedMs(1500, 300))
        assertTrue(!Kde.tooLate(100))
        assertTrue(Kde.tooLate(120))
    }

    @Test fun textFocusSaysOnOrOff() {
        assertEquals(true, Kde.textFocus(Kde.parse("""{"id":1,"type":"wulink.textfocus","body":{"on":true}}""")!!))
        assertEquals(false, Kde.textFocus(Kde.parse("""{"id":1,"type":"wulink.textfocus","body":{"on":false}}""")!!))
        assertNull(Kde.textFocus(Kde.parse("""{"id":1,"type":"wulink.textfocus","body":{}}""")!!))
        assertNull(Kde.textFocus(Kde.parse("""{"id":1,"type":"wulink.textfocus","body":{"on":"peut-être"}}""")!!))
        assertNull(Kde.textFocus(Kde.parse("""{"id":1,"type":"wulink.state","body":{"on":true}}""")!!))
        assertTrue(Kde.identity("a", "b", null).contains(Kde.TEXT_FOCUS))
    }

    @Test fun pointerMoveHasNoAction() {
        val body = Json.parseToJsonElement(Kde.packet(Kde.POINTER, "x" to 0.25f, "y" to 0.75f)).jsonObject["body"]!!.jsonObject
        assertEquals(setOf("x", "y"), body.keys)
    }
}
