package app.chhuti

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Everything a trip has to book, and links to those who sell it. The app sells nothing itself and never knows a price.
// docs/booking.md says how each link was checked.

enum class Need { FLIGHT, STAY, TRAIN_BUS, TRANSFER, CAR, ACTIVITY, ESIM, INSURANCE }

/** What a partner's page already knows when it opens. Whatever is missing, the traveller types there. */
enum class Carry { ROUTE, PLACE, COUNTRY, DATES, ADULTS, CHILDREN }

enum class Proof {
    /** The filled-in page was seen, or the partner's own documents, website or plugin build the same link. */
    CHECKED,
    /** Others describe this link, but the partner refuses automatic checks. The screen should say "check the dates there". */
    REPORTED,
    /** Only opens the partner's page. */
    PAGE,
}

/** One end of a journey, or where something is needed. [country] is an ISO code and [file] our own country id. */
data class Spot(val name: String, val country: String?, val countryName: String, val airport: String?, val guide: String?, val lat: Double, val lon: Double, val file: String? = null)

/** [childAges] has one age per child. Without all of them, sites that ask for ages only get the adults. */
data class BookingQuery(
    val to: Spot,
    val from: Spot? = null,
    val start: String? = null,
    val end: String? = null,
    val adults: Int = 1,
    val children: Int = 0,
    val childAges: List<Int> = emptyList(),
) {
    internal val out get() = start?.takeIf { Dates.parseOrNull(it) != null }
    internal val back get() = end?.takeIf { out != null && Dates.parseOrNull(it) != null && it >= out!! }
    /** Check-in and check-out. A stay needs at least one night. */
    internal val nights get() = out?.let { from -> back?.takeIf { it > from }?.let { from to it } }
    internal val grown get() = adults.coerceAtLeast(1)
    internal val ages get() = childAges.takeIf { it.size == children && it.all { age -> age in 0..17 } }.orEmpty()
    internal val home get() = to.country == HOME_ISO && (from == null || from.country == HOME_ISO)
    internal val touchesHome get() = to.country == HOME_ISO || from?.country == HOME_ISO
}

internal const val HOME_ISO = "BD"

/** [note] says in a sentence what this partner is good for, or what to watch. [countries] are ISO codes, null for everywhere. */
class Partner internal constructor(
    val id: String,
    val name: String,
    val needs: Set<Need>,
    val note: Int,
    val countries: Set<String>?,
    /** The most this partner's links can fill in. An [Offer] says what one link really does. */
    val prefills: Set<Carry>,
    val proof: Proof,
    /** Null when this partner has nothing for the search. */
    internal val link: (Need, BookingQuery) -> Link?,
)

internal class Link(val url: String, val carries: Set<Carry> = emptySet())

data class Offer(val partner: Partner, val url: String, val carries: Set<Carry>) {
    val proof get() = if (carries.isEmpty()) Proof.PAGE else partner.proof
}

/**
 * Links for everything a trip needs. [affiliates] holds the owner's partner ids by partner. They are only added where the
 * partner publishes how: "booking", "agoda" and "getyourguide" take the id itself, and "viator" takes "pid,mcid".
 */
class Bookings(private val affiliates: Map<String, String> = emptyMap()) {
    val partners: List<Partner> get() = allPartners

    /** Who sells this here, with those that open filled in first. Never empty, except for eSIMs and activities at home. */
    fun offers(need: Need, query: BookingQuery): List<Offer> = allPartners
        .filter { need in it.needs && (it.countries == null || query.to.country in it.countries) }
        .mapNotNull { partner -> partner.link(need, query)?.let { Offer(partner, tagged(partner.id, it.url), it.carries) } }
        .sortedByDescending { it.carries.size }

    /** Looks for one hotel by name. The page still has to be read: another hotel may share the name. */
    fun hotel(name: String, query: BookingQuery): Offer = allPartners.first { it.id == "booking" }.let {
        val link = bookingStay("$name, ${query.to.name}", query)
        Offer(it, tagged(it.id, link.url), link.carries)
    }

    private fun tagged(id: String, url: String): String {
        val codes = affiliates[id]?.split(',')?.map { it.trim() }?.takeIf { all -> all.all { it.matches(affiliateCode) } } ?: return url
        val more = when (id) {
            "booking" -> "aid=${codes[0]}"
            "agoda" -> "cid=${codes[0]}"
            "getyourguide" -> "partner_id=${codes[0]}"
            "viator" -> if (codes.size == 2) "pid=${codes[0]}&mcid=${codes[1]}&medium=link" else return url
            else -> return url
        }
        return url + (if ('?' in url) "&" else "?") + more
    }
}

private val affiliateCode = Regex("[A-Za-z0-9-]{1,40}")

// Writing links

