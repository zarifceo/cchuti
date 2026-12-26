package app.chhuti

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.roundToLong

/** Airports with international flights, and where they are. */
internal val homeAirports = mapOf("DAC" to Place("Dhaka", "", 23.8433, 90.3978, HOME_COUNTRY), "CGP" to Place("Chattogram", "", 22.2496, 91.8133, HOME_COUNTRY), "ZYL" to Place("Sylhet", "", 24.9633, 91.8668, HOME_COUNTRY))

/** What a group told us about the trip it wants. */
@Serializable
internal data class Wish(
    val from: String,
    val to: String,
    val adults: Int = 2,
    val children: Int = 0,
    /** How many of them don't travel on a Bangladeshi passport. */
    val otherPassports: Int = 0,
    val budget: Long = 0,
    val themes: List<String> = emptyList(),
    val airport: String = "DAC",
    /** Return fare for one person in taka, by country, as the traveller found it. */
    val fares: Map<String, Long> = emptyMap(),
) {
    val people get() = adults + children
    val days get() = Dates.tripDays(from, to)
}

internal enum class Answer { YES, CHECK, NO, UNKNOWN }
internal enum class Season { GOOD, MIXED, POOR }

/** One country as an answer to a [Wish], through the city in it that suits the wish best. */
internal class Suggestion(
    val country: DestinationFile,
    val guide: Guide,
    /** Other cities there that suit the wish too, best first. */
    val also: List<Guide>,
    val answer: Answer,
    /** Null for a trip inside Bangladesh and for countries whose rules nobody reviewed. */
    val visa: Assessment?,
    val season: Season,
    /** The wished themes that [guide] and [also] offer together. */
    val themes: List<String>,
    /** Taka left for one person and day once visa fees and the entered fare are paid. Null without a budget or while a fee is unknown. */
    val daily: Long?,
    val fare: Long?,
    /** What [daily] buys, measured in Bangladeshi prices. */
    val worth: Long?,
    val prices: Double?,
    val km: Double,
    /** Set when a government advises against travelling to the country as a whole. */
    val advice: TravelAdvice?,
    /** Getting there and back would take a large part of the trip. */
    val far: Boolean,
    val score: Double,
)

internal const val HOME_COUNTRY = "bangladesh"

internal fun Guide.season(from: LocalDate, to: LocalDate): Season {
    val days = Dates.eachDate(from, to)
    val good = days.count { it.monthValue in bestMonths } / days.size.toDouble()
    return if (good >= 0.6) Season.GOOD else if (good > 0) Season.MIXED else Season.POOR
}

/**
 * Puts every country in order for this group. The entry rules decide what is possible at all. Among those, an easier
 * visa, good weather, matching interests and more money left per day move a place up. Distance and an official warning
 * about the whole country move it down. Places that are closed or officially advised against are never suggested.
 */
internal fun suggest(wish: Wish, atlas: Atlas, rules: (String) -> CountryFile?, prices: Map<String, PriceLevel>, today: LocalDate, rates: Map<String, BigDecimal> = emptyMap(), advice: Map<String, TravelAdvice> = emptyMap()): List<Suggestion> {
    val from = Dates.parse(wish.from)
    val to = Dates.parse(wish.to)
    val group = List(wish.people) { Traveller("$it", "", if (it < wish.adults) "Adult" else "Child", if (it < wish.otherPassports) "" else "BD") }
    val start = homeAirports[wish.airport] ?: homeAirports.getValue("DAC")
    // Nobody asks where to go to hear the name of the town they are leaving from.
    fun Guide.possible() = state == null && shutDuring(wish.from, wish.to) == null && place.distance(start) > 25
    return atlas.countries.filter { country -> country.guides.any { it.possible() } }.map { country ->
        val home = country.id == HOME_COUNTRY
        val visa = if (home) null else rules(country.id)?.let { VisaEngine.assess(it, from, to, group, wish.budget, today, rates = rates) }
        fun suits(guide: Guide): Double {
            val wished = if (wish.themes.isEmpty()) 0.0 else wish.themes.sumOf { theme -> when (guide.themes.indexOf(theme)) { -1 -> 0.0; 0, 1 -> 1.0; else -> 0.7 } } / wish.themes.size * 4
            val season = when (guide.season(from, to)) { Season.GOOD -> 3.0; Season.MIXED -> 1.5; Season.POOR -> 0.0 }
            return wished + season - if (wish.days < guide.days - 1) 0.5 else 0.0
        }
        val ranked = country.guides.filter { it.possible() }.sortedByDescending(::suits)
        val best = ranked.first()
        val also = ranked.drop(1).filter { other -> wish.themes.isEmpty() && other.season(from, to) != Season.POOR || other.themes.any { it in wish.themes } }.take(2)
        val km = start.distance(best.place)
        val far = 2 * (km / 800 + 5) / (wish.days * 24) > 0.3
        val fare = wish.fares[country.id]
        val fees = if (visa == null) 0L.takeIf { home } else visa.cost.taka
        val daily = if (wish.budget <= 0 || fees == null || wish.people == 0) null else (wish.budget - fees - (fare ?: 0) * wish.people) / wish.people / wish.days
        val level = if (home) 1.0 else prices[country.iso]?.level
        val worth = if (daily != null && level != null && level > 0) (daily / level).roundToLong() else null
        val warning = advice[country.id]?.takeIf { it.wholeCountry }
        val answer = when (visa?.fit) {
            null, Fit.NOT_CHECKED -> if (home) Answer.YES else Answer.UNKNOWN
            Fit.CAN_GO, Fit.TIGHT, Fit.NEEDS_RATE -> if (daily != null && daily <= 0) Answer.NO else Answer.YES
            Fit.LIMITED -> Answer.CHECK
            else -> Answer.NO
        }
        val ease = when (visa?.country?.visa?.kind) { null -> if (home) 3.0 else 0.0; "visa_free", "on_arrival" -> 3.0; "eta" -> 2.4; "evisa" -> 2.0; else -> 1.0 }
        val money = when { worth == null -> 0.0; worth >= 5000 -> 2.0; worth >= 3000 -> 1.2; worth >= 1800 -> 0.3; worth >= 1000 -> -1.0; else -> -3.0 }
        Suggestion(country, best, also, answer, visa, best.season(from, to), wish.themes.filter { theme -> (listOf(best) + also).any { theme in it.themes } }, daily, fare, worth, level, km, warning, far,
            score = suits(best) + ease + money - (if (visa?.fit == Fit.TIGHT) 1.5 else 0.0) - (if (far) 2.0 else 0.0) - (if (warning != null) 4.0 else 0.0) - km / 4000)
    }.sortedWith(compareBy<Suggestion> { it.answer.ordinal }.thenByDescending { it.score }.thenBy { it.country.name })
}

/** The month that holds most of these days. The earlier one wins a tie. */
internal fun mainMonth(from: LocalDate, to: LocalDate): Int =
    Dates.eachDate(from, to).groupingBy { it.withDayOfMonth(1) }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<LocalDate, Int>> { it.value }.thenBy { it.key }).first().key.monthValue

/** What the UK government tells its own travellers about a country: the one official source of this kind that is open, dated data. */
@kotlinx.serialization.Serializable
internal data class TravelAdvice(val levels: List<String> = emptyList(), val reviewedOn: String, val url: String) {
    val wholeCountry get() = levels.any { it.endsWith("whole_country") }
}
