package app.wuos.weather

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * The weather's own logic, pure Kotlin (tested): what the forecast's codes mean for the little world,
 * whether a town is on an island, and the gentle line under the window. No network here ([Forecasts]).
 */

/** What the little world shows: as in the scene (assets/meteo/). */
enum class Kind(val id: String) { SUN("sun"), CLOUDS("clouds"), RAIN("rain"), SNOW("snow"), WIND("wind"), FOG("fog"), STORM("storm") }

/** One hour of the forecast, in the town's own time. */
@Serializable
data class Hour(val time: String, val code: Int, val temp: Double, val wind: Double)

object Weather {
    /** WMO weather code (and the wind, km/h) → the world's weather. A strong wind wins over a calm sky. */
    fun kind(code: Int, wind: Double = 0.0): Kind = when (code) {
        in 95..99 -> Kind.STORM
        in 71..77, 85, 86 -> Kind.SNOW
        in 51..67, in 80..82 -> Kind.RAIN
        45, 48 -> Kind.FOG
        else -> when {
            wind >= 40 -> Kind.WIND
            code >= 2 -> Kind.CLOUDS
            else -> Kind.SUN
        }
    }

    // Islands and archipelagos: their regions (any language Open-Meteo answers in), and small island countries.
    private val ISLAND_REGIONS = listOf(
        "canari", "canarias", "balear", "corse", "corsica", "sicil", "sardegna", "sardaigne", "sardinia", "madeira", "madère",
        "açores", "acores", "azores", "réunion", "reunion", "guadeloupe", "martinique", "mayotte", "polynésie", "polynesia",
        "nouvelle-calédonie", "new caledonia", "wallis", "saint-barthélemy", "saint-martin", "saint-pierre", "hawaii", "hawaï",
        "crète", "crete", "kriti", "ionian", "ionie", "aegean", "égée", "notio aigaio", "voreio aigaio", "jersey", "guernsey", "isle of man",
        "orkney", "shetland", "gotland", "åland", "aland", "bornholm", "capri", "ischia", "elba", "elbe", "puerto rico", "porto rico",
        "tasmania", "tasmanie", "zanzibar", "bali", "okinawa",
    )
    private val ISLAND_COUNTRIES = setOf(
        "MT", "CY", "IS", "MU", "SC", "MV", "JM", "BB", "BS", "TT", "LC", "VC", "GD", "AG", "KN", "DM", "CU", "DO", "HT",
        "FJ", "WS", "TO", "VU", "SB", "KI", "TV", "NR", "PW", "FM", "MH", "CV", "ST", "KM", "BH", "SG", "BN", "TL", "LK",
        "NZ", "IE", "BM", "KY", "TC", "VG", "VI", "AW", "CW", "SX", "BQ", "MS", "AI", "FO", "GL", "PF", "NC", "WF", "RE", "GP", "MQ", "YT", "PM", "BL", "MF",
    )

    /** Is the town on an island (a small world in the ocean)? Guessed from its region and its country; [Landscape] decides if chosen. */
    fun isIsland(town: Town?, landscape: Landscape): Boolean = when (landscape) {
        Landscape.ISLAND -> true
        Landscape.LAND -> false
        Landscape.AUTO -> town != null && (
            town.countryCode.uppercase() in ISLAND_COUNTRIES ||
                listOf(town.region, town.subRegion, town.name).any { r -> val s = r.lowercase(); ISLAND_REGIONS.any { it in s } }
            )
    }

    /**
     * The line under the window, in words, not numbers: what it's like at [hour] (index into [hours]),
     * or the rain coming later today. [night]: no sun now.
     */
    fun line(hours: List<Hour>, hour: Int, night: Boolean): String {
        val now = hours.getOrNull(hour) ?: return "La météo arrive…"
        val k = kind(now.code, now.wind)
        if (k != Kind.RAIN && k != Kind.STORM) {
            val today = now.time.take(10)
            val rain = hours.drop(hour + 1).takeWhile { it.time.startsWith(today) }.firstOrNull { kind(it.code, it.wind).let { x -> x == Kind.RAIN || x == Kind.STORM } }
            if (rain != null) return "Pluie vers ${rain.time.substring(11, 13).toInt()} h, prends ton parapluie ☂"
        }
        return when (k) {
            Kind.SUN -> if (night) "Nuit claire" else "Grand soleil"
            Kind.CLOUDS -> "Ciel voilé, tout doux"
            Kind.RAIN -> "Il pleut, prends ton parapluie ☂"
            Kind.SNOW -> "Il neige !"
            Kind.WIND -> "Ça souffle fort, prends ton écharpe"
            Kind.FOG -> "Brouillard doux"
            Kind.STORM -> "Orage : reste au chaud"
        }
    }

    fun degrees(t: Double): String = "${t.roundToInt()}°"
}
