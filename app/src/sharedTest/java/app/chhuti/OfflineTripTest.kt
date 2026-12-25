package app.chhuti

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineTripTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
    private fun back() = ui.onNodeWithContentDescription("Back").performClick()
    private fun enter(field: String, text: String) =
        ui.onNode(hasSetTextAction() and hasText(field)).performScrollTo().performTextReplacement(text)

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("screenshots") != "yes") return
        ui.waitForIdle()
        val screen = ui.onRoot().captureToImage().asAndroidBitmap()
        File(ui.activity.cacheDir, "$name.png").outputStream().use {
            screen.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        screen.recycle()
    }

    @Test fun planAndShare() {
        val app = ui.activity.application as ChhutiApp
        capture("home")
        tap(if (app.store.load().trips.isEmpty()) "Plan a trip" else "Plan another trip")
        ui.onNodeWithText("New trip").assertIsDisplayed()
        capture("form")
        enter("Trip name", "Kuala Lumpur week")
        ui.onNodeWithText("See where you can go").performClick()
        capture("compare")
        for (country in app.catalog.countries.sortedBy { it.id == "malaysia" }) {
            tap(country.name)
            capture(country.id)
            ui.onNodeWithText("Sources, checked ${country.checkedOn}").performScrollTo().assertIsDisplayed()
            if (country.unconfirmed.isNotEmpty()) ui.onNodeWithText("Could not confirm").assertExists()
            if (country.id != "malaysia") back()
        }
        ui.onNodeWithText("Plan this trip").performClick()
        capture("trip")
        repeat(2) { ui.onAllNodes(isToggleable())[it].performScrollTo().performClick() }
        val titles = listOf("Arrive in KL", "KLCC park", "Batu Caves", "Central Market", "Bird park", "Lake gardens", "Fly home")
        for ((index, title) in titles.withIndex()) {
            ui.onAllNodesWithText("Add the day’s plan")[0].performScrollTo().performClick()
            enter("What happens today", title)
            enter("Notes", "Meet at 9 on day ${index + 1}")
            if (index == 0) {
                ui.activityRule.scenario.recreate()
                capture("day")
            }
            ui.onNodeWithText("Save day").performClick()
            ui.onNodeWithText(title).assertExists()
        }
        tap("Costs · ৳12,400 of ৳2,50,000")
        for ((name, amount) in listOf("Flights" to "120000", "Hotel" to "45000")) {
            enter("Cost name, for example flights", name)
            enter("Amount for everyone, taka", amount)
            ui.onNodeWithText("Add cost").performClick()
        }
        ui.onNodeWithText("৳72,600 left in the budget").assertExists()
        capture("costs")
        back()
        tap("Edit trip")
        capture("edit")
        ui.onNodeWithText("Save changes").performClick()
        ui.waitForIdle()
        val trip = app.store.load().trips.first()
        assertEquals(4, trip.travellers.size)
        assertEquals(2, trip.checkedDocuments.size)
        assertEquals(titles, trip.days.map { it.title })
        assertEquals(titles.indices.map { "Meet at 9 on day ${it + 1}" }, trip.days.map { it.notes })
        assertEquals(2, trip.costs.size)
        val exports = File(app.cacheDir, "exports")
        val oldFiles = exports.listFiles().orEmpty().toSet()
        tap("Export and share")
        ui.waitUntil(10_000) {
            exports.listFiles().orEmpty().any { it !in oldFiles && "Total entered: ৳1,77,400" in it.readText() }
        }
    }
}
