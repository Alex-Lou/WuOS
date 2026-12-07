package app.wuos.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * The words of KDE Connect (kdeconnect.kde.org, its open protocol), so that
 * the PC needs nothing of ours: one JSON packet per line, over TLS.
 * Checked against KDE Connect 23.08 (protocol 7); protocol 8 (the newer
 * versions, Windows included) adds the identity sent again inside TLS and
 * a time in the pair request, which a version 7 takes too.
 * Without Android: tested on its own (KdeTest).
 */
object Kde {
    /** Where KDE Connect listens (UDP for « who is there », TCP for the link). */
    const val PORT = 1716
    const val PORT_MAX = 1764
    const val VERSION = 8

    const val IDENTITY = "kdeconnect.identity"
    const val PAIR = "kdeconnect.pair"
    const val PING = "kdeconnect.ping"
    const val MOUSE = "kdeconnect.mousepad.request"
    const val MPRIS = "kdeconnect.mpris"
    const val MPRIS_REQUEST = "kdeconnect.mpris.request"
    const val RUN = "kdeconnect.runcommand"
    const val RUN_REQUEST = "kdeconnect.runcommand.request"

    /** WuLink's own (our program on the PC): its screen as video, the pointer put at a place. */
    const val SCREEN = "wulink.screen"
    const val SCREEN_REQUEST = "wulink.screen.request"
    const val POINTER = "wulink.pointer"
    /** WuLink on or off: we ask { on }, it says { on } (kept on the PC, even after a restart). */
    const val POWER = "wulink.power"
    const val STATE = "wulink.state"
    /** « Send me a whole picture now » (empty body): when the video starts or after an error. */
    const val KEYFRAME = "wulink.keyframe"

    /** What we take from the PC, and what we send it. */
    private val IN = listOf(PING, MPRIS, RUN, SCREEN, STATE)
    private val OUT = listOf(PING, MOUSE, MPRIS_REQUEST, RUN_REQUEST, SCREEN_REQUEST, POINTER, POWER, KEYFRAME)

    /** The keys that are not letters (KDE Connect's own numbers). */
    object Key {
        const val BACKSPACE = 1
        const val TAB = 2
        const val LEFT = 4
        const val UP = 5
        const val RIGHT = 6
        const val DOWN = 7
        const val PAGE_UP = 8
        const val PAGE_DOWN = 9
        const val HOME = 10
        const val END = 11
        const val ENTER = 12
        const val DELETE = 13
        const val ESCAPE = 14
    }

    /**
     * The body of a key with modifiers (Ctrl, Alt, Shift, Win): a letter in
     * [text] or a special [key]. Only the modifiers pressed are written.
     */
    fun keyBody(text: String? = null, key: Int? = null, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false, win: Boolean = false) =
        buildJsonObject {
            if (text != null) put("key", text)
            if (key != null) put("specialKey", key)
            if (ctrl) put("ctrl", true)
            if (alt) put("alt", true)
            if (shift) put("shift", true)
            if (win) put("super", true)
        }

    class Packet(val type: String, val body: JsonObject)

    fun packet(type: String, body: JsonObject, now: Long = System.currentTimeMillis()): String =
        buildJsonObject { put("id", now); put("type", type); put("body", body) }.toString() + "\n"

    fun packet(type: String, vararg fields: Pair<String, Any>): String = packet(type, body(*fields))

    fun body(vararg fields: Pair<String, Any>) = buildJsonObject {
        for ((k, v) in fields) when (v) {
            is Boolean -> put(k, v)
            is Number -> put(k, v)
            else -> put(k, v.toString())
        }
    }

    fun identity(id: String, name: String, tcpPort: Int?): String = packet(IDENTITY, buildJsonObject {
        put("deviceId", id)
        put("deviceName", name)
        put("deviceType", "phone")
        put("protocolVersion", VERSION)
        putJsonArray("incomingCapabilities") { IN.forEach { add(JsonPrimitive(it)) } }
        putJsonArray("outgoingCapabilities") { OUT.forEach { add(JsonPrimitive(it)) } }
        if (tcpPort != null) put("tcpPort", tcpPort)
    })

    /** « Yes, let's pair » (or no, or unpair); the time is protocol 8's, a version 7 ignores it. */
    fun pair(yes: Boolean, nowSeconds: Long = System.currentTimeMillis() / 1000): String =
        if (yes) packet(PAIR, "pair" to true, "timestamp" to nowSeconds) else packet(PAIR, "pair" to false)

    /** A line read, or null if it is not a packet. */
    fun parse(line: String): Packet? = runCatching {
        val o = Json.parseToJsonElement(line).jsonObject
        Packet(o.getValue("type").jsonPrimitive.content, o["body"] as? JsonObject ?: JsonObject(emptyMap()))
    }.getOrNull()

    /** Who is on the other side, from its identity. */
    data class Peer(val id: String, val name: String, val version: Int, val tcpPort: Int?)

    fun peer(p: Packet): Peer? {
        if (p.type != IDENTITY) return null
        val id = p.body.text("deviceId")?.takeIf { it.isNotBlank() } ?: return null
        return Peer(id, p.body.text("deviceName") ?: id, p.body.int("protocolVersion") ?: 7, p.body.int("tcpPort"))
    }

    /** What a player on the PC plays now (all of it may be missing). */
    data class Playing(
        val player: String,
        val title: String = "",
        val artist: String = "",
        val playing: Boolean = false,
        val volume: Int? = null,
    )

    fun players(body: JsonObject): List<String>? =
        (body["playerList"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    /** The news of one player: [old] with what [body] says (the PC sends only what changed). */
    fun playing(body: JsonObject, old: Playing?): Playing? {
        val player = body.text("player") ?: return null
        val base = old?.takeIf { it.player == player } ?: Playing(player)
        return base.copy(
            title = body.text("title") ?: base.title,
            artist = body.text("artist") ?: base.artist,
            playing = body.bool("isPlaying") ?: base.playing,
            volume = body.int("volume") ?: base.volume,
        )
    }

    /** The PC's commands: (key, name), in its order. Sent as a JSON string in a string (or, by some, as an object). */
    fun commands(body: JsonObject): List<Pair<String, String>>? {
        val raw = body["commandList"] ?: return null
        val list = when (raw) {
            is JsonObject -> raw
            is JsonPrimitive -> runCatching { Json.parseToJsonElement(raw.content).jsonObject }.getOrNull()
            else -> null
        } ?: return emptyList()
        return list.mapNotNull { (key, v) -> (v as? JsonObject)?.text("name")?.let { key to it } }
    }

    /** Where WuLink sends its screen: a port of its own, and the video's size. */
    data class ScreenOffer(val port: Int, val width: Int, val height: Int)

    /** WuLink's { on }: true or false; null if not said. */
    fun on(body: JsonObject): Boolean? = (body["on"] as? JsonPrimitive)?.booleanOrNull

    fun screen(body: JsonObject): ScreenOffer? {
        val port = body.int("port") ?: return null
        val w = body.int("width") ?: return null
        val h = body.int("height") ?: return null
        return if (port > 0 && w > 0 && h > 0) ScreenOffer(port, w, h) else null
    }

    private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toInt() }
    private fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull
}
