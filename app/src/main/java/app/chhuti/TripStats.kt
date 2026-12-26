package app.chhuti

import java.time.LocalDate

/**
 * What somebody's trips add up to. Kilometres are straight lines between the cities, so the real way was longer.
 * [flownKm] and [overlandKm] (by land or water) only hold journeys whose means of travel the plan names.
 * [otherKm] is the rest: the distance is known, how it was covered isn't.
 */
data class TripStats(
    val trips: Int = 0,
    /** ISO codes, in the order they were first visited. The home country is among them after a trip at home. */
    val countries: List<String> = emptyList(),
    val cities: List<Place> = emptyList(),
    /** Different dates spent on a trip. Two trips on one day are one day. */
    val days: Int = 0,
    val flownKm: Int = 0,
    val overlandKm: Int = 0,
    val otherKm: Int = 0,
    /** The newest year first. */
    val years: List<YearStats> = emptyList(),
)

data class YearStats(val year: Int, val trips: Int, val countries: List<String>, val cities: Int, val days: Int, val flownKm: Int, val overlandKm: Int, val otherKm: Int)

/** A city somebody has been to, with the first and last date there. */
data class CityVisit(val trip: String, val city: Place, val iso: String?, val from: String, val to: String)

private data class Journey(val date: String, val km: Double, val mode: String)

/** The ISO code of the country a place is in. [locate] answers for places that no guide covers. */
fun Atlas.isoOf(place: Place, locate: (Place) -> String? = { null }): String? = (countryOf(place)?.iso ?: locate(place))?.uppercase()

/** Every city reached by [today], in travel order. */
fun Trip.visited(atlas: Atlas, today: LocalDate, locate: (Place) -> String? = { null }): List<CityVisit> {
    val now = Dates.format(today)
    return stays().filter { it.city != null && days[it.first].date <= now }.map { stay ->
        val iso = atlas.isoOf(stay.city!!, locate) ?: atlas.country(countryId)?.iso?.takeIf { stay.city == basePlace() }
        CityVisit(id, stay.city, iso, days[stay.first].date, minOf(days[stay.last].date, now))
    }
}

/**
 * Adds up what has happened by [today]; a trip that is under way counts up to today. The journey from [home] and back is
 * flown only when the plan says so: by its first day's transport, or by a flight booked around the first or last day.
 */
fun tripStats(trips: List<Trip>, atlas: Atlas, today: LocalDate, home: Place? = atlas.guide("dhaka")?.place, locate: (Place) -> String? = { null }): TripStats {
    val now = Dates.format(today)
    val gone = trips.distinctBy { it.id }.filter { it.startDate <= now }.sortedBy { it.startDate }
    if (gone.isEmpty()) return TripStats()
    val visits = gone.flatMap { it.visited(atlas, today, locate) }.sortedBy { it.from }
    val dates = gone.flatMap { trip -> Dates.eachDate(trip.startDate, minOf(trip.endDate, now)) }.distinct()
    val journeys = gone.flatMap { it.journeys(home, now) }
    // A trip without a city still names its country.
    val bare = gone.filter { trip -> visits.none { it.trip == trip.id } }.mapNotNull { trip -> atlas.country(trip.mainCountry(atlas))?.iso?.let { trip.startDate to it } }

    fun List<Journey>.km(which: (String) -> Boolean) = filter { which(it.mode) }.sumOf { it.km }.let { Math.round(it).toInt() }
    fun List<Journey>.flown() = km { it == "Flight" }
    fun List<Journey>.other() = km { it.isBlank() || it == "None" }
    fun List<Journey>.overland() = km { it.isNotBlank() && it != "None" && it != "Flight" }
    fun countries(from: String, to: String) = (visits.filter { it.from <= to && it.to >= from }.mapNotNull { visit -> visit.iso?.let { visit.from to it } } + bare.filter { it.first in from..to }).sortedBy { it.first }.map { it.second }.distinct()
    fun cities(from: String, to: String) = visits.filter { it.from <= to && it.to >= from }.distinctBy { atlas.guideFor(it.city)?.id ?: (plain(it.city.name) + "/" + it.iso) }.map { it.city }

    return TripStats(gone.size, countries("0", "9"), cities("0", "9"), dates.size, journeys.flown(), journeys.overland(), journeys.other(),
        dates.map { it.take(4) }.distinct().sortedDescending().map { year ->
            val from = "$year-01-01"; val to = "$year-12-31"
            val moved = journeys.filter { it.date in from..to }
            YearStats(year.toInt(), gone.count { it.startDate <= to && it.endDate >= from }, countries(from, to), cities(from, to).size, dates.count { it in from..to }, moved.flown(), moved.overland(), moved.other())
        })
}

private fun Trip.journeys(home: Place?, now: String): List<Journey> = buildList {
    val stays = stays().filter { it.city != null }
    if (stays.isEmpty()) return@buildList
    val flights = bookings.filter { it.kind == "Flight" }.map { it.date }
    val middle = Dates.format(Dates.parse(startDate).plusDays((days.size - 1) / 2L))
    val soon = Dates.format(Dates.parse(startDate).plusDays(1)); val late = Dates.format(Dates.parse(endDate).minusDays(1))
    fun add(date: String, from: Place, to: Place, mode: String) { val km = from.distance(to); if (date <= now && km >= 1) add(Journey(date, km, mode)) }

    if (home != null && !stays.first().city!!.near(home)) add(startDate, home, stays.first().city!!,
        stays.first().arriveBy.takeUnless { it == "None" }.orEmpty().ifBlank { if (flights.any { it.isNotBlank() && it <= soon && it <= middle }) "Flight" else "" })
    stays.zipWithNext { a, b -> add(days[b.first].date, a.city!!, b.city!!, b.arriveBy) }
    if (home != null && !stays.last().city!!.near(home)) add(endDate, stays.last().city!!, home, if (flights.any { it >= late && it > middle }) "Flight" else "")
}

private fun Place.near(other: Place) = distance(other) < 30
