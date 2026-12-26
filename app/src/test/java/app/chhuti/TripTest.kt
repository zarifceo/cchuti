package app.chhuti

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.core.app.ActivityOptionsCompat
import app.chhuti.ui.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** The parts of an open trip, before, during and after it. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
abstract class TripTest : ScreenTest() {
    protected val people = listOf("Rafi", "Nila", "Tuli").mapIndexed { i, name -> Traveller("p$i", name, "Adult", member = "m$i") }
    private var stage: Stage? = null
    protected var picked: List<Uri> = emptyList()

    /** Tokyo for three days and Kyoto for two, from [start]. */
    protected fun trip(start: LocalDate): Trip {
        val tokyo = content.atlas.guide("tokyo")!!
        val kyoto = content.atlas.guide("kyoto")!!
        val day = { i: Int -> Dates.format(start.plusDays(i.toLong())) }
        val stops = tokyo.places.take(3).mapIndexed { i, tip -> Stop(tokyo.stop(tip), day(0), if (i == 1) "11:00" else "", id = "s$i", notes = if (i == 0) "Buy tickets at the gate, not online." else "") } +
            tokyo.places.drop(3).take(1).mapIndexed { i, tip -> Stop(tokyo.stop(tip), day(1), id = "n$i") } + Stop(tokyo.stop(tokyo.places.last()), id = "idea") +
            kyoto.places.take(2).mapIndexed { i, tip -> Stop(kyoto.stop(tip), day(3), id = "k$i") }
        return Trip("t", "Tokyo and Kyoto in spring", day(0), day(4), 900_000, people, memo = "Buy Suica cards at the airport.", stops = stops,
            costs = listOf(CostItem("a", "Flights with Biman", 280_000, "Transport", "p0"), CostItem("b", "Ryokan dinner", 9_840, "Food", "p1", currency = "JPY", original = "12000", rate = "0.82", participants = listOf("p0", "p1"), date = day(0)), CostItem("c", "Shinkansen", 41_000, "Shopping", "p0", date = day(3))),
            bookings = listOf(Booking("Stay", "Sakura Hotel Jimbocho", day(0), "Booking 4411", "h", "15:00"), Booking("Train", "Shinkansen to Kyoto", day(3), "Car 6, seats 3A to 3C", "r", "10:03")),
            checklist = listOf(PackingItem("Passport", true, "c1", "p0"), PackingItem("Power adapter", false, "c2"), PackingItem("Prayer mat", false, "c3"))).repaired().withGuide(tokyo)
            .let { it.assignCity(3, 4, kyoto.place, "Train") }.let { t -> t.copy(days = t.days.mapIndexed { i, d -> if (i == 0) d.copy(title = "Old Tokyo on foot") else d }) }
    }

    /** One sunny forecast for every request about the weather. */
    protected fun sunny(from: LocalDate) { answer = { url ->
        if ("open-meteo" !in url) throw java.io.IOException("offline")
        buildJsonObject {
            put("timezone", "Asia/Tokyo")
            putJsonObject("daily") {
                fun row(key: String, value: (Int) -> JsonPrimitive) = putJsonArray(key) { repeat(8) { add(value(it)) } }
                row("time") { JsonPrimitive(Dates.format(from.plusDays(it.toLong()))) }
                row("temperature_2m_min") { JsonPrimitive(11 + it % 3) }; row("temperature_2m_max") { JsonPrimitive(19 + it % 4) }
                row("precipitation_probability_max") { JsonPrimitive(listOf(5, 60, 10, 0)[it % 4]) }; row("weather_code") { JsonPrimitive(listOf(1, 61, 2, 0)[it % 4]) }
                row("sunrise") { JsonPrimitive("2027-01-01T06:40") }; row("sunset") { JsonPrimitive("2027-01-01T17:48") }
            }
        }
    } }

    protected fun openTrip(trip: Trip, shared: Boolean = false) {
        val link = ShareLink(3, trip.sharedDoc(), members = people.mapIndexed { i, p -> Member("m$i", if (i == 0) "owner" else "editor", p.name) }, name = "Rafi", syncedAt = System.currentTimeMillis())
        TripStore(file).save(AppState(listOf(trip), links = if (shared) mapOf("t" to link) else emptyMap()))
        val registry = object : ActivityResultRegistryOwner { override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) { dispatchResult(requestCode, picked) }
        } }
        show(desk = Desk(TripBook(TripStore(file), { it.upgraded() }), who = if (shared) Identity("m0", "someone@example.com") else null)) { on ->
            stage = on
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registry, LocalMapCanvas provides { _, _, _, _, m -> Box(m.background(Color(0xFFCFE3DC))) }) { tripView("t")?.let { TripPage(it) } }
        }
        await { stage != null && shows(trip.name) }
    }
    internal fun here(): Stage = stage!!
    protected fun now() = stage!!.book.trip("t")!!
    internal fun page() = ui.runOnIdle { stage!!.nav.top.page }
    protected fun part(id: Int) = press(id)

    protected fun picture(name: String): Uri {
        val file = File(app.cacheDir, name)
        val art = app.assets.open("destinations/covers/${name.substringBefore('.')}.webp").use(BitmapFactory::decodeStream)
        file.outputStream().use { art.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return Uri.fromFile(file)
    }
}

