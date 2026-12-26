package app.chhuti

/** Things worth packing, by what the trip is like. The screens put them into words. */
enum class Pack {
    PASSPORT, VISA_COPY, INSURANCE, MEDICINE, CHARGERS, TICKETS, CARDS,
    ADAPTER, SIM, UMBRELLA, WARM, HEAVY, SUN, SWIM, SHOES, MODEST, SNACKS,
}

/** The round two-pin plugs most chargers in Bangladesh have fit these sockets. */
private val homePlugs = setOf("C", "D", "E", "F")

/**
 * What this trip calls for: papers and medicine always, then whatever its sockets, its usual weather that month and its
 * places suggest. [climate] is the usual weather by guide id.
 */
internal fun Trip.packingIdeas(atlas: Atlas, climate: Map<String, MonthlyWeather>, needsVisa: Boolean): List<Pack> {
    val month = Dates.parse(startDate).monthValue - 1
    val guides = stays().mapNotNull { atlas.guideFor(it.city) }.distinct()
    val countries = visits(atlas).map { it.country }.distinct()
    val weather = guides.mapNotNull { climate[it.id] }
    val themes = guides.flatMap { it.themes }.toSet()
    val kinds = (stops.mapNotNull { atlas.pointFor(it.place)?.kind } + guides.flatMap { g -> g.places.map { it.kind } }).toSet()
    val sockets = countries.mapNotNull { atlas.country(it)?.facts?.plugs }.map { it.split(Regex("[^A-Z]+")).filter(String::isNotEmpty).toSet() }
    val abroad = countries.isNotEmpty()
    return buildList {
        if (abroad) add(Pack.PASSPORT)
        if (needsVisa) add(Pack.VISA_COPY)
        if (abroad) add(Pack.INSURANCE)
        add(Pack.MEDICINE)
        add(Pack.CHARGERS)
        if (sockets.any { it.isNotEmpty() && it.none(homePlugs::contains) }) add(Pack.ADAPTER)
        add(Pack.TICKETS)
        if (abroad) { add(Pack.CARDS); add(Pack.SIM) }
        val coldest = weather.minOfOrNull { it.low[month] }
        val hottest = weather.maxOfOrNull { it.high[month] }
        if (coldest != null && coldest <= 3) add(Pack.HEAVY) else if (coldest != null && coldest <= 14) add(Pack.WARM)
        if (weather.any { it.rain[month] >= 10 }) add(Pack.UMBRELLA)
        if (hottest != null && hottest >= 31 || "beach" in themes) add(Pack.SUN)
        if ("beach" in themes) add(Pack.SWIM)
        if (themes.any { it in setOf("mountains", "adventure", "nature") }) add(Pack.SHOES)
        if (kinds.any { it in setOf("mosque", "temple", "church") }) add(Pack.MODEST)
        if (travellers.any { it.kind == "Child" }) add(Pack.SNACKS)
    }
}
