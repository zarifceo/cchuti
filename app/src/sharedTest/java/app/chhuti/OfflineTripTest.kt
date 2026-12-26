package app.chhuti

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import androidx.compose.ui.graphics.asAndroidBitmap

@RunWith(AndroidJUnit4::class)
class OfflineTripTest {
    @get:Rule val ui = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<ChhutiApp>()
    private lateinit var store: TripStore
    private lateinit var restoration: StateRestorationTester

    @Before fun openPlanner() {
        store = TripStore(File(app.cacheDir, "test-${java.util.UUID.randomUUID()}.json"))
        restoration = StateRestorationTester(ui)
        restoration.setContent { ChhutiTheme { ChhutiRoot(store, app.catalog) } }
    }
    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun scroll(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun back() = ui.onNodeWithContentDescription("Back").performClick()
    private fun enter(field: String, text: String) =
        ui.onNode(hasSetTextAction() and hasText(field)).performScrollTo().performTextReplacement(text)

    private fun capture(name: String) {
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("screenshots") != "yes") return
        ui.waitForIdle()
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        File(app.cacheDir,"v3$name.png").outputStream().use {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
        }
    }

    @Test fun japanJourney() {
        tap("Explore")
        capture("1")
        ui.onNodeWithText("Japan by rail").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        scroll("Plan Japan by rail")
        tap("Create trip")
        capture("2")
        tap("Itinerary")
        capture("3")
        tap("Overview")
        tap("Notes")
        enter("Meeting points, tips and reminders","Meet at Tokyo Station")
        scroll("Save notes")
        tap("Budget")
        scroll("Manage expenses")
        ui.onNodeWithText("JPY").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        enter("Cost name, for example flights","Train")
        enter("Amount in JPY","15000")
        enter("BDT per JPY","0.82")
        tap("Add cost")
        ui.onNodeWithContentDescription("Edit Train").performScrollTo().performClick()
        enter("Cost name, for example flights","Rail tickets")
        tap("Save cost")
        back()
        capture("4")
        ui.waitForIdle()
        val trip = store.load().trips.single()
        assertEquals("Rail tickets",trip.costs.single().label)
        assertEquals(12300L,trip.costs.single().amountBdt)
        assertEquals("Meet at Tokyo Station",trip.memo)
        assertEquals("Osaka",trip.days.last().city?.name)
        assertEquals(12,trip.stops.size)
    }

    @Test fun planAndShare() {
        tap("Explore")
        tap("Plan a trip")
        enter("Trip name", "Kuala Lumpur week")
        tap("Compare visas")
        for (country in app.catalog.countries.sortedBy { it.id == "malaysia" }) {
            scroll(country.name)
            ui.onNodeWithText("Sources, checked ${country.checkedOn}").performScrollTo().assertIsDisplayed()
            if (country.unconfirmed.isNotEmpty()) ui.onNodeWithText("Could not confirm").assertExists()
            if (country.id != "malaysia") back()
        }
        tap("Plan this trip")
        tap("Details")
        scroll("Documents · 0/" + app.catalog.get("malaysia")!!.documents.size)
        repeat(2) { ui.onAllNodes(isToggleable())[it].performScrollTo().performClick() }
        tap("Itinerary")
        val titles = listOf("Arrive in KL","KLCC park","Batu Caves","Central Market","Bird park","Lake gardens","Fly home")
        for ((index,title) in titles.withIndex()) {
            ui.onNodeWithText("Day ${index+1}").performScrollTo().performClick()
            scroll("Add the day’s plan")
            enter("What happens today",title)
            enter("Notes","Meet at 9 on day ${index+1}")
            if (index == 0) restoration.emulateSavedInstanceStateRestore()
            tap("Save day")
            ui.onAllNodesWithText(title)[0].assertExists()
        }
        tap("Budget")
        scroll("Manage expenses")
        for ((name,amount) in listOf("Flights" to "120000","Hotel" to "45000")) {
            enter("Cost name, for example flights",name)
            enter("Amount for everyone, taka",amount)
            tap("Add cost")
        }
        ui.onNodeWithText("৳72,600 left in the budget").assertExists()
        back()
        ui.onNodeWithContentDescription("Edit trip").performClick()
        tap("Save changes")
        ui.waitForIdle()
        val trip = store.load().trips.first()
        assertEquals(4,trip.travellers.size)
        assertEquals(2,trip.checkedDocuments.size)
        assertEquals(titles,trip.days.map { it.title })
        assertEquals(titles.indices.map { "Meet at 9 on day ${it+1}" },trip.days.map { it.notes })
        assertEquals(2,trip.costs.size)
        val exports = File(app.cacheDir,"exports")
        val oldFiles = exports.listFiles().orEmpty().toSet()
        ui.onNodeWithContentDescription("Export trip").performClick()
        ui.waitUntil(10_000) {
            exports.listFiles().orEmpty().any { it !in oldFiles && "Total entered: ৳1,77,400" in it.readText() }
        }
    }

    @Test fun guideToScheduledStop() {
        tap("Explore")
        tap("Krabi, Thailand")
        scroll("Plan Krabi")
        tap("Create trip")
        tap("Itinerary")
        scroll("Ao Nang Beach")
        enter("Notes, tickets or reminders","Meet by the pier")
        scroll("Save stop")
        tap("Details")
        scroll("Use essentials list")
        scroll("Add reservation")
        enter("Airline, hotel or activity","Beach hotel")
        scroll("Save reservation")
        ui.waitForIdle()
        val saved = store.load().trips.first()
        assertEquals(4,saved.stops.size)
        assertEquals("Meet by the pier",saved.stops.first().notes)
        assertEquals("Beach hotel",saved.bookings.single().name)
        assertEquals(5,saved.checklist.size)
    }
}