class TripPartsTest : TripTest() {
    @Test fun aNightMovesToTheOtherCityAndItsStopsWaitWithTheIdeas() {
        val trip = trip(LocalDate.now().plusDays(60))
        assertEquals(listOf(0 to 2, 3 to 4), trip.stays().map { it.first to it.last })
        assertNull("The last city keeps a night", trip.movingNight(0, true))
        val shorter = trip.movingNight(0, false)!!
        assertEquals(listOf(0 to 1, 2 to 4), shorter.trip.stays().map { it.first to it.last })
        assertEquals("Train", shorter.trip.stays()[1].arriveBy)
        assertEquals(trip.days[2].date, shorter.date)
        assertEquals(shorter.trip.stays().map { it.first to it.last }, trip.movingNight(1, true)!!.trip.stays().map { it.first to it.last })
        assertEquals(trip.stays(), shorter.trip.movingNight(0, true)!!.trip.stays())
        assertNull(trip.copy(days = trip.days.map { it.copy(city = trip.days[0].city) }).movingNight(0, true))
    }

    @Test fun theDayKnowsWhatIsNowAndWhatIsNext() {
        val route = trip(LocalDate.now()).stops.filter { it.id.startsWith("s") }.take(2).mapIndexed { i, stop -> stop.copy(time = if (i == 0) "09:00" else "12:00", minutes = 60) }
        val plan = timeline(route, listOf(null))
        assertEquals("s0" to false, momentOf(plan, 8 * 60).let { it.at!!.stop.id to it.here })
        assertEquals("s0" to true, momentOf(plan, 9 * 60 + 20).let { it.at!!.stop.id to it.here })
        assertEquals("s1" to false, momentOf(plan, 10 * 60).let { it.at!!.stop.id to it.here })
        assertNull(momentOf(plan, 20 * 60).at)
    }

    @Test fun everyPartOpensAndLeadsOn() {
        openTrip(trip(LocalDate.now().plusDays(60)), shared = true)
        press(R.string.trip_chat); assertEquals(Page.Chat("t"), page())
        ui.runOnIdle { here().nav.back() }
        press(R.string.trip_reader); assertEquals(Page.Reader("japan"), page()); ui.runOnIdle { here().nav.back() }
        press(R.string.trip_phrases); assertEquals(Page.Phrases("japan"), page()); ui.runOnIdle { here().nav.back() }
        part(R.string.part_plan)
        press(word(R.string.trip_say_lighter, 1))
        assertEquals(Page.Guide("t", word(R.string.trip_say_lighter, 1)), page()); ui.runOnIdle { here().nav.back() }
        press(word(R.string.trip_ask_day, 1)); assertEquals(Page.Guide("t", ""), page()); ui.runOnIdle { here().nav.back() }
        part(R.string.part_map); sees(word(R.string.map_credit))
        part(R.string.trip_part_book); sees("Sakura Hotel Jimbocho")
        part(R.string.part_money)
        press(R.string.trip_scan); assertEquals(Page.Import("t"), page()); ui.runOnIdle { here().nav.back() }
        press("Ryokan dinner"); assertEquals(Page.OfBill("t", "b"), page()); ui.runOnIdle { here().nav.back() }
        part(R.string.part_prepare)
        press("Prayer mat"); await { now().checklist.first { it.id == "c3" }.done }
        part(R.string.trip_part_memories); sees(word(R.string.trip_memories_wait))
    }

    @Test fun ideasJoinTheDayAndStopsChangePlaces() {
        openTrip(trip(LocalDate.now().plusDays(60)))
        part(R.string.part_plan)
        val names = now().stops.filter { it.id.startsWith("s") }.map { it.place.name }
        press(word(R.string.more_for, names[0])); press(R.string.move_later)
        await { now().stops.filter { it.date == now().days[0].date }.map { it.id }.take(2) == listOf("s1", "s0") }
        // The same is there without the menu, for a screen reader.
        val card = ui.onAllNodes(SemanticsMatcher("can move") { it.config.getOrNull(SemanticsActions.CustomActions)?.isNotEmpty() == true }).fetchSemanticsNodes().first()
        ui.runOnIdle { card.config[SemanticsActions.CustomActions].first { it.label == word(R.string.move_later) }.action() }
        await { now().stops.filter { it.date == now().days[0].date }.map { it.id }.take(2) == listOf("s0", "s1") }
        val idea = now().stops.first { it.id == "idea" }.place.name
        press(word(R.string.trip_add_named, idea))
        await { now().stops.first { it.id == "idea" }.date == now().days[0].date }
    }

