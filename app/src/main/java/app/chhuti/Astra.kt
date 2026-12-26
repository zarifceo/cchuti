package app.chhuti

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*
import java.io.IOException
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

// Astra, the guide. This file holds what is asked and answered, what of a trip leaves the phone for it, and what an answer
// would change. Nothing here changes a trip by itself: `apply` returns a before and after for the person to accept.

// What is sent. The server refuses more than 150 places, 31 days, 250 stops or 4 MB of files.

@Serializable internal data class AstraDay(val date: String, val city: String = "", val title: String = "")
@Serializable internal data class AstraPeople(val adults: Int, val children: Int = 0)
@Serializable internal data class AstraMoney(val plannedBdt: Long = 0, val paidBdt: Long = 0)
@Serializable internal data class AstraBooking(val kind: String, val name: String, val date: String = "", val time: String = "")
@Serializable internal data class AstraFacts(val season: String = "", val weather: String = "", val note: String = "")
@Serializable internal data class AstraTurn(val who: String, val text: String)

@Serializable
internal data class AstraPlace(val id: String, val name: String, val kind: String = "", val city: String = "", val lat: Double, val lon: Double, val minutes: Int = 60, val tip: String = "")

@Serializable
internal data class AstraStop(val id: String, val name: String, val date: String = "", val time: String = "", val minutes: Int, val kind: String = "", val lat: Double, val lon: Double)

/** [arrive] and [leave] are local times on the first and last day, "HH:MM". */
@Serializable
internal data class AstraTrip(
    val days: List<AstraDay>, val people: AstraPeople, val budgetBdt: Long = 0, val arrive: String = "", val leave: String = "",
    val stops: List<AstraStop> = emptyList(), val bookings: List<AstraBooking> = emptyList(), val money: AstraMoney = AstraMoney(),
)

/** [pace] is "easy", "balanced" or "full". */
@Serializable
internal data class AstraBrief(val pace: String = "balanced", val interests: List<String> = emptyList(), val food: String = "", val must: String = "", val avoid: String = "", val note: String = "")

/** [data] is base64 without line breaks. [type] is image/jpeg, image/png, image/webp or application/pdf. */
@Serializable internal class AstraFile(val type: String, val data: String)

@Serializable internal data class PlanRequest(val trip: AstraTrip, val brief: AstraBrief, val places: List<AstraPlace>, val facts: AstraFacts = AstraFacts())
@Serializable internal data class MatchOption(val id: String, val name: String, val country: String, val visa: String, val season: String, val daily: Long? = null, val km: Int, val themes: List<String> = emptyList(), val answer: String)
@Serializable internal data class MatchRequest(val brief: AstraBrief, val options: List<MatchOption>)
@Serializable internal data class GuideRequest(val instruction: String, val trip: AstraTrip, val places: List<AstraPlace> = emptyList(), val history: List<AstraTurn> = emptyList(), val facts: AstraFacts = AstraFacts(), val screen: String = "")
@Serializable internal data class CheckRequest(val trip: AstraTrip, val facts: AstraFacts = AstraFacts(), val places: List<AstraPlace> = emptyList())
@Serializable internal data class ImportDates(val from: String, val to: String)
@Serializable internal class ImportRequest(val text: String = "", val files: List<AstraFile> = emptyList(), val trip: ImportDates? = null)
@Serializable internal class ReceiptRequest(val files: List<AstraFile>)
@Serializable internal data class PlaceQuestion(val name: String, val city: String = "", val country: String = "", val kind: String = "", val tip: String = "", val note: String = "")
@Serializable internal data class PlaceRequest(val place: PlaceQuestion)
/** [to] is "en" or "bn", whatever language the app itself is in. */
@Serializable internal class ReadRequest(val files: List<AstraFile> = emptyList(), val text: String = "", val to: String)
@Serializable internal data class PhrasesRequest(val country: String, val language: String = "")
@Serializable internal data class RecapStop(val name: String, val date: String = "", val stars: Int = 0, val words: String = "")
@Serializable internal data class RecapTrip(val days: List<AstraDay>, val stops: List<RecapStop>)
@Serializable internal data class RecapRequest(val trip: RecapTrip)
/** [kind] is "post" or "comment". */
@Serializable internal data class ReviewRequest(val kind: String, val id: String)

