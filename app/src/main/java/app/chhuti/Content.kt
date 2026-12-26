package app.chhuti

import kotlinx.serialization.json.*

internal val contentJson = Json { ignoreUnknownKeys = true }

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
    val gallery: Gallery = Gallery(),
) {
    fun country(id: String?) = catalog.get(id)
    fun rulesFor(trip: Trip): CountryFile? = catalog.get(trip.mainCountry(atlas))
}
