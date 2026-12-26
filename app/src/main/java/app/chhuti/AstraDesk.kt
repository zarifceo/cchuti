package app.chhuti

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.coroutines.CoroutineContext

// What Astra is doing for one person, whichever screen they are on. A plan takes half a minute, so it must not end because
// somebody looked at something else meanwhile.

internal sealed interface Work<out T> {
    data object Idle : Work<Nothing>
    data object Busy : Work<Nothing>
    class Done<T>(val value: T) : Work<T>
    class Failed(val problem: AstraProblem) : Work<Nothing>
}
internal val <T> Work<T>.value: T? get() = (this as? Work.Done)?.value
internal val Work<*>.problem: AstraProblem? get() = (this as? Work.Failed)?.problem

/** One thing Astra does at a time. Starting it again gives up the attempt before. */
internal class Task<T>(private val scope: CoroutineScope) {
    private val now = MutableStateFlow<Work<T>>(Work.Idle)
    val state: StateFlow<Work<T>> = now
    private var job: Job? = null

    @Synchronized fun start(action: suspend () -> T) {
        job?.cancel()
        now.value = Work.Busy
        job = scope.launch {
            val end = try { Work.Done(action()) }
                catch (e: CancellationException) { throw e }
                catch (e: AstraProblem) { Work.Failed(e) }
                catch (_: IOException) { Work.Failed(AstraProblem(AstraError.OFFLINE)) }
                catch (_: Exception) { Work.Failed(AstraProblem(AstraError.UNAVAILABLE)) }
            synchronized(this@Task) { if (isActive) now.value = end }
        }
    }
    @Synchronized fun clear() { job?.cancel(); now.value = Work.Idle }
}

/**
 * A trip in the making: the answers so far, and the plan once there is one. [asks] are the questions this person gets, and
 * [step] the one they are at. [trip] is not in the planner before they say so.
 */
@Serializable
internal data class Draft(
    val asks: List<String> = emptyList(), val step: String = "",
    val adults: Int = 2, val children: Int = 0, val elders: Boolean = false, val others: Int = 0,
    val from: String = "", val to: String = "", val length: Int = 5, val airport: String = "DAC",
    val themes: List<String> = emptyList(), val budget: Long = 0, val food: String = "halal", val pace: String = "balanced", val avoid: List<String> = emptyList(), val words: String = "",
    val place: Place? = null, val route: String? = null, val match: AstraMatch? = null,
    val trip: Trip? = null, val intro: String = "", val tips: List<String> = emptyList(), val byAstra: Boolean = false,
    /** Stops that must stay, whatever else changes. */
    val locked: Set<String> = emptySet(),
    /** Which answers [match] and [trip] belong to. A plan stays until there is a better one, even when an answer changes. */
    val matched: Int = 0, val planned: Int = 0,
) {
    val wishKey get() = listOf(wish, brief()).hashCode()
    val planKey get() = listOf(wish.copy(airport = ""), brief(), place?.name, route).hashCode()
    val people get() = adults + children
    val days get() = if (from.isEmpty()) length else Dates.tripDays(from, to)
    val wish get() = Wish(from, to, adults, children, others.coerceAtMost(people), budget, themes, airport)

    /** English, because it is an instruction. The answer comes in the language of the app. */
    fun brief() = AstraBrief(pace, themes, foods[food].orEmpty(), avoid = avoid.mapNotNull { avoids[it] }.joinToString(", "),
        note = listOfNotNull("An older parent comes along: short walks, few stairs.".takeIf { elders }, words.trim().ifEmpty { null }).joinToString(" ").take(600))

    companion object {
        val foods = mapOf("halal" to "Halal only", "fish" to "Halal, or fish and vegetables", "vegetarian" to "Vegetarian", "any" to "Anything")
        val avoids = mapOf("walks" to "long walks", "mornings" to "early mornings", "crowds" to "crowds", "drives" to "long drives", "heat" to "midday heat")
    }
}