private fun String.pathPart() = webQuery().replace("+", "%20")
/** "Cox’s Bazar" becomes "Coxs-Bazar". */
private fun String.dashed() = java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+|['’‘`]"), "")
    .replace(Regex("[^A-Za-z0-9]+"), "-").trim('-')
private val Spot.full get() = listOf(name, countryName).filter { it.isNotBlank() }.distinct().joinToString(", ")
/** 20-Jan-2027, always with English months. */
private fun String.dayMonthYear() = Dates.show(Dates.parse(this), "dd-MMM-yyyy", Locale.ENGLISH)
private fun words(text: String) = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet()
private fun carrying(vararg pairs: Pair<Carry, Boolean>) = pairs.filter { it.second }.map { it.first }.toSet()

private fun bookingStay(what: String, q: BookingQuery): Link {
    val nights = q.nights
    val adults = q.grown.coerceAtMost(30)
    val url = "https://www.booking.com/searchresults.html?ss=" + what.webQuery() +
        (nights?.let { "&checkin=${it.first}&checkout=${it.second}" }.orEmpty()) + "&group_adults=$adults&no_rooms=${(adults + 1) / 2}" +
        (if (q.children > 0) "&group_children=${q.children.coerceAtMost(10)}" + q.ages.take(10).joinToString("") { "&age=$it" } else "")
    // Children are sent, but nothing official says how, so the traveller is asked to check them.
    return Link(url, carrying(Carry.PLACE to true, Carry.DATES to (nights != null), Carry.ADULTS to (q.adults <= 30)))
}

private fun googleFlights(q: BookingQuery): Link {
    val from = q.from ?: return Link("https://www.google.com/travel/flights")
    val fits = q.grown + q.children <= 9
    val text = "Flights from ${from.airport ?: from.full} to ${q.to.airport ?: q.to.full}" + when {
        q.out == null -> ""
        q.back == null -> " on ${q.out} one way"
        else -> " on ${q.out} returning ${q.back}"
    } + (if (fits) " ${q.grown} adults" + (if (q.children > 0) " ${q.children} children" else "") else "")
    return Link("https://www.google.com/travel/flights?q=" + text.webQuery(),
        carrying(Carry.ROUTE to true, Carry.DATES to (q.out != null), Carry.ADULTS to fits, Carry.CHILDREN to (fits && q.children > 0)))
}

/** Babies under two travel on a lap, and from twelve on airlines count adults. Null while an age is missing. */
private class Party(q: BookingQuery) {
    private val known = q.children == 0 || q.ages.isNotEmpty()
    val adults = q.grown + q.ages.count { it >= 12 }
    val children = q.ages.filter { it in 2..11 }
    val babies = q.ages.count { it < 2 }
    fun carries(most: Int, q: BookingQuery) = (adults + children.size + babies <= most).let { fits ->
        carrying(Carry.ROUTE to true, Carry.DATES to true, Carry.ADULTS to fits, Carry.CHILDREN to (fits && known && q.children > 0)) }
    /** Too large a group is searched for one, so that no fare for half the group looks complete. */
    fun fits(most: Int) = adults + children.size + babies <= most
}

private fun kayakFlights(q: BookingQuery): Link? {
    val a = q.from?.airport; val b = q.to.airport; val out = q.out
    if (a == null || b == null || a == b || out == null) return Link("https://www.kayak.com/flights")
    val party = Party(q)
    val fits = q.grown + q.children <= 9
    val people = if (!fits) "" else "/${q.grown}adults" + if (q.ages.isEmpty()) "" else "/children-" + q.ages.joinToString("-") { if (it < 2) "1L" else "$it" }
    return Link("https://www.kayak.com/flights/$a-$b/$out" + (q.back?.let { "/$it" }.orEmpty()) + people, party.carries(9, q).let { if (fits) it else it - Carry.ADULTS - Carry.CHILDREN })
}

private fun goZayaan(need: Need, q: BookingQuery): Link? = when (need) {
    Need.STAY -> Link("https://gozayaan.com/hotel")
    else -> {
        val a = q.from?.airport; val b = q.to.airport; val out = q.out
        if (!q.touchesHome) null
        else if (a == null || b == null || a == b || out == null) Link("https://gozayaan.com/flight")
        else Party(q).let { p ->
            val fits = p.fits(9)
            val trips = "$a,airport,$b,airport,$out" + q.back?.let { ",$b,airport,$a,airport,$it" }.orEmpty()
            Link("https://gozayaan.com/flight/list?adult=${if (fits) p.adults else 1}&child=${if (fits) p.children.size else 0}&child_age=${if (fits) p.children.joinToString(",") else ""}" +
                "&infant=${if (fits) p.babies else 0}&cabin_class=Economy&trips=$trips", p.carries(9, q))
        }
    }
}

private fun shareTrip(need: Need, q: BookingQuery): Link? {
    if (need == Need.STAY) return Link("https://sharetrip.net/hotel")
    if (need == Need.ACTIVITY) return Link("https://sharetrip.net/holiday")
    val from = q.from; val a = from?.airport; val b = q.to.airport; val out = q.out
    if (!q.touchesHome) return null
    if (from == null || a == null || b == null || a == b || out == null) return Link("https://sharetrip.net/flight")
    val p = Party(q)
    val fits = p.fits(7)
    val small = if (fits) p.children.count { it <= 5 } else 0
    val big = if (fits) p.children.size - small else 0
    fun end(side: String, spot: Spot, code: String) = "&$side=$code&${side}City=${spot.name.webQuery()}&${side}Airport=${"${spot.name} ($code)".webQuery()}"
    return Link("https://sharetrip.net/flight-search?tripType=${if (q.back == null) "OneWay" else "Return"}&class=Economy&adult=${if (fits) p.adults else 1}&child=${small + big}" +
        "&child2To5Count=$small&child6To12Count=$big&infant=${if (fits) p.babies else 0}" + end("origin", from, a) + end("destination", q.to, b) +
        "&depart=$out" + q.back?.let { "&depart=$it" }.orEmpty() + "&occupation=NOT_SELECTED", p.carries(7, q))
}

private val novoAirports = setOf("CGP", "CXB", "SPD", "ZYL")

private fun novoAir(q: BookingQuery): Link? {
    val a = q.from?.airport; val b = q.to.airport; val out = q.out
    if (!q.home || a == null || b == null || !(a == "DAC" && b in novoAirports || b == "DAC" && a in novoAirports)) return null
    if (out == null) return Link("https://www.flynovoair.com/")
    val p = Party(q)
    val fits = p.fits(6)
    val back = q.back ?: out
    return Link("https://secure.flynovoair.com/bookings/flight_selection.aspx?DC=$a&AC=$b&TT=${if (q.back == null) "OW" else "RT"}&PA=${if (fits) p.adults else 1}" +
        "&AM=${out.take(7)}&AD=${out.takeLast(2)}&RM=${back.take(7)}&RD=${back.takeLast(2)}&PC=${if (fits && p.children.isNotEmpty()) p.children.size else ""}&PI=${if (fits && p.babies > 0) p.babies else ""}&CD=", p.carries(6, q))
}

private val tripCity = Regex("[a-z]+")

private fun tripFlights(q: BookingQuery): Link {
    val a = q.from?.airport?.lowercase(); val b = q.to.airport?.lowercase()
    val from = q.from?.name?.lowercase().orEmpty(); val to = q.to.name.lowercase()
    // Their published pattern has no room for a second word or for dates.
    return if (a != null && b != null && a != b && from.matches(tripCity) && to.matches(tripCity)) Link("https://www.trip.com/flights/$from-to-$to/airfares-$a-$b/", setOf(Carry.ROUTE))
        else Link("https://www.trip.com/flights/")
}

private fun airbnb(q: BookingQuery): Link {
    val fits = q.grown + q.children <= 16
    val asked = listOfNotNull(q.nights?.let { "checkin=${it.first}&checkout=${it.second}" }, if (fits) "adults=${q.grown}" else null, if (fits && q.children > 0) "children=${q.children}" else null)
    return Link("https://www.airbnb.com/s/${q.to.full.pathPart()}/homes" + if (asked.isEmpty()) "" else asked.joinToString("&", "?"),
        carrying(Carry.PLACE to true, Carry.DATES to (q.nights != null), Carry.ADULTS to fits, Carry.CHILDREN to (fits && q.children > 0)))
}

/** City pages that were opened one by one on 26 December 2026. Other cities get the front page instead of a guess. */
private val hostelCities: Map<String, String> = """
    oceania/australia sydney; asia/azerbaijan baku; asia/bangladesh dhaka sylhet; asia/bhutan thimphu paro; asia/cambodia siem-reap phnom-penh
    north-america/canada toronto; asia/china beijing shanghai guangzhou kunming; africa/egypt cairo; europe/france paris; europe/georgia tbilisi
    europe/germany berlin; europe/greece athens santorini; asia/india kolkata darjeeling delhi agra jaipur srinagar; asia/indonesia yogyakarta
    europe/italy rome venice; asia/japan tokyo kyoto osaka; asia/laos luang-prabang; asia/malaysia kuala-lumpur langkawi penang; asia/maldives male maafushi
    africa/morocco marrakesh=marrakech; asia/nepal kathmandu pokhara; europe/netherlands amsterdam; asia/oman muscat; asia/pakistan lahore hunza
    asia/philippines cebu el-nido; asia/qatar doha; asia/saudi-arabia jeddah; asia/singapore singapore; asia/south-korea seoul busan; europe/spain barcelona
    asia/sri-lanka colombo kandy ella galle; europe/switzerland interlaken; asia/taiwan-china taipei; asia/thailand krabi bangkok phuket chiang-mai pattaya
    europe/turkey istanbul cappadocia antalya; asia/united-arab-emirates dubai abu-dhabi; europe/england london; north-america/usa new-york
    asia/vietnam hanoi da-nang ho-chi-minh-city=ho-chi-minh
""".split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.flatMap { line ->
    val parts = line.split(' ')
    parts.drop(1).map { it.substringBefore('=') to "${parts[0]}/${it.substringAfter('=')}" }
}.toMap()
/** Their address answers with nothing, or with a page that doesn't name the city. */
private val agodaMissing = words("coxs-bazar saint-martin sreemangal sajek sundarbans toronto male maafushi marrakesh el-nido makkah madinah cappadocia new-york")
private val welcomeCities = words("""
    sydney baku dhaka siem-reap phnom-penh toronto beijing shanghai guangzhou kunming cairo paris tbilisi berlin athens santorini kolkata delhi jaipur bali yogyakarta
    rome venice tokyo osaka kuala-lumpur langkawi penang male kathmandu amsterdam muscat lahore cebu doha madinah jeddah singapore seoul busan barcelona colombo taipei
    krabi bangkok phuket chiang-mai pattaya istanbul cappadocia antalya dubai abu-dhabi london new-york hanoi da-nang""")
private val twelveGoCities = words("bangkok krabi phuket chiang-mai pattaya siem-reap phnom-penh kuala-lumpur penang langkawi hanoi da-nang")
private val klookCountries = mapOf("JP" to "co1012-japan", "KR" to "co1010-south-korea", "TW" to "c19-taipei", "SG" to "co1015-singapore", "TH" to "co1004-thailand",
    "MY" to "co1019-malaysia", "VN" to "co1013-vietnam", "ID" to "co1006-indonesia", "PH" to "co1016-philippines", "CN" to "co1020-mainland-china")
private val klookRail = mapOf("JP" to "japan-rail", "KR" to "korea-rail", "CN" to "china-high-speed-rail")

/** Countries that share one short-stay visa, by ISO code. */
internal val schengen = words("AT BE BG HR CZ DK EE FI FR DE GR HU IS IT LV LI LT LU MT NL NO PL PT RO SK SI ES SE CH")

private fun klook(need: Need, q: BookingQuery): Link? = when (need) {
    Need.TRANSFER -> Link("https://www.klook.com/airport-transfers/")
    Need.CAR -> Link("https://www.klook.com/car-rentals/")
    Need.ESIM -> Link("https://www.klook.com/wifi-sim-card/")
    Need.TRAIN_BUS -> klookRail[q.to.country]?.let { Link("https://www.klook.com/$it/", setOf(Carry.COUNTRY)) }
    else -> klookCountries[q.to.country]?.let { Link("https://www.klook.com/destination/$it/", setOf(Carry.COUNTRY)) }
}

private fun rome2Rio(q: BookingQuery): Link? {
    val from = q.from?.name?.dashed().orEmpty(); val to = q.to.name.dashed()
    return if (from.isEmpty() || to.isEmpty()) Link("https://www.rome2rio.com/") else Link("https://www.rome2rio.com/s/$from/$to", setOf(Carry.ROUTE))
}

/** Shohoz matches city names exactly. These are written as on their own route pages. */
private val shohozCities = mapOf("dhaka" to "Dhaka", "coxs-bazar" to "Cox's Bazar", "sylhet" to "Sylhet", "bandarban" to "Bandarban", "kuakata" to "Kuakata")

private fun shohoz(q: BookingQuery): Link? {
    if (!q.home) return null
    val from = shohozCities[q.from?.guide]; val to = shohozCities[q.to.guide]; val out = q.out
    return if (from == null || to == null || from == to || out == null) Link("https://www.shohoz.com/bus-tickets/")
        else Link("https://www.shohoz.com/bus-tickets/booking/bus/search?fromcity=${from.webQuery()}&tocity=${to.webQuery()}&doj=${out.dayMonthYear()}&dor=", setOf(Carry.ROUTE, Carry.DATES))
}

private fun uber(q: BookingQuery): Link {
    val place = buildJsonObject { put("latitude", q.to.lat); put("longitude", q.to.lon); put("addressLine1", q.to.name) }
    return Link("https://m.uber.com/looking?drop%5B0%5D=" + place.toString().pathPart(), setOf(Carry.PLACE))
}

private fun kayakCars(q: BookingQuery): Link = q.to.airport.let { code ->
    val nights = q.nights
    if (code == null || nights == null) Link("https://www.kayak.com/cars") else Link("https://www.kayak.com/cars/$code/${nights.first}/${nights.second}", setOf(Carry.PLACE, Carry.DATES))
}

private fun esim(q: BookingQuery, base: String, names: Map<String, String?>, address: (String) -> String): Link? {
    if (q.to.country == HOME_ISO) return null
    val file = q.to.file ?: return Link(base)
    val slug = if (file in names) names[file] else file
    return if (slug == null) Link(base) else Link(address(slug), setOf(Carry.COUNTRY))
}

private fun page(url: String, sells: (BookingQuery) -> Boolean = { true }): (Need, BookingQuery) -> Link? = { _, q -> if (sells(q)) Link(url) else null }
private fun abroad(q: BookingQuery) = q.to.country != HOME_ISO

private val route = setOf(Carry.ROUTE, Carry.DATES, Carry.ADULTS, Carry.CHILDREN)
private val onlyHome = setOf(HOME_ISO)

private val allPartners: List<Partner> = listOf(
    Partner("gozayaan", "GoZayaan", setOf(Need.FLIGHT, Need.STAY), R.string.book_note_gozayaan, null, route, Proof.CHECKED) { need, q -> if (need == Need.STAY && abroad(q)) null else goZayaan(need, q) },
    Partner("sharetrip", "ShareTrip", setOf(Need.FLIGHT, Need.STAY, Need.ACTIVITY), R.string.book_note_sharetrip, null, route, Proof.CHECKED) { need, q -> if (need != Need.FLIGHT && abroad(q)) null else shareTrip(need, q) },
    Partner("kayak", "KAYAK", setOf(Need.FLIGHT, Need.CAR), R.string.book_note_kayak, null, route + Carry.PLACE, Proof.CHECKED) { need, q -> if (need == Need.CAR) if (abroad(q)) kayakCars(q) else null else kayakFlights(q) },
    Partner("google-flights", "Google Flights", setOf(Need.FLIGHT), R.string.book_note_google_flights, null, route, Proof.REPORTED) { _, q -> googleFlights(q) },
    Partner("skyscanner", "Skyscanner", setOf(Need.FLIGHT), R.string.book_note_skyscanner, null, emptySet(), Proof.PAGE, page("https://www.skyscanner.net/")),
    Partner("trip", "Trip.com", setOf(Need.FLIGHT), R.string.book_note_trip, null, setOf(Carry.ROUTE), Proof.CHECKED) { _, q -> tripFlights(q) },
    Partner("novoair", "NOVOAIR", setOf(Need.FLIGHT), R.string.book_note_novoair, onlyHome, route, Proof.CHECKED) { _, q -> novoAir(q) },
    Partner("us-bangla", "US-Bangla Airlines", setOf(Need.FLIGHT), R.string.book_note_us_bangla, null, emptySet(), Proof.PAGE, page("https://us-banglaairlines.com/book-a-flight") { it.touchesHome }),
    Partner("biman", "Biman Bangladesh Airlines", setOf(Need.FLIGHT), R.string.book_note_biman, null, emptySet(), Proof.PAGE, page("https://www.biman-airlines.com/") { it.touchesHome }),
    Partner("air-astra", "Air Astra", setOf(Need.FLIGHT), R.string.book_note_air_astra, onlyHome, emptySet(), Proof.PAGE, page("https://fo-airastra.ttinteractive.com/Zenith/FrontOffice/Airastra/en-GB/BookingEngine/") { it.home }),

    Partner("booking", "Booking.com", setOf(Need.STAY, Need.TRANSFER, Need.CAR), R.string.book_note_booking, null, setOf(Carry.PLACE, Carry.DATES, Carry.ADULTS), Proof.CHECKED) { need, q -> when {
        need == Need.STAY -> bookingStay(q.to.full, q)
        !abroad(q) -> null
        need == Need.TRANSFER -> Link("https://www.booking.com/taxi/index.html")
        else -> Link("https://www.booking.com/cars/index.html")
    } },
    Partner("agoda", "Agoda", setOf(Need.STAY), R.string.book_note_agoda, null, setOf(Carry.PLACE), Proof.CHECKED) { _, q ->
        if (q.to.guide != null && q.to.country != null && q.to.guide !in agodaMissing) Link("https://www.agoda.com/city/${q.to.guide}-${q.to.country.lowercase()}.html", setOf(Carry.PLACE)) else Link("https://www.agoda.com/") },
    Partner("airbnb", "Airbnb", setOf(Need.STAY), R.string.book_note_airbnb, null, setOf(Carry.PLACE, Carry.DATES, Carry.ADULTS, Carry.CHILDREN), Proof.CHECKED) { _, q -> airbnb(q) },
    Partner("hostelworld", "Hostelworld", setOf(Need.STAY), R.string.book_note_hostelworld, null, setOf(Carry.PLACE), Proof.CHECKED) { _, q ->
        hostelCities[q.to.guide]?.let { Link("https://www.hostelworld.com/hostels/$it/", setOf(Carry.PLACE)) } ?: if (abroad(q)) Link("https://www.hostelworld.com/") else null },
    Partner("halalbooking", "HalalBooking", setOf(Need.STAY), R.string.book_note_halalbooking, null, emptySet(), Proof.PAGE, page("https://halalbooking.com/en", ::abroad)),

    Partner("shohoz", "Shohoz", setOf(Need.TRAIN_BUS), R.string.book_note_shohoz, onlyHome, setOf(Carry.ROUTE, Carry.DATES), Proof.CHECKED) { _, q -> shohoz(q) },
    Partner("railway", "Bangladesh Railway", setOf(Need.TRAIN_BUS), R.string.book_note_railway, onlyHome, emptySet(), Proof.PAGE, page("https://eticket.railway.gov.bd/") { it.home }),
    Partner("12go", "12Go", setOf(Need.TRAIN_BUS), R.string.book_note_12go, words("TH VN KH LA MY ID PH SG"), setOf(Carry.ROUTE), Proof.CHECKED) { _, q -> when {
        q.from?.country == HOME_ISO -> null
        q.from?.guide in twelveGoCities && q.to.guide in twelveGoCities -> Link("https://12go.asia/en/travel/${q.from?.guide}/${q.to.guide}", setOf(Carry.ROUTE))
        else -> Link("https://12go.asia/en")
    } },
    Partner("rome2rio", "Rome2Rio", setOf(Need.TRAIN_BUS), R.string.book_note_rome2rio, null, setOf(Carry.ROUTE), Proof.CHECKED) { _, q -> rome2Rio(q) },
    Partner("redbus", "redBus", setOf(Need.TRAIN_BUS), R.string.book_note_redbus, words("IN MY SG ID VN KH"), emptySet(), Proof.PAGE, page("https://www.redbus.com/")),

    Partner("welcome-pickups", "Welcome Pickups", setOf(Need.TRANSFER), R.string.book_note_welcome_pickups, null, setOf(Carry.PLACE), Proof.CHECKED) { _, q ->
        if (q.to.guide in welcomeCities) Link("https://www.welcomepickups.com/${q.to.guide}/", setOf(Carry.PLACE)) else if (abroad(q)) Link("https://www.welcomepickups.com/") else null },
    Partner("uber", "Uber", setOf(Need.TRANSFER), R.string.book_note_uber, onlyHome, setOf(Carry.PLACE), Proof.CHECKED) { _, q -> uber(q) },
    Partner("pathao", "Pathao", setOf(Need.TRANSFER), R.string.book_note_pathao, onlyHome, emptySet(), Proof.PAGE, page("https://pathao.com/")),
    Partner("obhai", "OBHAI", setOf(Need.TRANSFER, Need.CAR), R.string.book_note_obhai, onlyHome, emptySet(), Proof.PAGE, page("https://obhai.com/")),

    Partner("klook", "Klook", setOf(Need.ACTIVITY, Need.TRANSFER, Need.TRAIN_BUS, Need.CAR, Need.ESIM), R.string.book_note_klook, klookCountries.keys, setOf(Carry.COUNTRY), Proof.CHECKED, ::klook),
    Partner("getyourguide", "GetYourGuide", setOf(Need.ACTIVITY), R.string.book_note_getyourguide, null, setOf(Carry.PLACE), Proof.CHECKED) { _, q -> Link("https://www.getyourguide.com/s?q=" + q.to.name.webQuery(), setOf(Carry.PLACE)) },
    Partner("tiqets", "Tiqets", setOf(Need.ACTIVITY), R.string.book_note_tiqets, null, setOf(Carry.PLACE), Proof.CHECKED) { _, q -> if (abroad(q)) Link("https://www.tiqets.com/en/search?q=" + q.to.name.webQuery(), setOf(Carry.PLACE)) else null },
    Partner("viator", "Viator", setOf(Need.ACTIVITY), R.string.book_note_viator, null, emptySet(), Proof.PAGE, page("https://www.viator.com/")),

    Partner("airalo", "Airalo", setOf(Need.ESIM), R.string.book_note_airalo, null, setOf(Carry.COUNTRY), Proof.CHECKED) { _, q ->
        esim(q, "https://www.airalo.com/", mapOf("uae" to "united-arab-emirates", "uk" to "united-kingdom", "usa" to "united-states", "turkiye" to "turkey")) { "https://www.airalo.com/$it-esim" } },
    Partner("holafly", "Holafly", setOf(Need.ESIM), R.string.book_note_holafly, null, setOf(Carry.COUNTRY), Proof.CHECKED) { _, q ->
        esim(q, "https://esim.holafly.com/", mapOf("uae" to "arab-emirates", "uk" to "united-kingdom", "turkiye" to "turkey", "bhutan" to null)) { "https://esim.holafly.com/esim-$it/" } },

    Partner("bimafy", "Bimafy", setOf(Need.INSURANCE), R.string.book_note_bimafy, null, emptySet(), Proof.PAGE, page("https://bimafy.com/travel-insurance/business-or-holiday", ::abroad)),
    Partner("green-delta", "Green Delta Insurance", setOf(Need.INSURANCE), R.string.book_note_green_delta, null, emptySet(), Proof.PAGE, page("https://green-delta.com/travel-insurance/", ::abroad)),
)

// Places and airports

private class Airport(val code: String, val country: String, val at: Place)

/** Position and code of airports with scheduled flights that no guide names, from OurAirports (public domain), read on 26 December 2026. */
private val moreAirports = """
    DEL IN 28.556 77.095, CMB LK 7.181 79.884, BZL BD 22.801 90.301, ZYL BD 24.964 91.865, CGP BD 22.250 91.813, JSR BD 23.184 89.161, SPD BD 25.759 88.909, RJH BD 24.437 88.617,
    BOM IN 19.089 72.868, MAA IN 12.990 80.169, BLR IN 13.198 77.706, HYD IN 17.231 78.430, GAU IN 26.107 91.585, IXA IN 23.887 91.240, GOI IN 15.380 73.833, AMD IN 23.077 72.635,
    COK IN 10.151 76.401, CGK ID -6.126 106.656, MNL PH 14.509 121.020, RUH SA 24.958 46.699, DMM SA 26.469 49.798, KWI KW 29.224 47.970, BAH BH 26.267 50.638, HKG HK 22.312 113.915,
    MFM MO 22.150 113.592, NGO JP 34.858 136.805, CTS JP 42.775 141.690, FUK JP 33.586 130.451, BWN BN 4.944 114.928, RGN MM 16.907 96.133, JHB MY 1.641 103.670, USM TH 9.548 100.062,
    PQC VN 10.170 103.994, AMM JO 31.723 35.993, LCA CY 34.875 33.625, VIE AT 48.110 16.570, PRG CZ 50.101 14.260, BUD HU 47.430 19.262, LIS PT 38.781 -9.136, MAD ES 40.493 -3.572,
    MXP IT 45.631 8.728, MUC DE 48.354 11.786, FRA DE 50.027 8.558, CPH DK 55.618 12.656, ARN SE 59.648 17.929, OSL NO 60.194 11.100, HEL FI 60.318 24.963, BRU BE 50.901 4.484,
    GVA CH 46.238 6.109, WAW PL 52.166 20.967, MAN GB 53.349 -2.280, LAX US 33.943 -118.408, SFO US 37.620 -122.375, MEL AU -37.671 144.838, PER AU -31.940 115.967, YVR CA 49.194 -123.184,
    ISB PK 33.549 72.826, KHI PK 24.907 67.161
""".split(',').map { it.trim().split(' ').let { (code, country, lat, lon) -> Airport(code, country, Place(code, "", lat.toDouble(), lon.toDouble())) } }

private const val AIRPORT_KM = 60.0
private const val FAR_AIRPORT_KM = 200.0

private val isoByName: Map<String, String> by lazy { Locale.getISOCountries().associateBy { Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.ENGLISH).lowercase() } }

