package app.chhuti

import java.time.LocalDate
import java.util.UUID

internal const val MOST_TAKA = 999_999_999_999L
private const val KEEP_DELETED_MS = 30L * 24 * 60 * 60 * 1000

private fun stableId(vararg parts: Any?) = UUID.nameUUIDFromBytes(parts.joinToString("\u0000").toByteArray()).toString()

private val photoName = Regex("[A-Za-z0-9-]+")

/**
 * Brings a trip from an earlier version, a backup or another phone into the shape every screen relies on.
 * The result only depends on the input, so two phones repairing the same shared trip agree.
 */
internal fun Trip.repaired(): Trip {
    val known = days.mapNotNull { Dates.parseOrNull(it.date) }
    val start = Dates.parseOrNull(startDate) ?: known.minOrNull() ?: LocalDate.now()
    val end = (Dates.parseOrNull(endDate) ?: known.maxOrNull() ?: start).coerceIn(start, start.plusDays(365))
    val dates = Dates.eachDate(start, end).map(Dates::format).toSet()
    val byDate = days.associateBy { it.date }
    fun Place.onEarth() = copy(lat = lat.coerceIn(-90.0, 90.0), lon = lon.coerceIn(-180.0, 180.0))
    fun day(value: String) = value.takeIf { Dates.parseOrNull(it) != null }.orEmpty()
    return copy(
        startDate = Dates.format(start),
        endDate = Dates.format(end),
        budgetBdt = budgetBdt.coerceIn(0, MOST_TAKA),
        travellers = travellers.distinctBy { it.id }.ifEmpty { listOf(Traveller("1", "Traveller 1", "Adult")) },
        days = dates.map { date -> byDate[date]?.let { it.copy(city = it.city?.onEarth()) } ?: DayPlan(date) },
        destination = destination?.onEarth(),
        stops = stops.distinctBy { it.id }.map { stop ->
            val date = stop.date.takeIf { it in dates }.orEmpty()
            stop.copy(
                date = date,
                time = stop.time.takeIf { date.isNotEmpty() && Dates.isTime(it) }.orEmpty(),
                minutes = stop.minutes.coerceIn(1, 1440),
                stars = stop.stars.coerceIn(0, 5),
                place = stop.place.onEarth(),
            )
        }.ordered(),
        costs = costs.distinctBy { it.id }.map {
            it.copy(date = day(it.date), amountBdt = it.amountBdt.coerceIn(0, MOST_TAKA), split = it.split.takeIf { s -> s in setOf("equal", "shares", "exact") } ?: "equal")
        },
        payments = payments.distinctBy { it.id }.map { it.copy(date = day(it.date), amountBdt = it.amountBdt.coerceIn(0, MOST_TAKA)) },
        // Version 3 kept reservations and packing items without ids. Position and content name them.
        bookings = bookings.mapIndexed { i, it ->
            it.copy(id = it.id.ifEmpty { stableId(id, "booking", i, it.kind, it.name, it.date) },
                date = if (Dates.parseOrNull(it.date) == null) Dates.format(start) else it.date)
        }.distinctBy { it.id },
        checklist = checklist.mapIndexed { i, it -> it.copy(id = it.id.ifEmpty { stableId(id, "item", i, it.name) }) }.distinctBy { it.id },
        polls = polls.distinctBy { it.id },
        comments = comments.distinctBy { it.id },
        // The id is also the name of a file, so nothing that could point elsewhere may pass.
        photos = photos.filter { it.id.matches(photoName) }.distinctBy { it.id }.map { if (Dates.parseOrNull(it.date) == null) it.copy(date = Dates.format(start)) else it },
        rates = if (sgdToBdt != null && sgdToBdt > 0 && "SGD" !in rates) rates + ("SGD" to sgdToBdt.toBigDecimal().toPlainString()) else rates,
        sgdToBdt = null,
    )
}

/** Runs on every load. It is a no-op for a file this version wrote. */
internal fun AppState.upgraded(now: Long = System.currentTimeMillis()) = copy(
    trips = trips.distinctBy { it.id }.map { it.repaired() },
    deleted = deleted.filter { it.at > now - KEEP_DELETED_MS },
    links = links.filterKeys { id -> trips.any { it.id == id } },
    format = FORMAT,
)

/** A backup always comes back as a separate trip, so it can never overwrite newer edits. */
internal fun Trip.restoredCopy(): Trip {
    require(name.isNotBlank() && Dates.parseOrNull(startDate) != null && Dates.parseOrNull(endDate) != null)
    require(costs.all { it.amountBdt in 1..MOST_TAKA })
    require(stops.all { it.place.lat in -90.0..90.0 && it.place.lon in -180.0..180.0 && (it.time.isBlank() || Dates.isTime(it.time)) })
    return repaired().copy(id = UUID.randomUUID().toString(), name = "$name (restored)", photos = emptyList())
}
