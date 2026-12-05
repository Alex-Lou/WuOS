package app.wuos.phone

/**
 * What a number says by itself, worked out on the phone (nothing sent): its
 * country (and flag), the kind of line, whether it is in a range kept for
 * telemarketing (the ARCEP list), and how it reads (in pairs). Without
 * Android: tested on its own (NumbersTest).
 */
object Numbers {
    data class Country(val code: String, val name: String, val flag: String)

    /** What [read] found; [country] null: a short or local number, nothing to say. */
    data class Info(val country: Country?, val kind: String?, val telemarketing: Boolean)

    private val countries = listOf(
        Country("33", "France", "🇫🇷"), Country("32", "Belgique", "🇧🇪"), Country("41", "Suisse", "🇨🇭"),
        Country("352", "Luxembourg", "🇱🇺"), Country("1", "États-Unis / Canada", "🇺🇸"), Country("44", "Royaume-Uni", "🇬🇧"),
        Country("34", "Espagne", "🇪🇸"), Country("39", "Italie", "🇮🇹"), Country("49", "Allemagne", "🇩🇪"),
        Country("351", "Portugal", "🇵🇹"), Country("212", "Maroc", "🇲🇦"), Country("213", "Algérie", "🇩🇿"),
        Country("216", "Tunisie", "🇹🇳"), Country("262", "La Réunion", "🇷🇪"), Country("590", "Guadeloupe", "🇬🇵"),
        Country("596", "Martinique", "🇲🇶"),
    )
    private val FRANCE = countries[0]

    /** The regions of French landlines (01 to 05). */
    private val regions = mapOf('1' to "Île-de-France", '2' to "Nord-Ouest", '3' to "Nord-Est", '4' to "Sud-Est", '5' to "Sud-Ouest")

    /**
     * The ranges kept for telemarketing calls (ARCEP decision 2022-1583, since
     * 2023): 01 62, 01 63, 02 70, 02 71, 03 77, 03 78, 04 24, 04 25, 05 68,
     * 05 69, 09 48, 09 49; overseas 09 47 5 (Guadeloupe, Saint-Martin,
     * Saint-Barthélemy) and 09 47 6 (Guyane). Checked on arcep.fr. Written without the 0.
     */
    private val telemarketing = listOf("162", "163", "270", "271", "377", "378", "424", "425", "568", "569", "948", "949", "9475", "9476")

    /** The country code and the rest (without the national 0), or null for a short or local number. */
    private fun split(raw: String): Pair<Country, String>? {
        val digits = raw.filter { it.isDigit() }
        val intl = when {
            raw.trimStart().startsWith("+") -> digits
            digits.startsWith("00") -> digits.drop(2)
            digits.startsWith("0") && digits.length >= 2 -> return FRANCE to digits.drop(1)
            else -> return null
        }
        // The longest code first (352 before 35…, 1 last).
        for (n in 3 downTo 1) {
            if (intl.length < n) continue
            countries.firstOrNull { it.code == intl.take(n) }?.let { return it to intl.drop(n) }
        }
        return null
    }

    fun read(raw: String): Info {
        val (country, rest) = split(raw) ?: return Info(null, null, false)
        val kind = when (country.code) {
            "33" -> when {
                rest.isEmpty() -> null
                rest[0] == '6' || rest[0] == '7' -> "Mobile"
                rest[0] in regions -> "Fixe · " + regions.getValue(rest[0])
                rest[0] == '9' -> "Box internet"
                rest.startsWith("80") -> "Numéro gratuit"
                rest[0] == '8' && rest.length >= 2 -> "Numéro spécial, peut être payant"
                else -> null
            }
            "262", "590", "596" -> if (rest.startsWith("69")) "Mobile" else if (rest.isNotEmpty()) "Fixe" else null
            else -> null
        }
        val spam = country.code == "33" && telemarketing.any { rest.startsWith(it) }
        return Info(country, kind, spam)
    }

    /**
     * How [raw] reads while typed: « 06 12 34 56 78 », « +33 6 12 34 56 78 »,
     * other countries « +32 47 12 34 56 ». Anything else (*, #, short numbers): as typed.
     */
    fun format(raw: String): String {
        if (raw.any { it == '*' || it == '#' }) return raw
        val digits = raw.filter { it.isDigit() }
        val plus = raw.trimStart().startsWith("+")
        if (!plus && digits.startsWith("0") && !digits.startsWith("00")) return digits.chunked(2).joinToString(" ")
        val (country, rest) = (if (plus) split(raw) else null) ?: return raw
        val body = if (country.code == "33" && rest.isNotEmpty()) (listOf(rest.take(1)) + rest.drop(1).chunked(2)) else rest.chunked(2)
        return ("+" + country.code + " " + body.joinToString(" ")).trimEnd()
    }
}