/** One request about a trip and what came of it. [before] and [after] are set once it was accepted. */
internal class Proposal(val id: String, val asked: String, val reply: String, val ops: List<AstraOp>, val places: Candidates, val follow: List<String>, val refused: Boolean = false, val before: Trip? = null, val after: Trip? = null) {
    val open get() = ops.isNotEmpty() && !refused && after == null
    fun sparing(locked: Set<String>) = Proposal(id, asked, reply, ops.sparing(locked), places, follow, refused, before, after)
    fun settled(refused: Boolean = false, before: Trip? = null, after: Trip? = null) = Proposal(id, asked, reply, ops, places, follow, refused, before, after)
}

/** A look over the whole trip. [stamp] is the plan it was about. [fixed] are the cards already carried out. */
internal class Checked(val result: AstraCheck, val places: Candidates, val stamp: Int, val fixed: Set<Int> = emptySet())

/** What was said about one trip. It lasts as long as the app runs. */
internal class Talk(scope: CoroutineScope) {
    val turns = MutableStateFlow<List<Proposal>>(emptyList())
    /** The request on its way, or the one that failed. */
    val asked = MutableStateFlow("")
    val asking = Task<Unit>(scope)
    val checked = MutableStateFlow<Checked?>(null)
    val checking = Task<Unit>(scope)
    fun settle(turn: Proposal) = turns.update { all -> all.map { if (it.id == turn.id) turn else it } }
}

/** What was recognized, with the place on the map for each name that could be found. */
internal class Brought(val found: AstraImport, val places: List<Pair<FoundPlace, Place?>>)

@Serializable
private data class Remembered(val left: AstraLeft? = null, val day: String = "", val draft: Draft? = null,
    val phrases: Map<String, AstraPhrases> = emptyMap(), val places: Map<String, AstraAbout> = emptyMap(), val stories: Map<String, AstraRecap> = emptyMap())

@OptIn(FlowPreview::class)
internal class AstraDesk(private val api: Astra?, private val settings: Settings, private val file: File, context: CoroutineContext = Dispatchers.Default) {
    private val scope = CoroutineScope(SupervisorJob() + context)
    private val memory = MutableStateFlow(Remembered())
    private val agreement = MutableStateFlow(settings.astraAgreed == file.name)
    private val opening = scope.launch(Dispatchers.IO) {
        val old = runCatching { astraJson.decodeFromString(Remembered.serializer(), file.readText()) }.getOrNull() ?: return@launch
        // Something may have been learned while the file was read.
        memory.update { now -> now.copy(left = now.left ?: old.left, day = now.day.ifEmpty { old.day }, draft = now.draft ?: old.draft, phrases = old.phrases + now.phrases, places = old.places + now.places, stories = old.stories + now.stories) }
    }

    init {
        scope.launch(Dispatchers.IO) { opening.join(); memory.dropWhile { it == Remembered() }.debounce(300).collect(::write) }
    }

    @Synchronized private fun write(state: Remembered) {
        runCatching {
            val next = File(file.path + ".new")
            next.writeText(astraJson.encodeToString(Remembered.serializer(), state))
            next.renameTo(file)
        }
    }

    /** False on a phone without an account, where nobody can be asked. */
    val possible get() = api != null
    val agreed: StateFlow<Boolean> = agreement
    fun agree() { settings.astraAgreed = file.name; agreement.value = true }

    private fun today() = Dates.format(LocalDate.now(ZoneOffset.UTC))
    /** Null until something was asked today. */
    val left: Flow<AstraLeft?> = memory.map { state -> state.left?.takeIf { state.day == today() } }.distinctUntilChanged()