/** The airport for a city: the guide's own, a neighbouring guide's, or the nearest known one in the same country. Null rather than a guess. */
internal fun Place.airport(atlas: Atlas, country: String?): String? {
    val guide = atlas.guideFor(this)
    guide?.airport?.let { return it }
    if (guide == null) atlas.guides.filter { it.airport != null && it.place.distance(this) <= AIRPORT_KM }.minByOrNull { it.place.distance(this) }?.let { return it.airport }
    // From further out the guides' airports count again, where only the guide says roughly where they are: Cumilla flies from Dhaka and not from Barishal.
    val known = moreAirports.map { it.code }.toSet()
    return (moreAirports + atlas.guides.mapNotNull { near -> near.airport?.takeIf { it !in known }?.let { Airport(it, atlas.country(near.country)?.iso.orEmpty(), near.place) } }).map { it to it.at.distance(this) }
        .filter { (airport, km) -> km <= AIRPORT_KM && country == null || km <= FAR_AIRPORT_KM && airport.country == country }.minByOrNull { it.second }?.first?.code
}

/** Guides give the English name every partner understands. A searched place keeps its own. */
fun Atlas.spot(place: Place): Spot {
    val guide = guideFor(place)
    val file = countryOf(place)
    val named = place.area.substringAfterLast(',').trim()
    val iso = file?.iso ?: isoByName[named.lowercase()]
    return Spot(guide?.name ?: place.name, iso, file?.name ?: if (iso != null) named else place.area, place.airport(this, iso), guide?.id, place.lat, place.lon, file?.id)
}

