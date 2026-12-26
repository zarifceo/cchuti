package app.chhuti.logic

import app.chhuti.*
import org.junit.Assert.*
import org.junit.Test

internal fun testGuide(id: String, name: String, bn: String, lat: Double, lon: Double, vararg points: Triple<String, Double, Double>) =
    Guide(id, name, bn, lat, lon, "Asia/Tokyo", themes = listOf("city"), days = 2, tagline = name, taglineBn = bn, season = "", seasonBn = "",
        bestMonths = listOf(3, 4), food = "", foodBn = "",
        places = points.map { (n, y, x) -> GuidePlace(plain(n).replace(' ', '-'), n, "$n (bn)", y, x, "sight", 90, "", "") })

internal val testAtlas = Atlas(listOf(
    DestinationFile("japan", "JP", "Japan", "জাপান", Facts("JPY", "+81", "A", "100", "left"), listOf(
        testGuide("tokyo", "Tokyo", "টোকিও", 35.6812, 139.7671, Triple("Sensō-ji", 35.7148, 139.7967), Triple("Meiji Jingu", 35.6764, 139.6993), Triple("Ueno Park", 35.7156, 139.7745), Triple("Shibuya Crossing", 35.6595, 139.7005)),
        testGuide("kyoto", "Kyoto", "কিয়োটো", 35.0116, 135.7681, Triple("Fushimi Inari", 34.9671, 135.7727), Triple("Kinkaku-ji", 35.0394, 135.7292), Triple("Nishiki Market", 35.0050, 135.7649), Triple("Arashiyama", 35.0094, 135.6667)),
        testGuide("nara", "Nara", "নারা", 34.6851, 135.8048, Triple("Nara Park", 34.6850, 135.8430)),
        testGuide("osaka", "Osaka", "ওসাকা", 34.6937, 135.5023, Triple("Osaka Castle", 34.6873, 135.5262), Triple("Dotonbori", 34.6687, 135.5013), Triple("Kuromon Market", 34.6654, 135.5064))),
        listOf(GuideRoute("japan-by-rail", "Japan by rail", "রেলে জাপান", "", "", 6, "Train", listOf("tokyo", "kyoto", "osaka")))),
    DestinationFile("bangladesh", "BD", "Bangladesh", "বাংলাদেশ", Facts("BDT", "+880", "C", "220", "left"), listOf(
        testGuide("coxs-bazar", "Cox’s Bazar", "কক্সবাজার", 21.4272, 92.0058, Triple("Laboni Beach", 21.4283, 91.9715), Triple("Himchari", 21.3540, 92.0250)))),
))

class AtlasTest {
    private val atlas = testAtlas
    private val base = Trip("a", "Trip", "2027-04-01", "2027-04-06", 0, List(2) { Traveller("$it", "T$it", "Adult") }).repaired()

    @Test fun oldTripsFindTheirGuideByNameOrPosition() {
        // Version 3 put Tokyo's centre 11 km west of Tokyo Station.
        assertEquals("tokyo", atlas.guideFor(Place("Tokyo", "Japan", 35.6762, 139.6503))?.id)
        assertEquals("coxs-bazar", atlas.guideFor(Place("Cox's Bazar", "Bangladesh", 21.45, 91.98))?.id)
        assertEquals("tokyo", atlas.guideFor(Place("Chiyoda", "Tokyo", 35.69, 139.76))?.id)
        assertNull(atlas.guideFor(Place("Yokohama", "Japan", 35.4437, 139.6380)))
        assertNull(atlas.guideFor(Place("Tokyo", "Somewhere in Texas", 31.0, -97.0)))
        assertNull(atlas.guideFor(null))
        // Neighbouring guides never swallow each other.
        assertEquals("nara", atlas.guideFor(Place("Nara", "Japan", 34.70, 135.80))?.id)
        assertEquals("osaka", atlas.guideFor(Place("大阪", "Japan", 34.6937, 135.5023))?.id)
    }