// What comes back

/** One change Astra proposes. Places are named by [Candidates] ids, stops by the trip's own. */
@Serializable
internal sealed interface AstraOp {
    @Serializable @SerialName("add_stop") data class AddStop(val place: String, val date: String, val time: String = "", val minutes: Int = 60, val why: String = "") : AstraOp
    @Serializable @SerialName("move_stop") data class MoveStop(val stop: String, val date: String, val time: String = "") : AstraOp
    @Serializable @SerialName("set_minutes") data class SetMinutes(val stop: String, val minutes: Int) : AstraOp
    @Serializable @SerialName("remove_stop") data class RemoveStop(val stop: String, val why: String = "") : AstraOp
    /** An empty text leaves what the day has. */
    @Serializable @SerialName("day") data class Day(val date: String, val title: String = "", val note: String = "") : AstraOp
    @Serializable @SerialName("pack") data class Pack(val item: String) : AstraOp
    @Serializable @SerialName("idea") data class Idea(val text: String) : AstraOp
    @Serializable @SerialName("todo_booking") data class TodoBooking(val kind: String, val name: String, val date: String = "") : AstraOp
}

/** Leaves out operations this version doesn't know or can't read. One odd change must not cost the whole answer. */
internal object AstraOps : JsonTransformingSerializer<List<AstraOp>>(ListSerializer(AstraOp.serializer())) {
    override fun transformDeserialize(element: JsonElement) = JsonArray((element as? JsonArray).orEmpty().filter { runCatching { astraJson.decodeFromJsonElement(AstraOp.serializer(), it) }.isSuccess })
}

@Serializable internal data class PlannedStop(val id: String, val time: String, val minutes: Int, val why: String = "")
@Serializable internal data class PlannedDay(val date: String, val title: String = "", val note: String = "", val stops: List<PlannedStop> = emptyList())
@Serializable internal data class AstraPlan(val title: String = "", val intro: String = "", val days: List<PlannedDay> = emptyList(), val tips: List<String> = emptyList(), val packing: List<String> = emptyList())
@Serializable internal data class AstraPick(val id: String, val headline: String = "", val why: String = "", val watch: String = "")
@Serializable internal data class AstraMatch(val intro: String = "", val picks: List<AstraPick> = emptyList())
@Serializable internal data class AstraReply(val reply: String, @Serializable(AstraOps::class) val ops: List<AstraOp> = emptyList(), val follow: List<String> = emptyList())
/** [level] is "stop", "warn" or "tip". Each card's [ops] work without the other cards. */
@Serializable internal data class CheckCard(val level: String = "tip", val title: String = "", val text: String = "", val date: String = "", @Serializable(AstraOps::class) val ops: List<AstraOp> = emptyList())
@Serializable internal data class AstraCheck(val score: Int, val good: List<String> = emptyList(), val cards: List<CheckCard> = emptyList())
/** [kind] is Flight, Stay, Train, Bus, Ferry, Transfer, Activity, Insurance or Other. Dates are as printed and can lie outside the trip. */
@Serializable internal data class FoundBooking(val kind: String = "Other", val name: String, val date: String = "", val time: String = "", val address: String = "", val details: String = "", val code: String = "")
@Serializable internal data class FoundPlace(val name: String, val city: String = "", val country: String = "", val note: String = "", val day: Int? = null)
@Serializable internal data class FoundCost(val label: String = "", val amount: Double, val currency: String, val date: String = "", val category: String = "Other")
@Serializable internal data class AstraImport(val bookings: List<FoundBooking> = emptyList(), val places: List<FoundPlace> = emptyList(), val costs: List<FoundCost> = emptyList(), val unclear: List<String> = emptyList())
@Serializable internal data class ReceiptItem(val name: String, val amount: Double)
/** [total] is null and [currency] empty when they couldn't be read. */
@Serializable internal data class AstraReceipt(val merchant: String = "", val date: String = "", val currency: String = "", val total: Double? = null, val category: String = "Other", val items: List<ReceiptItem> = emptyList(), val unclear: String = "")
@Serializable internal data class PlacePhrase(val text: String, val say: String = "", val meaning: String = "")
@Serializable internal data class AstraAbout(val about: String, val tips: List<String> = emptyList(), val eat: List<String> = emptyList(), val halal: String = "", val best: String = "", val avoid: String = "", val phrase: PlacePhrase? = null)
@Serializable internal data class ReadLine(val text: String, val translation: String, val note: String = "")
/** [level] is "likely_ok", "ask", "avoid" or "unknown". Never a certificate. */
@Serializable internal data class HalalHint(val level: String = "unknown", val why: String = "")
@Serializable internal data class AstraReading(val language: String = "", val summary: String = "", val lines: List<ReadLine> = emptyList(), val halal: HalalHint? = null)
@Serializable internal data class AstraPhrase(@SerialName("for") val use: String, val text: String, val say: String = "")
@Serializable internal data class AstraPhrases(val language: String = "", val phrases: List<AstraPhrase> = emptyList())
@Serializable internal data class AstraRecap(val title: String = "", val story: String, val highlights: List<String> = emptyList())
/** [status] is "live" or "blocked", or what the post already was. */
@Serializable internal data class AstraReview(val status: String, val reason: String = "")