/** Where the group starts from: one of the airports in Bangladesh with flights abroad. */
fun Atlas.homeSpot(airport: String = "DAC"): Spot {
    val code = airport.takeIf { it in homeAirports } ?: "DAC"
    val place = homeAirports.getValue(code)
    return Spot(place.name, HOME_ISO, "Bangladesh", code, when (code) { "DAC" -> "dhaka"; "ZYL" -> "sylhet"; else -> null }, place.lat, place.lon, HOME_COUNTRY)
}

// What a trip has to book

/**
 * One thing to book. [id] stays the same while the trip keeps its shape, whatever its dates. [also] are other ways to do the
 * same, such as flying instead of the bus. [bookBy] is a rule of thumb, not a deadline of anybody's.
 */
data class ToBook(
    val id: String,
    val need: Need,
    val date: String,
    /** Check-out, the way back, or the end of cover. */
    val until: String? = null,
    val bookBy: String,
    val query: BookingQuery,
    val also: List<Need> = emptyList(),
    /** Only true when reviewed entry rules or the Schengen visa ask for it. */
    val required: Boolean = false,
    /** The sentence of the entry rules that asks for it, in the language they were loaded in. */
    val rule: String? = null,
    /** How the plan says to travel: "Train", "Ferry" and so on, or empty. */
    val mode: String = "",
    /** The search covers the way back too. */
    val roundTrip: Boolean = false,
    /** The reservation in this trip that takes care of it. */
    val booked: Booking? = null,
) {
    /** Still worth booking on the day [now]. A way out that has begun is over even if its way back is to come, and so is a stay on its last morning. */
    fun open(now: String) = booked == null && when { until == null || roundTrip -> date >= now; need == Need.STAY -> until > now; else -> until >= now }

    /** The id its reservation has, or gets. One noted here before keeps its id, so that its bill stays with it. */
    internal fun noteId() = booked?.id?.takeIf { it.startsWith(MADE_HERE) } ?: bookingId()
}

