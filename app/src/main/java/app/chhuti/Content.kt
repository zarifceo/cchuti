package app.chhuti

import android.content.res.AssetManager
import kotlinx.serialization.json.Json

private val contentJson = Json { ignoreUnknownKeys = true }

internal fun parseCountry(text: String): CountryFile = contentJson.decodeFromString(CountryFile.serializer(), text)
internal fun parseDestination(text: String): DestinationFile = contentJson.decodeFromString(DestinationFile.serializer(), text)

/** Entry rules, one file per country. */
class CountryCatalog(val countries: List<CountryFile>) {
    fun get(id: String?): CountryFile? = countries.find { it.id == id }
}

internal fun AssetManager.countryCatalog() = CountryCatalog(jsonFiles("countries").map(::parseCountry))
internal fun AssetManager.atlas() = Atlas(jsonFiles("destinations").map(::parseDestination))

private fun AssetManager.jsonFiles(folder: String): List<String> =
    list(folder).orEmpty().filter { it.endsWith(".json") && it != "credits.json" }.sorted()
        .map { name -> open("$folder/$name").bufferedReader().use { it.readText() } }
