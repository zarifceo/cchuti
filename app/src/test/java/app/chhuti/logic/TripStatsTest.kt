package app.chhuti.logic

import app.chhuti.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class TripStatsTest {
    private val atlas = testAtlas
    private val home = Place("Dhaka", "Bangladesh", 23.764, 90.389, "bangladesh")
    private val today = LocalDate.of(2027, 6, 1)
    private fun trip(id: String, from: String, to: String, vararg cities: Pair<Place, String>): Trip {
        var trip = Trip(id, id, from, to, 0, listOf(Traveller("a", "A", "Adult"))).repaired()
        val each = trip.days.size / cities.size.coerceAtLeast(1)
        cities.forEachIndexed { i, (place, by) -> trip = trip.assignCity(i * each, if (i == cities.lastIndex) trip.days.lastIndex else (i + 1) * each - 1, place, by) }
        return trip
    }
    private fun city(id: String) = atlas.guide(id)!!.place
    private fun stats(vararg trips: Trip, on: LocalDate = today, locate: (Place) -> String? = { null }) = tripStats(trips.toList(), atlas, on, home, locate)

    @Test fun nothingYet() {
        assertEquals(TripStats(), stats())
        assertEquals(TripStats(), stats(trip("later", "2027-08-01", "2027-08-04", city("tokyo") to "Flight")))
    }

    @Test fun flightsAndTrainsAreCountedApart() {
        val all = stats(trip("japan", "2027-04-01", "2027-04-06", city("tokyo") to "Flight", city("kyoto") to "Train", city("osaka") to ""))
        assertEquals(listOf("JP"), all.countries)
        assertEquals(listOf("Tokyo", "Kyoto", "Osaka"), all.cities.map { it.name })
        assertEquals(6, all.days)
        assertEquals(home.distance(city("tokyo")).toInt().toDouble(), all.flownKm.toDouble(), 1.0)
        assertEquals(city("tokyo").distance(city("kyoto")), all.overlandKm.toDouble(), 1.0)
        // Nothing says how Osaka was reached or how they came home.
        assertEquals(city("kyoto").distance(city("osaka")) + city("osaka").distance(home), all.otherKm.toDouble(), 1.0)
    }

    @Test fun aBookedFlightTellsHowTheyLeftAndCameBack() {
        val plain = trip("japan", "2027-04-01", "2027-04-06", city("tokyo") to "")
        fun flight(date: String) = Booking("Flight", "BG376", date, "")
        val once = stats(plain.copy(bookings = listOf(flight("2027-04-01"))))
        val twice = stats(plain.copy(bookings = listOf(flight("2027-04-01"), flight("2027-04-06"))))
        assertEquals(once.flownKm, once.otherKm)
        assertEquals(once.flownKm * 2.0, twice.flownKm.toDouble(), 1.0); assertEquals(0, twice.otherKm)
        // One flight can't be both ways, not even on a trip of a single day.
        val day = stats(trip("day", "2027-04-01", "2027-04-01", city("coxs-bazar") to "").copy(bookings = listOf(flight("2027-04-01"))))
        assertEquals(day.flownKm, day.otherKm)
    }

    @Test fun aTripUnderWayCountsUpToToday() {
        val now = stats(trip("japan", "2027-04-01", "2027-04-06", city("tokyo") to "Flight", city("kyoto") to "Train"), on = LocalDate.of(2027, 4, 2))
        assertEquals(2, now.days); assertEquals(listOf("Tokyo"), now.cities.map { it.name }); assertEquals(0, now.overlandKm); assertEquals(0, now.otherKm)
    }

    @Test fun yearsAreSplitWhereTheDaysFall() {
        val all = stats(trip("new-year", "2026-12-30", "2027-01-02", city("tokyo") to "Flight", city("nara") to "Bus"), trip("sea", "2027-02-01", "2027-02-02", city("coxs-bazar") to "Bus"), trip("again", "2027-02-02", "2027-02-03", city("coxs-bazar") to "Bus"))
        assertEquals(3, all.trips); assertEquals(7, all.days); assertEquals(3, all.cities.size); assertEquals(listOf("JP", "BD"), all.countries)
        assertEquals(listOf(2027, 2026), all.years.map { it.year })
        val (new, old) = all.years
        assertEquals(listOf(5, 2), listOf(new.days, old.days)); assertEquals(listOf(3, 1), listOf(new.trips, old.trips)); assertEquals(listOf(2, 1), listOf(new.cities, old.cities))
        assertEquals(listOf("JP", "BD"), new.countries); assertTrue(old.flownKm > 4000); assertEquals(0, new.flownKm)
        assertEquals(all.days, all.years.sumOf { it.days }); assertEquals(all.overlandKm.toDouble(), all.years.sumOf { it.overlandKm }.toDouble(), 1.0)
    }

    @Test fun placesWithoutAGuideAreFoundOnTheMap() {
        val world = World(File("../data/region.bin").readBytes())
        val lisbon = Place("Lisbon", "Portugal", 38.7223, -9.1393)
        val trip = trip("far", "2027-03-01", "2027-03-03", lisbon to "Flight")
        assertEquals(emptyList<String>(), stats(trip).countries)
        assertEquals(listOf("PT"), stats(trip, locate = { world.countryAt(it.lat, it.lon, 0.3f) }).countries)
        // A trip that only has a country still counts for it.
        assertEquals(listOf("JP"), stats(trip("bare", "2027-03-01", "2027-03-03").copy(countryId = "japan")).countries)
    }

    @Test fun everyGuideLiesInItsOwnCountry() {
        val files = File("../destinations").listFiles()!!.filter { it.name.endsWith(".json") && it.name != "credits.json" }.map { parseDestination(it.readText()) }
        val region = World(File("../data/region.bin").readBytes()); val globe = World(File("../data/world.bin").readBytes())
        // St. Martin's Island isn't on the map, and the coast nearest to it is Myanmar's. The atlas knows it by itself.
        val wrong = files.flatMap { file -> file.guides.filter { it.id != "saint-martin" && region.countryAt(it.lat, it.lon, 0.4f) != file.iso }.map { "${it.id}: ${region.countryAt(it.lat, it.lon, 0.4f)}" } }
        assertEquals(emptyList<String>(), wrong)
        for (file in files) { assertNotNull(file.iso, globe.country(file.iso)); assertTrue(file.iso, region.country(file.iso)!!.rings.isNotEmpty()) }
        assertTrue(File("../data/region.bin").length() + File("../data/world.bin").length() <= 120 * 1024)
    }
}
