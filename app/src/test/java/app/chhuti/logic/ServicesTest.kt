package app.chhuti.logic

import app.chhuti.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.math.BigDecimal

/** Answers from public services: what the app asks, what it keeps and what it refuses to believe. */
class ServicesTest {
    @get:Rule val folder = TemporaryFolder()
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
    private val center = Place("City", "", 23.0, 90.0)

    @Test fun placesHaveValidCentersAndAreSortedWithinTheChosenRadius() {
        val found = NearbyRequest(center, Category.Cafes, 500).parse(json("""{"elements":[
            {"type":"node","id":5,"lat":23.003,"lon":90,"tags":{"name":"South","amenity":"cafe"}},
            {"type":"way","id":8,"center":{"lat":23.001,"lon":90},"tags":{"name":"কোণ","name:en":"Corner","amenity":"cafe","opening_hours":"09:00-18:00","cuisine":"coffee_shop","diet:halal":"yes"}},
            {"type":"node","id":5,"lat":23.003,"lon":90,"tags":{"name":"South","amenity":"cafe"}},
            {"type":"node","id":6,"lat":24,"lon":90,"tags":{"name":"Far"}},
            {"type":"node","id":7,"lat":91,"lon":90,"tags":{"name":"Invalid"}},
            {"type":"relation","id":9,"tags":{}}]}"""))
        assertEquals(listOf("Corner", "South"), found.map { it.place.name })
        assertEquals("https://www.openstreetmap.org/way/8", found.first().url)
        assertEquals("09:00-18:00", found.first().hours)
        assertTrue("coffee shop" in found.first().place.area)
        assertEquals(listOf(true, false), found.map { it.halal })
    }

    @Test fun nearbySearchesAreBoundedAndCarryNoNames() {
        for (kind in Category.entries) {
            val request = NearbyRequest(center.copy(name = "PRIVATE"), kind, 1500)
            assertTrue(request.query().contains("around:1500,23.0,90.0"))
            assertFalse(request.query().contains("PRIVATE"))
            assertTrue(request.query().endsWith("out center 100;"))
            assertTrue(request.parse(json("""{"elements":[]}""")).isEmpty())
            assertThrows(IOException::class.java) { request.parse(json("""{"remark":"timeout","elements":[]}""")) }
        }
        assertThrows(IllegalArgumentException::class.java) { NearbyRequest(center, Category.Cafes, -1) }
    }

    @Test fun crossRatesUseTheRightDirectionAndRounding() {
        val rates = parseRates(json("""{"base_code":"BDT","result":"success","time_last_update_utc":"Sat, 26 Dec 2026 00:00:01 +0000","rates":{"USD":0.01,"BDT":1,"JPY":1.5,"XXX":9}}"""))
        assertEquals("100", rates.quote("USD", "BDT"))
        assertEquals("150", rates.quote("USD", "JPY"))
        assertNull(rates.quote("USD", "EUR"))
        assertEquals("2026-12-26", rates.day.toString())
        assertEquals(0, BigDecimal(100).compareTo(rates.taka["USD"]))
        assertEquals("2.35", converted("2.345", "1"))
        assertNull(converted("1", "0"))
        assertNull(converted("1e6", "100"))
        assertThrows(IOException::class.java) { parseRates(json("""{"result":"error"}""")) }
    }

    @Test fun ratesAreKeptOnThePhoneAndAskedForRarely() = runBlocking<Unit> {
        var asked = 0
        val answer = json("""{"base_code":"BDT","result":"success","time_last_update_utc":"","rates":{"USD":0.01,"BDT":1}}""")
        val file = folder.root.resolve("rates.json")
        val table = RateTable(file) { url -> asked++; assertEquals("https://open.er-api.com/v6/latest/BDT", url); answer }
        table.refresh(); table.refresh()
        assertEquals(1, asked)
        // The next start works without a connection.
        val offline = RateTable(file) { throw IOException() }
        assertEquals("100", offline.refresh().quote("USD", "BDT"))
        // An old table stays readable when it can't be renewed.
        file.setLastModified(1_000_000)
        val stale = RateTable(file) { throw IOException() }
        assertTrue(runCatching { stale.refresh() }.exceptionOrNull() is IOException)
        assertEquals("100", stale.table.value?.quote("USD", "BDT"))
    }

    @Test fun forecastKeepsDaysAlignedWhenFieldsAreMissing() {
        val report = parseForecast(json("""{"timezone":"Asia/Tokyo","daily":{"time":["2027-04-02","2027-04-03"],
            "temperature_2m_min":[null,6],"temperature_2m_max":[16,14],"precipitation_probability_max":[30,null],"sunrise":["2027-04-02T05:30","2027-04-03T05:29"]}}"""))
        assertEquals(ForecastDay("2027-04-03", 6, 14, null, sunrise = "05:29"), report.days.single())
        assertThrows(IOException::class.java) { parseForecast(json("""{"error":true}""")) }
        assertThrows(IOException::class.java) { parseForecast(json("""{"timezone":"Nowhere/Land","daily":{"time":["2027-04-03"],"temperature_2m_min":[1],"temperature_2m_max":[2]}}""")) }
    }