    @Test fun notesAndBookingsAreKept() {
        openTrip(trip(LocalDate.now().plusDays(60)).copy(memo = "", costs = emptyList(), bookings = emptyList()))
        press(R.string.write); enter(R.string.notes, "Meet at Tokyo Station"); press(R.string.save_changes)
        await { now().memo == "Meet at Tokyo Station" }
        part(R.string.trip_part_book)
        press(R.string.add); enter(R.string.booking_label, "Beach hotel"); press(R.string.save_booking)
        await { now().bookings.singleOrNull()?.name == "Beach hotel" }
        press("Beach hotel"); press(R.string.remove_booking)
        await { now().bookings.isEmpty() }
    }

    @Test fun aHeldStopIsDraggedToAnotherPlace() {
        openTrip(trip(LocalDate.now().plusDays(60)).let { t -> t.copy(bookings = emptyList(), stops = t.stops.map { it.copy(notes = "") }) })
        part(R.string.part_plan)
        val day = now().days[0].date
        fun order() = now().stops.filter { it.date == day }.map { it.id }
        val names = now().stops.filter { it.date == day }.map { it.place.name }
        val list = ui.onAllNodes(hasScrollToNodeAction()).onLast()
        list.performScrollToNode(hasText(names[1]))
        ui.onNode(hasText(names[0]) and hasClickAction()).performTouchInput { down(center); advanceEventTime(700); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, 45f)) }; up() }
        await { order().first() == "s1" }
        assertEquals("A set time stays with its stop", "11:00", now().stops.first { it.id == "s1" }.time)
    }

    @Test fun picturesArePickedKeptPrivatelyAndRemoved() {
        openTrip(trip(LocalDate.now().minusDays(9)))
        part(R.string.trip_part_memories)
        picked = listOf(picture("tokyo.jpg"), picture("kyoto.jpg"), Uri.fromFile(File(app.cacheDir, "missing.jpg")))
        press(R.string.trip_add_photos)
        await { now().photos.size == 2 }
        val store = here().home.photos(here().desk)
        assertTrue(now().photos.all { store.file(it).length() > 1000 && it.date == now().days[0].date })
        assertTrue(store.file(now().photos[0]).path.startsWith(app.noBackupFilesDir.path))
        // A picture that is still in use stays, one that nobody knows goes.
        val stray = File(store.file(now().photos[0]).parentFile, "stray.jpg").apply { writeText("x") }
        store.sweep(AppState(listOf(now())), System.currentTimeMillis() + 7_200_000)
        assertFalse(stray.exists())
        assertTrue(now().photos.all { store.file(it).exists() })
        press(word(R.string.trip_photo_number, 1))
        press(R.string.remove)
        await { now().photos.size == 1 }
        press(many(3)); await { now().stops.any { it.stars == 3 } }
    }
    @Test fun picturesKeepComingWhenTheTabIsLeft() {
        openTrip(trip(LocalDate.now().minusDays(9)))
        part(R.string.trip_part_memories)
        picked = List(12) { picture("tokyo.jpg") }
        press(R.string.trip_add_photos)
        part(R.string.part_plan)
        await { now().photos.size == 12 }
    }

    @Test fun picturesWithTheSameNameOrAnOddDayStillOpen() {
        val start = LocalDate.now().minusDays(9)
        openTrip(trip(start).copy(photos = listOf(DayPhoto("one", Dates.format(start)), DayPhoto("one", Dates.format(start)), DayPhoto("two", "soon"))))
        part(R.string.trip_part_memories)
        press(word(R.string.trip_photo_number, 1))
        sees(word(R.string.trip_photo_number, 2))
    }

    @Test fun aDragEndsCleanlyWhenTheDayChangesUnderIt() {
        openTrip(trip(LocalDate.now().plusDays(60)).let { t -> t.copy(bookings = emptyList(), stops = t.stops.map { it.copy(notes = "") }) })
        part(R.string.part_plan)
        val names = now().stops.filter { it.id.startsWith("s") }.map { it.place.name }
        val list = ui.onAllNodes(hasScrollToNodeAction()).onLast()
        list.performScrollToNode(hasText(names[1]))
        fun card(i: Int) = ui.onNode(hasText(names[i]) and hasClickAction())
        card(0).performTouchInput { down(center); advanceEventTime(700); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, 45f)) } }
        ui.waitForIdle()
        // Somebody else's change arrives.
        ui.runOnIdle { here().book.editTrip("t") { t -> t.copy(stops = t.stops.map { if (it.id == "s2") it.copy(notes = "Closed on Monday") else it }) } }
        ui.waitForIdle()
        card(0).performTouchInput { up() }
        ui.waitForIdle()
        assertTrue(card(0).fetchSemanticsNode().positionInRoot.y < card(1).fetchSemanticsNode().positionInRoot.y)
    }

    @Test fun theDayTurnsWhileATripIsOpen() {
        val zone = java.util.TimeZone.getDefault()
        try {
            // Always at least a day apart, like before and after midnight, or before and after a long flight.
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Etc/GMT+12"))
            val today = LocalDate.now()
            var phase: Phase? = null
            show(listOf(trip(today.minusDays(4)))) { phase = tripView("t")?.phase }
            await { phase == Phase.DURING }
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Pacific/Kiritimati"))
            ui.mainClock.advanceTimeBy(61_000)
            await { phase == Phase.AFTER }
        } finally { java.util.TimeZone.setDefault(zone) }
    }
    private fun many(stars: Int) = app.resources.getQuantityString(R.plurals.stars, stars, stars) + ", " + now().stops.first().place.name
}

