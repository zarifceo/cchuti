package app.chhuti.logic

import app.chhuti.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The fixture files were written by the released code of each version, not by hand. */
class UpgradeTest {
    @get:Rule val folder = TemporaryFolder()

    private fun open(version: String): AppState {
        val file = File(folder.root, "$version.json")
        File("src/test/fixtures/trips-$version.json").copyTo(file)
        val store = TripStore(file)
        val state = store.load().upgraded()
        // Opening, saving and opening again must not change anything further.
        store.save(state)
        assertEquals(state, TripStore(file).load().upgraded())
        assertEquals(File("src/test/fixtures/trips-$version.json").readText(), File(file.path + ".v3").readText())
        return state
    }

    @Test fun version1TripKeepsItsPlanDocumentsAndBudget() {
        val state = open("1.0")
        val trip = state.trips.first { it.id == "malaysia-trip" }
        assertEquals("Eid in Malaysia", trip.name)
        assertEquals(listOf("Rahim", "Nila", "Tuli", "Abir"), trip.travellers.map { it.name })
        assertTrue(trip.travellers.all { it.passport == "BD" })
        assertEquals(7, trip.days.size)
        assertEquals("Batu Caves at 9, বাটু গুহা", trip.days[1].notes)
        assertEquals(listOf("passport", "photo"), trip.checkedDocuments)
        val country = parseCountryFixture("malaysia")
        assertEquals(177_400L, trip.costs.sumOf { it.amountBdt } + trip.visaCost(country)!!.taka!!)
    }

    @Test fun version1TripsWithoutDaysGetThem() {
        val nepal = open("1.0").trips.first { it.id == "nepal-trip" }
        assertEquals(listOf("2027-04-01", "2027-04-02", "2027-04-03", "2027-04-04"), nepal.days.map { it.date })
        assertTrue(nepal.nepalFirstVisitThisYear)
    }

    @Test fun singaporeRateBecomesAnOrdinaryRate() {
        val trip = open("1.0").trips.first { it.id == "singapore-trip" }
        assertNull(trip.sgdToBdt)
        assertEquals(mapOf("SGD" to "91.35"), trip.rates)
        // SGD 30 for each of two people at 91.35.
        assertEquals(5481L, trip.visaCost(parseCountryFixture("singapore"))!!.taka)
    }

    @Test fun version2ReservationsAndPackingGetTheirOwnIds() {
        val trip = open("2.0").trips.single()
        assertEquals(listOf("Adaptor" to true, "Adaptor" to false, "Sunscreen" to false), trip.checklist.map { it.name to it.done })
        assertEquals(3, trip.checklist.map { it.id }.toSet().size)
        assertEquals(2, trip.bookings.map { it.id }.toSet().size)
        assertEquals(listOf("Ao Nang Beach", "Railay West", "Phra Nang Cave Beach", "Tiger Cave Temple").toSet(), trip.stops.map { it.place.name }.toSet())
        // Two phones that upgrade the same backup agree on the ids they invent.
        assertEquals(trip.checklist, trip.copy(checklist = trip.checklist.map { it.copy(id = "") }).repaired().checklist)
    }

    @Test fun version3JapanTripKeepsStopsMoneyAndJournal() {
        val state = open("3.2")
        val trip = state.trips.first { it.id == "japan-trip" }
        assertEquals(12, trip.stops.size)
        assertEquals(listOf("Tokyo", "Tokyo", "Kyoto", "Kyoto", "Osaka", "Osaka"), trip.days.map { it.city?.name })
        assertEquals("Train", trip.days[2].transport)
        val pass = trip.costs.single()
        assertEquals(12_300L, pass.amountBdt)
        assertEquals("equal", pass.split)
        assertEquals(listOf("person-0 pays person-1 6150"), trip.settlements().map { "${it.from.id} pays ${it.to.id} ${it.amount}" })
        assertEquals(5 to "Best morning", trip.stops.first { it.id == "stop-0" }.run { stars to reflection })
        assertEquals("Meet at gate 4", trip.memo)
        assertEquals(listOf("Museum", "Ramen"), trip.ideas)
        assertEquals("Hikari 505", trip.bookings.single().name)
        assertEquals("Cox’s Bazar", state.trips.first { it.id == "cox-trip" }.destination?.name)
    }

    @Test fun anOlderVersionCanStillReadANewFile() {
        val state = open("3.2")
        // Version 3.2 ignores fields it doesn't know. Everything it needs has to keep its old name and type.
        val old = Json { ignoreUnknownKeys = true }
        val text = tripJson.encodeToString(AppState.serializer(), state)
        val trip = old.parseToJsonElement(text).let { old.decodeFromJsonElement(OldState.serializer(), it) }.trips.first()
        assertEquals("japan-trip", trip.id)
        assertEquals(12, trip.stops.size)
        assertEquals(12_300L, trip.costs.single().amountBdt)
    }

