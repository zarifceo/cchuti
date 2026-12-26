package app.chhuti

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private val center = Place("City","",23.0,90.0)
private val sample = """{"elements":[
    {"type":"node","id":5,"lat":23.003,"lon":90,"tags":{"name":"South","amenity":"cafe"}},
    {"type":"way","id":8,"center":{"lat":23.001,"lon":90},"tags":{"name":"Corner","amenity":"cafe","opening_hours":"09:00-18:00","cuisine":"coffee_shop"}},
    {"type":"node","id":5,"lat":23.003,"lon":90,"tags":{"name":"South","amenity":"cafe"}},
    {"type":"node","id":6,"lat":24,"lon":90,"tags":{"name":"Far"}},
    {"type":"node","id":7,"lat":91,"lon":90,"tags":{"name":"Invalid"}},
    {"type":"relation","id":9,"tags":{}}
]}"""

class NearbyTest {
    @Test fun placesHaveValidCentersAndAreSortedWithinTheChosenRadius() {
        val results = NearbyRequest(center,Category.Cafes,500).parse(sample)
        assertEquals(listOf("Corner","South"),results.map { it.place.name })
        assertEquals("https://www.openstreetmap.org/way/8",results.first().url)
        assertEquals("09:00-18:00",results.first().hours)
        assertTrue("coffee shop" in results.first().place.area)
    }

    @Test fun searchesAreBoundedAndUseOnlyTheCoordinatesAndSelectedTags() {
        Category.entries.forEach {
            val request = NearbyRequest(center.copy(name="PRIVATE"),it,1500)
            assertTrue(request.query().contains("around:1500,23.0,90.0"))
            assertFalse(request.query().contains("PRIVATE"))
            assertTrue(request.query().endsWith("out center 100;"))
            assertTrue(request.parse("""{"elements":[]}""").isEmpty())
            assertThrows(java.io.IOException::class.java) { request.parse("""{"remark":"timeout","elements":[]}""") }
        }
        assertThrows(IllegalArgumentException::class.java) { NearbyRequest(center, Category.Cafes, -1) }
    }
}

@RunWith(AndroidJUnit4::class)
class NearbyUiTest {
    @get:Rule val ui = createComposeRule()
    private fun click(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()

    @Test fun discoverCafeAndSelectIt() {
        var picked: Place? = null
        ui.setContent {
            ChhutiTheme {
                NearbySheet(listOf(center), {}, "Choose place", lookup = {
                    assertEquals(Category.Cafes,it.category)
                    it.parse(sample).take(1)
                }) { picked = it }
            }
        }
        click("Cafés")
        click("Search near City")
        ui.onNodeWithText("Hours · 09:00-18:00").assertExists()
        click("Choose place")
        assertEquals("Corner",picked?.name)
    }

    @Test fun fallbackOnFailureAndEmptyResults() {
        var fail = true
        ui.setContent {
            ChhutiTheme {
                NearbySheet(listOf(center), {}, "Choose place", lookup = {
                    if (fail) throw java.io.IOException()
                    emptyList()
                }) {}
            }
        }
        click("Search near City")
        ui.onNodeWithText("Search in Google Maps").assertExists()
        ui.onNodeWithText("Nearby search unavailable",substring=true).assertExists()
        fail = false
        click("Search near City")
        ui.onNodeWithText("No matches here",substring=true).assertExists()
    }
}
