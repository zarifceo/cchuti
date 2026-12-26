package app.chhuti

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*

class OnlineTest {
    @Before fun optIn() { assumeTrue(System.getenv("CHHUTI_ONLINE_TESTS") == "1") }

    @Test fun liveAreaImage() = runBlocking {
        val first = areaPhotos(Place("Shibuya Crossing","Tokyo",35.6595,139.7005)).first()
        val bytes = photoBytes(first.thumbnail)
        assertTrue(bytes.size > 1000)
        assertTrue(first.artist.isNotBlank())
    }
    @Test fun liveWeather() = runBlocking {
        assertEquals(7,weather(guides[4].city).days.size)
    }
    @Test fun liveRates() = runBlocking {
        assertNotNull(dailyRates().quote("JPY","BDT"))
    }
    @Test fun liveSearch() = runBlocking {
        assertTrue(findPlaces("Kyoto",null).isNotEmpty())
    }
    @Test fun liveNearby() = runBlocking {
        val spot = Place("Shibuya Crossing","Tokyo",35.6595,139.7005)
        assertTrue(nearbyPlaces(NearbyRequest(spot,Category.Cafes,500)).isNotEmpty())
    }
}