/** What the traveller got from the seller. [back] also notes the way home, for a return ticket. */
data class BookingDetails(val name: String, val date: String? = null, val time: String = "", val address: String = "", val details: String = "", val kind: String? = null, val back: String? = null)

private val leadDays = mapOf(Need.FLIGHT to 42L, Need.STAY to 30L, Need.TRAIN_BUS to 7L, Need.TRANSFER to 3L, Need.CAR to 14L, Need.ACTIVITY to 7L, Need.ESIM to 2L, Need.INSURANCE to 14L)
/** Embassies want the policy with the application, and an appointment takes weeks to get. */
private const val SCHENGEN_COVER_DAYS = 45L
private const val WORTH_FLYING_KM = 150.0
private const val SHORT_HOP_KM = 8.0
/** Nobody books a bed this close to where they live. */
internal const val AT_HOME_KM = 30.0

/**
 * Everything this trip needs from somebody else, in travel order, with the reservation that covers it once there is one.
 * [rules] gives the reviewed entry rules of a country id, and [home] is the airport the group starts from.
 */
fun Trip.needs(atlas: Atlas, home: String = "DAC", rules: (String) -> CountryFile? = { null }): List<ToBook> {
    val whole = stays().filter { it.city != null }
    if (whole.isEmpty()) return emptyList()
    val base = atlas.homeSpot(home)
    val adults = travellers.count { it.kind != "Child" }.coerceAtLeast(1)
    val children = travellers.count { it.kind == "Child" }
    fun ask(to: Spot, from: Spot? = null, start: String? = null, end: String? = null) = BookingQuery(to, from, start, end, adults, children)
    fun by(date: String, days: Long) = Dates.format(Dates.parse(date).minusDays(days))
    fun make(id: String, need: Need, date: String, query: BookingQuery, until: String? = null) = ToBook(id, need, date, until, by(date, leadDays.getValue(need)), query)
    val seen = mutableMapOf<String, Int>()
    fun nth(key: String) = (seen.merge(key, 1, Int::plus)).let { "$key:$it" }
    fun Spot.key() = guide ?: plain(name).replace(' ', '-')
    val main = atlas.country(mainCountry(atlas))
    val cities = whole.map { stay -> stay to atlas.spot(stay.city!!).let { if (it.country == null && main != null && basePlace()?.sameAs(stay.city) == true) it.copy(country = main.iso, countryName = main.name, file = main.id) else it } }
    fun Spot.atHome() = country == HOME_ISO && km(base) < AT_HOME_KM

    fun journey(id: String, from: Spot, to: Spot, date: String, mode: String): ToBook? {
        val km = from.km(to)
        val flies = from.airport != to.airport
        if (mode == "Walk" || mode.isEmpty() && km < SHORT_HOP_KM) return null
        val (need, also) = when (mode) {
            "Flight" -> Need.FLIGHT to emptyList()
            "Train", "Bus", "Ferry" -> Need.TRAIN_BUS to emptyList<Need>()
            "Car" -> Need.CAR to listOf(Need.TRAIN_BUS)
            else -> when {
                from.country != to.country -> if (km < 500) Need.FLIGHT to listOf(Need.TRAIN_BUS) else Need.FLIGHT to emptyList()
                km >= WORTH_FLYING_KM && flies && from.airport != null && to.airport != null -> Need.TRAIN_BUS to listOf(Need.FLIGHT)
                else -> Need.TRAIN_BUS to emptyList()
            }
        }
        return make(id, need, date, ask(to, from, date)).copy(also = also, mode = mode)
    }

    val first = cities.first(); val last = cities.last()
    var out = if (first.second.atHome()) null else journey("out", base, first.second, startDate, first.first.arriveBy)
    val back = if (last.second.atHome()) null else journey("back", last.second, base, endDate, if (cities.size == 1) first.first.arriveBy else "")
    if (out?.need == Need.FLIGHT && back?.need == Need.FLIGHT && out.query.to.airport != null && out.query.to.airport == back.query.from?.airport)
        out = out.copy(query = out.query.copy(end = endDate), until = endDate, roundTrip = true)

    val covers = visaCovers(cities.map { (stay, spot) -> spot to days[stay.first].date }, rules)
    val all = buildList {
        out?.let(::add)
        if (out?.need == Need.FLIGHT) add(make("transfer", Need.TRANSFER, startDate, ask(first.second, null, startDate)))
        cities.forEachIndexed { i, (stay, spot) ->
            val before = cities.getOrNull(i - 1)?.second
            if (before != null && before.key() != spot.key()) journey(nth("leg:${before.key()}-${spot.key()}"), before, spot, days[stay.first].date, stay.arriveBy)?.let(::add)
            val nights = nights(stay)
            if (nights != null && !spot.atHome()) add(make(nth("stay:${spot.key()}"), Need.STAY, nights.first, ask(spot, null, nights.first, nights.second), nights.second))
        }
        back?.let(::add)
        cities.filter { it.second.country != null && it.second.country != HOME_ISO }.distinctBy { it.second.country }.forEach { (stay, spot) ->
            add(make("esim:${spot.country}", Need.ESIM, days[stay.first].date, ask(spot.copy(name = spot.countryName, airport = null, guide = null), null, days[stay.first].date)))
        }
        if (rulesApply && covers.isNotEmpty()) {
            // The words, the country and whether it is a must have to come from the same rules.
            val asks = covers.find { it.sure } ?: covers.first()
            val to = cities.first { it.second.country == asks.country }.second
            add(make("insurance", Need.INSURANCE, startDate, ask(to, null, startDate, endDate), endDate).copy(
                bookBy = covers.minOf { it.by }, required = asks.sure, rule = asks.words))
        }
    }
    return all.matched(bookings)
}

