package app.chhuti.logic

import app.chhuti.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/** Changing dates, saving forms over other people's edits, packing and reminders. */
class TripPlansTest {
    private val people = List(3) { Traveller("$it", "T$it", "Adult") }
    private val base = Trip("a", "Trip", "2027-04-01", "2027-04-03", 100_000, people).repaired()
    private fun at(name: String, date: String, time: String = "") = Stop(Place(name, "", 35.0, 139.0), date, time)

    @Test fun movingATripTakesThePlanAlong() {
        val trip = base.copy(days = base.days.mapIndexed { i, d -> d.copy(title = "Day $i") }, stops = listOf(at("A", "2027-04-01", "09:00"), at("B", "2027-04-03"), at("Idea", "")),
            bookings = listOf(Booking("Flight", "DAC", "2027-04-01", "")))
        val moved = trip.movedTo("2027-05-10", "2027-05-12")
        assertEquals(listOf("2027-05-10", "2027-05-12", ""), moved.stops.map { it.date })
        assertEquals("09:00", moved.stops.first().time)
        assertEquals(listOf("Day 0", "Day 1", "Day 2"), moved.days.map { it.title })
        assertEquals("2027-04-01", moved.bookings.single().date)
        // Shortening keeps every stop, as an idea when its day is gone.
        assertEquals(2, trip.outside("2027-04-01", "2027-04-02"))
        val shorter = trip.onDates("2027-04-01", "2027-04-02")
        assertEquals(3, shorter.stops.size)
        assertEquals("", shorter.stops.first { it.place.name == "B" }.date)
        assertEquals(0, trip.outside("2027-04-01", "2027-04-09"))
    }

    @Test fun aFormKeepsWhatOthersChangedMeanwhile() {
        val opened = base
        val meanwhile = opened.copy(budgetBdt = 150_000, stops = listOf(at("New", "2027-04-02")), days = opened.days.mapIndexed { i, d -> if (i == 1) d.copy(title = "Theirs") else d })
        val saved = meanwhile.saving(opened, opened.copy(name = "Renamed", days = opened.days.mapIndexed { i, d -> if (i == 0) d.copy(title = "Mine") else d }))
        assertEquals("Renamed", saved.name)
        assertEquals(150_000L, saved.budgetBdt)
        assertEquals(listOf("Mine", "Theirs", ""), saved.days.map { it.title })
        assertEquals("New", saved.stops.single().place.name)
        // The same field: whoever saves last wins.
        assertEquals(90_000L, meanwhile.saving(opened, opened.copy(budgetBdt = 90_000)).budgetBdt)
        // Nothing else happened: exactly what the form says.
        assertEquals(opened.copy(name = "X"), opened.saving(opened, opened.copy(name = "X")))
    }

    @Test fun guidePlacesAreNotAddedTwice() {
        val tokyo = testAtlas.guide("tokyo")!!
        val once = base.withPlacesFrom(tokyo, base.days.map { it.date })
        assertEquals(tokyo.places.size, once.stops.size)
        assertEquals(once.stops.size, once.withPlacesFrom(tokyo, base.days.map { it.date }).stops.size)
    }

    @Test fun packingFollowsWeatherSocketsAndPeople() {
        val trip = base.withGuide(testAtlas.guide("tokyo")!!)
        fun climate(high: Int, low: Int, rain: Int) = mapOf("tokyo" to MonthlyWeather(listOf(0.0, 0.0), List(12) { high }, List(12) { low }, List(12) { rain }))
        val cold = trip.packingIdeas(testAtlas, climate(5, -3, 2), needsVisa = true)
        assertTrue(Pack.HEAVY in cold && Pack.ADAPTER in cold && Pack.VISA_COPY in cold && Pack.UMBRELLA !in cold && Pack.SNACKS !in cold)
        val wet = trip.copy(travellers = people + Traveller("c", "C", "Child")).packingIdeas(testAtlas, climate(33, 25, 18), needsVisa = false)
        assertTrue(Pack.UMBRELLA in wet && Pack.SUN in wet && Pack.SNACKS in wet && Pack.HEAVY !in wet && Pack.WARM !in wet && Pack.VISA_COPY !in wet)
        val home = base.withGuide(testAtlas.guide("coxs-bazar")!!).packingIdeas(testAtlas, emptyMap(), needsVisa = false)
        assertTrue(Pack.PASSPORT !in home && Pack.ADAPTER !in home && Pack.MEDICINE in home)
    }

    @Test fun remindersComeOnceInDaytimeAndStopWhenDone() {
        val rules = CountryCatalog(listOf(parseCountryFixture("thailand")))
        val trip = base.copy(startDate = "2027-04-01", countryId = "thailand", destination = Place("Bangkok", "Thailand", 13.7, 100.5, "thailand"))
        val start = LocalDate.parse("2027-04-01")
        val steps = VisaEngine.steps(rules.get("thailand")!!, start, start.plusDays(5))
        val apply = steps.first { it.kind == StepKind.APPLY }
        fun on(day: LocalDate, trips: Trip = trip, hour: Int = 10) = remindersFor(listOf(trips), testAtlas, rules, day, LocalTime.of(hour, 0))
        assertTrue(on(apply.date.minusDays(30)).none { it.kind == Nudge.APPLY })
        val first = on(apply.date.minusDays(20)).single { it.kind == Nudge.APPLY }
        assertEquals("Said only once in each stage", first.key, on(apply.date.minusDays(15)).single { it.kind == Nudge.APPLY }.key)
        assertNotEquals(first.key, on(apply.date.minusDays(1)).single { it.kind == Nudge.APPLY }.key)
        assertTrue(on(apply.date.plusDays(1)).none { it.kind == Nudge.APPLY })
        assertTrue(on(apply.date.minusDays(1), trip.copy(checkedDocuments = listOf(rules.get("thailand")!!.tick(apply)))).none { it.kind == Nudge.APPLY })
        assertTrue(on(apply.date.minusDays(1), hour = 23).isEmpty())
        assertEquals(1, on(start.minusDays(1)).count { it.kind == Nudge.LEAVING })
        assertTrue(on(start.plusDays(30)).isEmpty())
    }

    @Test fun bookingsAreAnnouncedUntilTheyStart() {
        val trip = base.copy(bookings = listOf(Booking("Flight", "BG 88", "2027-04-02", "", time = "14:00")))
        fun on(day: String, hour: Int) = remindersFor(listOf(trip), testAtlas, CountryCatalog(emptyList()), LocalDate.parse(day), LocalTime.of(hour, 0)).filter { it.kind == Nudge.BOOKING }
        assertEquals("BG 88", on("2027-04-01", 9).single().name)
        assertEquals(on("2027-04-01", 9).single().key, on("2027-04-02", 9).single().key)
        assertTrue(on("2027-04-02", 15).isEmpty())
        assertTrue(on("2027-03-30", 9).isEmpty())
    }

    @Test fun everyBundledFileIsReadable() {
        val climate = contentJson.decodeFromString(ClimateFile.serializer(), File("../data/climate.json").readText())
        val guides = File("../destinations").listFiles { f -> f.name.endsWith(".json") && f.name != "credits.json" }!!.flatMap { parseDestination(it.readText()).guides }
        assertEquals(guides.map { it.id }.toSet(), climate.guides.keys)
        for ((id, year) in climate.guides) {
            assertTrue(id, listOf(year.high, year.low, year.rain).all { it.size == 12 })
            assertTrue(id, (0..11).all { year.low[it] < year.high[it] && year.rain[it] in 0..31 })
        }
    }
}
