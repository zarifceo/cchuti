package app.chhuti

import app.chhuti.ui.Entry
import app.chhuti.ui.Page
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/** Android asks for the open pages whenever the app goes to the background. One that can't be written down would end the app. */
class PagesTest {
    @Test fun everyPageSurvivesBeingPutAway() {
        val place = Place("Krabi", "Thailand", 8.06, 98.92, "Thailand", "krabi")
        val pages = listOf(Page.Tabs, Page.OfGuide("a"), Page.OfRoute("a"), Page.OfCountry("a", "t"), Page.NewTrip(place), Page.Joining("c"), Page.Backups, Page.Sources, Page.Privacy,
            Page.Compare("t"), Page.OfTrip("t"), Page.EditTrip("t"), Page.OfStop("t", "s"), Page.OfBill("t", "b"), Page.Together("t"), Page.History("t"))
        val entries = pages.mapIndexed(::Entry)
        assertEquals(entries, Json.decodeFromString<List<Entry>>(Json.encodeToString(entries)))
    }
}
