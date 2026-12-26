package app.chhuti

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

internal enum class Category(val label: String, vararg val tags: Pair<String,String>) {
    Sights("Attractions", "tourism" to "attraction|viewpoint|museum|gallery|zoo|aquarium|theme_park",
        "historic" to "castle|ruins|monument|archaeological_site|fort"),
    Activities("Activities", "leisure" to "sports_centre|water_park|bowling_alley|escape_game|ice_rink|miniature_golf|amusement_arcade",
        "amenity" to "cinema|theatre|arts_centre|boat_rental|bicycle_rental", "tourism" to "theme_park|aquarium|zoo"),
    Cafes("Cafés", "amenity" to "cafe|ice_cream"),
    Restaurants("Restaurants", "amenity" to "restaurant|fast_food|food_court"),
    Outdoors("Outdoors", "leisure" to "park|garden|nature_reserve", "natural" to "beach|peak|waterfall", "tourism" to "viewpoint"),
    Shopping("Shopping", "shop" to "mall|department_store|gift|supermarket", "amenity" to "marketplace"),
    Stays("Stays", "tourism" to "hotel|hostel|guest_house|resort|motel|camp_site"),
    Essentials("Essentials", "amenity" to "pharmacy|hospital|bank|atm|clinic", "shop" to "convenience")
}

internal data class NearbySpot(val place: Place, val distance: Double, val hours: String?, val url: String)

internal data class NearbyRequest(val center: Place, val category: Category, val radius: Int) {
    init {
        require(center.lat in -90.0..90.0 && center.lon in -180.0..180.0 && radius in setOf(500,1500,3000))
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
            val type = row["type"]?.jsonPrimitive?.content
            if (type !in listOf("node","way","relation")) return@mapNotNull null
            val id = row["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val coordinates = row["center"] as? JsonObject ?: row
            val lat = coordinates["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val lon = coordinates["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
            val tags = row["tags"] as? JsonObject ?: return@mapNotNull null
            fun tag(k: String) = (tags[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            val name = tag("name:en") ?: tag("name") ?: return@mapNotNull null
            val kind = category.tags.firstNotNullOfOrNull { (key,_) -> tag(key) } ?: category.label
            val address = listOfNotNull(tag("addr:housenumber"),tag("addr:street")).joinToString(" ").ifBlank { null }
            val summary = listOfNotNull(kind,tag("cuisine"),address).joinToString(" · ").replace('_',' ').replace(";",", ")
            val place = Place(name,summary,lat,lon)
            val distance = center.distance(place)
            if (distance * 1000 > radius) return@mapNotNull null
            NearbySpot(place,distance,tag("opening_hours"),"https://www.openstreetmap.org/$type/$id")
        }.distinctBy { it.url }.sortedBy { it.distance }.take(25)
    }
}

internal suspend fun nearbyPlaces(request: NearbyRequest): List<NearbySpot> = withContext(Dispatchers.IO) {
    val encoded = URLEncoder.encode(request.query(),"UTF-8")
    val connection = URL("https://overpass-api.de/api/interpreter?data=$encoded").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 6000
        connection.readTimeout = 18000
        connection.setRequestProperty("User-Agent","Chhuti/3.2 (https://github.com/zarifceo/cchuti)")
        if (connection.responseCode !in 200..299) throw IOException("Places unavailable")
        connection.inputStream.bufferedReader().use { request.parse(it.readText()) }
    } finally { connection.disconnect() }
}
