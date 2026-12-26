package app.chhuti

import kotlinx.serialization.Serializable
import java.text.Normalizer

@Serializable
data class DestinationFile(
    val id: String,
    val iso: String,
    val name: String,
    val nameBn: String,
    val facts: Facts,
    val guides: List<Guide>,
    val routes: List<GuideRoute> = emptyList(),
)

@Serializable
data class Facts(
    val currency: String,
    val callingCode: String,
    val plugs: String,
    val volts: String,
    val drivesOn: String,
    val emergency: List<Emergency> = emptyList(),
    val mission: Mission? = null,
    val sources: List<SourceItem> = emptyList(),
)

@Serializable data class Emergency(val label: String, val number: String, val labelBn: String? = null)
@Serializable data class Mission(val name: String, val address: String, val phone: String? = null, val url: String)

@Serializable
data class Guide(
    val id: String,
    val name: String,
    val nameBn: String,
    val lat: Double,
    val lon: Double,
    val zone: String,
    val airport: String? = null,
    val themes: List<String>,
    val days: Int,
    val tagline: String,
    val taglineBn: String,
    val season: String,
    val seasonBn: String,
    val bestMonths: List<Int>,
    val food: String,
    val foodBn: String,
    val halal: String? = null,
    val halalBn: String? = null,
    val note: String? = null,
    val noteBn: String? = null,
    /** "closed" while officials keep visitors out, "advised_against" when a government advises against all travel there. The note says more. */
    val state: String? = null,
    /** Times when visitors on a Bangladeshi passport may not be there, although the place is open otherwise. */
    val shut: List<Shut> = emptyList(),
    val places: List<GuidePlace>,
    /** Filled in by [Atlas] from the file the guide is in. */
    val country: String = "",
    val countryName: String = "",
) {
    val place get() = Place(name, countryName, lat, lon, country, id)
    fun stop(point: GuidePlace) = Place(point.name, name, point.lat, point.lon, country, "$id/${point.id}")
    val stops get() = places.map(::stop)
    /** ISO dates compare like text. */
    fun shutDuring(from: String, to: String): Shut? = shut.find { it.from <= to && it.to >= from }
}

@Serializable
data class Shut(val from: String, val to: String)

@Serializable
data class GuidePlace(
    val id: String,
    val name: String,
    val nameBn: String,
    val lat: Double,
    val lon: Double,
    val kind: String,
    val minutes: Int,
    val tip: String,
    val tipBn: String,
)

/** A ready-made journey through several guides, in travel order. */
@Serializable
data class GuideRoute(
    val id: String,
    val name: String,
    val nameBn: String,
    val tagline: String,
    val taglineBn: String,
    val days: Int,
    val mode: String,
    val guides: List<String>,
)

/** Every bundled guide, looked up by id. Order in the files never matters. */
class Atlas(files: List<DestinationFile>) {
    val countries: List<DestinationFile> = files.map { file ->
        file.copy(guides = file.guides.map { it.copy(country = file.id, countryName = file.name) })
    }.sortedBy { it.name }
    val guides: List<Guide> = countries.flatMap { it.guides }
    val ids: Set<String> = countries.map { it.id }.toSet()
    private val byId = guides.associateBy { it.id }
    private val byIso = countries.associate { it.iso to it.id }
    /** Ready-made journeys that can be made now. One through a closed place comes back when the place does. */
    val routes: List<GuideRoute> = countries.flatMap { it.routes }.filter { route -> route.guides.all { byId[it]?.state == null } }

    fun country(id: String?): DestinationFile? = countries.find { it.id == id }
    fun countryForIso(iso: String?): String? = byIso[iso?.uppercase()]
    fun route(id: String?): GuideRoute? = countries.firstNotNullOfOrNull { country -> country.routes.find { it.id == id } }
    fun guide(id: String?): Guide? = byId[id?.substringBefore('/')]
    fun point(place: Place): GuidePlace? = guide(place.guide)?.places?.find { it.id == place.guide?.substringAfter('/', "") }

    /**
     * The guide for a city, wherever the place came from. Trips saved before 4.0 and worldwide search results carry no
     * guide id, so they match by name nearby, or by being practically in the same spot.
     */
    fun guideFor(place: Place?): Guide? {
        if (place == null) return null
        guide(place.guide)?.let { return it }
        val near = guides.map { it to it.place.distance(place) }.filter { it.second < NEARBY_KM }
        return near.filter { (guide, _) -> sameName(guide.name, place.name) }.minByOrNull { it.second }?.first
            ?: near.filter { it.second < SAME_SPOT_KM }.minByOrNull { it.second }?.first
    }

    /** The bundled place a stop refers to, for its tips and Bengali name. */
    fun pointFor(place: Place): GuidePlace? {
        point(place)?.let { return it }
        return guides.filter { it.place.distance(place) < 160 }.flatMap { it.places }
            .filter { sameName(it.name, place.name) && Place("", "", it.lat, it.lon).distance(place) < 3 }
            .minByOrNull { Place("", "", it.lat, it.lon).distance(place) }
    }

