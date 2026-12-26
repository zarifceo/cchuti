package app.chhuti

import android.content.*
import android.provider.CalendarContract
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.net.URL
import java.time.*

internal val currencies = listOf("BDT","JPY","USD","THB","MYR","NPR","SGD","EUR","GBP","TRY","MVR","INR","AED",
    "IDR","VND","LKR","CNY","KRW","AUD","CAD","SAR","HKD","CHF","PHP","EGP","QAR","NZD","PKR","BHD","OMR","KWD")

internal fun converted(amount: String, rate: String): String? {
    val decimal = Regex("[0-9]{1,13}([.][0-9]{1,10})?")
    if (!amount.matches(decimal) || !rate.matches(decimal) || rate.toBigDecimal().signum() <= 0) return null
    return amount.toBigDecimal().multiply(rate.toBigDecimal()).setScale(2,RoundingMode.HALF_UP).toPlainString()
}

internal data class Rates(val updated: String, val values: Map<String,BigDecimal>) {
    fun quote(from: String,to: String): String? {
        val source = values[from] ?: return null
        val target = values[to] ?: return null
        if (source.signum() <= 0 || target.signum() <= 0) return null
        return target.divide(source,10,RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }
}
internal fun parseRates(data: JsonObject): Rates {
    require(data.valueOfField("result") == "success" && data.valueOfField("base_code") == "BDT")
    val values = data.getValue("rates").jsonObject
    return Rates(data.valueOfField("time_last_update_utc"),currencies.mapNotNull { code ->
        values.valueOfField(code).toBigDecimalOrNull()?.let { code to it }
    }.toMap())
}

internal data class ForecastDay(val date: String, val low: Int, val high: Int, val rain: Int?)
internal data class Forecast(val zone: ZoneId, val days: List<ForecastDay>)
internal fun parseForecast(data: JsonObject): Forecast {
    val daily = data.getValue("daily").jsonObject
    val days = daily.getValue("time").jsonArray.mapIndexedNotNull { i, value ->
        fun number(key: String) = (daily[key] as? JsonArray)?.getOrNull(i)?.jsonPrimitive?.doubleOrNull?.toInt()
        val low = number("temperature_2m_min") ?: return@mapIndexedNotNull null
        val high = number("temperature_2m_max") ?: return@mapIndexedNotNull null
        ForecastDay(LocalDate.parse(value.jsonPrimitive.content).toString(),low,high,number("precipitation_probability_max"))
    }
    require(days.isNotEmpty())
    return Forecast(ZoneId.of(data.valueOfField("timezone")),days)
}

internal suspend fun fetchData(url: String): JsonObject = withContext(Dispatchers.IO) {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.connectTimeout = 6000
        conn.readTimeout = 8500
        conn.setRequestProperty("User-Agent","Chhuti/3.2 (https://github.com/zarifceo/cchuti)")
        if (conn.responseCode != 200) throw IOException()
        conn.inputStream.bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }
    } finally { conn.disconnect() }
}

internal suspend fun weather(place: Place) = parseForecast(fetchData(
    "https://api.open-meteo.com/v1/forecast?latitude=${place.lat}&longitude=${place.lon}" +
        "&timezone=auto&forecast_days=7&daily=temperature_2m_min,temperature_2m_max,precipitation_probability_max"
))

@Volatile private var lastRates: Pair<Instant,Rates>? = null
internal suspend fun dailyRates(): Rates {
    lastRates?.takeIf { it.first.plusSeconds(3600) > Instant.now() }?.let { return it.second }
    return parseRates(fetchData("https://open.er-api.com/v6/latest/BDT")).also { lastRates = Instant.now() to it }
}

internal fun calendarDraft(date: String, title: String, location: String = ""): Intent {
    val start = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    return Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE,title)
        .putExtra(CalendarContract.Events.EVENT_LOCATION,location)
        .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY,true)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,start)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME,start + 86400000L)
}
internal fun Context.launchDraft(intent: Intent) {
    try { startActivity(intent) }
    catch (_: ActivityNotFoundException) { Toast.makeText(this,"No compatible app installed.",Toast.LENGTH_LONG).show() }
}
