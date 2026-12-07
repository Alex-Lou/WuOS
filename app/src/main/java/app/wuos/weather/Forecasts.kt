package app.wuos.weather

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The weather from Open-Meteo (free, no account, no key): a town by its name, and its next 48 hours.
 * Only the town's coordinates are sent (rounded to 0.01°), at most once an hour, and only while the
 * home is seen ([refresh]'s caller). Kept on the phone (weather.json) for when there is no network.
 */
object Forecasts {
    private const val API = "https://api.open-meteo.com/v1/forecast"
    private const val GEO = "https://geocoding-api.open-meteo.com/v1/search"
    private const val HOUR = 60 * 60 * 1000L
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class Forecast(val lat: Double, val lon: Double, val hours: List<Hour>, val utcOffset: Int, val fetchedAt: Long)

    private fun file(context: Context) = File(context.filesDir, "weather.json")

    fun cached(context: Context): Forecast? = runCatching { json.decodeFromString(Forecast.serializer(), file(context).readText()) }.getOrNull()

    /** The forecast for [town]: the kept one if under an hour old, else a fresh one (the kept one if the network fails). */
    suspend fun refresh(context: Context, town: Town): Forecast? {
        val kept = cached(context)?.takeIf { it.lat == r(town.lat) && it.lon == r(town.lon) }
        if (kept != null && System.currentTimeMillis() - kept.fetchedAt < HOUR) return kept
        val fresh = fetch(town) ?: return kept
        runCatching { file(context).writeText(json.encodeToString(Forecast.serializer(), fresh)) }
        return fresh
    }

    private fun r(v: Double) = Math.round(v * 100) / 100.0

    private suspend fun fetch(town: Town): Forecast? = withContext(Dispatchers.IO) {
        val lat = r(town.lat); val lon = r(town.lon)
        val text = get("$API?latitude=$lat&longitude=$lon&hourly=temperature_2m,weather_code,wind_speed_10m&forecast_days=2&timezone=auto") ?: return@withContext null
        runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            val h = o["hourly"]!!.jsonObject
            fun arr(k: String) = h[k]!!.jsonArray
            val times = arr("time"); val temps = arr("temperature_2m"); val codes = arr("weather_code"); val winds = arr("wind_speed_10m")
            val hours = times.indices.map { i ->
                Hour(times[i].jsonPrimitive.content, codes[i].jsonPrimitive.intOrNull ?: 0, temps[i].jsonPrimitive.doubleOrNull ?: 0.0, winds[i].jsonPrimitive.doubleOrNull ?: 0.0)
            }
            Forecast(lat, lon, hours, o["utc_offset_seconds"]?.jsonPrimitive?.intOrNull ?: 0, System.currentTimeMillis())
        }.getOrNull()
    }

    /** Towns by their name (French names first), for choosing one. Empty if none or no network. */
    suspend fun search(name: String): List<Town> = withContext(Dispatchers.IO) {
        val q = name.trim().take(60)
        if (q.length < 2) return@withContext emptyList()
        val text = get("$GEO?name=${URLEncoder.encode(q, "UTF-8")}&count=8&language=fr&format=json") ?: return@withContext emptyList()
        runCatching {
            (json.parseToJsonElement(text).jsonObject["results"] as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
                Town(s("name"), o["latitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null, o["longitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null,
                    s("country"), s("country_code"), s("admin1"), s("admin2"))
            }
        }.getOrDefault(emptyList())
    }

    /** The index of the town's current hour in [f]'s hours (their own local time). */
    fun nowIndex(f: Forecast, now: Long = System.currentTimeMillis()): Int {
        val local = java.time.Instant.ofEpochMilli(now + f.utcOffset * 1000L).atOffset(java.time.ZoneOffset.UTC)
        val key = "%04d-%02d-%02dT%02d".format(local.year, local.monthValue, local.dayOfMonth, local.hour)
        return f.hours.indexOfFirst { it.time.startsWith(key) }.coerceAtLeast(0)
    }

    /** The town's local hour as a fraction (14.5 = 14:30), for the sun and the moon. */
    fun localHour(f: Forecast, now: Long = System.currentTimeMillis()): Double {
        val s = ((now / 1000 + f.utcOffset) % 86400 + 86400) % 86400
        return s / 3600.0
    }

    private fun get(url: String): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "WuOS")
        try { if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null } finally { c.disconnect() }
    }.getOrNull()
}
