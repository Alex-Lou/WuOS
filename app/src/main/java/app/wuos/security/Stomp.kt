package app.wuos.security

/**
 * STOMP 1.2 frames, written and read (the live link to MemoCat goes over a
 * plain WebSocket, no SockJS). A frame: its command, its headers, a blank
 * line, its body, then a NUL. A lone new line is a heart-beat.
 */
object Stomp {
    data class Frame(val command: String, val headers: Map<String, String>, val body: String)

    fun frame(command: String, headers: Map<String, String>, body: String = ""): String = buildString {
        append(command).append('\n')
        for ((k, v) in headers) append(if (command == "CONNECT") k else escape(k)).append(':').append(if (command == "CONNECT") v else escape(v)).append('\n')
        append('\n').append(body).append('\u0000')
    }

    fun connect(host: String, token: String) = frame(
        "CONNECT",
        linkedMapOf("accept-version" to "1.2", "host" to host, "Authorization" to "Bearer $token", "heart-beat" to "10000,30000"),
    )

    fun subscribe(id: String, destination: String) = frame("SUBSCRIBE", linkedMapOf("id" to id, "destination" to destination, "ack" to "auto"))

    /** The frames in a WebSocket message (heart-beats left out). */
    fun parse(text: String): List<Frame> = text.split('\u0000').mapNotNull { raw ->
        val chunk = raw.trimStart('\n', '\r')
        if (chunk.isEmpty()) return@mapNotNull null
        val split = chunk.indexOf("\n\n").let { if (it < 0) chunk.length else it }
        val head = chunk.substring(0, split).lines().map { it.trimEnd('\r') }
        val body = if (split + 2 <= chunk.length) chunk.substring(split + 2) else ""
        val command = head.firstOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val headers = LinkedHashMap<String, String>()
        for (line in head.drop(1)) {
            val c = line.indexOf(':')
            if (c > 0) {
                val k = unescape(line.substring(0, c))
                // The first value of a repeated header counts.
                if (k !in headers) headers[k] = unescape(line.substring(c + 1))
            }
        }
        Frame(command, headers, body)
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n").replace(":", "\\c")

    private fun unescape(s: String): String {
        if ('\\' !in s) return s
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                out.append(when (s[i + 1]) { 'n' -> '\n'; 'r' -> '\r'; 'c' -> ':'; else -> s[i + 1] })
                i += 2
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }
}
