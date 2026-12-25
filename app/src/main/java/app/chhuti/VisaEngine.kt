package app.chhuti

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

object Dates {
    val iso: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    val display: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")

    fun parse(value: String): LocalDate = LocalDate.parse(value, iso)

    fun format(date: LocalDate): String = date.format(iso)

    fun pretty(value: String): String = parse(value).format(display)

    fun tripDays(start: String, end: String): Int {
        val days = ChronoUnit.DAYS.between(parse(start), parse(end)).toInt() + 1
        return days.coerceAtLeast(1)
    }

    fun eachDate(start: String, end: String): List<String> {
        val from = parse(start)
        val to = parse(end)
        if (to.isBefore(from)) return listOf(start)
        val out = mutableListOf<String>()
        var cursor = from
        while (!cursor.isAfter(to)) {
            out += format(cursor)
            cursor = cursor.plusDays(1)
        }
        return out
    }
}

object VisaEngine {
    fun assess(
        country: CountryFile,
        startDate: String,
        endDate: String,
        travellers: Int,
        budgetBdt: Long,
        today: LocalDate,
        nepalFirstVisitThisYear: Boolean,
        sgdToBdt: Double?,
    ): Assessment {
        val reasons = mutableListOf<String>()
        val tripDays = Dates.tripDays(startDate, endDate)
        val departure = Dates.parse(startDate)
        val people = travellers.coerceAtLeast(1)

        val stayDays = country.visa.stayDays
        if (country.visa.stayConfirmed && stayDays != null && tripDays > stayDays) {
            reasons += "This trip is $tripDays days. The published stay for this visa is $stayDays days."
        } else if (!country.visa.stayConfirmed) {
            reasons += "Stay length is not confirmed. ${country.visa.stayNote}"
        }

        val latest = latestApplyDate(country, departure)
        val latestText = latest?.let { Dates.format(it) }
        val earliest = earliestApplyDate(country, departure)
        val latestNote = latestApplyNote(country, latest, earliest, today)
        val latestShort = latestApplyShort(country, latest, earliest, today)

        if (latest != null && today.isAfter(latest)) {
            reasons += "The planning deadline to apply was ${Dates.pretty(Dates.format(latest))}."
        } else if (latest != null && !today.isBefore(latest.minusDays(3))) {
            reasons += "The planning deadline is ${Dates.pretty(Dates.format(latest))}. That is close."
        }

        val visaCost = visaCostBdt(country, people, nepalFirstVisitThisYear, sgdToBdt)
        val visaLabel = visaCostLabel(country, people, nepalFirstVisitThisYear, sgdToBdt, visaCost)

        if (visaCost == null && country.visa.fee.currency == "SGD") {
            reasons += "Singapore’s fee is in Singapore dollars. Enter a taka rate to compare it with the budget."
        }
        if (visaCost != null && visaCost > budgetBdt) {
            reasons += "Visa fees for $people travellers come to ${money(visaCost)}, which is over the trip budget."
        }

        val fit = when {
            country.visa.stayConfirmed && stayDays != null && tripDays > stayDays -> Fit.STAY_TOO_LONG
            latest != null && today.isAfter(latest) -> Fit.TOO_LATE
            visaCost != null && visaCost > budgetBdt -> Fit.OVER_BUDGET
            visaCost == null && country.visa.fee.currency !in setOf("BDT") && country.visa.fee.amount > 0.0 -> Fit.NEEDS_RATE
            latest != null && !today.isBefore(latest.minusDays(3)) -> Fit.TIGHT
            else -> Fit.CAN_GO
        }

        val fitLabel = when (fit) {
            Fit.CAN_GO -> "Fits these dates"
            Fit.TIGHT -> "Deadline is close"
            Fit.TOO_LATE -> "Too late to apply safely"
            Fit.STAY_TOO_LONG -> "Trip is longer than the stay"
            Fit.OVER_BUDGET -> "Visa fees exceed the budget"
            Fit.NEEDS_RATE -> "Add a taka rate"
        }

        return Assessment(
            country = country,
            fit = fit,
            fitLabel = fitLabel,
            latestApplyDate = latestText,
            latestApplyNote = latestNote,
            latestApplyShort = latestShort,
            visaCostBdt = visaCost,
            visaCostLabel = visaLabel,
            tripDays = tripDays,
            reasons = reasons,
        )
    }

    fun latestApplyDate(country: CountryFile, departure: LocalDate): LocalDate? {
        if (country.visa.kind == "on_arrival" || country.visa.kind == "visa_free") {
            return null
        }
        val candidates = mutableListOf<LocalDate>()
        val lead = country.visa.applyLeadCalendarDays
        if (lead != null && lead > 0) {
            candidates += departure.minusDays(lead.toLong())
        }
        if (country.visa.processing.confirmed && country.visa.processing.workingDaysMax > 0) {
            candidates += subtractWorkingDays(
                departure.minusDays(1),
                country.visa.processing.workingDaysMax,
                country.visa.processing.weekend,
            )
        }
        return candidates.minOrNull()
    }