/** What this person can still ask for today. The day ends at midnight UTC, six in the morning in Dhaka. */
@Serializable internal data class AstraLeft(val actions: Int, val plans: Int, val scans: Int)
internal class Said<T>(val result: T, val left: AstraLeft?)

internal enum class AstraError(val code: String) {
    SIGNED_OUT("signed_out"), BAD_REQUEST("bad_request"), TOO_LARGE("too_large"), DAILY_LIMIT("daily_limit"), SLOW_DOWN("slow_down"),
    BUDGET_REACHED("budget_reached"), REFUSED("refused"), UNAVAILABLE("ai_unavailable"), NOT_CONFIGURED("not_configured"),
    SWITCHED_OFF("switched_off"), OFFLINE("");

    companion object {
        /** The gateway in front of the function answers with codes of its own, so the status decides about those. */
        fun of(e: ServiceError): AstraError = entries.find { it.code.isNotEmpty() && it.code == e.code } ?: when (e.status) {
            401, 403 -> SIGNED_OUT
            404 -> NOT_CONFIGURED
            400 -> BAD_REQUEST
            413 -> TOO_LARGE
            429 -> SLOW_DOWN
            else -> UNAVAILABLE
        }
    }
}

/** [limit] says which daily limit was reached: "actions", "plans" or "scans". */
internal class AstraProblem(val error: AstraError, val limit: String = "") : Exception(error.name)

internal val astraJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

/** Every call returns a checked answer or throws an [AstraProblem]. */
internal class Astra(private val today: () -> LocalDate = LocalDate::now, private val call: suspend (JsonObject) -> JsonObject) {
    constructor(cloud: Cloud) : this(call = { body -> cloud.signed { astra(it, body) } })