/** Pictures of every part, in every look the app has. Only with CHHUTI_SCREENS=1. */
open class TripGalleryTest : TripTest() {
    protected open val look = "light"
    private fun asked() = assumeTrue(System.getenv("CHHUTI_SCREENS") == "1")
    private fun down(times: Int) { repeat(times) { ui.onRoot().performTouchInput { swipe(center.copy(y = height * 0.72f), center.copy(y = height * 0.3f), 400) } } }

    @Test fun before() {
        asked()
        openTrip(trip(LocalDate.now().plusDays(60)))
        shot("trip-$look-1-home"); down(1); shot("trip-$look-1-home2"); down(2); shot("trip-$look-1-home3")
        part(R.string.part_plan); shot("trip-$look-2-plan"); down(1); shot("trip-$look-2-plan2"); down(3); shot("trip-$look-2-plan3")
        part(R.string.part_map); shot("trip-$look-3-map")
        part(R.string.part_money); shot("trip-$look-4-money"); down(2); shot("trip-$look-4-money2"); down(3); shot("trip-$look-4-money3")
        part(R.string.part_prepare); shot("trip-$look-5-prepare"); down(2); shot("trip-$look-5-prepare2"); down(3); shot("trip-$look-5-prepare3")
        part(R.string.trip_part_memories); shot("trip-$look-6-memories")
    }
    @Test fun during() {
        asked()
        val today = LocalDate.now()
        sunny(today)
        // Around the clock there has to be something left to do today.
        val hour = java.time.LocalTime.now().hour
        openTrip(trip(today).let { t -> t.copy(stops = t.stops.map { if (it.id == "s0") it.copy(time = "%02d:00".format(hour), minutes = 120) else if (it.id == "s1") it.copy(time = "") else it }) }, shared = true)
        shot("trip-$look-7-today"); down(1); shot("trip-$look-7-today2"); down(2); shot("trip-$look-7-today3")
        part(R.string.part_plan); shot("trip-$look-7-plan")
    }
    @Test fun after() {
        asked()
        picked = listOf(picture("tokyo.jpg"), picture("kyoto.jpg"), picture("osaka.jpg"))
        openTrip(trip(LocalDate.now().minusDays(9)).let { t -> t.copy(stops = t.stops.map { if (it.id == "s0") it.copy(stars = 5, reflection = "We were there before the crowds and had the gate to ourselves.") else it }) })
        shot("trip-$look-8-after")
        part(R.string.trip_part_memories); press(R.string.trip_add_photos); await { now().photos.size == 3 }
        Thread.sleep(300); shot("trip-$look-8-memories"); down(1); shot("trip-$look-8-memories2")
    }
}
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class DarkTripGalleryTest : TripGalleryTest() { override val look = "dark" }
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class BlackTripGalleryTest : TripGalleryTest() { override val look = "black"; override val pure = true }
@Config(qualifiers = "bn-w360dp-h780dp-420dpi", fontScale = 1.3f) class BengaliTripGalleryTest : TripGalleryTest() { override val look = "bn" }
@Config(qualifiers = "w320dp-h640dp-320dpi", fontScale = 2f) class LargeTextTripGalleryTest : TripGalleryTest() { override val look = "large" }
