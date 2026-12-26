package app.chhuti

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.chhuti.ui.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.time.LocalDate

/** Looking for something, leaving for a seller, coming back, and keeping what was booked. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
abstract class BookScreens : ScreenTest() {
    protected val start: LocalDate = LocalDate.now().plusDays(60)
    protected fun day(n: Long) = Dates.format(start.plusDays(n))
    protected fun people(adults: Int = 2, children: Int = 0) = List(adults + children) { Traveller("p$it", listOf("Nila", "Rafi", "Tuli", "Abir")[it], if (it < adults) "Adult" else "Child") }
    /** Four days in Krabi, planned from its guide. */
    protected fun krabi(people: List<Traveller> = people(), bookings: List<Booking> = emptyList()) =
        Trip("krabi", "Krabi in winter", day(0), day(3), 250_000, people, bookings = bookings).repaired().withGuide(content.atlas.guide("krabi")!!)

    /** A phone that can be put away and picked up again. */
    inner class Phone : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
        init { ui.runOnUiThread { lifecycle.currentState = Lifecycle.State.RESUMED } }
        fun pause() { ui.runOnUiThread { lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE) }; ui.waitForIdle() }
        fun resume() { ui.runOnUiThread { lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME) }; ui.waitForIdle() }
        fun away() { ui.runOnUiThread { lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE); lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME) }; ui.waitForIdle() }
    }

    internal lateinit var stage: Stage
    internal fun page(page: Page.Booking, trips: List<Trip>, phone: Phone = Phone()) = show(trips) { at ->
        stage = at
        CompositionLocalProvider(LocalLifecycleOwner provides phone, LocalMapCanvas provides { picture, picked, _, events, modifier ->
            Column(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) { Text("${picture.pins.size} pins, picked $picked"); androidx.compose.material3.TextButton({ events.pin(picture.pins.first().id) }) { Text("first pin") } }
        }) { BookingPage(page) }
    }
    internal fun part(trip: Trip) = show(listOf(trip)) { at ->
        stage = at
        tripView(trip.id)?.let { view -> Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(16.dp)) { TripBookings(view) } }
    }
    protected fun trip(id: String = "krabi") = stage.book.trip(id)!!
    protected fun top() { ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToIndex(0); ui.waitForIdle() }
    protected fun reach(text: String) { if (!shows(text)) ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text) or hasContentDescription(text)) }
    protected fun opened(): String { ui.waitForIdle(); return shadowOf(app).nextStartedActivity?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: error("Nothing was opened") }

    protected val hotels = """{"elements":[
        {"type":"node","id":1,"lat":8.0335,"lon":98.8240,"tags":{"tourism":"hotel","name":"Ao Nang Bay Hotel","stars":"4","website":"https://example.com","phone":"+66 75 000 001","diet:halal":"yes","wheelchair":"yes"}},
        {"type":"node","id":2,"lat":8.0390,"lon":98.8300,"tags":{"tourism":"guest_house","name":"Palm Garden House"}},
        {"type":"node","id":3,"lat":8.0290,"lon":98.8210,"tags":{"tourism":"hotel","name":"Cliff View Resort","stars":"5"}},
        {"type":"node","id":4,"lat":8.0420,"lon":98.8170,"tags":{"tourism":"hostel","name":"Slumber Hostel","website":"https://example.org"}}]}"""
    /** Answers wherever the question is about, by moving the hotels there. */
    protected fun mapAnswers(url: String): JsonObject {
        if ("overpass" !in url) throw IOException("offline")
        val (lat, lon) = Regex("around%3A\\d+%2C([\\d.-]+)%2C([\\d.-]+)").find(url)!!.destructured
        val rows = Json.parseToJsonElement(hotels).jsonObject["elements"]!!.jsonArray.map { row -> JsonObject(row.jsonObject + mapOf(
            "lat" to JsonPrimitive(row.jsonObject["lat"]!!.jsonPrimitive.double - 8.0350 + lat.toDouble()), "lon" to JsonPrimitive(row.jsonObject["lon"]!!.jsonPrimitive.double - 98.8230 + lon.toDouble()))) }
        return JsonObject(mapOf("elements" to JsonArray(rows)))
    }
}

