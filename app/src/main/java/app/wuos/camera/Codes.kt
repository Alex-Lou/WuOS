package app.wuos.camera

/**
 * What a QR code (or a barcode) read by the scanner holds, sorted so the
 * scanner can offer the right button: a web address to open, a Wi-Fi network
 * to join, or anything else as text to copy. Pure logic (tested on the PC).
 */
sealed class Code {
    data class Url(val url: String) : Code()
    data class Wifi(val ssid: String, val password: String, val security: Security, val hidden: Boolean) : Code()
    data class Text(val text: String) : Code()

    /** WPA covers WPA/WPA2/WPA3 personal (« SAE » too); WEP is old but still met; OPEN has no password. */
    enum class Security { WPA, WEP, OPEN }

    companion object {
        /**
         * Sorts [raw]. Only http(s) addresses (or « www.… ») count as links: any other
         * scheme (intent:, javascript:, file:…) stays text, so a code can never make
         * the phone do more than open a web page.
         */
        fun of(raw: String): Code {
            val text = raw.trim()
            if (text.startsWith("WIFI:", ignoreCase = true)) return wifi(text) ?: Text(text)
            val noSpace = text.none { it.isWhitespace() }
            if (noSpace && (text.startsWith("http://", true) || text.startsWith("https://", true)) && text.length > 8) return Url(text)
            if (noSpace && text.startsWith("www.", true) && text.length > 4 && '.' in text.substring(4)) return Url("https://$text")
            return Text(text)
        }

        /**
         * A Wi-Fi code: « WIFI:T:WPA;S:name;P:password;H:true;; ». Fields in any order;
         * \ escapes ; , : " and \ inside a value. Null when there is no network name.
         */
        fun wifi(text: String): Wifi? {
            if (!text.startsWith("WIFI:", ignoreCase = true)) return null
            val fields = HashMap<String, String>()
            val part = StringBuilder()
            var escaped = false
            fun end() {
                val s = part.toString()
                part.clear()
                val colon = s.indexOf(':')
                if (colon > 0) fields.putIfAbsent(s.substring(0, colon).uppercase(), s.substring(colon + 1))
            }
            // The key is kept escaped-free; the value is read character by character so « \; » stays in it.
            for (c in text.substring(5)) {
                when {
                    escaped -> { part.append(c); escaped = false }
                    c == '\\' -> escaped = true
                    c == ';' -> end()
                    else -> part.append(c)
                }
            }
            if (part.isNotEmpty()) end()
            val ssid = unquote(fields["S"].orEmpty())
            if (ssid.isEmpty()) return null
            val type = fields["T"].orEmpty().uppercase()
            val password = unquote(fields["P"].orEmpty())
            val security = when {
                type == "WEP" -> Security.WEP
                type == "NOPASS" || (type.isEmpty() && password.isEmpty()) -> Security.OPEN
                else -> Security.WPA
            }
            return Wifi(ssid, if (security == Security.OPEN) "" else password, security, fields["H"].equals("true", ignoreCase = true))
        }

        /** Some generators put the value in quotes: « S:"Maison"; ». */
        private fun unquote(s: String) = if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) s.substring(1, s.length - 1) else s
    }
}

/**
 * The scanned page's four corners, in the photo's pixels: top-left, top-right,
 * bottom-right, bottom-left, as x,y pairs (8 numbers, in the order that
 * [android.graphics.Matrix.setPolyToPoly] takes them).
 */
object Corners {
    /** Where the corners start: a rectangle [margin] (a fraction of each side) inside the photo. */
    fun start(width: Float, height: Float, margin: Float = 0.1f): FloatArray {
        val mx = width * margin; val my = height * margin
        return floatArrayOf(mx, my, width - mx, my, width - mx, height - my, mx, height - my)
    }

    /**
     * The straightened page's size: its longest top/bottom edge by its longest
     * left/right edge, shrunk (same shape) so its long side is at most [max] px.
     */
    fun size(c: FloatArray, max: Int = 2400): Pair<Int, Int> {
        fun d(a: Int, b: Int) = Math.hypot((c[2 * a] - c[2 * b]).toDouble(), (c[2 * a + 1] - c[2 * b + 1]).toDouble())
        var w = maxOf(d(0, 1), d(3, 2)); var h = maxOf(d(0, 3), d(1, 2))
        val big = maxOf(w, h)
        if (big > max) { w = w * max / big; h = h * max / big }
        return maxOf(1, Math.round(w).toInt()) to maxOf(1, Math.round(h).toInt())
    }

    /** Where the corners go in the straightened page ([width] × [height]): its own four corners. */
    fun target(width: Int, height: Int) = floatArrayOf(0f, 0f, width.toFloat(), 0f, width.toFloat(), height.toFloat(), 0f, height.toFloat())

    /** Corner [i] moved to ([x], [y]), kept inside the photo. */
    fun moved(c: FloatArray, i: Int, x: Float, y: Float, width: Float, height: Float): FloatArray =
        c.copyOf().also { it[2 * i] = x.coerceIn(0f, width); it[2 * i + 1] = y.coerceIn(0f, height) }

    /** The corner nearest to ([x], [y]) within [reach] px, or -1. */
    fun nearest(c: FloatArray, x: Float, y: Float, reach: Float): Int {
        var best = -1; var bestD = reach * reach
        for (i in 0 until 4) {
            val dx = c[2 * i] - x; val dy = c[2 * i + 1] - y
            val d = dx * dx + dy * dy
            if (d <= bestD) { best = i; bestD = d }
        }
        return best
    }

    /**
     * A light « document » look: more contrast and a touch brighter, so paper goes
     * whiter and ink darker without losing colours (a 4×5 colour matrix).
     */
    fun documentLook(contrast: Float = 1.35f, lift: Float = 18f): FloatArray {
        val t = (1f - contrast) * 127.5f + lift
        return floatArrayOf(
            contrast, 0f, 0f, 0f, t,
            0f, contrast, 0f, 0f, t,
            0f, 0f, contrast, 0f, t,
            0f, 0f, 0f, 1f, 0f,
        )
    }
}
