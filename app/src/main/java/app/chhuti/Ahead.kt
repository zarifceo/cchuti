package app.chhuti

import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoUnit

// What lies ahead: the next free days at home, where they can lead, and the one thing a planned trip needs next.

enum class Occasion { LANGUAGE_DAY, INDEPENDENCE_DAY, NEW_YEAR, MAY_DAY, JULY_DAY, VICTORY_DAY, CHRISTMAS, EID_FITR, EID_ADHA, SEASON }

/** Free days in a row. [leave] of them have to be taken off work. [moon] marks dates that nobody knows before the moon is seen. */
data class Break(val occasion: Occasion, val from: LocalDate, val to: LocalDate, val leave: Int = 0, val moon: Boolean = false) {
    val days get() = ChronoUnit.DAYS.between(from, to).toInt() + 1
}

/** Only holidays whose date is fixed by law. Those of the lunar calendar other than Eid move too much to plan a trip on. */
private val fixed = mapOf(Occasion.LANGUAGE_DAY to (2 to 21), Occasion.INDEPENDENCE_DAY to (3 to 26), Occasion.NEW_YEAR to (4 to 14), Occasion.MAY_DAY to (5 to 1),
    Occasion.JULY_DAY to (8 to 5), Occasion.VICTORY_DAY to (12 to 16), Occasion.CHRISTMAS to (12 to 25))

/** A holiday joined to the weekend of Friday and Saturday, with at most one day of leave in between. */
private fun joined(occasion: Occasion, day: LocalDate): Break? = when (day.dayOfWeek) {
    DayOfWeek.THURSDAY -> Break(occasion, day, day.plusDays(2))
    DayOfWeek.SUNDAY -> Break(occasion, day.minusDays(2), day)
    DayOfWeek.WEDNESDAY -> Break(occasion, day, day.plusDays(3), leave = 1)
    DayOfWeek.MONDAY -> Break(occasion, day.minusDays(3), day, leave = 1)
    else -> null
}

/** Both Eids of the Islamic years around [today]. Bangladesh usually sees the moon a day after the calendar of Makkah that phones carry. */
private fun eids(today: LocalDate): List<Break> {
    val year = HijrahDate.from(today).get(java.time.temporal.ChronoField.YEAR)
    return (year..year + 1).flatMap { y ->
        listOf(Occasion.EID_FITR to HijrahDate.of(y, 10, 1), Occasion.EID_ADHA to HijrahDate.of(y, 12, 10)).map { (occasion, date) ->
            LocalDate.from(date).plusDays(1).let { Break(occasion, it.minusDays(1), it.plusDays(3), moon = true) }
        }
    }
}

/** The next free days nobody has planned yet, soonest first, and after them an ordinary few days in the coming season. */
fun breaksAhead(today: LocalDate, trips: List<Trip> = emptyList(), count: Int = 3): List<Break> {
    fun Break.taken() = trips.any { it.startDate <= Dates.format(to) && it.endDate >= Dates.format(from) }
    val near = (listOf(today.year, today.year + 1).flatMap { year -> fixed.mapNotNull { (occasion, day) -> joined(occasion, LocalDate.of(year, day.first, day.second)) } } + eids(today))
        .filter { it.from >= today.plusDays(4) && it.from <= today.plusDays(200) && !it.taken() }.sortedBy { it.from }
    val free = near.filterIndexed { i, one -> i == 0 || one.from > near[i - 1].to }.take(count)
    val season = generateSequence(today.plusDays(40)) { it.plusDays(1) }.first { it.dayOfWeek == DayOfWeek.THURSDAY }.let { Break(Occasion.SEASON, it, it.plusDays(4), leave = 2) }
    return free + listOf(season).filterNot { it.taken() }
}

/** Below this many days a visa without a published processing time is a gamble. */
private const val UNKNOWN_VISA_DAYS = 45L