class BookScreensTest : BookScreens() {
    @Test fun aSellerOpensFilledInAndTheBookingComesHome() {
        val phone = Phone()
        page(Page.Booking("FLIGHT", "krabi", "out"), listOf(krabi()), phone)
        reach("KAYAK"); press("KAYAK")
        assertEquals("https://www.kayak.com/flights/DAC-KBV/${day(0)}/${day(3)}/2adults", opened())
        assertFalse(shows(word(R.string.shop_did_you)))
        phone.away()
        sees(word(R.string.shop_did_you)); sees("KAYAK", part = true)
        press(R.string.shop_yes)
        enter(R.string.shop_code, "AB12CD")
        enter(R.string.shop_price, "96000")
        press("Rafi")
        press(R.string.save_booking)
        await { trip().bookings.size == 2 }
        val (out, back) = trip().bookings.sortedBy { it.date }
        assertEquals(listOf("Flight", day(0), day(3)), listOf(out.kind, out.date, back.date))
        assertTrue(out.details.startsWith(word(R.string.shop_code_line, "AB12CD")) && "KAYAK" in out.details)
        val bill = trip().costs.single()
        assertEquals(listOf(96_000L, "p1", "Transport", costId(out.id)), listOf(bill.amountBdt, bill.payerId, bill.category, bill.id))
        top(); sees(word(R.string.shop_already_booked))
    }

    @Test fun theQuestionSurvivesTheEndOfTheApp() {
        TripStore(file).save(AppState(listOf(krabi())))
        val desk = Desk(TripBook(TripStore(file), { it.upgraded() }))
        await { desk.book.view.value is Shelf.Open }
        val phone = Phone()
        val home = Home(app) { url -> answer(url) }
        val again = StateRestorationTester(ui)
        again.setContent {
            val nav = rememberNav(); val scope = rememberCoroutineScope()
            val at = remember { Stage(home, desk, content, nav, SnackbarHostState(), scope, "Undo") }
            stage = at
            ChhutiTheme { CompositionLocalProvider(LocalStage provides at, LocalLifecycleOwner provides phone) { BookingPage(Page.Booking("FLIGHT", "krabi", "out")) } }
        }
        reach("KAYAK"); press("KAYAK"); phone.pause()
        again.emulateSavedInstanceStateRestore()
        phone.resume()
        sees(word(R.string.shop_did_you)); sees("KAYAK", part = true)
        press(R.string.shop_yes); press(R.string.save_booking)
        await { trip().bookings.size == 2 }
    }

    @Test fun theQuestionComesOnceAndNeverOverTheForm() {
        val phone = Phone()
        page(Page.Booking("FLIGHT", "krabi", "out"), listOf(krabi()), phone)
        reach("KAYAK"); press("KAYAK"); phone.away(); press(R.string.shop_yes)
        // Looking up the number in the mail app.
        enter(R.string.shop_code, "AB12CD"); phone.away()
        assertFalse(shows(word(R.string.shop_did_you)))
        press(R.string.save_booking)
        await { trip().bookings.size == 2 }
        phone.away()
        assertFalse("It is answered", shows(word(R.string.shop_did_you)))
    }

    @Test fun theQuestionIsAskedOnTheHotelMapToo() {
        answer = ::mapAnswers
        val phone = Phone()
        page(Page.Booking("STAY", "krabi"), listOf(krabi()), phone)
        reach(word(R.string.shop_map)); press(R.string.shop_map); press("Ao Nang Bay Hotel"); press("Ao Nang Bay Hotel")
        press(R.string.shop_rooms); phone.away()
        sees(word(R.string.shop_did_you)); press(R.string.shop_yes); press(R.string.save_booking)
        await { trip().bookings.singleOrNull()?.name == "Ao Nang Bay Hotel" }
    }

    @Test fun aSingleTicketLeavesTheWayHomeOpen() {
        page(Page.Booking("FLIGHT", "krabi", "out"), listOf(krabi()))
        press(R.string.shop_one_way)
        reach(word(R.string.shop_note_it)); press(R.string.shop_note_it); press(R.string.save_booking)
        await { trip().bookings.isNotEmpty() }
        assertEquals(listOf(day(0)), trip().bookings.map { it.date })
        assertNull(trip().needs(content.atlas, rules = content::country).first { it.id == "back" }.booked)
    }

