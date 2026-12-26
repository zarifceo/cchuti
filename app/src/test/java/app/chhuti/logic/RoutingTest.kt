package app.chhuti.logic

import app.chhuti.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.random.Random

class RoutingTest {
    @get:Rule val folder = TemporaryFolder()
    private val beach = Place("Ao Nang", "Krabi", 8.0316, 98.8225)
    private val temple = Place("Tiger Cave Temple", "Krabi", 8.1266, 98.9245)
    private val pier = Place("Pier", "Krabi", 8.0330, 98.8240)

    private fun answer(seconds: Double, meters: Double, gap: Double = 5.0) = buildJsonObject {
        put("code", "Ok")
        putJsonArray("routes") { addJsonObject { put("duration", seconds); put("distance", meters); put("geometry", "_p~iF~ps|U_ulLnnqC_mqNvxq`@") } }
        putJsonArray("waypoints") { addJsonObject { put("distance", 1.0) }; addJsonObject { put("distance", gap) } }
    }

    private fun stop(name: String, time: String = "", minutes: Int = 60, by: String = "") = Stop(beach.copy(name = name), "2027-04-01", time, minutes, id = name, by = by)
    private fun leg(minutes: Int) = Leg("car", minutes, 1.0, routed = true)

    @Test fun decodesTheStandardPolylineExample() {
        assertEquals(listOf(38.5 to -120.2, 40.7 to -120.95, 43.252 to -126.453), decodeShape("_p~iF~ps|U_ulLnnqC_mqNvxq`@"))
        assertTrue(decodeShape("").isEmpty())
    }

    @Test fun routesAreFetchedOnceAndKeptOffline() = runBlocking<Unit> {
        val asked = mutableListOf<String>()
        val cache = File(folder.root, "routes.json")
        val router = Router(cache, "https://routes.example") { asked += it; answer(900.0, 7000.0) }
        val first = router.route(beach, temple, "car")
        assertEquals("https://routes.example/routed-car/route/v1/driving/98.822500,8.031600;98.924500,8.126600?overview=simplified&geometries=polyline", asked.single())
        assertEquals(23, first.minutes)
        assertEquals(7.0, first.km, 0.001)
        assertTrue(first.routed)
        assertEquals(3, first.shape.size)
        val restarted = Router(cache, "https://routes.example") { throw IOException("offline") }
        assertEquals(first, restarted.route(beach, temple, "car"))
        assertEquals(first, restarted.saved(beach, temple, "car"))
        assertNull(restarted.saved(temple, beach, "car"))
        assertThrows(IOException::class.java) { runBlocking { restarted.route(beach, temple, "walk") } }
    }

    @Test fun aStopWithoutARoadIsSaidToHaveNone() = runBlocking<Unit> {
        // Railay West can only be reached by boat: the nearest mapped street is kilometres away.
        val leg = Router(File(folder.root, "r.json"), "x") { answer(600.0, 4000.0, gap = 2600.0) }.route(beach, temple, "car")
        assertTrue(leg.noRoad && !leg.routed)
        assertThrows(IOException::class.java) { runBlocking { Router(File(folder.root, "s.json"), "x") { buildJsonObject { put("code", "NoRoute") } }.route(beach, temple, "car") } }
        assertThrows(IOException::class.java) { runBlocking { Router(File(folder.root, "t.json"), "x") { answer(1.0, 1.0) }.route(beach, Place("Dhaka", "", 23.8, 90.4), "car") } }
    }

    @Test fun shortHopsAreWalkedUnlessTheTravellerChose() {
        assertEquals("walk", Stop(pier).modeFrom(Stop(beach)))
        assertEquals("car", Stop(temple).modeFrom(Stop(beach)))
        assertEquals("walk", Stop(temple, by = "walk").modeFrom(Stop(beach)))
        val guess = guess("walk", beach, pier)
        assertTrue(!guess.routed && guess.minutes in 2..6)
    }

    @Test fun timelineWorksOutArrivalsDeparturesAndConflicts() {
        val day = timeline(listOf(stop("breakfast", "09:00", 45), stop("market", minutes = 60), stop("museum", "11:00", 90), stop("dinner", "20:00", 60)), listOf(leg(15), leg(20), leg(30)))
        assertEquals(listOf("09:00", "10:00", "11:00", "20:00"), day.map { Dates.clock(it.arrive) })
        assertEquals(listOf(true, false, true, true), day.map { it.fixed })
        // The market ends at 11:00 and the museum is 20 minutes away.
        assertEquals(listOf(0, 0, 20, 0), day.map { it.late })
        assertEquals("10:40", Dates.clock(day[2].leaveBy!!))
        // Arriving late pushes the end back instead of pretending the visit was shorter.
        assertEquals("12:50", Dates.clock(day[2].leave))
        assertEquals("19:30", Dates.clock(day[3].leaveBy!!))
        assertNull(day[0].leg)
    }