    private suspend fun <T> ask(call: suspend Astra.() -> Said<T>): T {
        val api = api ?: throw AstraProblem(AstraError.NOT_CONFIGURED)
        try {
            val said = api.call()
            said.left?.let { left -> memory.update { it.copy(left = left, day = today()) } }
            return said.result
        } catch (e: AstraProblem) {
            if (e.error == AstraError.DAILY_LIMIT) memory.update { state ->
                val now = state.left?.takeIf { state.day == today() } ?: return@update state
                state.copy(left = when (e.limit) { "plans" -> now.copy(plans = 0); "scans" -> now.copy(scans = 0); else -> now.copy(actions = 0) })
            }
            throw e
        }
    }

    // A new trip

    val draft: Flow<Draft?> = memory.map { it.draft }.distinctUntilChanged()
    val draftNow get() = memory.value.draft
    /** Waits until the draft of an earlier day was read. */
    suspend fun opened() = opening.join()
    fun draft(change: (Draft) -> Draft) = memory.update { it.copy(draft = it.draft?.let(change)) }
    fun startDraft(draft: Draft?) { matching.clear(); planning.clear(); memory.update { it.copy(draft = draft) } }

    val matching = Task<Unit>(scope)
    fun match(options: List<Suggestion>, bengali: Boolean) {
        val draft = draftNow ?: return
        val possible = options.filter { it.answer != Answer.NO }
        matching.start {
            val answer = ask { match(bengali, draft.wish.matchRequest(possible, bengali, draft.brief())) }
            draft { it.copy(match = answer, matched = draft.wishKey) }
        }
    }

    val planning = Task<Unit>(scope)
    /** The places the plan is being chosen from, for the screen that waits. */
    val choosing = MutableStateFlow<List<Place>>(emptyList())

    /** [blank] is the trip with its people, dates and cities. [near] finds sights for a city without a guide. */
    fun plan(blank: Trip, content: Content, bengali: Boolean, near: suspend (Place) -> List<Place>, weather: suspend (Place) -> Forecast?) {
        val draft = draftNow ?: return
        choosing.value = emptyList()
        planning.start {
            val extra = blank.stays().mapNotNull { it.city }.distinct().filter { content.atlas.guideFor(it) == null }.flatMap { near(it) }
            val places = blank.candidates(content.atlas, bengali, extra)
            if (places.sent.isEmpty()) throw AstraProblem(AstraError.OFFLINE)
            choosing.value = places.sent.mapNotNull { places[it.id] }
            val facts = blank.astraFacts(content.atlas, content.climate, blank.basePlace()?.let { weather(it) })
            val plan = ask { plan(bengali, blank.planRequest(content.atlas, places, draft.brief(), facts)) }
            draft { it.copy(trip = blank.apply(plan, places).after.withTips(plan.tips), intro = plan.intro, tips = plan.tips, byAstra = true, step = "review", locked = emptySet(), planned = draft.planKey) }
        }
    }

    // A trip that is there

    private val talks = HashMap<String, Talk>()
    fun talk(trip: String): Talk = synchronized(talks) { talks.getOrPut(trip) { Talk(scope) } }

    fun ask(trip: Trip, text: String, content: Content, bengali: Boolean, screen: String, saved: List<Place> = emptyList(), weather: suspend (Place) -> Forecast?) {
        val talk = talk(trip.id)
        talk.asked.value = text
        talk.asking.start {
            val places = trip.candidates(content.atlas, bengali, saved.near(trip))
            val history = talk.turns.value.flatMap { listOf(AstraTurn("me", it.asked), AstraTurn("astra", it.reply)) }
            val answer = ask { guide(bengali, trip.guideRequest(content.atlas, places, text, history, trip.astraFacts(content.atlas, content.climate, trip.basePlace()?.let { weather(it) }), screen)) }
            talk.turns.update { it + Proposal(UUID.randomUUID().toString(), text, answer.reply, answer.ops, places, answer.follow) }
        }
    }