    @Test fun aNewTicketAfterTheTripMovedHasItsOwnBill() {
        val old = krabi().let { it.copy(bookings = listOf(Booking("Flight", "Old flight", day(-30), "", "need:out@${day(-30)}")), costs = listOf(CostItem(costId("need:out@${day(-30)}"), "Old flight", 50_000, "Transport"))) }
        part(old)
        fun note() { ui.onAllNodes(hasText(word(R.string.shop_have_short)) and hasClickAction()).onFirst().run { performScrollTo(); performSemanticsAction(SemanticsActions.OnClick) }; ui.waitForIdle() }
        note(); enter(R.string.shop_price, "৬০০০০"); press(R.string.save_booking)
        await { trip().costs.size == 2 }
        assertEquals(mapOf(costId("need:out@${day(-30)}") to 50_000L, costId("need:out@${day(0)}") to 60_000L), trip().costs.associate { it.id to it.amountBdt })
    }

    @Test fun aSecondNoteShowsTheBillInsteadOfAskingForAPriceItWouldLose() {
        val id = "need:out@${day(0)}"
        page(Page.Booking("FLIGHT", "krabi", "out"), listOf(krabi().copy(bookings = listOf(Booking("Flight", "BG 388", day(0), "", id)), costs = listOf(CostItem(costId(id), "BG 388", 50_000, "Transport")))))
        reach(word(R.string.shop_note_it)); press(R.string.shop_note_it)
        sees(word(R.string.shop_in_money)); assertFalse(shows(word(R.string.shop_price)))
        press(R.string.save_booking)
        await { trip().bookings.first { it.id == id }.name != "BG 388" }
        assertEquals(50_000L, trip().costs.single().amountBdt)
    }

