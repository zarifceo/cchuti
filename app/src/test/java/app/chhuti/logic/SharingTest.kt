package app.chhuti.logic

import app.chhuti.*
import app.chhuti.TripSync.Outcome
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import kotlin.random.Random

/** Behaves like the real database functions: same checks, same errors, and PostgreSQL's habit of rewriting JSON. */
internal class FakeServer {
    class Row(var revision: Int, var doc: JsonObject, var updatedBy: String, val members: MutableMap<String, Member>)
    val rows = mutableMapOf<String, Row>()
    var pushes = 0

    private fun stored(value: JsonElement): JsonElement = when (value) {
        is JsonObject -> JsonObject(value.entries.sortedWith(compareBy({ it.key.length }, { it.key })).associate { it.key to stored(it.value) })
        is JsonArray -> JsonArray(value.map(::stored))
        is JsonPrimitive -> value.content.toBigDecimalOrNull()?.takeIf { !value.isString }?.let { JsonUnquotedLiteral(BigDecimal(value.content).toPlainString()) } ?: value
    }

    inner class Client(override val me: String) : SharedTrips {
        var offline = false
        /** Runs before the server sees a request, then after it has answered but before the phone hears it. */
        var before: suspend (String) -> Unit = {}
        var after: suspend (String) -> Unit = {}
        val downloads = mutableListOf<String>()

        private suspend fun <T> call(name: String, action: () -> T): T {
            if (offline) throw IOException("offline")
            before(name)
            val answer = synchronized(this@FakeServer) { action() }
            after(name)
            return answer
        }

        override suspend fun share(trip: String, doc: JsonObject, name: String) = call("share") {
            val row = rows[trip]
            if (row != null && row.members[me]?.role != "owner") throw ServiceError(409, "trip_taken")
            row?.revision ?: 1.also { rows[trip] = Row(1, stored(doc).jsonObject, me, mutableMapOf(me to Member(me, "owner", name))) }
        }

        override suspend fun remote(trip: String, withDoc: Boolean) = call(if (withDoc) "download" else "head") {
            if (withDoc) downloads += trip
            rows[trip]?.takeIf { me in it.members }?.let { Remote(it.revision, it.updatedBy, it.members.values.toList(), if (withDoc) it.doc else null) }
        }

        override suspend fun push(trip: String, expected: Int, doc: JsonObject, changes: JsonArray) = call("push") {
            val row = rows[trip]?.takeIf { me in it.members } ?: throw ServiceError(404, "trip_not_found")
            if (row.members.getValue(me).role == "viewer") throw ServiceError(403, "not_allowed")
            if (row.revision != expected) throw ServiceError(409, "stale", "${row.revision}")
            pushes++
            row.doc = stored(doc).jsonObject
            row.updatedBy = me
            ++row.revision
        }

        override suspend fun mine() = call("mine") { rows.filter { me in it.value.members }.mapValues { it.value.members.getValue(me).role } }
    }
}

class SharingTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = FakeServer()
    private val people = List(3) { Traveller("p$it", "Person $it", "Adult") }
    private val trip = Trip("t", "Krabi", "2027-02-08", "2027-02-10", 200_000, people,
        stops = listOf(Stop(Place("Ao Nang", "Krabi", 8.0316, 98.8225), id = "a"))).repaired()

    private inner class Phone(val user: String, val device: String = user) {
        val file = File(folder.root, "$device.json")
        val cloud = server.Client(user)
        val book = TripBook(TripStore(file), { it.upgraded() }, Dispatchers.Unconfined)
        val sync = TripSync(book, cloud) { 1000 }
        val trip get() = book.trip("t")!!
        val link get() = book.link("t")!!
        fun edit(change: (Trip) -> Trip) = book.editTrip("t", change)
        fun join(role: String = "editor") = server.rows.getValue("t").members.put(user, Member(user, role, user))
        /** The process dies. Only what reached the disk is left. */
        fun restarted(): Phone { book.close(); return Phone(user, device) }
    }

    private fun cost(id: String, taka: Long = 100, payer: String = "p0") = CostItem(id, "Cost $id", taka, "Food", payer)
    private fun Trip.content() = copy(updatedAt = 0)

    private suspend fun pair(): Pair<Phone, Phone> {
        val owner = Phone("owner")
        owner.book.put(trip)
        assertEquals(Outcome.DONE, owner.sync.share("t", "Rahim"))
        val friend = Phone("friend")
        friend.join()
        assertTrue(friend.sync.adopt("t"))
        assertEquals(owner.trip.content(), friend.trip.content())
        return owner to friend
    }

    @Test fun twoPhonesEditOfflineAndNothingDisappears() = runBlocking<Unit> {
        val (owner, friend) = pair()
        owner.cloud.offline = true
        owner.edit { it.copy(costs = it.costs + cost("hotel"), memo = "Gate 4", stops = it.stops.map { s -> s.copy(time = "") }) }
        assertThrows(IOException::class.java) { runBlocking { owner.sync.sync("t") } }
        friend.edit { it.copy(costs = it.costs + cost("taxi", payer = "p1"), name = "Krabi 2027") }
        friend.sync.sync("t")
        owner.cloud.offline = false
        assertEquals(Outcome.DONE, owner.sync.sync("t"))
        assertEquals(Outcome.DONE, friend.sync.sync("t"))
        assertEquals(owner.trip.content(), friend.trip.content())
        assertEquals(setOf("hotel", "taxi"), owner.trip.costs.map { it.id }.toSet())
        assertEquals("Krabi 2027" to "Gate 4", owner.trip.name to owner.trip.memo)
        assertTrue(owner.link.clashes.isEmpty() && friend.link.clashes.isEmpty())
    }

    @Test fun aSyncWithoutChangesUploadsNothing() = runBlocking<Unit> {
        val (owner, friend) = pair()
        repeat(3) { owner.sync.sync("t"); friend.sync.sync("t") }
        assertEquals(1, server.rows.getValue("t").revision)
        assertEquals(0, server.pushes)
        assertEquals("only adopting downloads the document", 1, friend.cloud.downloads.size + owner.cloud.downloads.size)
    }

    @Test fun anUnusualOrderIsNotUploadedAgainAndAgain() = runBlocking<Unit> {
        val (owner, friend) = pair()
        fun stop(id: String, time: String, day: String = "2027-02-09") = Stop(Place(id, "", 8.0, 98.0), day, time, id = id)
        // Straight into the state, past the repairs an ordinary edit goes through.
        owner.book.edit { state -> state.copy(trips = state.trips.map { it.copy(stops = listOf(stop("late", "18:00"), stop("free", ""), stop("early", "08:00"), stop("first", "10:00", "2027-02-08"))) }) }
        repeat(4) { owner.sync.sync("t"); friend.sync.sync("t") }
        assertEquals(1, server.pushes)
        assertEquals(listOf("first", "early", "late", "free"), friend.trip.stops.map { it.id })
        assertEquals(owner.trip.repaired().content(), friend.trip.content())
    }

    @Test fun aLostAnswerNeverDuplicatesAnExpense() = runBlocking<Unit> {
        var (owner, friend) = pair()
        owner.edit { it.copy(costs = it.costs + cost("dinner", 12_300)) }
        owner.cloud.after = { if (it == "push") throw IOException("connection lost") }
        assertThrows(IOException::class.java) { runBlocking { owner.sync.sync("t") } }
        assertEquals(2, server.rows.getValue("t").revision)
        // The phone restarts and the traveller corrects the amount before the next sync.
        owner = owner.restarted()
        owner.edit { it.copy(costs = it.costs.map { c -> c.copy(amountBdt = 12_500) }) }
        assertEquals(Outcome.DONE, owner.sync.sync("t"))
        friend.sync.sync("t")
        assertEquals(listOf(12_500L), friend.trip.costs.map { it.amountBdt })
        assertEquals(3, server.rows.getValue("t").revision)
        assertTrue(owner.link.clashes.isEmpty())
    }

    @Test fun aLostAnswerToTheFirstUploadKeepsTheNewerEdit() = runBlocking<Unit> {
        var owner = Phone("owner")
        owner.book.put(trip)
        owner.cloud.after = { if (it == "share") throw IOException("connection lost") }
        assertThrows(IOException::class.java) { runBlocking { owner.sync.share("t", "Rahim") } }
        owner = owner.restarted()
        owner.edit { it.copy(memo = "written later", stops = emptyList()) }
        assertEquals(Outcome.DONE, owner.sync.sync("t"))
        assertEquals("written later", server.rows.getValue("t").doc.text("memo"))
        assertTrue(owner.trip.stops.isEmpty())
        assertTrue(owner.link.clashes.isEmpty())
    }

    @Test fun sharingWorksOfflineAndUploadsLater() = runBlocking<Unit> {
        val owner = Phone("owner")
        owner.book.put(trip)
        owner.cloud.offline = true
        assertThrows(IOException::class.java) { runBlocking { owner.sync.share("t", "Rahim") } }
        owner.edit { it.copy(memo = "still offline") }
        owner.cloud.offline = false
        assertEquals(Outcome.DONE, owner.sync.sync("t"))
        assertEquals("still offline", server.rows.getValue("t").doc.text("memo"))
        assertEquals("owner", owner.link.role)
    }

    @Test fun losingARaceMergesAndTriesAgain() = runBlocking<Unit> {
        val (owner, friend) = pair()
        owner.edit { it.copy(costs = it.costs + cost("mine")) }
        var races = 0
        owner.cloud.before = { if (it == "push" && races++ < 3) { friend.edit { t -> t.copy(costs = t.costs + cost("race-$races")) }; friend.sync.sync("t") } }
        assertEquals(Outcome.DONE, owner.sync.sync("t"))
        friend.sync.sync("t")
        assertEquals(setOf("mine", "race-1", "race-2", "race-3"), friend.trip.costs.map { it.id }.toSet())
        assertEquals(owner.trip.content(), friend.trip.content())
    }

    @Test fun typingDuringASyncIsNotLost() = runBlocking<Unit> {
        val (owner, friend) = pair()
        friend.edit { it.copy(memo = "from friend") }
        friend.sync.sync("t")
        owner.cloud.after = { step -> if (step == "download") owner.edit { it.copy(ideas = it.ideas + "typed during download") } else if (step == "push") owner.edit { it.copy(ideas = (it.ideas + "typed during upload").distinct()) } }
        assertEquals(Outcome.DONE, owner.sync.sync("t"))
        owner.cloud.after = {}
        owner.sync.sync("t")
        friend.sync.sync("t")
        assertEquals("from friend", owner.trip.memo)
        assertEquals(setOf("typed during download", "typed during upload"), friend.trip.ideas.toSet())
    }

    @Test fun aViewerCannotChangeTheSharedTripAndKeepsTheirWork() = runBlocking<Unit> {
        val (owner, friend) = pair()
        friend.edit { it.copy(memo = "unsent when demoted") }
        friend.join("viewer")
        assertEquals(Outcome.DONE, friend.sync.sync("t"))
        assertEquals("viewer", friend.link.role)
        assertEquals("", friend.trip.memo)
        val kept = friend.book.state!!.trips.single { it.id != "t" }
        assertEquals("unsent when demoted" to "Krabi (my version)", kept.memo to kept.name)
        assertNull(friend.book.link(kept.id))
        assertEquals(1, server.rows.getValue("t").revision)
        owner.sync.sync("t")
        assertEquals("", owner.trip.memo)
    }

    @Test fun demotedBetweenReadingAndWriting() = runBlocking<Unit> {
        val (_, friend) = pair()
        friend.edit { it.copy(memo = "racing the owner") }
        friend.cloud.before = { if (it == "push") friend.join("viewer") }
        assertEquals(Outcome.DONE, friend.sync.sync("t"))
        assertEquals(1, server.rows.getValue("t").revision)
        assertEquals("racing the owner", friend.book.state!!.trips.single { it.id != "t" }.memo)
    }

    @Test fun aRemovedMemberKeepsTheTripButNoAccess() = runBlocking<Unit> {
        val (owner, friend) = pair()
        server.rows.getValue("t").members.remove("friend")
        friend.edit { it.copy(memo = "my own notes") }
        assertEquals(Outcome.ENDED, friend.sync.sync("t"))
        assertEquals("removed", friend.link.ended)
        assertEquals(Outcome.ENDED, friend.sync.sync("t"))
        owner.edit { it.copy(memo = "secret") }
        owner.sync.sync("t")
        assertEquals("my own notes", friend.trip.memo)
        friend.book.edit { it.keepOwnCopy("t") }
        val own = friend.book.state!!
        assertEquals("my own notes", own.trips.single().memo)
        assertNotEquals("t", own.trips.single().id)
        assertTrue(own.links.isEmpty())
    }

    @Test fun theSameAccountSeesItsTripsOnASecondPhone() = runBlocking<Unit> {
        val (owner, _) = pair()
        val tablet = Phone("owner", "tablet")
        assertEquals(listOf("t"), tablet.sync.discover())
        assertEquals(owner.trip.content(), tablet.trip.content())
        assertEquals("owner", tablet.link.role)
        tablet.edit { it.copy(memo = "from the tablet") }
        tablet.sync.sync("t")
        owner.sync.sync("t")
        assertEquals("from the tablet", owner.trip.memo)
        tablet.book.delete("t")
        tablet.book.edit { it.copy(hidden = it.hidden + "t") }
        assertTrue(tablet.sync.discover().isEmpty())
        // Joining again on purpose brings a hidden trip back.
        assertTrue(tablet.sync.adopt("t"))
        assertTrue(tablet.book.state!!.hidden.isEmpty())
    }

    @Test fun plansFromANewerAppSurviveAnOlderPhone() = runBlocking<Unit> {
        val (owner, friend) = pair()
        val row = server.rows.getValue("t")
        row.doc = JsonObject(row.doc + ("theme" to JsonPrimitive("sunset")))
        row.revision++
        row.updatedBy = "someone-new"
        friend.edit { it.copy(memo = "from an older app") }
        assertEquals(Outcome.DONE, friend.sync.sync("t"))
        owner.sync.sync("t")
        assertEquals("sunset" to "from an older app", row.doc.text("theme") to row.doc.text("memo"))
        assertEquals("from an older app", owner.trip.memo)
    }

    @Test fun aDocumentThisVersionCannotReadIsLeftAlone() = runBlocking<Unit> {
        val (_, friend) = pair()
        val row = server.rows.getValue("t")
        row.doc = JsonObject(row.doc + ("stops" to JsonPrimitive("a new kind of list")))
        row.revision++
        friend.edit { it.copy(memo = "waiting") }
        val mine = friend.trip
        assertEquals(Outcome.NEEDS_UPDATE, friend.sync.sync("t"))
        assertEquals(mine, friend.trip)
        assertEquals("a new kind of list", row.doc.text("stops"))
    }

    @Test fun clashesOfferMyVersionBack() = runBlocking<Unit> {
        val (owner, friend) = pair()
        owner.edit { it.copy(stops = it.stops.map { s -> s.copy(notes = "bring water") }) }
        friend.edit { it.copy(stops = it.stops.map { s -> s.copy(notes = "bring towels") }) }
        owner.sync.sync("t")
        friend.sync.sync("t")
        assertEquals("bring water", friend.trip.stops.single().notes)
        val clash = friend.link.clashes.single()
        friend.edit { it.applying(clash) }
        friend.sync.sync("t")
        owner.sync.sync("t")
        assertEquals("bring towels", owner.trip.stops.single().notes)
        assertTrue(owner.link.clashes.isEmpty())
    }

    /** Four phones with bad connections, lost answers and restarts. At the end all agree and every addition is there once. */
    @Test fun unreliableNetworksStillConverge() = runBlocking<Unit> {
        repeat(60) { seed ->
            server.rows.clear()
            folder.root.listFiles()!!.forEach { it.deleteRecursively() }
            val random = Random(seed)
            val first = Phone("u0")
            first.book.put(trip)
            first.sync.share("t", "u0")
            val phones = MutableList(4) { if (it == 0) first else Phone("u$it").also { phone -> phone.join(); phone.sync.adopt("t") } }
            val added = mutableSetOf<String>()
            repeat(50) { step ->
                val i = random.nextInt(4)
                val phone = phones[i]
                val id = "c$step"
                when (random.nextInt(9)) {
                    0, 1, 2 -> { phone.edit { it.copy(costs = it.costs + cost(id)) }; added += id }
                    3 -> phone.edit { it.copy(memo = id) }
                    4 -> phone.edit { it.copy(costs = it.costs.map { c -> if (random.nextInt(3) == 0) c.copy(amountBdt = step + 1L, label = id) else c }) }
                    5 -> phones[i] = phone.restarted()
                    else -> {
                        val fail = random.nextInt(4)
                        phone.cloud.before = { if (fail == 1 && random.nextInt(3) == 0) throw IOException("before") }
                        phone.cloud.after = { if (fail == 2 && random.nextInt(3) == 0) throw IOException("after") }
                        try { phone.sync.sync("t") } catch (_: IOException) { }
                    }
                }
            }
            phones.forEach { it.cloud.before = {}; it.cloud.after = {} }
            repeat(2) { phones.forEach { assertEquals(Outcome.DONE, it.sync.sync("t")) } }
            val trips = phones.map { it.trip.content() }
            assertEquals("seed $seed", 1, trips.toSet().size)
            assertEquals("seed $seed", added.sorted(), trips[0].costs.map { it.id }.sorted())
            assertEquals("seed $seed", 0L, trips[0].balances().sumOf { it.net })
            phones.forEach { it.book.close() }
        }
    }

    @Test fun somebodyInvitedAgainGetsTheTripBack() = runBlocking<Unit> {
        val (owner, friend) = pair()
        server.rows.getValue("t").members.remove("friend")
        assertEquals(Outcome.ENDED, friend.sync.sync("t"))
        owner.edit { it.copy(memo = "meanwhile") }
        owner.sync.sync("t")
        friend.join()
        assertTrue(friend.sync.adopt("t"))
        assertEquals("An untouched copy is replaced", listOf("t"), friend.book.state!!.trips.map { it.id })
        assertEquals("meanwhile" to "", friend.trip.memo to friend.link.ended)
        server.rows.getValue("t").members.remove("friend")
        friend.sync.sync("t")
        friend.edit { it.copy(memo = "my own plan") }
        friend.join()
        friend.cloud.offline = true
        assertThrows(IOException::class.java) { runBlocking { friend.sync.adopt("t") } }
        assertEquals("A failed download changes nothing", "my own plan", friend.trip.memo)
        friend.cloud.offline = false
        assertTrue(friend.sync.adopt("t"))
        assertEquals("meanwhile", friend.trip.memo)
        assertEquals("my own plan", friend.book.state!!.trips.single { it.id != "t" }.memo)
    }

    @Test fun oneBrokenTripDoesNotHideTheOthers() = runBlocking<Unit> {
        val owner = Phone("owner")
        for (id in listOf("broken", "t")) { owner.book.put(trip.copy(id = id)); owner.sync.share(id, "Rahim") }
        server.rows.getValue("broken").let { it.doc = JsonObject(it.doc + ("startDate" to JsonPrimitive("+999999999-12-31"))) }
        assertTrue("t" in Phone("owner", "tablet").sync.discover())
    }
}