    suspend fun plan(bengali: Boolean, input: PlanRequest) = ask("plan", bengali, PlanRequest.serializer(), input, AstraPlan.serializer())
    suspend fun match(bengali: Boolean, input: MatchRequest) = ask("match", bengali, MatchRequest.serializer(), input, AstraMatch.serializer())
    suspend fun guide(bengali: Boolean, input: GuideRequest) = ask("guide", bengali, GuideRequest.serializer(), input, AstraReply.serializer())
    suspend fun check(bengali: Boolean, input: CheckRequest) = ask("check", bengali, CheckRequest.serializer(), input, AstraCheck.serializer())
    suspend fun import(bengali: Boolean, input: ImportRequest) = ask("import", bengali, ImportRequest.serializer(), input, AstraImport.serializer())
    suspend fun receipt(bengali: Boolean, input: ReceiptRequest) = ask("receipt", bengali, ReceiptRequest.serializer(), input, AstraReceipt.serializer())
    suspend fun place(bengali: Boolean, input: PlaceRequest) = ask("place", bengali, PlaceRequest.serializer(), input, AstraAbout.serializer())
    suspend fun read(bengali: Boolean, input: ReadRequest) = ask("read", bengali, ReadRequest.serializer(), input, AstraReading.serializer())
    suspend fun phrases(bengali: Boolean, input: PhrasesRequest) = ask("phrases", bengali, PhrasesRequest.serializer(), input, AstraPhrases.serializer())
    suspend fun recap(bengali: Boolean, input: RecapRequest) = ask("recap", bengali, RecapRequest.serializer(), input, AstraRecap.serializer())
    suspend fun review(bengali: Boolean, input: ReviewRequest) = ask("review", bengali, ReviewRequest.serializer(), input, AstraReview.serializer())

    private suspend fun <I, R> ask(action: String, bengali: Boolean, sends: KSerializer<I>, input: I, returns: KSerializer<R>): Said<R> = try {
        val answer = call(JsonObject(astraJson.encodeToJsonElement(sends, input).jsonObject +
            mapOf("action" to JsonPrimitive(action), "locale" to JsonPrimitive(if (bengali) "bn" else "en"), "today" to JsonPrimitive(Dates.format(today())))))
        Said(astraJson.decodeFromJsonElement(returns, answer["result"] ?: throw IOException("Unexpected answer")),
            (answer["left"] as? JsonObject)?.let { runCatching { astraJson.decodeFromJsonElement(AstraLeft.serializer(), it) }.getOrNull() })
    } catch (_: SignedOut) { throw AstraProblem(AstraError.SIGNED_OUT) }
        catch (e: ServiceError) { throw AstraProblem(AstraError.of(e), e.detail) }
        // A hotel's login page answers too, but not with this.
        catch (_: IOException) { throw AstraProblem(AstraError.OFFLINE) }
        catch (_: IllegalArgumentException) { throw AstraProblem(AstraError.UNAVAILABLE) }
}

// What of a trip leaves the phone

private const val MOST_PLACES = 150
private const val MOST_DAYS = 31

/** The places Astra may choose from, in one language. [sent] goes out, [get] finds the real place again when an answer names it. */
internal class Candidates(val bengali: Boolean, found: List<Pair<AstraPlace, Place>>) {
    private val first = found.distinctBy { it.first.id }.take(MOST_PLACES)
    private val byId = first.associate { it.first.id to it.second }
    val sent: List<AstraPlace> = first.map { it.first }
    operator fun get(id: String): Place? = byId[id]
}

private fun Atlas.cityName(place: Place?, bengali: Boolean): String = place?.let { guideFor(it)?.let { guide -> if (bengali) guide.nameBn else guide.name } ?: it.name }.orEmpty()

/**
 * The guide places of every city on the trip and close to it, then [extra] ones, such as saved places or a search
 * nearby. Extra places belong to the nearest city of the trip, so that they land on a day spent there.
 */
internal fun Trip.candidates(atlas: Atlas, bengali: Boolean, extra: List<Place> = emptyList()): Candidates {
    val cities = stays().mapNotNull { it.city }.distinctBy { atlas.cityName(it, bengali) }
    fun cityNear(place: Place) = cities.minByOrNull { it.distance(place) }?.takeIf { it.distance(place) < 90 }
    fun sent(place: Place, id: String, city: String): AstraPlace {
        val point = atlas.pointFor(place)
        return AstraPlace(id, if (point == null) place.name else if (bengali) point.nameBn else point.name, point?.kind.orEmpty(), city, place.lat, place.lon, point?.minutes ?: 60,
            point?.let { if (bengali) it.tipBn else it.tip }.orEmpty().take(200))
    }
    val guides = atlas.guides.filter { it.state == null && it.shutDuring(startDate, endDate) == null }
    val known = cities.flatMap { city ->
        val own = atlas.guideFor(city)
        (listOfNotNull(own) + guides.filter { it != own && it.place.distance(city) < 60 }.sortedBy { it.place.distance(city) }).flatMap { guide -> guide.stops.map { city to it } }
    }.map { (city, place) -> sent(place, place.guide!!, atlas.cityName(city, bengali)) to place }
    val others = extra.filter { place -> known.none { it.second.sameAs(place) } }.map { place ->
        sent(place, place.guide ?: "map/%.5f,%.5f/%s".format(Locale.ROOT, place.lat, place.lon, plain(place.name).take(60)), cityNear(place)?.let { atlas.cityName(it, bengali) } ?: place.area.take(80)) to place
    }
    return Candidates(bengali, known + others)
}