    @Test fun aDayWithoutTimesStartsInTheMorning() {
        val day = timeline(listOf(stop("a"), stop("b")), listOf(leg(10)))
        assertEquals(listOf("09:00", "10:10"), day.map { Dates.clock(it.arrive) })
        assertTrue(day.none { it.fixed } && timeline(emptyList(), emptyList()).isEmpty())
        // No route yet: the estimate fills in, marked as one.
        assertFalse(timeline(listOf(stop("a"), stop("b")), listOf(null))[1].leg!!.routed)
    }

    @Test fun findsTheShortestOrderAndKeepsLockedStops() {
        val random = Random(3)
        repeat(60) {
            val n = random.nextInt(3, 8)
            val minutes = List(n) { a -> List(n) { b -> if (a == b) 0.0 else random.nextDouble(1.0, 60.0) } }
            fun length(order: List<Int>) = order.zipWithNext { a, b -> minutes[a][b] }.sum()
            fun orders(left: List<Int>): List<List<Int>> = if (left.isEmpty()) listOf(emptyList()) else left.flatMap { x -> orders(left - x).map { listOf(x) + it } }
            assertEquals(orders((1 until n).toList()).minOf { length(listOf(0) + it) }, length(bestOrder(minutes)), 0.02)
            val locked = setOf(random.nextInt(1, n))
            val order = bestOrder(minutes, locked)
            assertEquals(0, order[0])
            for (i in locked) assertEquals(i, order[i])
            assertEquals((0 until n).toList(), order.sorted())
        }
        val many = List(12) { a -> List(12) { b -> kotlin.math.abs(a - b).toDouble() } }
        val shuffled = (0 until 12).toList().let { listOf(0) + it.drop(1).shuffled(Random(5)) }
        val order = bestOrder(List(12) { a -> List(12) { b -> many[shuffled[a]][shuffled[b]] } })
        assertEquals((0 until 12).toList(), order.map { shuffled[it] })
    }

    @Test fun reorderingHandsOutTimeSlots() {
        val day = listOf(stop("a", "09:00"), stop("b", "11:00"), stop("c", "13:00"), stop("d", "15:00"))
        assertEquals(listOf("a 09:00", "d 11:00", "c 13:00", "b 15:00"), day.inOrder(listOf(0, 3, 2, 1), locked = setOf(2)).map { "${it.id} ${it.time}" })
    }

    @Test fun tableNeedsARoadAtEveryStop() {
        fun table(gap: Double) = buildJsonObject {
            put("code", "Ok")
            putJsonArray("sources") { addJsonObject { put("distance", 3.0) }; addJsonObject { put("distance", gap) } }
            putJsonArray("durations") { addJsonArray { add(0); add(600) }; addJsonArray { add(660); add(0) } }
        }
        assertEquals(10.0, parseTable(table(4.0), "walk")[0][1], 0.001)
        assertThrows(IOException::class.java) { parseTable(table(900.0), "car") }
    }

    @Test fun untimedStopsStayWhereTheyWerePut() {
        fun ids(vararg stops: Stop) = stops.toList().ordered().also { assertEquals(it, it.ordered()) }.map { it.id }
        assertEquals(listOf("breakfast", "market", "museum"), ids(stop("breakfast", "09:00"), stop("market"), stop("museum", "11:00")))
        // Moving the museum to an earlier time leaves the market behind breakfast.
        assertEquals(listOf("museum", "breakfast", "market"), ids(stop("breakfast", "09:00"), stop("market"), stop("museum", "08:00")))
        assertEquals(listOf("walk", "b", "a"), ids(stop("walk"), stop("a", "10:00"), stop("b", "09:00")))
        // Nobody visits a museum at nine after a flight that landed at seven.
        assertEquals(listOf("landing", "museum"), ids(stop("museum"), stop("landing", "07:00")))
        val later = stop("next day", "07:00").copy(date = "2027-04-02")
        assertEquals(listOf("a", "next day", "someday"), ids(stop("someday").copy(date = ""), later, stop("a", "10:00")))
    }

    @Test fun swappingKeepsATimeSomebodySet() {
        fun List<Stop>.said() = map { "${it.id} ${it.time}".trim() }
        assertEquals(listOf("walk", "dinner 19:00"), listOf(stop("dinner", "19:00"), stop("walk")).swapped(0, 1).said())
        assertEquals(listOf("b 09:00", "a 11:00"), listOf(stop("a", "09:00"), stop("b", "11:00")).swapped(0, 1).said())
    }
}
