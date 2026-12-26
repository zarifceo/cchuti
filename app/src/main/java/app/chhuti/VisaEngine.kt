package app.chhuti

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * One charge, in the currency its authority publishes. [taka] is for the whole group and stays null until a rate is known.
 * [each] is null when the authority charges something but hasn't published how much.
 */
data class VisaCharge(val label: String, val each: Double?, val currency: String, val people: Int, val taka: Long?,
                      val confirmed: Boolean, val approximate: Boolean = false, val nights: Int = 1, val visas: Int = 1)

data class VisaCost(val charges: List<VisaCharge>) {
    val taka: Long? = if (charges.any { it.taka == null }) null else charges.sumOf { it.taka ?: 0 }
    val missingRates: Set<String> = charges.filter { it.taka == null && it.each != null }.map { it.currency }.toSet()
    val unknown = charges.any { it.each == null }
    /** Everything that can be counted so far. */
    val known: Long = charges.sumOf { it.taka ?: 0 }
    val confirmed = charges.all { it.confirmed }
}

enum class Issue {
    NOT_OPEN, LIMITED, STAY_TOO_LONG, STAY_UNCONFIRMED, DEADLINE_PASSED, DEADLINE_CLOSE, NOT_OPEN_YET,
    RATE_MISSING, OVER_BUDGET, FEE_UNCONFIRMED, FEE_UNKNOWN, OTHER_PASSPORTS, RULES_OLD,
}

/** How a country's published rules meet one group's dates and money. Facts only: the screens put them into words. */
data class Assessment(
    val country: CountryFile,
    val fit: Fit,
    val tripDays: Int,
    /** The last day to apply by the published times, and the first day applications are accepted. Null when the rules don't set one. */
    val applyBy: LocalDate?,
    val applyFrom: LocalDate?,
    val cost: VisaCost,
    /** These rules were only reviewed for ordinary Bangladeshi passports. */
    val unreviewed: List<Traveller>,
    val passportUntil: LocalDate?,
    val issues: Set<Issue>,
)

enum class StepKind { PASSPORT, WINDOW_OPENS, APPLY, ARRIVAL_FORM }
/** [opens] is false when nobody says from when it can be done, and [date] is only a sensible day for it. */
data class EntryStep(val kind: StepKind, val date: LocalDate, val name: String = "", val url: String = "", val opens: Boolean = true)

object VisaEngine {
    const val CLOSE_DAYS = 7L
    const val OLD_DAYS = 60L
    private const val FORM_DAYS = 3L

    fun assess(country: CountryFile, start: LocalDate, end: LocalDate, travellers: List<Traveller>, budgetBdt: Long, today: LocalDate,
               firstVisitThisYear: Boolean = false, rates: Map<String, BigDecimal> = emptyMap(), nights: Int? = null, visits: Int = 1): Assessment {
        val visa = country.visa
        val days = ChronoUnit.DAYS.between(start, end).toInt() + 1
        val (reviewed, others) = travellers.partition { it.passport == "BD" }
        val cost = cost(country, reviewed.count { it.kind != "Child" }, reviewed.count { it.kind == "Child" }, firstVisitThisYear, rates, nights ?: (days - 1), visits)
        val applyBy = latestApplyDate(country, start)
        val applyFrom = earliestApplyDate(country, start)
        val taka = cost.taka
        val issues = buildSet {
            if (visa.status == "suspended") add(Issue.NOT_OPEN)
            if (visa.status == "limited") add(Issue.LIMITED)
            if (visa.stayConfirmed && visa.stayDays != null && days > visa.stayDays) add(Issue.STAY_TOO_LONG)
            if (!visa.stayConfirmed) add(Issue.STAY_UNCONFIRMED)
            if (applyBy != null && today > applyBy) add(Issue.DEADLINE_PASSED)
            else if (applyBy != null && today >= applyBy.minusDays(CLOSE_DAYS)) add(Issue.DEADLINE_CLOSE)
            if (applyFrom != null && today < applyFrom) add(Issue.NOT_OPEN_YET)
            if (cost.missingRates.isNotEmpty()) add(Issue.RATE_MISSING)
            if (cost.unknown) add(Issue.FEE_UNKNOWN)
            if (budgetBdt > 0 && cost.known > budgetBdt) add(Issue.OVER_BUDGET)
            if (!cost.confirmed) add(Issue.FEE_UNCONFIRMED)
            if (others.isNotEmpty()) add(Issue.OTHER_PASSPORTS)
            if (isOld(country.checkedOn, today)) add(Issue.RULES_OLD)
        }
        val fit = when {
            travellers.isNotEmpty() && reviewed.isEmpty() -> Fit.NOT_CHECKED
            Issue.NOT_OPEN in issues -> Fit.NOT_OPEN
            Issue.STAY_TOO_LONG in issues -> Fit.STAY_TOO_LONG
            Issue.DEADLINE_PASSED in issues -> Fit.TOO_LATE
            Issue.OVER_BUDGET in issues -> Fit.OVER_BUDGET
            Issue.LIMITED in issues -> Fit.LIMITED
            Issue.DEADLINE_CLOSE in issues -> Fit.TIGHT
            Issue.RATE_MISSING in issues -> Fit.NEEDS_RATE
            else -> Fit.CAN_GO
        }
        return Assessment(country, fit, days, applyBy, applyFrom, cost, others,
            passportUntil(visa, start, end), issues)
    }

