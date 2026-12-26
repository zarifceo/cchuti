package app.chhuti

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The way from one stop to the next. [routed] legs follow real streets. Others are a rough guess from the straight-line
 * distance, shown as such, for when there is no connection or no road.
 */
data class Leg(val mode: String, val minutes: Int, val km: Double, val routed: Boolean, val noRoad: Boolean = false, val shape: List<Pair<Double, Double>> = emptyList())

@Serializable
internal data class SavedLeg(val seconds: Double, val meters: Double, val gap: Double, val shape: String = "")

/** Walks short hops and drives longer ones unless the traveller chose. */
fun Stop.modeFrom(previous: Stop): String = by.ifEmpty { if (previous.place.distance(place) <= WALK_KM) "walk" else "car" }

private const val WALK_KM = 1.6
/** When the nearest mapped street is farther than this from a stop, the route doesn't really reach it. */
internal const val GAP_METERS = 350.0

fun guess(mode: String, from: Place, to: Place): Leg {
    // Nobody drives this far between two stops of one day. Three hours cover the airports at both ends.
    if (from.distance(to) > Router.MAX_KM) return Leg("flight", (from.distance(to) / 750 * 60 + 180).roundToInt(), from.distance(to), routed = false)
    val km = from.distance(to) * 1.35
    val minutes = if (mode == "walk") km / 4.5 * 60 else km / (if (km < 12) 22 else 48) * 60 + 4
    return Leg(mode, minutes.roundToInt().coerceAtLeast(1), km, routed = false)
}

/** Drivers rarely reach the published free-flow time in a city and still have to park or find the ride. */
private fun padded(mode: String, seconds: Double) = if (mode == "walk") seconds / 60 else seconds / 60 * 1.25 + 4

internal fun SavedLeg.toLeg(mode: String): Leg =
    Leg(mode, padded(mode, seconds).roundToInt().coerceAtLeast(1), meters / 1000, routed = gap <= GAP_METERS, noRoad = gap > GAP_METERS, shape = decodeShape(shape))

/** Google's polyline format, which OSRM uses too. */
internal fun decodeShape(text: String): List<Pair<Double, Double>> = buildList {
    var i = 0
    var lat = 0
    var lon = 0
    fun next(): Int {
        var value = 0
        var shift = 0
        while (i < text.length) {
            val b = text[i++].code - 63
            value = value or ((b and 0x1f) shl shift)
            shift += 5
            if (b < 0x20) break
        }
        return if (value and 1 == 1) (value shr 1).inv() else value shr 1
    }
    while (i < text.length) {
        lat += next()
        lon += next()
        add(lat / 1e5 to lon / 1e5)
    }
}

/**
 * Street routes from an OSRM server, remembered on the phone so a day keeps its times offline.
 *
 * The default server is run by FOSSGIS for the OpenStreetMap community. Its policy allows light use only, so requests
 * are made one at a time, once per pair of places, and only for a day somebody opened.
 */
internal class Router(private val cache: File, private val server: String = BuildConfig.ROUTING_URL, private val fetch: Fetch = ::fetchData) {
    private val turn = Mutex()
    private var known: MutableMap<String, SavedLeg>? = null
    private var lastRequest = 0L

    private fun key(mode: String, from: Place, to: Place) =
        "%s|%.4f,%.4f|%.4f,%.4f".format(Locale.ROOT, mode, from.lat, from.lon, to.lat, to.lon)

    private suspend fun legs() = known ?: withContext(Dispatchers.IO) {
        runCatching { tripJson.decodeFromString<Map<String, SavedLeg>>(cache.readText()).toMutableMap() }.getOrDefault(mutableMapOf())
    }.also { known = it }

    /** What is already on the phone. Never touches the network. */
    suspend fun saved(from: Place, to: Place, mode: String): Leg? = turn.withLock { legs()[key(mode, from, to)]?.toLeg(mode) }

    suspend fun route(from: Place, to: Place, mode: String): Leg = turn.withLock {
        val all = legs()
        all[key(mode, from, to)]?.let { return it.toLeg(mode) }
        if (from.distance(to) > MAX_KM) throw IOException("Too far to route on streets")
        pause()
        val profile = if (mode == "walk") "routed-foot" else "routed-car"
        val at = "%.6f,%.6f;%.6f,%.6f".format(Locale.ROOT, from.lon, from.lat, to.lon, to.lat)
        val answer = fetch("$server/$profile/route/v1/driving/$at?overview=simplified&geometries=polyline")
        val leg = parseRoute(answer)
        all[key(mode, from, to)] = leg
        withContext(Dispatchers.IO) {
            // Losing this file only costs a few lookups, so it needs none of the care trips get.
            runCatching { cache.writeText(tripJson.encodeToString(all.entries.toList().takeLast(KEEP).associate { it.key to it.value })) }
        }
        leg.toLeg(mode)
    }

    /** Removes every saved way from this phone. */
    suspend fun forget() = turn.withLock { known = mutableMapOf(); withContext(Dispatchers.IO) { cache.delete() }; Unit }

    /** Minutes between every pair of places, for putting a day in the best order. */
    suspend fun matrix(places: List<Place>, mode: String): List<List<Double>> = turn.withLock {
        require(places.size in 2..MAX_TABLE)
        pause()
        val profile = if (mode == "walk") "routed-foot" else "routed-car"
        val at = places.joinToString(";") { "%.6f,%.6f".format(Locale.ROOT, it.lon, it.lat) }
        parseTable(fetch("$server/$profile/table/v1/driving/$at?annotations=duration"), mode)
    }

