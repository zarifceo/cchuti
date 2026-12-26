package app.chhuti

import java.io.IOException
import java.util.Locale
import kotlinx.serialization.json.*

/**
 * A real place to sleep, as somebody recorded it on OpenStreetMap. Nothing here says that a room is free or what it costs.
 * [halal] and [stepFree] are recorded facts: false means nothing is recorded, not that it isn't so.
 */
internal data class Hotel(val place: Place, val kind: String, val distance: Double, val stars: Int?, val website: String?, val phone: String?,
                          val halal: Boolean, val stepFree: Boolean, val url: String)

internal data class HotelRequest(val center: Place, val radius: Int = 3000) {
    init { require(center.lat in -90.0..90.0 && center.lon in -180.0..180.0 && radius in RADII) }

    fun query(): String {
        // Four decimals are about ten metres, which is plenty and lets nearby questions look the same.
        val around = "around:$radius,%.4f,%.4f".format(Locale.ROOT, center.lat, center.lon)
        return """[out:json][timeout:12];(nwr($around)["tourism"~"^($KINDS)$"]["name"];nwr($around)["leisure"="resort"]["name"];);out center 200;"""
    }

    /** The best known first: hotels with stars or a website are easier to check than a name on a map. */
    fun parse(data: JsonObject): List<Hotel> {
        if ("remark" in data) throw IOException("Incomplete hotel results")
        val elements = data["elements"] as? JsonArray ?: throw IOException("Missing hotels")
        return elements.mapNotNull { hotel(it as? JsonObject ?: return@mapNotNull null) }
            .distinctBy { it.url }.sortedBy { it.distance }.distinctBy { plain(it.place.name) }
            .sortedWith(compareByDescending<Hotel> { (if (it.stars != null) 1 else 0) + if (it.website != null) 1 else 0 }.thenBy { it.distance }).take(40)
    }

    private fun hotel(row: JsonObject): Hotel? {
        val type = row.text("type")?.takeIf { it in setOf("node", "way", "relation") } ?: return null
        val id = (row["id"] as? JsonPrimitive)?.longOrNull ?: return null
        val at = row["center"] as? JsonObject ?: row
        val lat = (at["lat"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it in -90.0..90.0 } ?: return null
        val lon = (at["lon"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it in -180.0..180.0 } ?: return null
        val tags = row["tags"] as? JsonObject ?: return null
        fun tag(vararg keys: String) = keys.firstNotNullOfOrNull { key -> tags.text(key)?.trim()?.takeIf { it.isNotEmpty() } }
        val name = tag("name:en", "name")?.take(120) ?: return null
        val address = listOfNotNull(tag("addr:housenumber"), tag("addr:street"), tag("addr:suburb")).joinToString(" ").take(200)
        val place = Place(name, address.ifEmpty { center.name }, lat, lon, center.country)
        val distance = center.distance(place)
        if (distance * 1000 > radius) return null
        return Hotel(place, tag("tourism") ?: "resort", distance,
            stars = tag("stars")?.firstOrNull()?.digitToIntOrNull()?.takeIf { it in 1..5 },
            website = tag("website", "contact:website", "url")?.let(::webAddress),
            phone = tag("phone", "contact:phone", "contact:mobile")?.split(';', ',')?.first()?.trim()?.takeIf { it.matches(phoneNumber) },
            halal = tag("diet:halal", "halal") in setOf("yes", "only"), stepFree = tag("wheelchair") == "yes",
            url = "https://www.openstreetmap.org/$type/$id")
    }

    companion object {
        val RADII = listOf(1500, 3000, 6000)
        private const val KINDS = "hotel|hostel|guest_house|motel|apartment|chalet"
        private val phoneNumber = Regex("\\+?[0-9][0-9 ()/.-]{5,24}")
        private val host = Regex("https?://[A-Za-z0-9.-]+\\.[A-Za-z]{2,}([/?#:]\\S*)?")

        /** Anybody can write on the map, so only a plain web address becomes a link. */
        private fun webAddress(text: String): String? =
            (if ("://" in text) text else "https://$text").takeIf { it.length <= 300 && it.matches(host) }
    }
}

internal suspend fun hotelsNear(request: HotelRequest, fetch: Fetch): List<Hotel> =
    try { request.parse(fetch("https://overpass-api.de/api/interpreter?data=${request.query().webQuery()}")) }
    catch (e: IllegalArgumentException) { throw IOException("Unexpected answer", e) }

/** Rooms and prices for one hotel: a search by its name for the nights of this stay. */
internal fun Bookings.hotel(hotel: Hotel, query: BookingQuery): Offer = hotel(hotel.place.name, query)
