package app.chhuti

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.IOException
import java.time.*
import java.util.Locale
import kotlin.math.roundToInt

/** [code] is the WMO weather code. */
internal data class ForecastDay(val date: String, val low: Int, val high: Int, val rain: Int?, val code: Int? = null, val sunrise: String = "", val sunset: String = "")
internal data class Forecast(val zone: ZoneId, val days: List<ForecastDay>)

internal fun parseForecast(data: JsonObject): Forecast {
    val daily = data["daily"] as? JsonObject ?: throw IOException("No forecast")
    val times = daily["time"] as? JsonArray ?: throw IOException("No forecast")
    val days = times.mapIndexedNotNull { i, value ->
        fun item(key: String) = ((daily[key] as? JsonArray)?.getOrNull(i) as? JsonPrimitive)
        fun number(key: String) = item(key)?.doubleOrNull?.roundToInt()
        val date = Dates.parseOrNull(value.jsonPrimitive.content) ?: return@mapIndexedNotNull null
        ForecastDay(Dates.format(date), number("temperature_2m_min") ?: return@mapIndexedNotNull null, number("temperature_2m_max") ?: return@mapIndexedNotNull null,
            number("precipitation_probability_max"), number("weather_code"),
            item("sunrise")?.contentOrNull.orEmpty().substringAfter('T', ""), item("sunset")?.contentOrNull.orEmpty().substringAfter('T', ""))
    }
    if (days.isEmpty()) throw IOException("No forecast")
    val zone = runCatching { ZoneId.of(data.valueOfField("timezone")) }.getOrElse { throw IOException("No time zone") }
    return Forecast(zone, days)
}

/** Forecasts stay in memory for an hour, so moving between screens doesn't ask again. */
internal class Weather(private val fetch: Fetch) {
    private val recent = LinkedHashMap<String, Pair<Instant, Forecast>>()

    suspend fun forecast(place: Place): Forecast {
        val key = "%.2f,%.2f".format(Locale.ROOT, place.lat, place.lon)
        synchronized(recent) { recent[key] }?.takeIf { it.first.plusSeconds(3600) > Instant.now() }?.let { return it.second }
        val (lat, lon) = key.split(',')
        val report = parseForecast(fetch("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&timezone=auto&forecast_days=16" +
            "&daily=temperature_2m_min,temperature_2m_max,precipitation_probability_max,weather_code,sunrise,sunset"))
        synchronized(recent) { recent[key] = Instant.now() to report; if (recent.size > 20) recent.remove(recent.keys.first()) }
        return report
    }
}

/** What a month is usually like: average daily high and low, and days with rain, over ten years of records. */
@Serializable
internal data class MonthlyWeather(val at: List<Double>, val high: List<Int>, val low: List<Int>, val rain: List<Int>, val mm: List<Int>)

@Serializable
internal data class ClimateFile(val source: String, val url: String, val years: String, val checkedOn: String, val guides: Map<String, MonthlyWeather>)

/** Everyday prices compared with Bangladesh. 2.0 means the same things cost about twice as much. */
@Serializable
internal data class PriceLevel(val level: Double, val year: Int)

@Serializable
internal data class PricesFile(val source: String, val url: String, val checkedOn: String, val comparedWith: String, val levels: Map<String, PriceLevel>)