    private suspend fun pause() {
        val wait = lastRequest + 1000 - System.currentTimeMillis()
        if (wait > 0) kotlinx.coroutines.delay(wait)
        lastRequest = System.currentTimeMillis()
    }

    companion object {
        const val MAX_KM = 400.0
        const val MAX_TABLE = 12
        private const val KEEP = 1500
    }
}

internal fun parseRoute(data: JsonObject): SavedLeg {
    if (data.text("code") != "Ok") throw IOException("No route")
    val route = data.getValue("routes").jsonArray.first().jsonObject
    val gap = data.getValue("waypoints").jsonArray.objects().maxOf { it["distance"]?.jsonPrimitive?.doubleOrNull ?: 0.0 }
    return SavedLeg(route.getValue("duration").jsonPrimitive.double, route.getValue("distance").jsonPrimitive.double, gap, route.text("geometry").orEmpty())
}

internal fun parseTable(data: JsonObject, mode: String): List<List<Double>> {
    if (data.text("code") != "Ok") throw IOException("No route")
    val sources = data.getValue("sources").jsonArray.objects()
    if (sources.any { (it["distance"]?.jsonPrimitive?.doubleOrNull ?: 0.0) > GAP_METERS }) throw IOException("A stop has no road")
    return data.getValue("durations").jsonArray.map { row ->
        row.jsonArray.map { it.jsonPrimitive.doubleOrNull?.let { s -> padded(mode, s) } ?: throw IOException("No route") }
    }
}

/**
 * The quickest order through a day by [minutes] between stops. The first stop stays first. Stops whose time the
 * traveller locked keep their place in the order.
 */
fun bestOrder(minutes: List<List<Double>>, locked: Set<Int> = emptySet()): List<Int> {
    val n = minutes.size
    val free = (1 until n).filter { it !in locked }
    fun length(order: List<Int>) = order.zipWithNext { a, b -> minutes[a][b] }.sum()
    fun place(chosen: List<Int>): List<Int> {
        val queue = ArrayDeque(chosen)
        return (0 until n).map { if (it == 0 || it in locked) it else queue.removeFirst() }
    }
    val start = (0 until n).toList()
    if (free.size < 2) return start
    var best = start
    if (free.size <= 7) {
        // Small enough to try every order.
        fun tryAll(done: List<Int>, left: List<Int>) {
            if (left.isEmpty()) { val order = place(done); if (length(order) < length(best) - 0.01) best = order }
            else for (next in left) tryAll(done + next, left - next)
        }
        tryAll(emptyList(), free)
        return best
    }
    var chosen = free
    repeat(30) {
        var changed = false
        for (i in chosen.indices) for (j in i + 1 until chosen.size) {
            for (next in listOf(chosen.take(i) + chosen.subList(i, j + 1).reversed() + chosen.drop(j + 1),
                chosen.toMutableList().apply { add(j, removeAt(i)) })) {
                if (length(place(next)) < length(place(chosen)) - 0.01) { chosen = next; changed = true }
            }
        }
        if (!changed) return place(chosen)
    }
    return place(chosen)
}

/** One line of a day's plan: when to be there, when to go on, and whether the plan holds together. */
data class TimedStop(
    val stop: Stop,
    /** Minutes since midnight. [fixed] when the traveller set the time, otherwise worked out from the stop before. */
    val arrive: Int,
    val leave: Int,
    val fixed: Boolean,
    val leg: Leg?,
    /** When to set off from the previous stop to be here on time. Only for stops with a set time. */
    val leaveBy: Int?,
    /** How many minutes too late the previous stop and the way here make this one. */
    val late: Int,
)

fun timeline(route: List<Stop>, legs: List<Leg?>, dayStart: Int = 9 * 60): List<TimedStop> {
    val result = mutableListOf<TimedStop>()
    route.forEachIndexed { i, stop ->
        val before = result.lastOrNull()
        val leg = if (before == null) null else legs.getOrNull(i - 1) ?: guess(stop.modeFrom(before.stop), before.stop.place, stop.place)
        val earliest = if (before == null) null else before.leave + leg!!.minutes
        val fixed = Dates.minutes(stop.time)
        val arrive = fixed ?: earliest ?: dayStart
        val late = if (fixed != null && earliest != null) (earliest - fixed).coerceAtLeast(0) else 0
        result += TimedStop(stop, arrive, maxOf(arrive, earliest ?: arrive) + stop.minutes, fixed != null, leg,
            leaveBy = if (fixed != null && leg != null) fixed - leg.minutes else null, late = late)
    }
    return result
}

/** Two neighbours change places and take over each other's time, unless only one has a time. Then somebody set that one on purpose. */
fun List<Stop>.swapped(at: Int, with: Int): List<Stop> =
    inOrder(indices.toMutableList().apply { this[at] = with; this[with] = at }, if (this[at].time.isEmpty() != this[with].time.isEmpty()) setOf(at, with) else emptySet())

/** Puts a day in a new order, giving the time slots to the new sequence. Locked stops keep their own time. */
fun List<Stop>.inOrder(order: List<Int>, locked: Set<Int> = emptySet()): List<Stop> {
    val slots = map { it.time }
    return order.mapIndexed { position, index -> if (index in locked) this[index] else this[index].copy(time = slots[position]) }
}
