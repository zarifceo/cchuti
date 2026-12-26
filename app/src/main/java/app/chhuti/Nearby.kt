package app.chhuti

import java.io.IOException
import java.util.Locale
import kotlinx.serialization.json.*

/** What a traveller can look for around a place, as OpenStreetMap tags. */
internal enum class Category(vararg val tags: Pair<String, String>) {
    Sights("tourism" to "attraction|viewpoint|museum|gallery|zoo|aquarium|theme_park", "historic" to "castle|ruins|monument|archaeological_site|fort"),
    Restaurants("amenity" to "restaurant|fast_food|food_court"),
    Halal("diet:halal" to "yes|only"),
    Cafes("amenity" to "cafe|ice_cream"),
    Prayer("amenity" to "place_of_worship"),
    Activities("leisure" to "sports_centre|water_park|bowling_alley|escape_game|ice_rink|miniature_golf|amusement_arcade",
        "amenity" to "cinema|theatre|arts_centre|boat_rental|bicycle_rental", "tourism" to "theme_park|aquarium|zoo"),
    Outdoors("leisure" to "park|garden|nature_reserve", "natural" to "beach|peak|waterfall", "tourism" to "viewpoint"),
    Shopping("shop" to "mall|department_store|gift|supermarket", "amenity" to "marketplace"),
    Stays("tourism" to "hotel|hostel|guest_house|resort|motel|camp_site"),
    Essentials("amenity" to "pharmacy|hospital|bank|atm|clinic|toilets", "shop" to "convenience"),
}

/** [halal] and [stepFree] are what somebody recorded on the map. False means nothing is recorded, not that it isn't so. */
internal data class NearbySpot(val place: Place, val distance: Double, val hours: String?, val url: String, val halal: Boolean = false, val stepFree: Boolean = false)

internal data class NearbyRequest(val center: Place, val category: Category, val radius: Int) {
    init {
        require(center.lat in -90.0..90.0 && center.lon in -180.0..180.0 && radius in RADII)
    }

    fun query() = buildString {
        append("[out:json][timeout:12];(")
        for ((key, values) in category.tags) {
            append("""nwr(around:$radius,${center.lat},${center.lon})["$key"~"^($values)$"]["name"];""")
        }
        append(");out center 100;")
    }

    fun parse(json: String): List<NearbySpot> {
        val data = Json.parseToJsonElement(json).jsonObject
        if ("remark" in data) throw IOException("Incomplete place results")
        val elements = data["elements"] as? JsonArray ?: throw IOException("Missing places")
        return elements.mapNotNull { item ->
            val row = item as? JsonObject ?: return@mapNotNull null
            val type = row.text("type")
            if (type !in listOf("node","way","relation")) return@mapNotNull null
            val id = row["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val coordinates = row["center"] as? JsonObject ?: row
            val lat = coordinates["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val lon = coordinates["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
            val tags = row["tags"] as? JsonObject ?: return@mapNotNull null
            fun tag(k: String) = tags.text(k)?.trim()?.takeIf { it.isNotEmpty() }
            val name = tag("name:en") ?: tag("name") ?: return@mapNotNull null
            val kind = if (category == Category.Prayer) tag("religion") else listOf("amenity", "tourism", "shop", "leisure", "historic", "natural").firstNotNullOfOrNull(::tag)
            val address = listOfNotNull(tag("addr:housenumber"),tag("addr:street")).joinToString(" ").ifBlank { null }
            val summary = listOfNotNull(kind,tag("cuisine"),address).joinToString(" · ").replace('_',' ').replace(";",", ")
            val place = Place(name,summary,lat,lon)
            val distance = center.distance(place)
            if (distance * 1000 > radius) return@mapNotNull null
            NearbySpot(place,distance,tag("opening_hours"),"https://www.openstreetmap.org/$type/$id",
                halal = tag("diet:halal") in setOf("yes", "only"), stepFree = tag("wheelchair") == "yes")
        }.distinctBy { it.url }.sortedBy { it.distance }.take(25)
    }

    /** The same question for Google Maps, when the free service is busy. */
    val words get() = when (category) {
        Category.Halal -> "halal food"
        Category.Prayer -> "mosque or temple"
        else -> category.name.lowercase(Locale.ROOT)
    }

    companion object { val RADII = listOf(500, 1500, 3000) }
}

internal suspend fun nearbyPlaces(request: NearbyRequest): List<NearbySpot> =
    try { request.parse(fetchBytes("https://overpass-api.de/api/interpreter?data=${request.query().webQuery()}", 18_000).decodeToString()) }
    catch (e: IllegalArgumentException) { throw IOException("Unexpected answer", e) }
