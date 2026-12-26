package app.chhuti

import android.content.res.AssetManager
import kotlinx.serialization.DeserializationStrategy

internal fun AssetManager.countryCatalog(bengali: Boolean = false) = CountryCatalog(
    list("countries").orEmpty().filter { it.endsWith(".json") && '/' !in it }.sorted().map { name ->
        val words = if (bengali) runCatching { text("countries/bn/$name") }.getOrNull() else null
        parseCountry(inBengali(text("countries/$name"), words))
    })

/** Files in destinations/ that hold no guides. */
internal val besideGuides = setOf("credits.json", "photos.json", "food.json")

internal fun AssetManager.atlas() = Atlas(list("destinations").orEmpty().filter { it.endsWith(".json") && it !in besideGuides }.sorted().map { parseDestination(text("destinations/$it")) })

internal fun AssetManager.content(bengali: Boolean): Content {
    fun <T> optional(path: String, type: DeserializationStrategy<T>): T? = runCatching { text(path) }.getOrNull()?.let { contentJson.decodeFromString(type, it) }
    val climate = optional("data/climate.json", ClimateFile.serializer())
    return Content(countryCatalog(bengali), atlas(), climate?.guides.orEmpty(), optional("data/prices.json", PricesFile.serializer()),
        optional("destinations/credits.json", kotlinx.serialization.builtins.MapSerializer(kotlinx.serialization.serializer<String>(), Credit.serializer())).orEmpty(),
        climate?.source.orEmpty(), optional("data/advice.json", AdviceFile.serializer()), gallery())
}

private fun AssetManager.text(path: String) = open(path).bufferedReader().use { it.readText() }