    private fun passportUntil(visa: VisaInfo, start: LocalDate, end: LocalDate) =
        visa.passportMonths?.let { (if (visa.passportFromDeparture) end else start).plusMonths(it.toLong()) }

    /** Judges the days actually spent in the country when it is on the route, and the whole trip when it is only being considered. */
    fun assess(country: CountryFile, trip: Trip, today: LocalDate, reference: Map<String, BigDecimal> = emptyMap(), visit: Visit? = null, visits: Int = 1) =
        assess(country, Dates.parse(visit?.first ?: trip.startDate), Dates.parse(visit?.last ?: trip.endDate), trip.travellers, trip.budgetBdt, today,
            trip.nepalFirstVisitThisYear, reference + trip.takaRates(), visit?.let { trip.nights(it) }, visits)

    /** What the group has to do about entry, and when. Used for the preparation list and for reminders. */
    fun steps(country: CountryFile, start: LocalDate, end: LocalDate): List<EntryStep> = buildList {
        val visa = country.visa
        passportUntil(visa, start, end)?.let { add(EntryStep(StepKind.PASSPORT, it)) }
        val by = latestApplyDate(country, start)
        val from = earliestApplyDate(country, start)
        if (from != null && (by == null || from < by)) add(EntryStep(StepKind.WINDOW_OPENS, from, url = visa.applyUrl))
        if (by != null) add(EntryStep(StepKind.APPLY, by, url = visa.applyUrl))
        for (form in country.arrival) add(EntryStep(StepKind.ARRIVAL_FORM, start.minusDays(form.openDays?.toLong() ?: FORM_DAYS), form.name, form.url, opens = form.openDays != null))
    }

    fun needsApplication(country: CountryFile) = country.visa.kind != "on_arrival" && country.visa.kind != "visa_free"

    fun isOld(checkedOn: String, today: LocalDate) = Dates.parseOrNull(checkedOn)?.plusDays(OLD_DAYS)?.isBefore(today) ?: true

    /**
     * The earlier of the authority's own "apply at least … before" advice and its processing time counted back in working
     * days. The day of handing in doesn't count, and the visa is ready the day before leaving.
     */
    fun latestApplyDate(country: CountryFile, departure: LocalDate): LocalDate? {
        if (!needsApplication(country)) return null
        val visa = country.visa
        val advice = visa.applyLeadCalendarDays?.takeIf { it > 0 }?.let { departure.minusDays(it.toLong()) }
        val processing = visa.processing.takeIf { it.confirmed && it.workingDaysMax > 0 }
            ?.let { subtractWorkingDays(departure.minusDays(1), it.workingDaysMax + 1, it.weekend) }
        return listOfNotNull(advice, processing).minOrNull()
    }

    fun earliestApplyDate(country: CountryFile, departure: LocalDate): LocalDate? =
        country.visa.applyEarliestCalendarDays?.takeIf { it > 0 }?.let { departure.minusDays(it.toLong()) }

    fun cost(country: CountryFile, adults: Int, children: Int, firstVisitThisYear: Boolean, rates: Map<String, BigDecimal>, nights: Int = 1, visits: Int = 1): VisaCost {
        val people = adults + children
        if (people == 0) return VisaCost(emptyList())
        val fee = country.visa.fee
        val visas = (visits + country.visa.entries - 1) / country.visa.entries.coerceAtLeast(1)
        val group = if (fee.perPerson) people else minOf(people, 1)
        val main = if (fee.amount != null && fee.childAmount != null && fee.childAmount != fee.amount) null else when {
            // Free for a first visit in the visa year, with a published taka fee after that. Only Nepal does this so far.
            fee.laterFeeBdt != null -> {
                val paid = if (firstVisitThisYear) visas - 1 else visas
                VisaCharge(fee.label, if (paid == 0) 0.0 else fee.laterFeeBdt.toDouble(), "BDT", people, fee.laterFeeBdt.toLong() * paid * people, fee.confirmed, visas = maxOf(paid, 1))
            }
            fee.amount == null -> VisaCharge(fee.label, null, fee.currency, group, null, false)
            fee.approxBdtPerPerson != null -> VisaCharge(fee.label, fee.amount, fee.currency, group,
                fee.approxBdtPerPerson.toLong() * group * visas, fee.confirmed, approximate = true, visas = visas)
            else -> charge(fee.label, fee.amount, fee.currency, group, fee.confirmed, rates, visas = visas)
        }
        val mains = if (main != null) listOf(main) else listOf(adults to fee.amount!!, children to fee.childAmount!!).filter { it.first > 0 }
            .map { (count, amount) -> charge(fee.label, amount, fee.currency, count, fee.confirmed, rates, visas = visas) }
        return VisaCost(mains + country.visa.extraFees.map {
            charge(it.label, it.amount, it.currency, people, it.confirmed, rates, if (it.perNight) maxOf(nights, 1) else 1, if (it.perNight) 1 else visas)
        })
    }