/** The part of [needs] nobody has booked yet. */
fun Trip.toBook(atlas: Atlas, home: String = "DAC", rules: (String) -> CountryFile? = { null }): List<ToBook> = needs(atlas, home, rules).filter { it.booked == null }

private fun Spot.km(other: Spot) = Place("", "", lat, lon).distance(Place("", "", other.lat, other.lon))

private class Cover(val country: String, val by: String, val words: String?, val sure: Boolean)

private fun Trip.visaCovers(spots: List<Pair<Spot, String>>, rules: (String) -> CountryFile?): List<Cover> = spots.filter { it.first.country != HOME_ISO }.distinctBy { it.first.country }.mapNotNull { (spot, date) ->
    val iso = spot.country ?: return@mapNotNull null
    val file = spot.file?.let(rules)
    val paper = file?.documents?.find { it.id == "insurance" }
    val day = Dates.parse(date)
    when {
        paper != null -> Cover(iso, Dates.format(VisaEngine.latestApplyDate(file, day) ?: day.minusDays(leadDays.getValue(Need.INSURANCE))), paper.text, paper.confirmed)
        iso in schengen -> Cover(iso, Dates.format(day.minusDays(SCHENGEN_COVER_DAYS)), null, true)
        else -> null
    }
}

// Matching with reservations

