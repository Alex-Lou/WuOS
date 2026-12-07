package app.wuos.panel

/**
 * The Bouclier's list of names to block (OISD « small »), pure Kotlin: read
 * leniently from the downloaded text, then asked « is this name blocked? ».
 * A name is blocked if it, or one of its parents, is listed (ads.example.com
 * blocks x.ads.example.com, not example.com nor badads.example.com); a lone
 * TLD (« com ») is never looked up, so a list can never block a whole TLD.
 */
class ShieldList(private val names: Set<String>) {
    val size get() = names.size

    fun blocks(name: String): Boolean {
        val n = clean(name) ?: return false
        if (within(n, ALLOWED)) return false
        return within(n, names)
    }

    companion object {
        /**
         * Never blocked, whatever the list says: Android's « is there internet? »
         * checks (else the phone would think it is offline), and what WuOS's own
         * updates use (WuOS is outside the tunnel anyway; this is a second belt).
         */
        val ALLOWED = setOf(
            "connectivitycheck.gstatic.com", "connectivitycheck.android.com", "clients3.google.com", "clients1.google.com",
            "www.google.com", "play.googleapis.com", "memocat.fr", "github.com", "objects.githubusercontent.com",
        )

        /** [n] or one of its parents (never the TLD alone) in [set]. */
        private fun within(n: String, set: Set<String>): Boolean {
            var at = n
            while (at.indexOf('.') > 0) {
                if (at in set) return true
                at = at.substringAfter('.')
            }
            return false
        }

        /**
         * The names of a list's text: one per line; comments (#, !), blank lines
         * and « *. » or « . » prefixes skipped; a hosts line (« 0.0.0.0 name »)
         * read as its name. Anything that is not a name is left out.
         */
        fun parse(text: CharSequence): HashSet<String> = parse(text.lineSequence())

        /** The same, line by line (the downloaded file, never read whole into one string). */
        fun parse(lines: Sequence<String>): HashSet<String> {
            val out = HashSet<String>(1 shl 16)
            for (raw in lines) {
                var line = raw.trim()
                if (line.isEmpty() || line[0] == '#' || line[0] == '!') continue
                line = line.substringBefore('#').trim()
                val parts = line.split(' ', '\t').filter { it.isNotEmpty() }
                line = if (parts.size >= 2 && parts[0].all { it.isDigit() || it == '.' || it == ':' }) parts[1] else parts.firstOrNull() ?: continue
                line = line.removePrefix("*.").removePrefix(".")
                clean(line)?.let { out.add(it) }
            }
            return out
        }

        /** [name] in lower case, without its final dot; null if it is not a name with at least one dot. */
        fun clean(name: String): String? {
            val n = name.trim().trimEnd('.').lowercase()
            if (n.indexOf('.') <= 0 || n.length > 253) return null
            if (!n.all { it.isLetterOrDigit() || it == '-' || it == '.' || it == '_' }) return null
            return n
        }
    }
}
