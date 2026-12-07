package app.wuos.weather

import kotlinx.serialization.Serializable

/*
 * The weather's settings, kept in Prefs: plain data, nothing of Android (WuPad shares Prefs.kt, and this with it).
 */

/** A town chosen in Personnaliser (Open-Meteo's geocoding): where to ask the weather for. */
@Serializable
data class Town(
    val name: String,
    val lat: Double,
    val lon: Double,
    val country: String = "",
    val countryCode: String = "",
    /** Its region (Open-Meteo's admin1: « Canarias », « Corse »…), for guessing an island. */
    val region: String = "",
    val subRegion: String = "",
)

/** Land or island: guessed from the town, or chosen. */
enum class Landscape { AUTO, LAND, ISLAND }

/** The weather's settings (Personnaliser › Widgets › Météo). Off until switched on. */
@Serializable
data class WeatherPrefs(
    val on: Boolean = false,
    val town: Town? = null,
    val landscape: Landscape = Landscape.AUTO,
    val pixel: Boolean = false,
)