    @Test fun damagedValuesAreRepairedInsteadOfBreakingScreens() {
        val here = Place("Somewhere", "", 123.0, 500.0)
        val trip = Trip("x", "Odd", "2027-02-30", "2027-02-10", -5, emptyList(),
            days = listOf(DayPlan("2027-02-08"), DayPlan("2027-02-09", "Beach")),
            stops = listOf(Stop(here, "2027-02-09", "25:99", 0, id = "s", stars = 9), Stop(here, "2030-01-01", "10:00", id = "s2"), Stop(here, id = "s")),
            costs = listOf(CostItem("c", "Odd", -1, "Food", split = "thirds"))).repaired()
        assertEquals("2027-02-08" to "2027-02-10", trip.startDate to trip.endDate)
        assertEquals(listOf("", "Beach", ""), trip.days.map { it.title })
        assertEquals(1, trip.travellers.size)
        assertEquals(0L, trip.budgetBdt)
        assertEquals(listOf("s", "s2"), trip.stops.map { it.id })
        assertEquals(listOf("2027-02-09", ""), trip.stops.map { it.date })
        assertTrue(trip.stops.all { it.time.isEmpty() && it.minutes >= 1 && it.stars <= 5 && it.place.lat <= 90 && it.place.lon <= 180 })
        assertEquals(0L to "equal", trip.costs.single().run { amountBdt to split })
        assertEquals(trip, trip.repaired())
    }

    @Test fun restoredBackupsAreSeparateTrips() {
        val trip = open("3.2").trips.first()
        val copy = trip.restoredCopy()
        assertNotEquals(trip.id, copy.id)
        assertEquals("Japan by rail (restored)", copy.name)
        assertEquals(trip, copy.copy(id = trip.id, name = trip.name))
        // A version 1 backup has no days. It used to be refused.
        assertEquals(6, trip.copy(days = emptyList()).restoredCopy().days.size)
        for (bad in listOf(trip.copy(name = " "), trip.copy(startDate = "soon"), trip.copy(costs = listOf(trip.costs[0].copy(amountBdt = 0)))))
            assertThrows(IllegalArgumentException::class.java) { bad.restoredCopy() }
    }

    /** Written by version 3.2 itself on a phone, with a bill in yen that leaves one child out. */
    @Test fun aTripPlannedInVersion32OpensUnchanged() {
        val file = File(folder.root, "phone.json").also { File("src/test/resources/saved-by-3.2.json").copyTo(it) }
        val trip = TripStore(file).load().upgraded().trips.single { it.name == "Japan by rail" }
        assertEquals("2027-02-09" to "2027-02-14", trip.startDate to trip.endDate)
        assertEquals(12, trip.stops.size)
        assertEquals("Meet at gate fou", trip.memo)
        val bill = trip.costs.single()
        assertEquals(listOf("Railpass", "JPY", 12_300L), listOf(bill.label, bill.currency, bill.amountBdt))
        val parts = bill.parts(trip.travellers)
        assertEquals(3, parts.size)
        assertEquals(12_300L, parts.values.sum())
        assertTrue(trip.travellers.single { it.id !in parts }.name.startsWith("Child"))
    }

    @Test fun oldTicksGetTheirCountry() {
        val trip = open("1.0").trips.first { it.id == "malaysia-trip" }
        val named = trip.namedTicks(testAtlas)
        assertEquals(listOf("malaysia/passport", "malaysia/photo"), named.checkedDocuments)
        assertEquals(named, named.namedTicks(testAtlas))
    }

    @Test fun valuesThatWouldBreakAScreenAreRepaired() {
        val people = listOf(Traveller("a", "A", "Adult"))
        val wild = Place("Nowhere", "", 900.0, -900.0)
        val trip = Trip("t", "T", "2027-02-08", "2027-02-09", 0, people, destination = wild, days = listOf(DayPlan("2027-02-08", city = wild)),
            costs = listOf(CostItem("c", "C", 10, "Food", "a", date = "99999-01-01")), payments = listOf(Payment("p", "a", "a", 1, "soon"))).repaired()
        for (place in listOf(trip.destination!!, trip.days.first().city!!)) assertTrue(place.lat in -90.0..90.0 && place.lon in -180.0..180.0)
        assertEquals("", trip.costs.single().date)
        assertTrue(trip.payments.all { it.date.isEmpty() })
        assertNull(Dates.parseOrNull("+999999999-12-31"))
    }
}

@kotlinx.serialization.Serializable private class OldState(val trips: List<OldTrip>)
@kotlinx.serialization.Serializable private class OldTrip(val id: String, val name: String, val startDate: String, val endDate: String, val budgetBdt: Long,
    val travellers: List<OldTraveller>, val sgdToBdt: Double?, val days: List<OldDay>, val costs: List<OldCost>, val stops: List<OldStop>, val checklist: List<OldItem>, val bookings: List<OldBooking>)
@kotlinx.serialization.Serializable private class OldTraveller(val id: String, val name: String, val kind: String)
@kotlinx.serialization.Serializable private class OldDay(val date: String, val title: String, val notes: String, val transport: String)
@kotlinx.serialization.Serializable private class OldCost(val id: String, val label: String, val amountBdt: Long, val category: String, val payerId: String?, val currency: String, val original: String, val rate: String, val participants: List<String>)
@kotlinx.serialization.Serializable private class OldPlace(val name: String, val area: String, val lat: Double, val lon: Double, val country: String?)
@kotlinx.serialization.Serializable private class OldStop(val place: OldPlace, val date: String, val time: String, val minutes: Int, val notes: String, val id: String, val stars: Int, val reflection: String)
@kotlinx.serialization.Serializable private class OldItem(val name: String, val done: Boolean)
@kotlinx.serialization.Serializable private class OldBooking(val kind: String, val name: String, val date: String, val details: String)

internal fun parseCountryFixture(id: String): CountryFile =
    tripJson.decodeFromString(CountryFile.serializer(), File("src/test/fixtures/countries/$id.json").readText())
