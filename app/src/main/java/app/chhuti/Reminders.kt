package app.chhuti

import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** What a reminder is about. The words are added when it is shown, in the language the app speaks then. */
internal enum class Nudge { WINDOW_OPEN, APPLY, ARRIVAL_FORM, LEAVING, BOOKING, CHANGED }

/** [key] is the same however often a reminder is worked out, so nobody hears about the same thing twice. */
internal data class Reminder(val key: String, val trip: Trip, val kind: Nudge, val date: LocalDate, val name: String = "", val country: CountryFile? = null, val time: String = "")

/** The tick on the preparation list that says a step is done. */
internal fun CountryFile.tick(step: EntryStep) = "$id/step:" + step.kind.name.lowercase() + if (step.name.isEmpty()) "" else ":${step.name}"
internal fun CountryFile.tick(document: DocumentItem) = "$id/${document.id}"

/** Earlier versions didn't write down which country a tick belonged to. It was always the first one on the route. */
internal fun Trip.namedTicks(atlas: Atlas): Trip {
    if (checkedDocuments.isEmpty()) return this
    val first = visits(atlas).firstOrNull()?.country ?: countryId ?: return this
    return copy(checkedDocuments = checkedDocuments.map { tick -> if (tick.substringBefore('/', "").let { it == first || it in atlas.ids }) tick else "$first/$tick" }.distinct())
}

/** Days before an application deadline on which to say something. */
private val notice = listOf(21L, 8L, 1L)

/** Everything worth saying at [now]. Nights are left in peace. */
internal fun remindersFor(trips: List<Trip>, atlas: Atlas, catalog: CountryCatalog, today: LocalDate, now: LocalTime): List<Reminder> {
    if (now.hour !in 8..20) return emptyList()
    return trips.filter { it.endDate >= Dates.format(today) }.flatMap { trip ->
        val visits = trip.visits(atlas)
        val borders = if (trip.rulesApply) visits.map { it.country }.distinct().mapNotNull(catalog::get) else emptyList()
        buildList {
            borders.forEach { rules ->
                val visit = visits.first { it.country == rules.id }
                val first = Dates.parse(visit.first)
                if (first < today) return@forEach
                val steps = VisaEngine.steps(rules, first, Dates.parse(visit.last)).filter { rules.tick(it) !in trip.checkedDocuments }
                val applied = steps.none { it.kind == StepKind.APPLY }
                for (step in steps) {
                    val left = ChronoUnit.DAYS.between(today, step.date)
                    fun add(kind: Nudge, stage: Long) = add(Reminder("${trip.id}/${rules.id}/$kind/${step.name}/${step.date}/$stage", trip, kind, step.date, step.name, rules))
                    when (step.kind) {
                        StepKind.APPLY -> notice.lastOrNull { left in 0..it }?.let { add(Nudge.APPLY, it) }
                        StepKind.WINDOW_OPENS -> if (left in -3..0 && !applied) add(Nudge.WINDOW_OPEN, 0)
                        // Some of these only open three days before landing, so say it when they open and once more on the last day.
                        StepKind.ARRIVAL_FORM -> if (left <= 0) add(Nudge.ARRIVAL_FORM, if (today >= first.minusDays(1)) 1 else 0)
                        StepKind.PASSPORT -> Unit
                    }
                }
            }
            val start = Dates.parse(trip.startDate)
            if (ChronoUnit.DAYS.between(today, start) == 1L) add(Reminder("${trip.id}/leaving/$start", trip, Nudge.LEAVING, start))
            for (booking in trip.bookings) {
                val date = Dates.parseOrNull(booking.date) ?: continue
                val past = date == today && (Dates.minutes(booking.time) ?: 1440) <= now.toSecondOfDay() / 60
                if (ChronoUnit.DAYS.between(today, date) in 0..1 && !past) add(Reminder("${trip.id}/booking/${booking.id}/$date/${booking.time}", trip, Nudge.BOOKING, date, booking.name, time = booking.time))
            }
        }
    }
}
