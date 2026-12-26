package app.chhuti

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Asks the real public services. Runs only with CHHUTI_ONLINE_TESTS=1, because they are shared and sometimes busy. */
class OnlineTest {
    private val crossing = Place("Shibuya Crossing", "Tokyo", 35.6595, 139.7005)
    @Before fun optIn() = assumeTrue(System.getenv("CHHUTI_ONLINE_TESTS") == "1")

    @Test fun liveAreaImage() = runBlocking<Unit> {
        val first = areaPhotos(crossing, ::fetchData).first()
        assertTrue(photoBytes(first.thumbnail).size > 1000)
        assertTrue(first.artist.isNotBlank())
    }
    @Test fun liveWeather() = runBlocking<Unit> { assertEquals(16, Weather(::fetchData).forecast(crossing).days.size) }
    @Test fun liveRates() = runBlocking<Unit> { assertNotNull(RateTable(File.createTempFile("rates", ".json").apply { delete() }).refresh().quote("JPY", "BDT")) }
    @Test fun liveSearch() = runBlocking<Unit> { assertTrue(findPlaces("Kyoto", null, Atlas(emptyList()), ::fetchData).isNotEmpty()) }
    @Test fun liveNearby() = runBlocking<Unit> { assertTrue(nearbyPlaces(NearbyRequest(crossing, Category.Cafes, 500), ::fetchData).isNotEmpty()) }
    @Test fun liveRoute() = runBlocking<Unit> {
        val leg = Router(File.createTempFile("routes", ".json").apply { delete() }).route(crossing, Place("Meiji Jingu", "Tokyo", 35.6764, 139.6993), "walk")
        assertTrue("${leg.minutes}", leg.minutes in 15..70)
    }
}