    fun check(trip: Trip, content: Content, bengali: Boolean, saved: List<Place> = emptyList(), weather: suspend (Place) -> Forecast?) {
        val talk = talk(trip.id)
        talk.checking.start {
            val places = trip.candidates(content.atlas, bengali, saved.near(trip))
            val answer = ask { check(bengali, trip.checkRequest(content.atlas, places, trip.astraFacts(content.atlas, content.climate, trip.basePlace()?.let { weather(it) }))) }
            talk.checked.value = Checked(answer, places, trip.planStamp())
        }
    }

    // Photos, files and words

    val importing = Task<Brought>(scope)
    fun import(text: String, files: suspend () -> List<AstraFile>, trip: Trip?, atlas: Atlas, bengali: Boolean, fetch: Fetch) = importing.start {
        val found = ask { import(bengali, ImportRequest(text.trim().take(30_000), files(), trip?.let { ImportDates(it.startDate, it.endDate) })) }
            .let { all -> all.copy(bookings = all.bookings.map { it.copy(date = it.date.orNoDate()) }, costs = all.costs.map { it.copy(date = it.date.orNoDate()) }) }
        val base = trip?.basePlace()
        var reachable = true
        Brought(found, found.places.take(12).map { place ->
            val known = atlas.search(place.name).firstOrNull { plain(it.name) == plain(place.name) && (base == null || it.distance(base) < 400 || plain(it.area) == plain(place.city)) }
            place to (known ?: if (!reachable) null else try {
                findPlaces(listOf(place.name, place.city, place.country).filter { it.isNotBlank() }.joinToString(", "), base, atlas, fetch).firstOrNull()
            } catch (_: IOException) { reachable = false; null })
        } + found.places.drop(12).map { it to null })
    }

    val receipt = Task<AstraReceipt>(scope)
    fun receipt(bengali: Boolean, files: suspend () -> List<AstraFile>) = receipt.start { ask { receipt(bengali, ReceiptRequest(files())) }.let { it.copy(date = it.date.orNoDate()) } }

    private var bill: Pair<String, CostItem>? = null
    /** Lays a bill ready for the form of the trip's next new bill. */
    fun giveBill(trip: String, cost: CostItem) { bill = trip to cost }
    fun takeBill(trip: String): CostItem? = bill?.takeIf { it.first == trip }?.second.also { bill = null }

    val reading = Task<AstraReading>(scope)
    fun read(bengali: Boolean, to: String, text: String = "", files: suspend () -> List<AstraFile> = { emptyList() }) = reading.start { ask { read(bengali, ReadRequest(files(), text.trim().take(6000), to)) } }

    // Kept for later, also without a connection

    private val keyed = HashMap<String, Task<Unit>>()
    fun task(key: String): Task<Unit> = synchronized(keyed) { keyed.getOrPut(key) { Task(scope) } }
    private fun key(id: String, bengali: Boolean) = (if (bengali) "bn " else "en ") + id
    private fun <V> Map<String, V>.keeping(key: String, value: V, most: Int) = (this - key + (key to value)).let { all -> if (all.size > most) all - all.keys.first() else all }

    fun phrases(country: String, bengali: Boolean): Flow<AstraPhrases?> = memory.map { it.phrases[key(country, bengali)] }.distinctUntilChanged()
    fun loadPhrases(country: DestinationFile, bengali: Boolean) = task("phrases ${country.id}").start {
        val answer = ask { phrases(bengali, PhrasesRequest(country.name)) }
        memory.update { it.copy(phrases = it.phrases.keeping(key(country.id, bengali), answer, 20)) }
    }

    private fun Place.key() = guide ?: "%.4f,%.4f".format(java.util.Locale.ROOT, lat, lon)
    fun about(place: Place, bengali: Boolean): Flow<AstraAbout?> = memory.map { it.places[key(place.key(), bengali)] }.distinctUntilChanged()
    fun aboutTask(place: Place) = task("place ${place.key()}")
    fun loadAbout(place: Place, atlas: Atlas, bengali: Boolean) = aboutTask(place).start {
        val point = atlas.pointFor(place)
        val guide = atlas.guideFor(place)
        val checked = guide?.let { listOfNotNull(it.halal, it.food).joinToString(" ").take(600) }.orEmpty()
        val answer = ask { place(bengali, PlaceRequest(PlaceQuestion(point?.name ?: place.name, guide?.name ?: place.area, atlas.countryOf(place)?.name.orEmpty(), point?.kind.orEmpty(), point?.tip.orEmpty(), checked))) }
        memory.update { it.copy(places = it.places.keeping(key(place.key(), bengali), answer, 80)) }
    }

