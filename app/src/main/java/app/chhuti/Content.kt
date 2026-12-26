package app.chhuti

import android.content.res.AssetManager
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.*

private val contentJson = Json { ignoreUnknownKeys = true }

internal fun parseCountry(text: String): CountryFile = contentJson.decodeFromString(CountryFile.serializer(), text)
internal fun parseDestination(text: String): DestinationFile = contentJson.decodeFromString(DestinationFile.serializer(), text)

/**
 * A country file with its text replaced by the reviewed Bengali text beside it. [words] has the same shape as the
 * English file but only holds text, so numbers, dates, links and switches always come from one place.
 */
internal fun inBengali(country: String, words: String?): String {
    if (words == null) return country
    fun merge(base: JsonElement, text: JsonElement?): JsonElement = when {
        base is JsonObject && text is JsonObject -> JsonObject(base.mapValues { (key, value) -> merge(value, text[key]) })
        base is JsonArray && text is JsonArray && base.size == text.size -> JsonArray(base.mapIndexed { i, value -> merge(value, text[i]) })
        base is JsonPrimitive && base.isString && text is JsonPrimitive && text.isString -> text
        else -> base
    }
    return merge(contentJson.parseToJsonElement(country), contentJson.parseToJsonElement(words)).toString()
}

/** Entry rules, one file per country. */
class CountryCatalog(val countries: List<CountryFile>) {
    fun get(id: String?): CountryFile? = countries.find { it.id == id }
}

/** Where a cover photo came from, as its licence asks us to say. */
@kotlinx.serialization.Serializable
internal data class Credit(val title: String, val artist: String, val license: String, val licenseUrl: String, val source: String)

/** What the UK government tells its own travellers about a country: the one official source of this kind that is open, dated data. */
@kotlinx.serialization.Serializable
internal data class TravelAdvice(val levels: List<String> = emptyList(), val reviewedOn: String, val url: String) {
    val wholeCountry get() = levels.any { it.endsWith("whole_country") }
}

@kotlinx.serialization.Serializable
internal data class AdviceFile(val source: String, val url: String, val checkedOn: String, val countries: Map<String, TravelAdvice>)

/** Everything bundled with the app, in one language. */
internal class Content(
    val catalog: CountryCatalog,
    val atlas: Atlas,
    val climate: Map<String, MonthlyWeather> = emptyMap(),
    val prices: PricesFile? = null,
    val credits: Map<String, Credit> = emptyMap(),
    val climateSource: String = "",
    val advice: AdviceFile? = null,
) {
    fun country(id: String?) = catalog.get(id)
    fun rulesFor(trip: Trip): CountryFile? = catalog.get(trip.mainCountry(atlas))
}

internal fun AssetManager.countryCatalog(bengali: Boolean = false) = CountryCatalog(
    list("countries").orEmpty().filter { it.endsWith(".json") }.sorted().map { name ->
        val words = if (bengali) runCatching { text("countries/bn/$name") }.getOrNull() else null
        parseCountry(inBengali(text("countries/$name"), words))
    })

internal fun AssetManager.atlas() = Atlas(list("destinations").orEmpty().filter { it.endsWith(".json") && it != "credits.json" }.sorted().map { parseDestination(text("destinations/$it")) })

internal fun AssetManager.content(bengali: Boolean): Content {
    fun <T> optional(path: String, type: DeserializationStrategy<T>): T? = runCatching { text(path) }.getOrNull()?.let { contentJson.decodeFromString(type, it) }
    val climate = optional("data/climate.json", ClimateFile.serializer())
    return Content(countryCatalog(bengali), atlas(), climate?.guides.orEmpty(), optional("data/prices.json", PricesFile.serializer()),
        optional("destinations/credits.json", kotlinx.serialization.builtins.MapSerializer(kotlinx.serialization.serializer<String>(), Credit.serializer())).orEmpty(),
        climate?.source.orEmpty(), optional("data/advice.json", AdviceFile.serializer()))
}

private fun AssetManager.text(path: String) = open(path).bufferedReader().use { it.readText() }
