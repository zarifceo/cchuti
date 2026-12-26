package app.chhuti.logic

import app.chhuti.*
import app.chhuti.ui.privateCopy
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class MergeTest {
    private val people = List(3) { Traveller("p$it", "Person $it", "Adult") }
    private val here = Place("Ao Nang", "Krabi", 8.0316, 98.8225)
    private fun stop(id: String, date: String = "2027-02-08", time: String = "") = Stop(here.copy(name = id), date, time, id = id)
    private val base = Trip("t", "Krabi", "2027-02-08", "2027-02-12", 200_000, people,
        stops = listOf(stop("a"), stop("b"), stop("c")), costs = listOf(CostItem("hotel", "Hotel", 5000, "Stay", "p0")),
        checklist = listOf(PackingItem("Passports", id = "k1")), ideas = listOf("Kayak"),
        polls = listOf(Poll("q", "Where to eat?", listOf(PollOption("x", "Market"), PollOption("y", "Beach"))))).repaired()

    private fun Trip.doc() = Merge.canonical(sharedDoc())
    private fun merge(mine: Trip, theirs: Trip, from: Trip = base) = Merge.merge(from.doc(), mine.sharedDoc(), theirs.doc())
    private fun Merge.Result.trip() = base.withShared(doc)

    @Test fun differentEditsAreBothKept() {
        val mine = base.copy(name = "Krabi 2027", stops = base.stops.map { if (it.id == "a") it.copy(time = "10:00") else it })
        val theirs = base.copy(memo = "Meet at gate 4", stops = base.stops.map { if (it.id == "a") it.copy(notes = "Bring water") else it } + stop("d"),
            costs = base.costs + CostItem("boat", "Boat", 1200, "Tickets", "p1"))
        val result = merge(mine, theirs)
        assertTrue(result.clashes.isEmpty())
        val trip = result.trip()
        assertEquals("Krabi 2027", trip.name)
        assertEquals("Meet at gate 4", trip.memo)
        assertEquals("10:00" to "Bring water", trip.stops.first { it.id == "a" }.run { time to notes })
        assertEquals(setOf("a", "b", "c", "d"), trip.stops.map { it.id }.toSet())
        assertEquals(listOf("hotel", "boat"), trip.costs.map { it.id })
        assertEquals(trip, merge(theirs, mine).trip().copy(updatedAt = trip.updatedAt))
    }

    @Test fun theSameFieldKeepsTheSharedValueAndOffersMineBack() {
        val mine = base.copy(stops = base.stops.map { if (it.id == "b") it.copy(time = "09:00", notes = "same") else it })
        val theirs = base.copy(stops = base.stops.map { if (it.id == "b") it.copy(time = "15:00", notes = "same") else it })
        val result = merge(mine, theirs)
        val clash = result.clashes.single()
        assertEquals(listOf("stops", "b"), clash.path)
        assertEquals("09:00", clash.mine.text("time"))
        assertEquals("15:00", clash.theirs.text("time"))
        assertEquals("15:00", result.trip().stops.first { it.id == "b" }.time)
        assertEquals("09:00", result.trip().applying(clash).stops.first { it.id == "b" }.time)
    }

    @Test fun anEditBeatsADeletionButAgreementDeletes() {
        val without = base.copy(stops = base.stops.filter { it.id != "b" })
        val edited = base.copy(stops = base.stops.map { if (it.id == "b") it.copy(notes = "Booked!") else it })
        for (result in listOf(merge(without, edited), merge(edited, without))) assertEquals("Booked!", result.trip().stops.first { it.id == "b" }.notes)
        for (result in listOf(merge(without, base), merge(base, without), merge(without, without))) assertEquals(listOf("a", "c"), result.trip().stops.map { it.id })
    }

    @Test fun aBillIsNeverStitchedTogetherFromTwoEdits() {
        val mine = base.copy(costs = listOf(base.costs[0].copy(amountBdt = 8200, currency = "JPY", original = "10000", rate = "0.82")))
        val theirs = base.copy(costs = listOf(base.costs[0].copy(amountBdt = 6000, label = "Hotel, two nights")))
        val result = merge(mine, theirs)
        val bill = result.trip().costs.single()
        assertEquals("Hotel, two nights", bill.label)
        assertEquals(listOf<Any>(6000L, "BDT"), listOf(bill.amountBdt, bill.currency))
        val back = result.trip().applying(result.clashes.single()).costs.single()
        assertEquals(listOf<Any>(8200L, "JPY", "10000", "0.82", "Hotel, two nights"), listOf(back.amountBdt, back.currency, back.original, back.rate, back.label))
    }

    @Test fun votesFromSeveralPeopleAddUp() {
        fun vote(who: String, what: String) = base.copy(polls = listOf(base.polls[0].copy(votes = mapOf(who to what))),
            stops = base.stops.map { if (it.id == "a") it.copy(votes = mapOf(who to 1)) else it })
        val trip = merge(vote("rafi", "x"), vote("nila", "y")).trip()
        assertEquals(mapOf("rafi" to "x", "nila" to "y"), trip.polls.single().votes)
        assertEquals(2, trip.stops.first { it.id == "a" }.votes.size)
        val withdrawn = merge(trip.copy(polls = listOf(trip.polls[0].copy(votes = trip.polls[0].votes - "rafi"))), trip, trip).trip()
        assertEquals(mapOf("nila" to "y"), withdrawn.polls.single().votes)
    }

    @Test fun shorteningTheTripReportsPlansOnTheLostDays() {
        val shorter = base.onDates("2027-02-08", "2027-02-10")
        val planned = base.copy(days = base.days.map { if (it.date == "2027-02-12") it.copy(title = "Four islands tour") else it })
        for (result in listOf(merge(shorter, planned), merge(planned, shorter))) {
            assertEquals(3, result.trip().days.size)
            assertEquals("Four islands tour", result.clashes.single { it.path == listOf("days", "2027-02-12") }.mine.text("title"))
        }
    }

    @Test fun aRemovedTravellerStaysWhileABillNeedsThem() {
        val without = base.copy(travellers = people.take(2))
        val billed = base.copy(costs = base.costs + CostItem("taxi", "Taxi", 300, "Transport", "p2"))
        for (result in listOf(merge(without, billed), merge(billed, without))) assertTrue(result.trip().travellers.any { it.id == "p2" })
        assertEquals(2, merge(without, base).trip().travellers.size)
    }

    @Test fun fieldsFromANewerVersionSurvive() {
        val newer = base.doc().let { doc -> JsonObject(doc + ("theme" to JsonPrimitive("sunset")) +
            ("stops" to JsonArray(doc.getValue("stops").jsonArray.map { JsonObject(it.jsonObject + ("ticket" to buildJsonObject { put("seat", "12A") })) }))) }
        val mine = base.withShared(newer).let { it.copy(stops = it.stops.map { s -> if (s.id == "a") s.copy(notes = "mine") else s }) }
        val result = Merge.merge(Merge.canonical(newer), mine.sharedDoc(), Merge.canonical(newer))
        assertEquals("sunset", result.doc.text("theme"))
        val stop = result.doc.getValue("stops").jsonArray[0].jsonObject
        assertEquals("12A", stop.getValue("ticket").jsonObject.text("seat"))
        assertEquals("mine", stop.text("notes"))
    }

    @Test fun journalsAndDocumentChecklistsStayOnThePhone() {
        val private = base.copy(checkedDocuments = listOf("passport"), stops = base.stops.map { it.copy(stars = 5, reflection = "Loved it") })
        val doc = private.sharedDoc()
        for (secret in listOf("Loved it", "stars", "reflection", "checkedDocuments")) assertFalse(secret, secret in doc.toString())
        val merged = private.withShared(merge(private, base.copy(memo = "hi")).doc)
        assertEquals("hi", merged.memo)
        assertEquals(listOf("passport"), merged.checkedDocuments)
        assertTrue(merged.stops.all { it.stars == 5 && it.reflection == "Loved it" })
    }

    @Test fun ownPicturesStayOnThePhone() {
        val mine = base.copy(photos = listOf(DayPhoto("picture-1", base.startDate, 5)))
        assertFalse("picture-1" in mine.sharedDoc().toString() || "photos" in mine.sharedDoc())
        val merged = mine.withShared(merge(mine, base.copy(memo = "hi")).doc)
        assertEquals("hi", merged.memo)
        assertEquals(mine.photos, merged.photos)
        // Nobody can put one here through the group either.
        assertEquals(mine.photos, mine.withShared(JsonObject(mine.sharedDoc() + ("photos" to JsonArray(emptyList())))).photos)
        val removed = mine.copy(photos = emptyList())
        assertEquals(mine.photos, removed.undo(mine, removed).photos)
        assertEquals("A picture added since then stays", listOf("new"), mine.copy(photos = listOf(DayPhoto("new"))).undo(mine, mine.copy(name = "x")).photos.map { it.id })
        assertTrue(mine.restoredCopy().photos.isEmpty())
        assertTrue(mine.privateCopy("Copy").photos.isEmpty())
    }

    @Test fun aReasonFromAstraSurvivesAnEditOnAPhoneWith40() {
        val shared = base.copy(stops = base.stops.map { it.copy(why = "Quiet before nine") })
        // 4.0 writes a stop without the field it doesn't know.
        val edited = shared.copy(stops = shared.stops.map { it.copy(notes = "Bring water") }).sharedDoc()
        val old = JsonObject(edited + ("stops" to JsonArray(edited.getValue("stops").jsonArray.map { JsonObject(it.jsonObject - "why") })))
        val after = base.withShared(Merge.merge(shared.sharedDoc(), old, shared.sharedDoc()).doc)
        assertTrue(after.stops.all { it.why == "Quiet before nine" && it.notes == "Bring water" })
    }

    @Test fun postgresNumberFormattingIsNotAnEdit() {
        val doc = base.copy(stops = listOf(stop("a").copy(place = Place("x", "", 0.00001, 100.0)))).sharedDoc()
        val rewritten = Json.parseToJsonElement(doc.toString().replace("1.0E-5", "0.000010").replace("100.0", "100")).jsonObject
        assertNotEquals(doc, rewritten)
        assertTrue(doc.same(rewritten))
        assertFalse(doc.same(JsonObject(doc + ("name" to JsonPrimitive("other")))))
    }

    @Test fun reorderingSurvivesOtherPeoplesAdditions() {
        val mine = base.copy(checklist = listOf("k3", "k1", "k2").map { PackingItem(it, id = it) })
        val from = base.copy(checklist = listOf("k1", "k2", "k3").map { PackingItem(it, id = it) })
        val theirs = from.copy(checklist = from.checklist + PackingItem("k4", id = "k4"))
        assertEquals(listOf("k3", "k4", "k1", "k2"), merge(mine, theirs, from).trip().checklist.map { it.id })
    }

    @Test fun undoRevertsOneChangeAndKeepsLaterOnes() {
        val removed = base.copy(stops = base.stops.filter { it.id != "b" })
        val later = removed.copy(memo = "added later", stops = removed.stops + stop("z"))
        val undone = later.undo(before = base, after = removed)
        assertEquals(setOf("a", "b", "c", "z"), undone.stops.map { it.id }.toSet())
        assertEquals("added later", undone.memo)
    }

    @Test fun historyDescribesChangesInAFewWords() {
        val after = base.copy(name = "New name", stops = base.stops.drop(1) + stop("d"), costs = listOf(base.costs[0].copy(amountBdt = 1)))
        val changes = describe(base.doc(), after.doc()).map { it.jsonObject }
        assertEquals(setOf("stops add d", "stops remove a", "costs edit Hotel", "trip edit null"), changes.map { "${it.text("kind")} ${it.text("do")} ${it.text("name")}" }.toSet())
        assertTrue(describe(base.doc(), base.copy(stops = List(90) { stop("s$it") }).doc()).size <= 40)
    }

    /** Three phones edit at random, sync in any order, and must end up identical with every surviving edit present. */
    @Test fun randomEditsConverge() {
        repeat(300) { seed ->
            val random = Random(seed)
            var server = base.sharedDoc()
            class Phone(val name: String) { var trip = base; var known = server }
            val phones = List(3) { Phone("phone$it") }
            val added = mutableSetOf<String>()
            fun Phone.sync() {
                val theirs = Merge.canonical(server)
                val result = Merge.merge(Merge.canonical(known), trip.sharedDoc(), theirs)
                trip = trip.withShared(result.doc)
                server = result.doc
                known = result.doc
            }
            repeat(25) { step ->
                val phone = phones.random(random)
                val id = "n$seed-$step"
                phone.trip = when (random.nextInt(6)) {
                    0 -> phone.trip.copy(stops = phone.trip.stops + stop(id)).also { added += id }
                    1 -> phone.trip.copy(memo = id)
                    2 -> phone.trip.copy(stops = phone.trip.stops.map { if (random.nextBoolean()) it.copy(notes = id) else it })
                    3 -> phone.trip.copy(costs = phone.trip.costs + CostItem(id, id, 100, "Food", "p1")).also { added += id }
                    4 -> phone.trip.copy(checklist = phone.trip.checklist.map { it.copy(done = !it.done) })
                    else -> phone.trip.copy(ideas = phone.trip.ideas + id).also { added += id }
                }
                if (random.nextInt(3) == 0) phones.random(random).sync()
            }
            repeat(2) { phones.forEach { it.sync() } }
            val final = phones.map { it.trip.copy(updatedAt = 0) }
            assertEquals("seed $seed", final[0], final[1])
            assertEquals("seed $seed", final[1], final[2])
            val present = final[0].stops.map { it.id } + final[0].costs.map { it.id } + final[0].ideas
            assertTrue("seed $seed lost ${added - present.toSet()}", present.containsAll(added))
            assertEquals(present.size, present.toSet().size)
        }
    }

    @Test fun aJournalOutlivesAPlaceSomebodyElseRemoved() {
        val mine = base.copy(stops = base.stops.map { if (it.id == "b") it.copy(stars = 4, reflection = "Best tea") else it })
        val without = mine.withShared(base.copy(stops = base.stops.filter { it.id != "b" }).doc())
        assertEquals(KeptNote("b", 4, "Best tea", "2027-02-08"), without.kept.getValue("b"))
        assertFalse("Best tea" in without.sharedDoc().toString())
        val back = without.withShared(base.doc())
        assertEquals(4 to "Best tea", back.stops.first { it.id == "b" }.let { it.stars to it.reflection })
        assertTrue(back.kept.isEmpty())
        // Taking the place out oneself, and changing one's mind.
        val removed = mine.copy(stops = mine.stops.filter { it.id != "b" })
        assertEquals("Best tea", removed.undo(mine, removed).stops.first { it.id == "b" }.reflection)
    }
}