private val privateText = Regex(listOf(
    // After a word that announces a code: anything with a digit, or capitals alone. Many airline codes have no digit.
    "(?i:\\b(pnr|ref|reference|booking|confirmation|code)\\b[ .:#-]*)((?!\\p{Nd}{4}-\\p{Nd}{2}-\\p{Nd}{2})(?i:(?=[A-Z0-9-]{4})[A-Z0-9-]*[0-9][A-Z0-9-]*)|[A-Z]{5,8}\\b)", "(?i:\\bpnr\\b[ .:#-]*[A-Z]{5,8}\\b)",
    // Alone: capitals and digits together, but not a flight number.
    "\\b(?=[A-Z0-9]*[A-Z])(?=[A-Z0-9]*[0-9])(?![A-Z0-9]{2}[0-9]{1,4}\\b)[A-Z0-9]{6,}\\b",
    "[^\\s@]+@[^\\s@]+\\.[^\\s@]+",
    // Phone and card numbers, but not a date.
    "(?<!\\p{Nd})(?!\\p{Nd}{4}-\\p{Nd}{2}-\\p{Nd}{2})\\+?\\p{Nd}(?:[ ()-]*\\p{Nd}){8,}",
).joinToString("|"))

/** What the app itself calls people who gave no name. */
private val nameless = Regex("(?i)(me|traveller|আমি|ভ্রমণকারী)( \\p{Nd}+)?")
/** Bengali endings are written onto a name: মিতুর, করিমকে, Karimer. After short names in Latin letters they would make other words. */
private const val BENGALI_ENDING = "(?:েরা|েদের|ের|দের|রা|র|কে|তে|য়|য়|ে|ও|ই)*"
private const val LATIN_ENDING = "(?:er|r|ke|der)?"

private fun String.withoutCodes() = replace(privateText, "").replace(Regex(" {2,}"), " ").trim(' ', ',', '·', '-')

/**
 * Text a traveller typed, without the names of the people on the trip and without anything that looks like a booking code, a
 * phone number or an address for mail. Where the sentence matters, [someone] stands for a name.
 */
private fun Trip.discreet(text: String, someone: String = ""): String =
    travellers.flatMap { listOf(it.name.trim()) + it.name.split(' ').filter { word -> word.length > 2 } }.filter { it.length > 1 && !nameless.matches(it) }.distinct().sortedByDescending { it.length }
        // Codes and addresses first, or half of karim@example.com would stay.
        .fold(text.replace(privateText, "")) { rest, name ->
            val ending = if (name.any { it in '\u0980'..'\u09ff' }) BENGALI_ENDING else if (name.length > 3) LATIN_ENDING else ""
            rest.replace(Regex("(?i)(?<![\\p{L}\\p{M}\\p{N}])${Regex.escape(name)}$ending(?![\\p{L}\\p{N}])"), someone)
        }.withoutCodes()
private const val SOMEONE = "one of us"

private val Trip.groupSize get() = AstraPeople(travellers.count { it.kind != "Child" }, travellers.count { it.kind == "Child" })