    @Test fun tripsFindTheirCountry() {
        assertEquals("japan", base.copy(destination = Place("Tokyo", "Japan", 35.6762, 139.6503)).mainCountry(atlas))
        assertEquals("nepal", base.copy(countryId = "nepal").mainCountry(atlas))
        assertNull(base.mainCountry(atlas))
        assertEquals("japan", atlas.countryForIso("jp"))
    }

    @Test fun searchWorksInBothLanguagesAndWithoutAccents() {
        assertEquals("tokyo", atlas.search("tok").first().guide)
        assertEquals("tokyo", atlas.search("টোকিও").first().guide)
        assertEquals("tokyo/senso-ji", atlas.search("senso-ji").first().guide)
        assertEquals("tokyo/senso-ji", atlas.search("Sensō ji").first().guide)
        assertEquals("coxs-bazar", atlas.search("cox's").first().guide)
        assertEquals(setOf("tokyo", "kyoto", "nara", "osaka"), atlas.search("Japan").map { it.guide }.toSet())
        assertTrue(atlas.search("জাপান").isNotEmpty())
        assertTrue(atlas.search("  ").isEmpty() && atlas.search("zzz").isEmpty())
    }

    @Test fun aGuideFillsTheTripWithRealTimes() {
        val trip = base.onDates("2027-04-01", "2027-04-02").withGuide(atlas.guide("tokyo")!!)
        assertEquals("japan", trip.countryId)
        assertEquals("tokyo", trip.destination?.guide)
        assertEquals(listOf(2, 2), trip.days.map { day -> trip.stops.count { it.date == day.date } })
        assertTrue(trip.stops.all { it.place.guide!!.startsWith("tokyo/") && Dates.isTime(it.time) })
        assertEquals("Sensō-ji (bn)", atlas.pointFor(trip.stops.first().place)?.nameBn)
        // One day takes three places instead of cramming in everything.
        assertEquals(3, base.onDates("2027-04-01", "2027-04-01").withGuide(atlas.guide("tokyo")!!).stops.size)
        assertEquals(trip, trip.repaired())
    }

    @Test fun aRouteSharesTheDaysBetweenCities() {
        val route = atlas.country("japan")!!.routes.single()
        val trip = base.withRoute(route, atlas)
        assertEquals(listOf("Tokyo", "Tokyo", "Kyoto", "Kyoto", "Osaka", "Osaka"), trip.days.map { it.city?.name })
        assertEquals(listOf("", "", "Train", "", "Train", ""), trip.days.map { it.transport })
        assertTrue(trip.days.all { day -> trip.stops.any { it.date == day.date } })
        assertEquals(listOf(3, 2, 2), base.onDates("2027-04-01", "2027-04-07").withRoute(route, atlas).stays().map { it.last - it.first + 1 })
        assertThrows(IllegalArgumentException::class.java) { base.onDates("2027-04-01", "2027-04-02").withRoute(route, atlas) }
        assertEquals(listOf("Tokyo", "Kyoto", "Osaka"), trip.stays().map { it.city?.name })
        assertEquals("Kyoto", trip.cityOn("2027-04-03")?.name)
    }

    @Test fun oldStopsFindTheirTips() {
        assertEquals("Himchari", atlas.pointFor(Place("Himchari", "Cox’s Bazar", 21.355, 92.027))?.name)
        assertNull(atlas.pointFor(Place("Himchari", "", 22.0, 92.0)))
    }

    @Test fun choosingACountryKeepsOrReplacesTheBase() {
        val tokyo = base.copy(countryId = "japan", destination = atlas.guide("tokyo")!!.place, checkedDocuments = listOf("japan/passport"))
        assertEquals(tokyo, tokyo.chooseDestination("japan", atlas))
        val home = tokyo.chooseDestination("bangladesh", atlas)
        assertEquals("coxs-bazar", home.destination?.guide)
        assertEquals("Ticks name their country, so going back finds them again", listOf("japan/passport"), home.checkedDocuments)
    }
}
