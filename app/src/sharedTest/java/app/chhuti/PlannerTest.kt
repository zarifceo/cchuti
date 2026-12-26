package app.chhuti

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.chhuti.ui.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.UUID

/** Whole journeys through the real screens and the real content, on a profile that only lives on the phone. */
@RunWith(AndroidJUnit4::class)
open class PlannerTest {
    @get:Rule val ui = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<ChhutiApp>()
    private val file = File(app.cacheDir, "test-${UUID.randomUUID()}.json")
    private val restoration = StateRestorationTester(ui)
    /** The phone's own language decides which one is tested. */
    private val words: Context = app
    private val bengali = app.resources.configuration.locales[0].language == "bn"
    /** Answers every request to a public service. Without one the phone is offline. */
    private var answer: (String) -> JsonObject = { throw IOException("offline") }
    private lateinit var content: Content

    private fun open(trips: List<Trip> = emptyList()) {
        if (trips.isNotEmpty()) TripStore(file).save(AppState(trips))
        content = app.assets.content(bengali)
        val home = Home(app) { url -> answer(url) }
        val desk = Desk(TripBook(TripStore(file), { it.upgraded() }))
        // The street map needs native code that only a phone has.
        restoration.setContent { ChhutiTheme { CompositionLocalProvider(LocalMapCanvas provides { _, _, _, _, m -> Box(m) }) { Planner(home, desk, content) } } }
        ui.waitUntil(20_000) { ui.onAllNodesWithText(word(R.string.base_home)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun name(english: String, bangla: String) = if (bengali) bangla else english
    private fun word(id: Int, vararg values: Any) = words.getString(id, *values)
    private fun node(text: String) = ui.onAllNodes(hasText(text) or hasContentDescription(text)).onLast()
    private fun press(text: String) {
        val wanted = hasText(text) or hasContentDescription(text)
        val lists = ui.onAllNodes(hasScrollToNodeAction())
        // Long lists only hold what is near the screen.
        for (i in lists.fetchSemanticsNodes().indices) if (ui.onAllNodes(wanted).fetchSemanticsNodes().isEmpty()) runCatching { lists[i].performScrollToNode(hasAnyDescendant(wanted) or wanted) }
        node(text).run { runCatching { performScrollTo() }; performSemanticsAction(SemanticsActions.OnClick) }; ui.waitForIdle()
    }
    private fun press(id: Int, vararg values: Any) = press(word(id, *values))
    private fun enter(id: Int, text: String, vararg values: Any) = ui.onAllNodes(hasSetTextAction() and hasText(word(id, *values))).onLast().run { runCatching { performScrollTo() }; performTextReplacement(text) }
    private fun sees(text: String, part: Boolean = false) = ui.waitUntil(10_000) { ui.onAllNodesWithText(text, substring = part).fetchSemanticsNodes().isNotEmpty() }
    private fun saved(check: (Trip) -> Boolean): Trip {
        ui.waitForIdle()
        ui.waitUntil(10_000) { runCatching { TripStore(file).load().trips.singleOrNull()?.let(check) }.getOrNull() == true }
        return TripStore(file).load().trips.single()
    }
    private fun discover() = press(R.string.base_discover)
    private fun search(text: String) { discover(); press(R.string.search_hint); enter(R.string.search_label, text) }

    @Test fun japanByRailWithAForeignBill() {
        open()
        discover()
        val route = content.atlas.route("japan-by-rail")!!
        ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasAnyDescendant(hasText(word(R.string.ready_trips))) or hasText(word(R.string.ready_trips)))
        val title = name(route.name, route.nameBn)
        ui.onNode(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and hasAnyDescendant(hasText(content.atlas.routes.first().let { name(it.name, it.nameBn) })))
            .performScrollToIndex(content.atlas.routes.indexOf(route))
        press(title)
        press(R.string.plan_route)
        press(R.string.create_trip)
        val planned = saved { it.stops.isNotEmpty() }
        assertEquals(route.guides.map { content.atlas.guide(it)!!.name }, planned.stays().map { it.city!!.name })
        assertTrue(planned.days.all { day -> planned.stops.any { it.date == day.date } })

        press(R.string.write)
        enter(R.string.notes, "Meet at Tokyo Station")
        press(R.string.save_changes)
        press(R.string.part_money)
        press(R.string.add_bill)
        press(R.string.currency)
        enter(R.string.search_currency, "JPY")
        ui.onAllNodes(hasText("JPY", substring = true) and hasClickAction() and !hasSetTextAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        enter(R.string.amount, "15000")
        enter(R.string.rate_of, "0.82", "JPY")
        enter(R.string.what_for, "Train")
        press(R.string.save_bill)
        press("Train")
        enter(R.string.what_for, "Rail tickets")
        press(R.string.save_bill)
        restoration.emulateSavedInstanceStateRestore()
        val trip = saved { it.costs.singleOrNull()?.label == "Rail tickets" }
        assertEquals(12_300L, trip.costs.single().amountBdt)
        assertEquals("Meet at Tokyo Station", trip.memo)
    }

    @Test fun aWeekInMalaysiaIsPlannedPaidAndExported() {
        val people = List(4) { Traveller("$it", "Person $it", if (it < 2) "Adult" else "Child") }
        val start = LocalDate.now().plusDays(40)
        open(listOf(Trip("kl", "Kuala Lumpur week", "$start", "${start.plusDays(6)}", 250_000, people).repaired().withGuide(app.assets.atlas().guide("kuala-lumpur")!!).copy(stops = emptyList())))
        press("Kuala Lumpur week")
        press(R.string.part_prepare)
        val papers = content.country("malaysia")!!.documents.take(2)
        papers.forEach { press(it.text) }
        press(R.string.part_plan)
        val titles = listOf("Arrive in KL", "KLCC park", "Batu Caves", "Central Market", "Bird park", "Lake gardens", "Fly home")
        titles.forEachIndexed { i, title ->
            val chip = hasContentDescription(word(R.string.day_number, i + 1) + ", ", substring = true)
            ui.onAllNodes(hasScrollToNodeAction() and hasAnyDescendant(hasContentDescription(word(R.string.day_number, 1) + ", ", substring = true) or chip)).onLast().performScrollToNode(chip)
            ui.onNode(chip).performSemanticsAction(SemanticsActions.OnClick)
            if (i == 0) restoration.emulateSavedInstanceStateRestore()
            press(R.string.name_this_day)
            enter(R.string.day_title, title)
            enter(R.string.notes_short, "Meet at 9 on day ${i + 1}")
            press(R.string.save_changes)
            sees(title)
        }
        press(R.string.part_money)
        for ((name, amount) in listOf("Flights" to "120000", "Hotel" to "45000")) {
            press(R.string.add_bill)
            enter(R.string.what_for, name)
            enter(R.string.amount, amount)
            press(R.string.save_bill)
        }
        val trip = saved { it.costs.size == 2 && it.checkedDocuments.size == 2 && it.days.all { d -> d.title.isNotEmpty() } }
        assertEquals(titles, trip.days.map { it.title })
        assertEquals(titles.indices.map { "Meet at 9 on day ${it + 1}" }, trip.days.map { it.notes })
        val fee = VisaEngine.cost(content.country("malaysia")!!, 4, 0, false, trip.takaRates()).taka!!
        sees(Words(words).taka(250_000 - 165_000 - fee), part = true)
        val text = ExportTrip.render(ExportTrip.pieces(Words(words), trip, content, LocalDate.now()))
        assertTrue(Words(words).taka(165_000 + fee) in text)
        assertEquals(2, text.lines().count { it.startsWith("[x]") })
        trip.days.forEach { assertTrue(it.title in text && it.notes in text) }
        content.country("malaysia")!!.sources.forEach { assertTrue(it.url in text) }
    }

    @Test fun aGuideBecomesATripWithAReservation() {
        open()
        val krabi = content.atlas.guide("krabi")!!.let { name(it.name, it.nameBn) }
        search(krabi)
        // Places inside Krabi name it too, but the city itself comes first.
        ui.onAllNodes(hasText(krabi) and hasClickAction() and !hasSetTextAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        press(R.string.disc_by_hand)
        press(R.string.create_trip)
        val stop = saved { it.stops.isNotEmpty() }.stops.first()
        press(R.string.part_plan)
        press(content.atlas.pointFor(stop.place)!!.let { name(it.name, it.nameBn) })
        enter(R.string.notes_short, "Meet by the pier")
        press(R.string.back)
        press(R.string.trip_part_book)
        press(R.string.add)
        enter(R.string.booking_label, "Beach hotel")
        press(R.string.save_booking)
        val trip = saved { it.bookings.isNotEmpty() && it.stops.any { s -> s.notes.isNotEmpty() } }
        assertEquals("Meet by the pier", trip.stops.first { it.id == stop.id }.notes)
        assertEquals("Beach hotel", trip.bookings.single().name)
    }

    /** The first acceptance scenario: find places, lose the connection, get it back. */
    @Test fun searchRecoversAfterAFailure() {
        open()
        search("Kawran")
        sees(word(R.string.search_failed))
        answer = { url ->
            // The place's own page also looks for photos close by, which may stay offline.
            if (!url.startsWith("https://photon.komoot.io/api/?q=Kawran")) throw IOException("offline")
            Json.parseToJsonElement("""{"features":[{"properties":{"name":"Kawran Café","city":"Dhaka","country":"Bangladesh","countrycode":"BD"},"geometry":{"coordinates":[90.3938,23.7513]}}]}""").jsonObject
        }
        press(R.string.try_again)
        sees("Kawran Café")
        press("Kawran Café")
        press(R.string.save_place)
        ui.waitUntil(10_000) { TripStore(file).load().saved.singleOrNull()?.name == "Kawran Café" }
    }

    @Test fun theJournalStaysOutOfExports() {
        content = app.assets.content(bengali)
        val trip = Trip("one", "Test", "2027-01-01", "2027-01-01", 1000, listOf(Traveller("id", "One", "Adult")), stops = listOf(Stop(content.atlas.guide("krabi")!!.place, stars = 4, reflection = "Personal memory"))).repaired()
        val text = ExportTrip.render(ExportTrip.pieces(Words(app), trip, content, LocalDate.now()))
        assertTrue(content.atlas.guide("krabi")!!.let { name(it.name, it.nameBn) } in text)
        assertFalse("Personal memory" in text)
    }
}