    fun visaCostBdt(
        country: CountryFile,
        travellers: Int,
        nepalFirstVisitThisYear: Boolean,
        sgdToBdt: Double?,
    ): Long? {
        val people = travellers.coerceAtLeast(1)
        val fee = country.visa.fee
        if (country.id == "nepal") {
            val perPerson = if (nepalFirstVisitThisYear) 0 else (fee.laterFeeBdt ?: return null)
            return perPerson.toLong() * people
        }
        if (fee.amount == 0.0) return 0L
        if (fee.currency == "BDT") return (fee.amount * people).toLong()
        if (fee.approxBdtPerPerson != null) return fee.approxBdtPerPerson.toLong() * people
        if (fee.currency == "SGD" && sgdToBdt != null && sgdToBdt > 0.0) {
            return kotlin.math.round(fee.amount * sgdToBdt * people).toLong()
        }
        return null
    }

    fun subtractWorkingDays(from: LocalDate, workingDays: Int, weekend: String): LocalDate {
        var left = workingDays
        var cursor = from
        while (left > 0) {
            if (isWorkingDay(cursor, weekend)) {
                left -= 1
                if (left == 0) return cursor
            }
            cursor = cursor.minusDays(1)
        }
        return cursor
    }

    fun isWorkingDay(date: LocalDate, weekend: String): Boolean {
        return when (weekend) {
            "bangladesh" -> date.dayOfWeek != DayOfWeek.FRIDAY && date.dayOfWeek != DayOfWeek.SATURDAY
            "malaysia" -> date.dayOfWeek != DayOfWeek.SATURDAY && date.dayOfWeek != DayOfWeek.SUNDAY
            else -> true
        }
    }

    fun earliestApplyDate(country: CountryFile, departure: LocalDate): LocalDate? {
        val days = country.visa.applyEarliestCalendarDays ?: return null
        if (days <= 0) return null
        return departure.minusDays(days.toLong())
    }

    fun money(amount: Long): String {
        val sign = if (amount < 0) "-" else ""
        val raw = kotlin.math.abs(amount).toString()
        if (raw.length <= 3) return "$sign৳$raw"
        val last3 = raw.takeLast(3)
        var rest = raw.dropLast(3)
        val parts = mutableListOf<String>()
        while (rest.length > 2) {
            parts.add(0, rest.takeLast(2))
            rest = rest.dropLast(2)
        }
        if (rest.isNotEmpty()) parts.add(0, rest)
        return "$sign৳${parts.joinToString(",")},$last3"
    }

    private fun latestApplyNote(
        country: CountryFile,
        latest: LocalDate?,
        earliest: LocalDate?,
        today: LocalDate,
    ): String {
        if (country.visa.kind == "on_arrival" || country.visa.kind == "visa_free") {
            return country.visa.applyLeadNote
        }
        if (latest == null) {
            return "A latest apply date could not be calculated from the confirmed rules."
        }
        val pretty = Dates.pretty(Dates.format(latest))
        val deadline = if (today.isAfter(latest)) {
            "Latest planning day to apply was $pretty. ${country.visa.applyLeadNote}"
        } else {
            "Apply by $pretty. ${country.visa.applyLeadNote}"
        }
        return if (earliest != null && today.isBefore(earliest)) {
            "$deadline Applications for this arrival open around ${Dates.pretty(Dates.format(earliest))}."
        } else {
            deadline
        }
    }

    private fun latestApplyShort(
        country: CountryFile,
        latest: LocalDate?,
        earliest: LocalDate?,
        today: LocalDate,
    ): String {
        if (country.visa.kind == "on_arrival" || country.visa.kind == "visa_free") {
            return country.visa.applyLeadNote
        }
        if (latest == null) return "Latest apply date could not be calculated."
        val pretty = Dates.pretty(Dates.format(latest))
        val deadline = if (today.isAfter(latest)) "Planning day to apply was $pretty." else "Apply by $pretty."
        return if (earliest != null && today.isBefore(earliest)) {
            "$deadline Window opens around ${Dates.pretty(Dates.format(earliest))}."
        } else {
            deadline
        }
    }

    private fun visaCostLabel(
        country: CountryFile,
        people: Int,
        nepalFirstVisitThisYear: Boolean,
        sgdToBdt: Double?,
        visaCost: Long?,
    ): String {
        val fee = country.visa.fee
        if (country.id == "nepal") {
            val later = money((fee.laterFeeBdt ?: 0).toLong() * people)
            return if (nepalFirstVisitThisYear) {
                "৳0, marked as everyone’s first Nepal tourist visa of the visa year"
            } else {
                "৳0 if this is everyone’s first Nepal tourist visa of the visa year. Otherwise $later at the 30-day eTA fee."
            }
        }
        if (fee.amount == 0.0) return "৳0 visa fee"
        if (visaCost != null && fee.currency == "BDT") {
            return "${money(visaCost)} for $people travellers"
        }
        if (visaCost != null && fee.approxBdtPerPerson != null) {
            return "About ${money(visaCost)} for $people travellers, using the mission’s taka approximation"
        }
        if (fee.currency == "SGD") {
            val sgd = fee.amount * people
            return if (visaCost != null) {
                "SGD ${trim(sgd)} · about ${money(visaCost)} at the rate you entered"
            } else {
                "SGD ${trim(sgd)} for $people travellers, plus any agent fee"
            }
        }
        return fee.label
    }

    private fun trim(value: Double): String {
        return if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
    }
}