    @Test fun aForecastIsReusedForAnHourAndRoundsThePosition() = runBlocking<Unit> {
        val urls = mutableListOf<String>()
        val weather = Weather { url -> urls += url; json("""{"timezone":"Asia/Dhaka","daily":{"time":["2027-04-03"],"temperature_2m_min":[1],"temperature_2m_max":[2]}}""") }
        weather.forecast(Place("Home", "Secret street", 23.81234, 90.41234)); weather.forecast(Place("Other", "", 23.81111, 90.41111))
        assertEquals(1, urls.size)
        assertTrue("latitude=23.81&longitude=90.41" in urls.single())
        assertFalse("Secret" in urls.single() || "Home" in urls.single())
    }

    @Test fun parsesPhotonLongitudeFirstAndSkipsInvalidFeatures() {
        val found = photonResults(json("""{"features":[{"properties":{"name":"KLCC","city":"Kuala Lumpur","countrycode":"MY"},"geometry":{"coordinates":[101.71,3.15]}},{"properties":{"name":"bad"},"geometry":{"coordinates":[0,210]}},{"properties":{"street":"Jalan Ampang"},"geometry":{"coordinates":[101.7,3.1]}},{"properties":{}}]}""")) { if (it == "MY") "malaysia" else null }
        assertEquals(listOf(Place("KLCC", "Kuala Lumpur", 3.15, 101.71, "malaysia"), Place("Jalan Ampang", "", 3.1, 101.7)), found)
        assertThrows(IOException::class.java) { photonResults(json("{}")) }
    }

    @Test fun typedCoordinatesWorkInBothScripts() {
        assertEquals(21.4272, typedCoordinates("21.4272, 92.0058")!!.lat, 1e-9)
        assertEquals(92.0058, typedCoordinates("২১.৪২৭২, ৯২.০০৫৮")!!.lon, 1e-9)
        listOf("91.5, 10", "10, 181", "Dhaka", "", "10").forEach { assertNull(it, typedCoordinates(it)) }
    }

    @Test fun onlyFreePhotosWithAnAuthorAreShown() {
        fun page(license: String, artist: String = "A. Photographer", mime: String = "image/jpeg", rights: String = "http://creativecommons.org/licenses/by-sa/4.0") = """{"title":"File:Beach.jpg","imageinfo":[{"mime":"$mime",
            "thumburl":"https://upload.wikimedia.org/a.jpg","descriptionurl":"https://commons.wikimedia.org/wiki/File:Beach.jpg","extmetadata":{"Artist":{"value":"$artist"},"LicenseShortName":{"value":"$license"},"LicenseUrl":{"value":"$rights"}}}]}"""
        fun photos(vararg pages: String) = commonsPhotos(json("""{"query":{"pages":[${pages.joinToString(",")}]}}"""))
        val good = photos(page("CC BY-SA 4.0")).single()
        assertEquals("Beach", good.title)
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0", good.licenseUrl)
        assertTrue(photos(page("CC BY-NC 4.0"), page("CC BY-ND 4.0"), page("All rights reserved"), page("CC BY 4.0", artist = ""), page("CC BY 4.0", mime = "image/svg+xml"), page("CC BY 4.0", rights = "https://evil.example")).isEmpty())
        assertTrue(commonsPhotos(json("{}")).isEmpty())
        assertThrows(IOException::class.java) { commonsPhotos(json("""{"error":{}}""")) }
    }

    @Test fun linksCarryOnlyThePlaceAndDates() {
        assertTrue(Place("A & B", "", 0.0, 0.0).toursUrl().endsWith("A+%26+B"))
        val hotels = Place("Krabi", "Thailand", 8.0, 98.9).hotelsUrl("2027-02-09", "2027-02-14", 5, 2)
        assertTrue("checkin=2027-02-09&checkout=2027-02-14&group_adults=5&no_rooms=3&group_children=2" in hotels)
        val stops = listOf(8.0316 to 98.8225, 8.0119 to 98.837, 8.1266 to 98.9245).mapIndexed { i, (y, x) -> Stop(Place("Beach $i", "", y, x), "2027-02-09") }
        val route = stops.directions()
        assertTrue("origin=8.0316%2C98.8225" in route && "destination=8.1266%2C98.9245" in route && "waypoints=8.0119%2C98.837" in route)
        assertFalse("Beach" in route)
    }
}
