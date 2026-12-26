package app.chhuti

import kotlinx.serialization.json.*
import java.io.IOException

/** Two to six decimal degrees, as copied from a map. */
private val coordinates = Regex("""\s*(-?\d{1,2}(?:\.\d+)?)\s*[,;\s]\s*(-?\d{1,3}(?:\.\d+)?)\s*""")

internal fun typedCoordinates(text: String): Place? {
    val (lat, lon) = coordinates.matchEntire(text.asciiDigits())?.destructured ?: return null
    val y = lat.toDouble()
    val x = lon.toDouble()
    return if (y in -90.0..90.0 && x in -180.0..180.0) Place("%.5f, %.5f".format(java.util.Locale.ROOT, y, x), "", y, x) else null
}

internal fun photonResults(data: JsonObject, countryFor: (String?) -> String? = { null }): List<Place> =
    (data["features"] as? JsonArray ?: throw IOException("Missing places")).objects().mapNotNull { feature ->
        val props = feature["properties"] as? JsonObject ?: return@mapNotNull null
        fun prop(key: String) = props.text(key)?.takeIf { it.isNotBlank() }
        val coords = (feature["geometry"] as? JsonObject)?.get("coordinates") as? JsonArray ?: return@mapNotNull null
        val lat = (coords.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        val lon = (coords.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
        val title = prop("name") ?: prop("street") ?: return@mapNotNull null
        val area = listOfNotNull(prop("city"), prop("state"), prop("country")).distinct().filterNot { it == title }.joinToString(", ")
        Place(title, area, lat, lon, countryFor(prop("countrycode")))
    }.distinctBy { listOf(it.name, it.area) }

/** Worldwide place search over OpenStreetMap data. */
internal suspend fun findPlaces(text: String, near: Place?, atlas: Atlas, fetch: Fetch): List<Place> {
    val bias = near?.let { "&lat=%.3f&lon=%.3f".format(java.util.Locale.ROOT, it.lat, it.lon) }.orEmpty()
    return photonResults(fetch("https://photon.komoot.io/api/?q=${text.trim().webQuery()}&lang=en&limit=12$bias"), atlas::countryForIso)
}