private const val MADE_HERE = "need:"
private fun ToBook.bookingId() = "$MADE_HERE$id@$date"

private fun kindFor(need: Need, mode: String = "") = when (need) {
    Need.FLIGHT -> "Flight"
    Need.STAY -> "Stay"
    Need.TRAIN_BUS -> when (mode) { "Train" -> "Train"; "Ferry" -> "Other"; else -> "Bus" }
    Need.ACTIVITY -> "Activity"
    else -> "Other"
}

private val tellTale = mapOf(
    Need.TRANSFER to Regex("transfer|pick ?up|taxi|uber|ট্রান্সফার|ট্যাক্সি", RegexOption.IGNORE_CASE),
    Need.CAR to Regex("\\bcar\\b|rental|গাড়ি", RegexOption.IGNORE_CASE),
    Need.ESIM to Regex("e-?sim|sim card|সিম", RegexOption.IGNORE_CASE),
    Need.INSURANCE to Regex("insurance|বিমা|বীমা|ইনস্যুরেন্স|ইন্স্যুরেন্স", RegexOption.IGNORE_CASE),
    Need.TRAIN_BUS to Regex("ferry|boat|launch|ফেরি|লঞ্চ", RegexOption.IGNORE_CASE),
)

private fun ToBook.fits(booking: Booking): Boolean {
    val day = Dates.parseOrNull(booking.date) ?: return false
    val due = Dates.parse(date)
    val away = ChronoUnit.DAYS.between(due, day)
    fun byKind(need: Need) = when (need) {
        Need.FLIGHT -> booking.kind == "Flight"
        Need.TRAIN_BUS -> booking.kind == "Train" || booking.kind == "Bus" || booking.kind == "Other" && tellTale.getValue(need).containsMatchIn(booking.name)
        Need.STAY -> booking.kind == "Stay"
        Need.ACTIVITY -> booking.kind == "Activity"
        else -> booking.kind == "Other" && tellTale.getValue(need).containsMatchIn(booking.name)
    }
    if ((also + need).none(::byKind)) return false
    return when (id.substringBefore(':')) {
        // A flight in the small hours leaves the evening before by most people's count, and gets home the next day.
        "out" -> away in -1..0
        "back" -> away in 0..1
        "stay" -> booking.date >= date && booking.date < until!!
        "leg" -> away == 0L
        "transfer" -> away in 0..1
        // Bought for the whole trip, on whatever day the traveller wrote down.
        else -> true
    }
}