/** Where those days can really lead: entry has to work in the time that is left, the weather has to be right, and the way there may not eat the days. */
internal fun ideasFor(free: Break, atlas: Atlas, rules: (String) -> CountryFile?, prices: Map<String, PriceLevel>, today: LocalDate, rates: Map<String, BigDecimal> = emptyMap(), advice: Map<String, TravelAdvice> = emptyMap()): List<Suggestion> =
    suggest(Wish(Dates.format(free.from), Dates.format(free.to)), atlas, rules, prices, today, rates, advice).filter { idea ->
        val visa = idea.visa
        idea.answer == Answer.YES && !idea.far && idea.advice == null && idea.season != Season.POOR &&
            (visa == null || visa.applyBy != null || !VisaEngine.needsApplication(visa.country) || free.from >= today.plusDays(UNKNOWN_VISA_DAYS))
    }.flatMap { idea ->
        // At home nobody needs a border to be kind, so more than one place there can be named.
        if (idea.country.id == HOME_COUNTRY) listOf(idea) + idea.also.map { Suggestion(idea.country, it, emptyList(), idea.answer, null, it.season(free.from, free.to), it.themes, idea.daily, idea.fare, idea.worth, idea.prices, homeAirports.getValue("DAC").distance(it.place), null, false, idea.score) } else listOf(idea)
    }.take(9)

/** The one thing to do next for a trip that hasn't started. */
internal sealed interface Next {
    /** The published rules say this can't work as planned. */
    data class Blocked(val rules: CountryFile, val fit: Fit) : Next
    data class Entry(val rules: CountryFile, val step: EntryStep) : Next
    data object Flight : Next
    data class Night(val city: Place) : Next
    data object Days : Next
    data class Reserved(val booking: Booking) : Next
    data class Pack(val left: Int) : Next
    data object Ready : Next
}

/**
 * A visa comes before money is spent on flights, and flights before hotels. A form for the border only matters once the
 * trip is near.
 */
internal fun Trip.next(atlas: Atlas, rules: (String) -> CountryFile?, today: LocalDate, rates: Map<String, BigDecimal> = emptyMap(), home: String = "DAC"): Next {
    val route = visits(atlas)
    val borders = if (rulesApply) route.map { it.country }.distinct().mapNotNull(rules) else emptyList()
    val blocking = setOf(Fit.NOT_OPEN, Fit.TOO_LATE, Fit.STAY_TOO_LONG, Fit.LIMITED)
    val steps = borders.flatMap { country -> route.first { it.country == country.id }.let { VisaEngine.steps(country, Dates.parse(it.first), Dates.parse(it.last)) }.filter { country.tick(it) !in checkedDocuments }.map { country to it } }.sortedBy { it.second.date }
    for (country in borders) {
        // Whoever has ticked "applied" is past the deadline question.
        val applied = steps.none { it.first == country && it.second.kind == StepKind.APPLY } && VisaEngine.latestApplyDate(country, Dates.parse(startDate)) != null
        val fit = VisaEngine.assess(country, this, today, rates, route.first { it.country == country.id }, route.count { it.country == country.id }).fit
        if (fit in blocking && !(applied && fit == Fit.TOO_LATE)) return Next.Blocked(country, fit)
    }
    steps.firstOrNull { it.second.kind == StepKind.APPLY }?.let { return Next.Entry(it.first, it.second) }
    steps.firstOrNull { it.second.kind == StepKind.ARRIVAL_FORM && it.second.date <= today }?.let { return Next.Entry(it.first, it.second) }
    if (route.isNotEmpty() && bookings.none { it.kind == "Flight" || it.kind == "Train" || it.kind == "Bus" }) return Next.Flight
    val base = atlas.homeSpot(home).let { Place(it.name, "", it.lat, it.lon) }
    stays().firstOrNull { stay -> stay.city != null && stay.city.distance(base) >= AT_HOME_KM && nights(stay) != null && bookings.none { it.kind == "Stay" && it.date in days[stay.first].date..days[stay.last].date } }?.let { return Next.Night(it.city!!) }
    if (stops.none { it.date.isNotEmpty() }) return Next.Days
    bookings.filter { it.date >= Dates.format(today) && it.date <= Dates.format(today.plusDays(7)) }.minByOrNull { it.date + it.time }?.let { return Next.Reserved(it) }
    checklist.count { !it.done }.takeIf { it > 0 && today >= Dates.parse(startDate).minusDays(10) }?.let { return Next.Pack(it) }
    return Next.Ready
}