    fun countryOf(place: Place?): DestinationFile? = country(place?.country) ?: country(guideFor(place)?.country)

    fun search(text: String): List<Place> {
        val query = plain(text)
        if (query.isBlank()) return emptyList()
        fun score(vararg names: String) = names.minOf { name ->
            val value = plain(name)
            when { value == query -> 0; value.startsWith(query) -> 1; value.contains(" $query") -> 2; value.contains(query) -> 3; else -> 9 }
        }
        return (guides.map { it.place to score(it.name, it.nameBn) } +
            guides.map { it.place to 1 + score(it.countryName, country(it.country)?.nameBn.orEmpty()) } +
            guides.flatMap { g -> g.places.map { g.stop(it) to score(it.name, it.nameBn) } })
            .filter { it.second < 9 }.sortedBy { it.second }.map { it.first }.distinctBy { it.guide }.take(12)
    }

    private companion object {
        const val NEARBY_KM = 60.0
        const val SAME_SPOT_KM = 6.0
    }
}

private val accents = Regex("\\p{Mn}+")
private val gaps = Regex("[^\\p{L}\\p{N}]+")
// Bengali vowel signs are combining marks too, so only Latin accents are removed.
internal fun plain(text: String): String {
    val folded = if (text.any { it in '\u0980'..'\u09ff' }) Normalizer.normalize(text, Normalizer.Form.NFC).filterNot { it in "()[],.-–—’'\"" }
        else Normalizer.normalize(text, Normalizer.Form.NFD).replace(accents, "").replace(gaps, " ")
    return folded.lowercase().trim()
}
private fun sameName(a: String, b: String) = plain(a) == plain(b)

internal fun Place.sameAs(other: Place) =
    if (guide != null && other.guide != null) guide == other.guide else sameName(name, other.name) && distance(other) < 1

/** Where the trip is based, when it has a place at all. */
fun Trip.basePlace(): Place? = destination ?: days.firstNotNullOfOrNull { it.city }

/** The country whose entry rules apply to the main destination. */
fun Trip.mainCountry(atlas: Atlas): String? = countryId ?: atlas.countryOf(basePlace())?.id

fun Trip.cityOn(date: String): Place? = days.find { it.date == date }?.city ?: basePlace()

/** Consecutive days in the same city, in order. */
data class Stay(val city: Place?, val first: Int, val last: Int, val arriveBy: String)

/** The night after the last day somewhere is spent in the next city, except at the end of the trip. Null when no night is spent there. */
fun Trip.nights(stay: Stay): Pair<String, String>? =
    (days[stay.first].date to days[minOf(stay.last + 1, days.lastIndex)].date).takeIf { it.first < it.second }

fun Trip.stays(): List<Stay> = buildList {
    days.forEachIndexed { i, day ->
        val city = day.city ?: basePlace()
        val open = lastOrNull()
        if (open != null && (open.city == city || open.city != null && city != null && open.city.sameAs(city))) this[lastIndex] = open.copy(last = i)
        else add(Stay(city, i, i, day.transport))
    }
}

private val slots = listOf("09:00", "11:30", "14:30", "17:00", "19:00", "20:30")

/** Lays a guide's places over some days, two or three a day in the guide's own order. */
private fun Guide.plan(dates: List<String>): List<Stop> {
    val chosen = places.take(dates.size * 3)
    val perDay = maxOf(2, (chosen.size + dates.size - 1) / dates.size)
    return chosen.mapIndexed { i, point -> Stop(stop(point), dates[minOf(i / perDay, dates.lastIndex)], slots[i % perDay], point.minutes) }
}

fun Trip.withGuide(guide: Guide): Trip = copy(destination = guide.place, countryId = guide.country).withPlacesFrom(guide, days.map { it.date })

/** Adds a guide's places to some days, leaving out those the trip already has. */
fun Trip.withPlacesFrom(guide: Guide, dates: List<String>): Trip =
    copy(stops = (stops + guide.plan(dates).filter { new -> stops.none { it.place.sameAs(new.place) } }).ordered())

/** Shares the days between the cities. Earlier cities get the extra ones. */
fun Trip.withRoute(route: GuideRoute, atlas: Atlas): Trip {
    val cities = route.guides.mapNotNull(atlas::guide)
    require(cities.isNotEmpty() && days.size >= cities.size)
    var next = copy(destination = cities.first().place, countryId = cities.first().country)
    var from = 0
    cities.forEachIndexed { i, guide ->
        val length = days.size / cities.size + if (i < days.size % cities.size) 1 else 0
        next = next.assignCity(from, from + length - 1, guide.place, if (i == 0) "" else route.mode)
        next = next.withPlacesFrom(guide, days.subList(from, from + length).map { it.date })
        from += length
    }
    return next
}
