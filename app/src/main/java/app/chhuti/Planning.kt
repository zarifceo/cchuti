package app.chhuti

import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.*

@Serializable
data class Place(
    val name: String,
    val area: String,
    val lat: Double,
    val lon: Double,
    val country: String? = null,
) : java.io.Serializable

@Serializable
data class Stop(
    val place: Place,
    val date: String = "",
    val time: String = "",
    val minutes: Int = 60,
    val notes: String = "",
    val id: String = UUID.randomUUID().toString(),
) : java.io.Serializable

@Serializable
data class PackingItem(val name: String, val done: Boolean = false)

@Serializable
data class Booking(val kind: String, val name: String, val date: String, val details: String)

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
    return copy(stops = all.sortedBy { it.time.ifBlank { "99:99" } })
}

fun Trip.onDates(start: String, end: String): Trip {
    val daysByDate = days.associateBy { it.date }
    return copy(startDate = start, endDate = end,
        days = Dates.eachDate(start, end).map { daysByDate[it] ?: DayPlan(it) },
        stops = stops.map { if (it.date in start..end) it else it.copy(date = "", time = "") })
}

data class Transfer(val from: Traveller, val to: Traveller, val amount: Long)

// Only expenses with a named payer participate. Assign remaining whole taka in party order.
fun Trip.settlements(): List<Transfer> {
    if (travellers.isEmpty()) return emptyList()
    val paid = travellers.map { p -> costs.filter { it.payerId == p.id }.sumOf { it.amountBdt } }
    val total = paid.sum()
    val balance = paid.mapIndexed { i, value ->
        value - total / paid.size - if (i < total % paid.size) 1L else 0L
    }.toMutableList()
    return buildList {
        for (i in balance.indices) for (j in balance.indices) {
            val amount = min(-balance[i], balance[j])
            if (amount > 0) {
                add(Transfer(travellers[i], travellers[j], amount))
                balance[i] += amount
                balance[j] -= amount
            }
        }
    }
}

fun Trip.withGuide(guide: Guide): Trip {
    val slots = listOf("09:00", "11:00", "14:00", "16:00", "18:00", "20:00")
    val perDay = maxOf(2, (guide.highlights.size + days.size - 1) / days.size)
    return copy(stops = guide.highlights.mapIndexed { index, place ->
        Stop(place, days[index / perDay].date, slots[index % perDay], 90)
    })
}

fun List<Stop>.directions(): String {
    require(size in 2..5)
    fun Stop.coordinates() = "${place.lat}%2C${place.lon}"
    val via = drop(1).dropLast(1).joinToString("%7C") { it.coordinates() }
    return "https://www.google.com/maps/dir/?api=1&origin=${first().coordinates()}&destination=${last().coordinates()}" +
        if (via.isEmpty()) "" else "&waypoints=$via"
}
