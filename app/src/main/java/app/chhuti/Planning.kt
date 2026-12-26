package app.chhuti

import kotlin.math.*

fun Place.distance(other: Place): Double {
    val a = sin(Math.toRadians(other.lat - lat) / 2).pow(2) +
        cos(Math.toRadians(lat)) * cos(Math.toRadians(other.lat)) *
        sin(Math.toRadians(other.lon - lon) / 2).pow(2)
    return 12742 * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

fun List<Stop>.km() = zipWithNext { a, b -> a.place.distance(b.place) }.sum()

fun List<Stop>.withOrder(order: List<Stop>) =
    order.mapIndexed { i, stop -> stop.copy(time = this[i].time) }

// Keep the first stop fixed. Only accept shorter paths, preserving the day's time slots.
fun List<Stop>.shorterRoute(): List<Stop> {
    if (size < 3) return this
    val path = toMutableList()
    repeat(8) {
        var changed = false
        for (i in 1 until lastIndex) for (j in i + 1..lastIndex) {
            val before = path[i-1].place
            val after = path.getOrNull(j+1)?.place
            fun length(first: Place, last: Place) = before.distance(first) + (after?.distance(last) ?: 0.0)
            if (length(path[j].place, path[i].place) + 0.001 < length(path[i].place, path[j].place)) {
                path.subList(i, j + 1).reverse()
                changed = true
            }
        }
        if (!changed) return withOrder(path)
    }
    return withOrder(path)
}

fun Trip.replaceDay(date: String, route: List<Stop>) = copy(stops = stops.filterNot { it.date == date } + route)

fun Trip.putStop(stop: Stop): Trip {
    val all = if (stops.any { it.id == stop.id }) stops.map { if (it.id == stop.id) stop else it } else stops + stop
    return copy(stops = all.ordered())
}

internal const val DAY_START = "09:00"

/**
 * The one order stops are stored and shown in: day by day, unscheduled ones last. Within a day timed stops follow the
 * clock, and a stop without a time stays behind the one it was put after.
 */
internal fun List<Stop>.ordered(): List<Stop> =
    groupBy { it.date }.toSortedMap(compareBy({ it.isEmpty() }, { it })).values.flatMap { day ->
        // Without anything before it, a stop starts the day at nine, so an earlier appointment comes first.
        var at = DAY_START
        day.map { stop -> stop.time.ifEmpty { at }.also { at = it } to stop }.sortedBy { it.first }.map { it.second }
    }

fun Trip.onDates(start: String, end: String): Trip {
    val daysByDate = days.associateBy { it.date }
    return copy(startDate = start, endDate = end,
        days = Dates.eachDate(start, end).map { daysByDate[it] ?: DayPlan(it) },
        stops = stops.map { if (it.date in start..end) it else it.copy(date = "", time = "") })
}

fun List<Stop>.directions(): String {
    require(size in 2..5)
    fun Stop.coordinates() = "${place.lat}%2C${place.lon}"
    val via = drop(1).dropLast(1).joinToString("%7C") { it.coordinates() }
    return "https://www.google.com/maps/dir/?api=1&origin=${first().coordinates()}&destination=${last().coordinates()}" +
        if (via.isEmpty()) "" else "&waypoints=$via"
}

fun Trip.assignCity(first: Int, last: Int, place: Place, mode: String): Trip {
    require(first in days.indices && last in first..days.lastIndex)
    return copy(days = days.mapIndexed { i, d ->
        if (i in first..last) d.copy(city = place, transport = if (i == first) mode else "") else d
    })
}

/** Moves the whole plan to a new first day. Reservations keep their dates, because they were made with somebody else. */
fun Trip.movedTo(start: String, end: String): Trip {
    val by = java.time.temporal.ChronoUnit.DAYS.between(Dates.parse(startDate), Dates.parse(start))
    fun String.moved() = if (isEmpty()) this else Dates.format(Dates.parse(this).plusDays(by))
    return copy(days = days.map { it.copy(date = it.date.moved()) }, stops = stops.map { it.copy(date = it.date.moved()) }).onDates(start, end)
}

/** What a change of dates would drop from the calendar: day plans that were written, and stops that would lose their day. */
fun Trip.outside(start: String, end: String): Int =
    days.count { it.date !in start..end && (it.title.isNotBlank() || it.notes.isNotBlank()) } + stops.count { it.date.isNotEmpty() && it.date !in start..end }