    fun story(trip: String): Flow<AstraRecap?> = memory.map { it.stories[trip] }.distinctUntilChanged()
    fun loadStory(trip: Trip, atlas: Atlas, bengali: Boolean) = task("story ${trip.id}").start {
        val answer = ask { recap(bengali, trip.recapRequest(atlas, bengali)) }
        memory.update { it.copy(stories = it.stories.keeping(trip.id, answer, 20)) }
    }

    fun close() = scope.cancel()
    suspend fun forget() {
        scope.coroutineContext[Job]!!.cancelAndJoin()
        withContext(Dispatchers.IO) { file.delete(); File(file.path + ".new").delete() }
    }
}

/** Changes whenever the plan itself does, and not when somebody votes or pays. */
internal fun Trip.planStamp(): Int = listOf(startDate, endDate, stops.map { listOf(it.id, it.date, it.time, it.minutes) }, days.map { it.city?.name }, bookings.map { it.id }).hashCode()

private fun List<Place>.near(trip: Trip) = trip.stays().mapNotNull { it.city }.let { cities -> filter { place -> cities.any { it.distance(place) < 60 } } }

/** Tips have no field of their own in a trip. The notes are where people look for such things. */
private fun Trip.withTips(tips: List<String>) = copy(ideas = (ideas + tips).distinct())

// Trips that are only a draft. All of this works without a connection.

/** The people, dates and cities of a draft, still without anything to do. */
internal fun Draft.blankTrip(atlas: Atlas, name: String, me: String, traveller: (Int) -> String, id: String = UUID.randomUUID().toString()): Trip {
    val group = List(people) { i -> Traveller(UUID.randomUUID().toString(), if (i == 0) me else traveller(i + 1), if (i < adults) "Adult" else "Child", if (i >= people - others) "" else "BD") }
    val trip = Trip(id, name.take(120), from, to, budget, group, destination = place, countryId = atlas.countryOf(place)?.id).onDates(from, to)
    val journey = atlas.route(route)?.takeIf { it.guides.size <= trip.days.size } ?: return trip
    return trip.withRoute(journey, atlas).copy(stops = emptyList())
}

/** The plan that is always there: the guide's own places, spread over the days. */
internal fun Draft.readyTrip(blank: Trip, atlas: Atlas): Trip {
    val journey = atlas.route(route)?.takeIf { it.guides.size <= blank.days.size }
    val guide = atlas.guideFor(place)
    val most = mapOf("easy" to 2, "full" to 5)[pace] ?: 3
    val full = if (journey != null) blank.withRoute(journey, atlas) else if (guide != null) blank.withGuide(guide) else blank
    return full.copy(stops = full.stops.groupBy { it.date }.flatMap { it.value.take(most) }.ordered()).repaired()
}

private fun Trip.detour(stop: Stop): Double {
    val day = stops.filter { it.date == stop.date }
    return day.km() - day.filter { it.id != stop.id }.km()
}

/** Takes the stop out of a day that costs the most way. The first one of the day only goes when nothing else can. */
internal fun Trip.lighter(date: String, locked: Set<String>): Trip? {
    val day = stops.filter { it.date == date }
    if (day.size < 2) return null
    val free = day.filter { it.id !in locked }
    val gone = (free - day.first()).maxByOrNull { detour(it) } ?: free.firstOrNull() ?: return null
    return copy(stops = stops - gone)
}