private fun List<ToBook>.matched(bookings: List<Booking>): List<ToBook> {
    val exact = associate { it.id to bookings.find { b -> b.id == it.bookingId() } }
    val free = (bookings - exact.values.filterNotNull().toSet()).sortedBy { it.date }.toMutableList()
    return map { item ->
        exact[item.id]?.let { return@map item.copy(booked = it) }
        val found = free.find(item::fits) ?: return@map item
        free.remove(found)
        // A hotel from the third night on leaves the first two open.
        if (item.need == Need.STAY && found.date > item.date) item.copy(until = found.date, query = item.query.copy(end = found.date)) else item.copy(booked = found)
    }
}

/** Notes that something was booked. Doing it again for the same thing replaces what was noted. */
fun Trip.book(item: ToBook, details: BookingDetails): Trip {
    fun made(of: ToBook, date: String?, time: String) = Booking(details.kind ?: kindFor(of.need, of.mode), details.name.trim().ifEmpty { of.query.to.name },
        date?.takeIf { Dates.parseOrNull(it) != null } ?: of.date, details.details.trim(), of.noteId(), time.takeIf(Dates::isTime).orEmpty(), details.address.trim())
    val home = item.copy(id = "back", date = endDate, booked = null).let { back -> back.copy(booked = bookings.find { it.id.startsWith("${MADE_HERE}back@") && back.fits(it) }) }
    val new = listOfNotNull(made(item, details.date, details.time),
        details.back?.takeIf { item.id == "out" && Dates.parseOrNull(it) != null }?.let { made(home, it, "").copy(address = "") })
    return copy(bookings = bookings.filterNot { old -> new.any { it.id == old.id } } + new)
}