/** Days, stops, kinds of bookings and money totals. No names, notes, addresses, codes, comments or journal, and not the trip's own name. */
internal fun Trip.forAstra(atlas: Atlas, bengali: Boolean): AstraTrip {
    val shown = days.take(MOST_DAYS)
    val dates = shown.map { it.date }.toSet()
    return AstraTrip(
        days = shown.map { AstraDay(it.date, atlas.cityName(it.city ?: basePlace(), bengali), discreet(it.title)) },
        people = groupSize,
        budgetBdt = budgetBdt,
        stops = stops.filter { it.date.isEmpty() || it.date in dates }.take(250).map { stop ->
            val point = atlas.pointFor(stop.place)
            AstraStop(stop.id, if (point != null) (if (bengali) point.nameBn else point.name) else discreet(stop.place.name).ifEmpty { "?" }, stop.date, stop.time, stop.minutes, point?.kind.orEmpty(), stop.place.lat, stop.place.lon)
        },
        bookings = bookings.take(60).map { AstraBooking(it.kind, discreet(it.name), it.date, it.time) },
        money = AstraMoney(costs.sumOf { it.amountBdt }, costs.filter { it.payerId != null }.sumOf { it.amountBdt }),
    )
}

/** What the app already knows about season, weather and food there, so that Astra doesn't have to remember it. */
internal fun Trip.astraFacts(atlas: Atlas, climate: Map<String, MonthlyWeather>, forecast: Forecast? = null): AstraFacts {
    val from = Dates.parse(startDate)
    val to = Dates.parse(endDate)
    val month = mainMonth(from, to)
    val name = java.time.Month.of(month).getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)
    val guides = stays().mapNotNull { atlas.guideFor(it.city) }.distinct()
    return AstraFacts(
        season = guides.joinToString(" ") { guide ->
            val usual = climate[guide.id]?.let { " Usually ${it.low[month - 1]} to ${it.high[month - 1]} °C with ${it.rain[month - 1]} days of rain in the month." }.orEmpty()
            "${guide.name} in $name: ${when (guide.season(from, to)) { Season.GOOD -> "good season"; Season.MIXED -> "between seasons"; Season.POOR -> "not the best season" }}.$usual"
        }.take(400),
        weather = forecast?.days.orEmpty().filter { it.date in startDate..endDate }.joinToString("; ") { "${it.date} ${it.low} to ${it.high} °C" + (it.rain?.let { rain -> ", rain $rain%" } ?: "") }.take(1200),
        note = guides.joinToString(" ") { guide -> listOfNotNull("${guide.name}: ${guide.food}", guide.halal, guide.note).joinToString(" ") }.take(800),
    )
}

internal fun Trip.planRequest(atlas: Atlas, places: Candidates, brief: AstraBrief, facts: AstraFacts = AstraFacts(), arrive: String = "", leave: String = "") =
    PlanRequest(forAstra(atlas, places.bengali).copy(stops = emptyList(), bookings = emptyList(), money = AstraMoney(), arrive = arrive, leave = leave), brief.copy(must = discreet(brief.must, SOMEONE), avoid = discreet(brief.avoid, SOMEONE), note = discreet(brief.note, SOMEONE)), places.sent, facts)

internal fun Trip.guideRequest(atlas: Atlas, places: Candidates, instruction: String, history: List<AstraTurn> = emptyList(), facts: AstraFacts = AstraFacts(), screen: String = "") =
    GuideRequest(discreet(instruction, SOMEONE).take(1000).ifEmpty { "?" }, forAstra(atlas, places.bengali), places.sent.filter { sent -> stops.none { it.place.sameAs(places[sent.id]!!) } }, history.takeLast(8).map { it.copy(text = discreet(it.text, SOMEONE).take(600)) }, facts, screen)

internal fun Trip.checkRequest(atlas: Atlas, places: Candidates, facts: AstraFacts = AstraFacts()) =
    CheckRequest(forAstra(atlas, places.bengali), facts, places.sent.filter { sent -> stops.none { it.place.sameAs(places[sent.id]!!) } })

