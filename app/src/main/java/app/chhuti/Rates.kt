package app.chhuti

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant

internal val currencies = listOf("BDT","JPY","USD","THB","MYR","NPR","SGD","EUR","GBP","TRY","MVR","INR","AED",
    "IDR","VND","LKR","CNY","KRW","AUD","CAD","SAR","HKD","CHF","PHP","EGP","QAR","NZD","PKR","BHD","OMR","KWD",
    "BTN","KHR","LAK","TWD","MAD","GEL","AZN")

/** An amount at a rate, to two decimals. */
internal fun converted(amount: String, rate: String): String? {
    val by = Money.parse(rate)?.takeIf { it.signum() > 0 } ?: return null
    return (Money.parse(amount) ?: return null).multiply(by).setScale(2, RoundingMode.HALF_UP).toPlainString()
}

internal data class Rates(val updated: String, val values: Map<String, BigDecimal>) {
    /** How much of [to] one unit of [from] buys. */
    fun quote(from: String, to: String): String? {
        val source = values[from]?.takeIf { it.signum() > 0 } ?: return null
        val target = values[to]?.takeIf { it.signum() > 0 } ?: return null
        return target.divide(source, 12, RoundingMode.HALF_UP).round(java.math.MathContext(6)).stripTrailingZeros().toPlainString()
    }

    /** Taka for one unit of every currency. */
    val taka: Map<String, BigDecimal> by lazy { values.keys.mapNotNull { code -> quote(code, "BDT")?.let { code to it.toBigDecimal() } }.toMap() }
}

internal fun parseRates(data: JsonObject): Rates {
    if (data.valueOfField("result") != "success" || data.valueOfField("base_code") != "BDT") throw IOException("No rates")
    val values = data["rates"] as? JsonObject ?: throw IOException("No rates")
    return Rates(data.valueOfField("time_last_update_utc"),
        currencies.mapNotNull { code -> values.valueOfField(code).toBigDecimalOrNull()?.let { code to it } }.toMap())
}

/** Reference rates, kept on the phone so that the last known ones still work without a connection. */
internal class RateTable(private val cache: File, private val fetch: suspend (String) -> JsonObject = ::fetchData) {
    @Volatile private var held: Rates? = null
    @Volatile private var at: Instant = Instant.EPOCH

    /** The newest table on the phone, however old. */
    fun known(): Rates? = held ?: runCatching { parseRates(tripJson.parseToJsonElement(cache.readText()).jsonObject) }.getOrNull()?.also {
        held = it
        at = Instant.ofEpochMilli(cache.lastModified())
    }

    suspend fun latest(): Rates {
        known()?.takeIf { at.plusSeconds(6 * 3600) > Instant.now() }?.let { return it }
        val data = fetch("https://open.er-api.com/v6/latest/BDT")
        val table = parseRates(data)
        runCatching { cache.writeText(data.toString()) }
        held = table
        at = Instant.now()
        return table
    }
}
