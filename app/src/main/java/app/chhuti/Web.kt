package app.chhuti

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Public map and weather services ask apps to say who they are. No request says anything about the traveller. */
internal const val USER_AGENT = BuildConfig.USER_AGENT

internal suspend fun fetchBytes(url: String, accept: (type: String, host: String) -> Boolean = { _, _ -> true }): ByteArray =
    withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 7000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode != 200 || !accept(conn.contentType.orEmpty(), conn.url.host)) throw IOException("HTTP ${conn.responseCode}")
            conn.inputStream.use { it.readBytes() }
        } finally { conn.disconnect() }
    }

/** How the app asks public services for data. Tests answer in their place. */
internal typealias Fetch = suspend (url: String) -> JsonObject

internal suspend fun fetchData(url: String): JsonObject =
    try { Json.parseToJsonElement(fetchBytes(url).decodeToString()).jsonObject }
    catch (e: IllegalArgumentException) { throw IOException("Unexpected answer", e) }

internal fun String.webQuery() = URLEncoder.encode(this, "UTF-8")
internal fun JsonObject.valueOfField(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()

// Links that open another app or website. Each one carries only the place, dates or search words it needs.

private fun Place.at() = "%.6f,%.6f".format(Locale.ROOT, lat, lon)
internal fun Place.mapsUrl() = "https://www.google.com/maps/search/?api=1&query=" + "$name near ${at()}".webQuery()
internal fun Place.pinUrl() = "https://www.google.com/maps/search/?api=1&query=" + at().webQuery()
internal fun Place.directionsUrl(mode: String) = "https://www.google.com/maps/dir/?api=1&destination=${at().webQuery()}&travelmode=$mode"
internal fun Place.searchNearUrl(words: String) = "https://www.google.com/maps/search/?api=1&query=" + "$words near ${at()}".webQuery()
internal fun Place.toursUrl() = "https://www.getyourguide.com/s/?q=" + name.webQuery()
internal fun Place.hotelsUrl(checkIn: String, checkOut: String, adults: Int, children: Int) =
    "https://www.booking.com/searchresults.html?ss=" + listOf(name, area).filter { it.isNotBlank() }.joinToString(", ").webQuery() +
        "&checkin=$checkIn&checkout=$checkOut&group_adults=${adults.coerceIn(1, 30)}&no_rooms=${((adults + 1) / 2).coerceIn(1, 30)}" +
        if (children > 0) "&group_children=${children.coerceAtMost(10)}" else ""

/** A flight search on Google Flights. The traveller compares and books there. */
internal fun flightsUrl(from: String, to: String, out: String, back: String, people: Int) =
    "https://www.google.com/travel/flights?q=" + "Flights from $from to $to on $out through $back for ${people.coerceIn(1, 9)} travellers".webQuery()