/** The planner has done the reckoning. Astra only gets its results, and the entry rule in the words of the reviewed file. */
internal fun Wish.matchRequest(found: List<Suggestion>, bengali: Boolean, brief: AstraBrief = AstraBrief()) = MatchRequest(
    brief.copy(interests = (brief.interests + themes).distinct(), note = listOf("$adults adults, $children children, $days days, $from to $to.", if (budget > 0) "Budget $budget taka for everybody." else "", brief.note.withoutCodes()).filter { it.isNotBlank() }.joinToString(" ")),
    found.take(12).map { option ->
        val rule = option.visa?.country?.visa
        MatchOption(option.country.id, if (bengali) option.guide.nameBn else option.guide.name, if (bengali) option.country.nameBn else option.country.name,
            if (option.country.id == HOME_COUNTRY) (if (bengali) "দেশের ভেতরে, ভিসা লাগে না।" else "Inside Bangladesh, no visa needed.") else rule?.let { "${it.headline}. ${it.summary}".take(500) }.orEmpty(),
            option.season.name.lowercase(Locale.ROOT), option.daily, option.km.toInt(), option.themes, option.answer.name.lowercase(Locale.ROOT))
    },
)

/** Sends the private journal without anybody's name, so only call it when the person asks for their story. */
internal fun Trip.recapRequest(atlas: Atlas, bengali: Boolean) = RecapRequest(RecapTrip(days.take(60).map { AstraDay(it.date, atlas.cityName(it.city ?: basePlace(), bengali), discreet(it.title)) },
    stops.filter { it.date.isNotEmpty() || it.stars > 0 || it.reflection.isNotBlank() }.take(250).map { RecapStop(if (atlas.pointFor(it.place) != null) it.place.name else discreet(it.place.name).ifEmpty { "?" }, it.date, it.stars, discreet(it.reflection, SOMEONE).take(600)) }))

// What an answer would change

internal data class StopChange(val before: Stop, val after: Stop)

/**
 * One day before and after. [date] is empty for stops without a day. [moved] stops are listed on the day they come to and
 * have a new day or time, [changed] ones only another length or note. [title] and [note] are null when they stay.
 */
internal data class DayChange(
    val date: String, val added: List<Stop> = emptyList(), val moved: List<StopChange> = emptyList(), val removed: List<Stop> = emptyList(),
    val changed: List<StopChange> = emptyList(), val title: String? = null, val note: String? = null,
)

/**
 * A proposal. Accept it with `book.editTrip(id) { it.saving(change.before, change.after) }` and take it back later with
 * `it.undo(change.before, change.after)`. Both keep what somebody else edited in between.
 */
internal data class TripChange(val before: Trip, val after: Trip, val toBook: List<AstraOp.TodoBooking> = emptyList()) {
    val days: List<DayChange> = changes(before, after)
    val packing: List<String> = after.checklist.filter { new -> before.checklist.none { it.id == new.id } }.map { it.name }
    val ideas: List<String> = after.ideas - before.ideas.toSet()
    val isEmpty get() = days.isEmpty() && packing.isEmpty() && ideas.isEmpty() && toBook.isEmpty()
}

private fun changes(before: Trip, after: Trip): List<DayChange> {
    val old = before.stops.associateBy { it.id }
    val new = after.stops.associateBy { it.id }
    val both = after.stops.mapNotNull { stop -> old[stop.id]?.let { StopChange(it, stop) } }
    return (after.days.map { it.date } + "").map { date ->
        val was = before.days.find { it.date == date }
        val day = after.days.find { it.date == date }
        val here = both.filter { it.after.date == date }
        DayChange(date, added = after.stops.filter { it.date == date && it.id !in old }, removed = before.stops.filter { it.date == date && it.id !in new },
            moved = here.filter { it.before.date != date || it.before.time != it.after.time },
            changed = here.filter { it.before.date == date && it.before.time == it.after.time && (it.before.minutes != it.after.minutes || it.before.notes != it.after.notes) },
            title = day?.title?.takeIf { it != was?.title.orEmpty() }, note = day?.notes?.takeIf { it != was?.notes.orEmpty() })
    }.filter { it != DayChange(it.date) }
}

