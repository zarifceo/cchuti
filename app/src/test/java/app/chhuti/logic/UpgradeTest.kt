package app.chhuti.logic

import app.chhuti.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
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

    /** Written by the code of 4.0: a shared trip with changes still to send, one that may only be looked at, a private one, and one in the bin. */
    @Test fun everythingFrom40IsStillThere() = runBlocking<Unit> {
        val source = File("src/test/fixtures/trips-4.0.json")
        val written = tripJson.parseToJsonElement(source.readText())
        val file = File(folder.root, "phone.json").also { source.copyTo(it) }
        // The bin is emptied after thirty days.
        val then = 1_790_000_400_000
        val state = TripStore(file).load().upgraded(then)
        TripStore(file).save(state)
        // Everything is written again, under the names 4.0 looks for. New fields only come on top.
        fun holds(old: JsonElement, new: JsonElement?, at: String): Unit = when (old) {
            is JsonObject -> old.forEach { (key, value) -> holds(value, (new as? JsonObject)?.get(key), "$at.$key") }
            is JsonArray -> { assertEquals(at, old.size, (new as? JsonArray)?.size); old.forEachIndexed { i, value -> holds(value, new!!.jsonArray[i], "$at[$i]") } }
            else -> assertEquals(at, old, new)
        }
        holds(written, tripJson.parseToJsonElement(file.readText()), "")
        assertEquals(state, TripStore(file).load().upgraded(then))

        // The changes that waited reach the group, and nothing private goes along.
        val trip = state.trips.first { it.id == "shared-trip" }
        val link = state.links.getValue(trip.id)
        val server = FakeServer()
        server.rows[trip.id] = FakeServer.Row(7, link.base!!, "m1", link.members.associateBy { it.id }.toMutableMap())
        val book = TripBook(TripStore(file), { it.upgraded() }, Dispatchers.Unconfined)
        book.opened()
        assertEquals(TripSync.Outcome.DONE, TripSync(book, server.Client("m0")) { 1000 }.sync(trip.id))
        val doc = server.rows.getValue(trip.id).doc
        assertEquals("Gate 6", doc.text("memo"))
        assertEquals(2, doc.getValue("costs").jsonArray.size)
        for (word in listOf("photos", "kept", "checkedDocuments", "Before the crowds", "Blossoms")) assertFalse(word, word in doc.toString())
        assertEquals(trip.copy(updatedAt = 0), book.trip(trip.id)!!.copy(updatedAt = 0))
        assertEquals(1, book.link(trip.id)!!.clashes.size)
        // Looking alone uploads nothing, although the group's document was written without the new fields.
        server.rows["watched-trip"] = FakeServer.Row(3, state.links.getValue("watched-trip").base!!, "m0", mutableMapOf("m1" to Member("m1", "owner", "Nila"), "m0" to Member("m0", "viewer", "Rahim")))
        for (id in listOf(trip.id, "watched-trip")) assertEquals(TripSync.Outcome.DONE, TripSync(book, server.Client("m0")) { 1000 }.sync(id))
        assertEquals(1, server.pushes)
        assertEquals(state.trips.size, book.state!!.trips.size)
        book.close()
    }

    @Test fun brokenPicturesDontTakeTheTripWithThem() {
        val file = File(folder.root, "phone.json")
        file.writeText("""{"format":4,"trips":[{"id":"a","name":"Krabi","startDate":"2027-02-08","endDate":"2027-02-09","budgetBdt":5,"travellers":[{"id":"1","name":"A","kind":"Adult"}],
            "photos":[{"id":"one","date":"2027-02-08","at":1},{"id":"one","date":"2027-02-09"},{"date":"2027-02-08"},{"id":"../../device","date":"2027-02-08"},{"id":"two","date":"soon"},{"id":"three","date":"2027-03-01"}]}]}""")
        val trip = TripStore(file).load().upgraded().trips.single()
        assertEquals(listOf("one" to "2027-02-08", "two" to "2027-02-08", "three" to "2027-03-01"), trip.photos.map { it.id to it.date })
        assertEquals(trip, trip.repaired())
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