    @Test fun lookingForAnotherCityDoesNotSettleThisOne() {
        val krabi = krabi()
        page(Page.Booking("STAY", "krabi"), listOf(krabi))
        press("Krabi"); enter(R.string.search_label, "Phuket")
        ui.onAllNodes(hasText("Phuket") and hasClickAction() and !hasSetTextAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        reach(word(R.string.shop_note_it)); press(R.string.shop_note_it)
        press(R.string.save_booking)
        await { trip().bookings.isNotEmpty() }
        assertTrue(trip().bookings.single().name, "Phuket" in trip().bookings.single().name)
        assertFalse(trip().bookings.single().id.startsWith("need:"))
    }

    @Test fun nothingIsSearchedForDaysThatAreOver() {
        val today = LocalDate.now()
        fun on(n: Long) = Dates.format(today.plusDays(n))
        val under = Trip("krabi", "Under way", on(-2), on(3), 0, people()).repaired().withGuide(content.atlas.guide("krabi")!!)
        page(Page.Booking("STAY", "krabi"), listOf(under))
        reach("Booking.com"); press("Booking.com")
        opened().let { assertTrue(it, "checkin=${on(0)}&checkout=${on(3)}" in it) }
    }

    @Test fun theLastDayDoesNotClaimThatAllIsBooked() {
        val today = LocalDate.now()
        val over = Trip("krabi", "Last day", Dates.format(today.minusDays(3)), Dates.format(today), 0, people()).repaired().withGuide(content.atlas.guide("sylhet")!!).copy(days = List(4) { DayPlan(Dates.format(today.minusDays(3L - it)), city = content.atlas.guide(if (it == 3) "dhaka" else "sylhet")!!.place, transport = if (it == 3) "Walk" else "") })
        show(listOf(over)) { stage = it; BookTab() }
        reach(word(R.string.shop_open_trip, "Last day"))
        assertFalse(shows(word(R.string.shop_all_for, "Last day")))
    }

    @Test fun notYetIsRespected() {
        val phone = Phone()
        page(Page.Booking("FLIGHT", "krabi"), listOf(krabi()), phone)
        phone.away()
        assertFalse("Nobody was opened", shows(word(R.string.shop_did_you)))
        reach("KAYAK"); press("KAYAK"); phone.away(); press(R.string.shop_not_yet)
        press("KAYAK"); phone.away()
        assertFalse(shows(word(R.string.shop_did_you)))
        assertTrue(trip().bookings.isEmpty())
    }

    @Test fun childrenCountOnceTheirAgesAreKnown() {
        page(Page.Booking("FLIGHT", "krabi", "out"), listOf(krabi(people(2, 1))))
        sees(word(R.string.book_ages_needed))
        reach("KAYAK"); press("KAYAK"); assertFalse("children" in opened())
        top()
        press(R.string.book_ages_needed)
        press(word(R.string.shop_child, "1") + ", " + word(R.string.shop_age_pick))
        press(app.resources.getQuantityString(R.plurals.shop_years, 7, 7))
        press(R.string.done)
        assertFalse(shows(word(R.string.book_ages_needed)))
        reach("KAYAK"); press("KAYAK"); assertTrue(opened().endsWith("/2adults/children-7"))
    }

    @Test fun hotelsNearThePlan() {
        answer = ::mapAnswers
        page(Page.Booking("STAY", "krabi"), listOf(krabi()))
        reach(word(R.string.shop_hotels_plan)); reach("Slumber Hostel")
        ui.onAllNodes(hasText(word(R.string.halal_listed)) and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        await { !shows("Slumber Hostel") }
        press("Ao Nang Bay Hotel")
        press(R.string.shop_rooms)
        opened().let { assertTrue(it, it.startsWith("https://www.booking.com/searchresults.html?ss=Ao+Nang+Bay+Hotel") && "checkin=${day(0)}&checkout=${day(3)}" in it) }
        press(R.string.shop_keep)
        await { trip().stops.any { it.place.name == "Ao Nang Bay Hotel" && it.date.isEmpty() } }
        press(R.string.shop_booked_this)
        press(R.string.save_booking)
        await { trip().bookings.isNotEmpty() }
        assertEquals("Stay" to "Ao Nang Bay Hotel", trip().bookings.single().let { it.kind to it.name })
    }

    @Test fun theMapShowsTheSameHotels() {
        answer = ::mapAnswers
        val planned = krabi()
        page(Page.Booking("STAY", "krabi"), listOf(planned))
        reach(word(R.string.shop_map)); press(R.string.shop_map)
        sees("${4 + planned.near(planned.destination!!, day(0), day(3)).size} pins, picked null")
        press("first pin")
        sees("picked https://www.openstreetmap.org/node/", part = true)
        press(R.string.shop_list)
        reach(word(R.string.shop_hotels_plan))
    }

    @Test fun offlineTheSellersStayAndTheMapCanBeTriedAgain() {
        page(Page.Booking("STAY", null, Wanted(content.atlas.guide("kandy")!!.place, null, day(0), day(2)).item()), emptyList())
        reach(word(R.string.shop_hotels_failed))
        sees("Booking.com")
        answer = ::mapAnswers
        press(R.string.try_again)
        reach("Palm Garden House")
    }

    @Test fun withoutATripItAsksWhichOne() {
        page(Page.Booking("ACTIVITY", null, Wanted(content.atlas.guide("krabi")!!.place, null, day(1), day(2)).item()), listOf(krabi()))
        reach(word(R.string.shop_note_it)); press(R.string.shop_note_it)
        press("Krabi in winter")
        press(R.string.save_booking)
        await { trip().bookings.singleOrNull()?.kind == "Activity" }
        assertEquals(day(1), trip().bookings.single().date)
    }

    @Test fun aBusIsForOneDay() {
        page(Page.Booking("TRAIN_BUS", null, Wanted(content.atlas.guide("sylhet")!!.place, homeAirports["DAC"], day(0), day(2)).item()), emptyList())
        reach("Shohoz")
        assertTrue(shows(Dates.pretty(day(0)), part = true)); assertFalse(shows(Dates.pretty(day(2)), part = true))
        press("Shohoz"); assertFalse(Dates.format(start.plusDays(2)) in opened())
    }

    @Test fun whoOnlyWatchesReadsAndIsNotAskedToFillIn() {
        val watched = krabi(bookings = listOf(Booking("Stay", "Railay Village", day(0), "Code 4471", "stay")))
        TripStore(file).save(AppState(listOf(watched), links = mapOf("krabi" to ShareLink(role = "viewer"))))
        val desk = Desk(TripBook(TripStore(file), { it.upgraded() }))
        val phone = Phone()
        var searching by mutableStateOf(false)
        show(desk = desk) { at ->
            CompositionLocalProvider(LocalLifecycleOwner provides phone) {
                if (searching) BookingPage(Page.Booking("FLIGHT", "krabi")) else tripView("krabi")?.let { view -> Column(Modifier.verticalScroll(rememberScrollState())) { TripBookings(view) } }
            }
        }
        assertFalse(shows(word(R.string.add)) || shows(word(R.string.shop_have_short)))
        press("Railay Village"); sees("Code 4471", part = true); assertFalse(shows(word(R.string.save_booking))); press(R.string.close)
        ui.runOnUiThread { searching = true }
        reach("KAYAK"); press("KAYAK"); phone.away()
        assertFalse(shows(word(R.string.shop_did_you)))
    }

    @Test fun insuranceAndEsimSayWhatIsKnown() {
        page(Page.Booking("INSURANCE", null, Wanted(content.atlas.guide("paris")!!.place, null, day(0), day(5)).item()), emptyList())
        sees(word(R.string.book_required_schengen))
        reach("Bimafy")
    }

    @Test fun aRuleNobodyConfirmedSaysSo() {
        page(Page.Booking("INSURANCE", null, Wanted(content.atlas.guide("bali")!!.place, null, day(0), day(5)).item()), emptyList())
        val paper = content.country("indonesia")!!.documents.first { it.id == "insurance" }
        assertFalse(paper.confirmed)
        sees(paper.text + "\n" + word(R.string.not_confirmed))
    }

    @Test fun theTripKnowsWhatIsOpen() {
        val planned = krabi(bookings = listOf(Booking("Stay", "Railay Village", day(0), "", "stay", "14:00")))
        part(planned)
        val needs = planned.needs(content.atlas, rules = content::country)
        sees(word(R.string.shop_progress, "1", "${needs.size}"))
        press(needs.first { it.id == "transfer" }.let { word(R.string.shop_go_transfer, "Krabi") })
        assertEquals(Page.Booking("TRANSFER", "krabi", "transfer"), stage.nav.top.page)
        // Everything the old list could do: change, and remove with a way back.
        press("Railay Village")
        enter(R.string.address, "Railay West")
        press(R.string.save_booking)
        await { trip().bookings.single().address == "Railay West" }
        assertEquals("14:00", trip().bookings.single().time)
        press("Railay Village"); sees(word(R.string.to_calendar)); press(R.string.remove_booking)
        await { trip().bookings.isEmpty() }
        press(R.string.add); enter(R.string.booking_label, "BG 388"); press(R.string.save_booking)
        await { trip().bookings.singleOrNull()?.name == "BG 388" }
    }

    @Test fun theTabGathersEveryTripAndStartsASearch() {
        val other = Trip("sylhet", "Tea gardens", day(20), day(22), 0, people(), bookings = listOf(Booking("Train", "Parabat Express", day(20), "Coach KA", "train", "06:20"))).repaired().withGuide(content.atlas.guide("sylhet")!!)
        show(listOf(krabi(bookings = listOf(Booking("Stay", "Railay Village", day(0), "", "stay"))), other)) { stage = it; BookTab() }
        sees(word(R.string.shop_where_to))
        reach("Railay Village"); reach("Parabat Express"); press("Parabat Express")
        sees("Coach KA", part = true); press(R.string.close)
        reach(word(R.string.shop_honest))
        top()
        ui.onAllNodes(hasScrollToNodeAction())[1].performScrollToNode(hasText(word(R.string.shop_door_esim)))
        press(R.string.shop_door_esim)
        press(R.string.shop_find_esim); enter(R.string.search_label, "Krabi")
        ui.onAllNodes(hasText("Krabi") and hasClickAction() and !hasSetTextAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        sees("Thailand")
        press(R.string.shop_find_esim)
        val opened = stage.nav.top.page as Page.Booking
        assertEquals("ESIM", opened.need)
        assertEquals("krabi", Wanted.of(opened.item)!!.to!!.guide)
    }
}

/** Pictures of all of it in every look. Only with CHHUTI_SCREENS=1. */
open class BookGalleryTest : BookScreens() {
    protected open val look = "light"
    @Before fun onlyWhenAsked() {
        assumeTrue(System.getenv("CHHUTI_SCREENS") == "1")
        System.getenv("CHHUTI_PHOTOS")?.let { File(it).copyRecursively(File(app.cacheDir, "pictures"), overwrite = true) }
    }
    private val some get() = krabi(people(2, 1), listOf(Booking("Stay", "Railay Village Resort", day(0), "Confirmation: 4471902", "stay", "14:00", "Railay West, Krabi"), Booking("Flight", "Thai Airways TG 322", day(0), "Confirmation: XK4P2Q", "fly", "02:40")))
        .let { it.copy(costs = listOf(CostItem(costId("fly"), "Flight", 118_400, "Transport", "p0", original = "118400", rate = "1"))) }
    private fun down(id: Int) { reach(word(id)); ui.onAllNodes(hasScrollAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 900f) }; ui.waitForIdle() }

    @Test fun tab() {
        show(listOf(some)) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { CompositionLocalProvider(LocalRoom provides 112.dp) { BookTab() } } }
        shot("$look-book-1-tab")
        down(R.string.shop_mine); shot("$look-book-2-tab")
        top(); ui.onAllNodes(hasScrollAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 1500f) }; shot("$look-book-3-tab")
    }
    @Test fun part() { part(some); shot("$look-book-4-part"); ui.onNodeWithText(word(R.string.shop_booked)).performScrollTo(); ui.onNodeWithText(word(R.string.shop_honest)).performScrollTo(); shot("$look-book-5-part") }
    @Test fun flight() { page(Page.Booking("FLIGHT", "krabi", "out"), listOf(krabi(people(2, 1)))); shot("$look-book-6-flight"); down(R.string.shop_compare); shot("$look-book-7-flight") }
    @Test fun stay() { answer = ::mapAnswers; page(Page.Booking("STAY", "krabi"), listOf(krabi())); shot("$look-book-8-stay"); down(R.string.shop_hotels_plan); shot("$look-book-9-stay"); press("Ao Nang Bay Hotel"); shot("$look-book-10-hotel") }
    @Test fun map() { answer = ::mapAnswers; page(Page.Booking("STAY", "krabi"), listOf(krabi())); reach(word(R.string.shop_map)); press(R.string.shop_map); press("first pin"); shot("$look-book-15-map") }
    @Test fun home() { val phone = Phone(); page(Page.Booking("TRAIN_BUS", null, Wanted(content.atlas.guide("sylhet")!!.place, homeAirports["DAC"], day(0), day(2)).item()), emptyList(), phone); shot("$look-book-16-train"); reach("Shohoz"); press("Shohoz"); phone.away(); shot("$look-book-17-home") }
    @Test fun activity() { page(Page.Booking("ACTIVITY", "krabi"), listOf(krabi())); shot("$look-book-11-activity") }
    @Test fun insurance() { page(Page.Booking("INSURANCE", null, Wanted(content.atlas.guide("paris")!!.place, null, day(0), day(5)).item()), emptyList()); shot("$look-book-12-insurance") }
    @Test fun form() { part(some); press(R.string.add); shot("$look-book-13-form") }
    @Test fun empty() { page(Page.Booking("STAY", null), emptyList()); shot("$look-book-14-empty") }
}
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class DarkBookGalleryTest : BookGalleryTest() { override val look = "dark" }
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class BlackBookGalleryTest : BookGalleryTest() { override val look = "black"; override val pure = true }
@Config(qualifiers = "bn-w411dp-h891dp-420dpi") class BengaliBookGalleryTest : BookGalleryTest() { override val look = "bn" }
@Config(qualifiers = "w360dp-h720dp-320dpi", fontScale = 2f) class LargeBookGalleryTest : BookGalleryTest() { override val look = "large" }