private fun Trip.packed(items: List<String>) = copy(checklist = checklist + items.filter { item -> checklist.none { plain(it.name) == plain(item) } }.distinctBy(::plain).map { PackingItem(it, id = UUID.randomUUID().toString()) })
private val Stop.personal get() = notes.isNotBlank() || stars > 0 || reflection.isNotBlank() || votes.isNotEmpty()

/**
 * Lays Astra's plan over the trip. Stops at the same place keep their identity, votes and notes and only move. Other stops
 * on the planned days give way: the ones somebody wrote about or voted on stay in the trip without a day, the rest go.
 * Days that already have a title or note keep it, unless [newWords] asks for those of the new plan.
 */
internal fun Trip.apply(plan: AstraPlan, places: Candidates, newWords: Boolean = false): TripChange {
    val dates = days.map { it.date }.toSet()
    val planned = plan.days.filter { it.date in dates }.distinctBy { it.date }
    val here = planned.map { it.date }.toSet()
    val used = mutableSetOf<String>()
    val laid = planned.flatMap { day ->
        day.stops.mapNotNull { new ->
            val place = places[new.id] ?: return@mapNotNull null
            val old = stops.find { it.id !in used && it.place.sameAs(place) }
            val time = new.time.takeIf(Dates::isTime).orEmpty()
            val minutes = new.minutes.coerceIn(15, 600)
            (old?.copy(date = day.date, time = time, minutes = minutes, by = "", why = new.why) ?: Stop(place, day.date, time, minutes, why = new.why)).also { used += it.id }
        }
    }.distinctBy { it.place.guide ?: it.id }
    val kept = stops.filter { it.id !in used }.mapNotNull { stop ->
        when { stop.date !in here -> stop; stop.personal -> stop.copy(date = "", time = ""); else -> null }
    }
    val words = planned.associateBy { it.date }
    fun choose(old: String, new: String) = if (old.isBlank() || newWords && new.isNotBlank()) new else old
    val next = copy(stops = (kept + laid).ordered(), days = days.map { day -> words[day.date]?.let { day.copy(title = choose(day.title, it.title), notes = choose(day.notes, it.note)) } ?: day })
    return TripChange(this, next.packed(plan.packing).repaired())
}

/** What these operations would do. Anything that no longer fits the trip as it is now is passed over. */
internal fun Trip.apply(ops: List<AstraOp>, places: Candidates): TripChange {
    val dates = days.map { it.date }.toSet()
    fun String.clock() = takeIf(Dates::isTime).orEmpty()
    fun Trip.change(id: String, with: (Stop) -> Stop) = copy(stops = stops.map { if (it.id == id) with(it) else it })
    val next = ops.fold(this) { trip, op ->
        when (op) {
            is AstraOp.AddStop -> places[op.place]?.takeIf { place -> op.date in dates && trip.stops.none { it.place.sameAs(place) } }
                ?.let { trip.copy(stops = trip.stops + Stop(it, op.date, op.time.clock(), op.minutes.coerceIn(15, 600), why = op.why)) } ?: trip
            // The way there was chosen from another place.
            is AstraOp.MoveStop -> if (op.date in dates) trip.change(op.stop) { it.copy(date = op.date, time = op.time.clock(), by = "") } else trip
            is AstraOp.SetMinutes -> trip.change(op.stop) { it.copy(minutes = op.minutes.coerceIn(15, 600)) }
            is AstraOp.RemoveStop -> trip.copy(stops = trip.stops.filterNot { it.id == op.stop })
            is AstraOp.Day -> trip.copy(days = trip.days.map { if (it.date == op.date) it.copy(title = op.title.ifBlank { it.title }, notes = op.note.ifBlank { it.notes }) else it })
            is AstraOp.Pack -> trip.packed(listOf(op.item))
            is AstraOp.Idea -> trip.copy(ideas = (trip.ideas + op.text).distinct())
            is AstraOp.TodoBooking -> trip
        }
    }
    // Sorted once at the end, because a swap is out of order halfway through.
    return TripChange(this, next.copy(stops = next.stops.ordered()).repaired(), ops.filterIsInstance<AstraOp.TodoBooking>())
}