    private fun charge(label: String, amount: Double, currency: String, people: Int, confirmed: Boolean, rates: Map<String, BigDecimal>, nights: Int = 1, visas: Int = 1): VisaCharge {
        val rate = if (amount == 0.0 || currency == "BDT") BigDecimal.ONE else rates[currency]
        val taka = rate?.let { (amount.toBigDecimal() * it * (people.toLong() * nights * visas).toBigDecimal()).setScale(0, RoundingMode.HALF_UP).toLong() }
        return VisaCharge(label, amount, currency, people, taka, confirmed, nights = nights, visas = visas)
    }

    fun subtractWorkingDays(from: LocalDate, workingDays: Int, weekend: String): LocalDate {
        var left = workingDays
        var cursor = from
        while (true) {
            if (isWorkingDay(cursor, weekend) && --left <= 0) return cursor
            cursor = cursor.minusDays(1)
        }
    }

    // "bangladesh" and "malaysia" are the names version 3 files used.
    fun isWorkingDay(date: LocalDate, weekend: String): Boolean = date.dayOfWeek !in when (weekend) {
        "fri_sat", "bangladesh" -> setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY)
        "sat_sun", "malaysia" -> setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        "sun" -> setOf(DayOfWeek.SUNDAY)
        else -> emptySet()
    }
}

/** The entry rules in this app were only reviewed for Bangladeshi passports. Without one in the group they say nothing. */
val Trip.rulesApply get() = travellers.any { it.passport == "BD" }

/** Taka per unit of each currency this trip has a rate for. */
fun Trip.takaRates(): Map<String, BigDecimal> = rates.mapNotNull { (code, rate) ->
    Money.parse(rate)?.takeIf { it.signum() > 0 }?.let { code to it }
}.toMap()

/** Days in a row in one country. Going back there later is a second visit, because many visas allow only one. */
data class Visit(val country: String, val first: String, val last: String)

/** Every border this trip crosses, in travel order. Days in places the app can't assign to a country are left out. */
fun Trip.visits(atlas: Atlas): List<Visit> {
    val base = basePlace()
    val main = mainCountry(atlas)
    val result = mutableListOf<Visit>()
    var before: String? = null
    for (day in days) {
        val city = day.city ?: base
        val country = (if (city == null || base != null && city.sameAs(base)) main else null) ?: atlas.countryOf(city)?.id
        if (country != null) {
            if (country == before) result[result.lastIndex] = result.last().copy(last = day.date) else result.add(Visit(country, day.date, day.date))
        }
        before = country
    }
    return result.filter { it.country != HOME_COUNTRY }
}

/** Nights spent on this visit. The night after the trip's last day is at home. */
fun Trip.nights(visit: Visit): Int = (ChronoUnit.DAYS.between(Dates.parse(visit.first), Dates.parse(visit.last)).toInt() + if (visit.last == endDate) 0 else 1).coerceAtLeast(0)

/** Visa fees as they count towards this trip's budget, for its [visits] to that country. Null when the country has no reviewed file. */
fun Trip.visaCost(country: CountryFile?, visits: List<Visit> = emptyList()): VisaCost? = country?.let {
    val there = visits.filter { visit -> visit.country == it.id }.ifEmpty { listOf(Visit(it.id, startDate, endDate)) }
    val reviewed = travellers.filter { person -> person.passport == "BD" }
    VisaEngine.cost(it, reviewed.count { person -> person.kind != "Child" }, reviewed.count { person -> person.kind == "Child" }, nepalFirstVisitThisYear, takaRates(), there.sumOf(::nights), there.size)
}

/** Switches the trip to a country chosen from the visa comparison, with its first guide city as the base. */
internal fun Trip.chooseDestination(id: String, atlas: Atlas): Trip = copy(
    countryId = id,
    destination = destination?.takeIf { atlas.countryOf(it)?.id == id } ?: atlas.country(id)?.guides?.firstOrNull()?.place,
).repaired()