/** Puts the nearest place that isn't in the trip in place of a stop. [seen] were offered before. */
internal fun Trip.swapped(stop: String, places: Candidates, atlas: Atlas, seen: Set<String> = emptySet()): Trip? {
    val old = stops.find { it.id == stop } ?: return null
    val free = places.sent.mapNotNull { places[it.id] }.filter { place -> stops.none { it.place.sameAs(place) } && place.distance(old.place) < 60 }
    val new = free.filter { it.guide !in seen }.ifEmpty { free }.minByOrNull { it.distance(old.place) } ?: return null
    return copy(stops = stops.map { if (it.id == stop) Stop(new, old.date, old.time, atlas.pointFor(new)?.minutes ?: old.minutes, id = old.id) else it })
}

/** Leaves out what would touch a stop that must stay. */
internal fun List<AstraOp>.sparing(locked: Set<String>) = filter { op ->
    when (op) { is AstraOp.MoveStop -> op.stop !in locked; is AstraOp.SetMinutes -> op.stop !in locked; is AstraOp.RemoveStop -> op.stop !in locked; else -> true }
}

// What a document says, as things a trip can hold

/** The kinds a trip knows. What isn't one of them keeps its kind in its name, where the list of things to book looks for it. */
internal fun FoundBooking.toBooking(kindName: String): Booking {
    val own = kind in setOf("Flight", "Stay", "Train", "Bus", "Activity")
    val full = if (own || kind == "Other" || name.contains(kindName, ignoreCase = true) || name.contains(kind, ignoreCase = true)) name else "$kindName: $name"
    return Booking(if (own) kind else "Other", full, date, listOf(details, code).filter { it.isNotBlank() }.joinToString(" · "), UUID.randomUUID().toString(), time, address)
}

private fun alike(a: String, b: String) = plain(a).let { x -> plain(b).let { y -> x.isNotEmpty() && y.isNotEmpty() && (x == y || x in y || y in x) } }
private fun numbers(name: String) = Regex("[A-Z0-9]{2} ?[0-9]{2,4}\\b").findAll(name.uppercase()).map { it.value.replace(" ", "") }.toSet()

private fun String.orNoDate() = takeIf { Dates.parseOrNull(it) != null }.orEmpty()

/** A ticket and its confirmation often come together and say the same twice. Two codes are two bookings. */
internal fun FoundBooking.repeats(other: FoundBooking) = kind == other.kind && date == other.date && time == other.time && (code == other.code || code.isEmpty() || other.code.isEmpty()) &&
    (alike(name, other.name) || numbers(name).any { it in numbers(other.name) })

/** The booking this trip already has for the same thing, however it was written down. */
internal fun Trip.twin(found: FoundBooking): Booking? = bookings.find { old ->
    val kind = if (found.kind in setOf("Flight", "Stay", "Train", "Bus", "Activity")) found.kind else "Other"
    found.code.length > 3 && found.date == old.date && found.code.lowercase() in old.details.lowercase() ||
        old.kind == kind && old.date == found.date && (alike(old.name, found.name) || numbers(old.name).any { it in numbers(found.name) } || kind == "Flight" && found.time.isNotEmpty() && old.time == found.time)
}

internal fun Trip.twin(found: FoundCost): CostItem? = costs.find { old ->
    val amount = Money.parse(old.original.ifBlank { old.amountBdt.toString() })
    old.currency == found.currency && amount != null && amount.compareTo(found.amount.toBigDecimal()) == 0 && (old.date == found.date || alike(old.label, found.label))
}

/** Null while no rate is known for the currency. A bill without taka can't count. */
internal fun FoundCost.toCost(rates: Map<String, String>, fallback: String): CostItem? {
    val original = amount.toBigDecimal().stripTrailingZeros().toPlainString()
    val rate = if (currency == "BDT") "1" else rates[currency] ?: return null
    return CostItem(UUID.randomUUID().toString(), label.ifBlank { fallback }, Money.convert(original, rate) ?: return null, category, currency = currency, original = original, rate = rate, date = date)
}
