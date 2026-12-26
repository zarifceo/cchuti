package app.chhuti.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.chhuti.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.time.LocalDate

/** Every screen that can be opened on top of the tabs. Saved with the app's state, so it only holds ids and small values. */
@Serializable
internal sealed interface Page {
    @Serializable data object Tabs : Page
    @Serializable data class OfGuide(val id: String) : Page
    @Serializable data class OfRoute(val id: String) : Page
    @Serializable data class OfCountry(val id: String, val trip: String? = null) : Page
    @Serializable data class NewTrip(val place: Place? = null, val route: String? = null, val from: String = "", val to: String = "", val adults: Int = 0, val children: Int = 0, val budget: Long = 0, val otherPassports: Int = 0) : Page
    @Serializable data class Joining(val code: String = "") : Page
    @Serializable data object Backups : Page
    @Serializable data object Sources : Page
    @Serializable data object Privacy : Page
    @Serializable data object Where : Page
    @Serializable data object Saved : Page
    @Serializable data object Profile : Page
    /** The guided planner. What is already known is not asked again. */
    @Serializable data class Dream(val place: Place? = null, val from: String = "", val to: String = "", val words: String = "") : Page
    @Serializable data class OfPlace(val place: Place, val trip: String? = null) : Page
    /** One kind of thing to book, for a trip or on its own. [need] is the name of a [Need]. */
    @Serializable data class Booking(val need: String, val trip: String? = null, val item: String? = null) : Page
    /** Turns a photo, file or text into bookings and places, or a [receipt] into a bill. [files] are addresses another app shared. */
    @Serializable data class Import(val trip: String? = null, val text: String = "", val files: List<String> = emptyList(), val receipt: Boolean = false) : Page
    /** Reads a menu, sign or message aloud in the person's own language. */
    @Serializable data class Reader(val country: String? = null) : Page
    @Serializable data class Phrases(val country: String) : Page
    @Serializable data class OfPost(val id: String) : Page
    @Serializable data class OfPerson(val id: String) : Page
    /** Writes a post. [kind] is "trip", "moment" or "tip". */
    @Serializable data class Compose(val kind: String, val trip: String? = null) : Page
    @Serializable data object EditPerson : Page
    /** The globe, stamps and numbers of everywhere somebody has been. */
    @Serializable data object World : Page
    /** Astra on one trip: what she noticed, and changes to accept or refuse. [ask] is sent at once. [CHECK_TRIP] asks for a look over the whole trip. */
    @Serializable data class Guide(override val trip: String, val ask: String = "") : InTrip
    @Serializable data class Chat(override val trip: String) : InTrip
    @Serializable data class Recap(override val trip: String) : InTrip
    @Serializable data class Compare(override val trip: String) : InTrip
    /** [part] opens it at "plan", "map", "book", "money", "prepare" or "memories". Empty is the overview. */
    @Serializable data class OfTrip(override val trip: String, val part: String = "") : InTrip
    @Serializable data class EditTrip(override val trip: String) : InTrip
    @Serializable data class OfStop(override val trip: String, val stop: String) : InTrip
    @Serializable data class OfBill(override val trip: String, val bill: String? = null) : InTrip
    @Serializable data class Together(override val trip: String) : InTrip
    @Serializable data class History(override val trip: String) : InTrip

    /** A screen about one trip. While it is open that trip is kept in step with the other phones. */
    @Serializable sealed interface InTrip : Page { val trip: String }
}

internal const val CHECK_TRIP = "#check"

@Serializable internal data class Entry(val id: Int, val page: Page)

internal enum class Tab { HOME, DISCOVER, ASTRA, BOOK, COMMUNITY }

@Stable
internal class Nav(private val stack: MutableState<List<Entry>>, private val current: MutableState<Int>, private val count: MutableState<Int>) {
    val top get() = stack.value.last()
    val tab get() = Tab.entries[current.value]
    val deep get() = stack.value.size > 1
    val ids get() = stack.value.map { it.id }
    fun holds(page: Page) = stack.value.any { it.page == page }
    /** Never used twice, so that a new page can't inherit what a closed one of the same kind remembered. */
    private fun next(page: Page) = Entry(++count.value, page)

    fun open(page: Page) { if (top.page != page) stack.value += next(page) }
    fun back() { if (deep) stack.value = stack.value.dropLast(1) }
    fun replace(page: Page) { stack.value = stack.value.dropLast(1) + next(page) }
    fun home(tab: Tab = this.tab) { stack.value = stack.value.take(1); current.value = tab.ordinal }
    /** Closes every screen about a trip that is no longer here, also those below. */
    fun leave(trip: String) { stack.value = stack.value.filter { it.page.trip() != trip } }
    private fun Page.trip() = when (this) { is Page.InTrip -> trip; is Page.Booking -> trip; is Page.Import -> trip; is Page.OfPlace -> trip; is Page.OfCountry -> trip; else -> null }
}

@Composable internal fun rememberNav(): Nav {
    val stack = rememberSaveable(stateSaver = Saver({ tripJson.encodeToString(it) }, { tripJson.decodeFromString<List<Entry>>(it) })) { mutableStateOf(listOf(Entry(0, Page.Tabs))) }
    val tab = rememberSaveable { mutableStateOf(Tab.HOME.ordinal) }
    val count = rememberSaveable { mutableStateOf(0) }
    return remember { Nav(stack, tab, count) }
}

/** What every screen can reach. */
@Stable
internal class Stage(val home: Home, val desk: Desk, val content: Content, val nav: Nav, private val bar: SnackbarHostState, private val scope: CoroutineScope, private val undo: String) {
    val book get() = desk.book
    val atlas get() = content.atlas
    val astra = home.astra(desk)

    fun say(text: String, action: String? = null, onAction: () -> Unit = {}) {
        scope.launch {
            bar.currentSnackbarData?.dismiss()
            if (bar.showSnackbar(text, action, duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long) == SnackbarResult.ActionPerformed) onAction()
        }
    }

    /** Changes a trip and offers to take exactly that change back. */
    fun change(tripId: String, said: String, edit: (Trip) -> Trip) {
        val before = book.trip(tripId) ?: return
        book.editTrip(tripId, edit)
        val after = book.trip(tripId) ?: return
        say(said, undo) { book.editTrip(tripId) { it.undo(before, after) } }
    }
}

internal val LocalStage = staticCompositionLocalOf<Stage> { error("No stage") }
@Composable internal fun stage(): Stage = LocalStage.current

/** One trip as the screens show it. */
@Stable
internal class TripView(val stage: Stage, val trip: Trip, val link: ShareLink?, val rates: Map<String, BigDecimal>, val today: LocalDate = LocalDate.now()) {
    val id get() = trip.id
    val content get() = stage.content
    val rules: CountryFile? = content.rulesFor(trip)
    /** The account using this phone, when the trip is shared. */
    val me: String? = stage.desk.who?.user.takeIf { link != null }
    val shared get() = link != null && link.ended.isEmpty()
    val canEdit = link == null || link.ended.isNotEmpty() || link.role != "viewer"
    val phase = when { today < Dates.parse(trip.startDate) -> Phase.BEFORE; today > Dates.parse(trip.endDate) -> Phase.AFTER; else -> Phase.DURING }
    val visits: List<Visit> = trip.visits(content.atlas)
    /** The reviewed rules of every country on the route, in travel order. */
    val borders: List<CountryFile> = visits.map { it.country }.distinct().mapNotNull(content::country)
    /** Visa fees by country, null where a rate is still missing. */
    val visaFees: Map<CountryFile, VisaCost> = borders.associateWith { trip.visaCost(it, visits)!! }
    val spent: Long = trip.costs.sumOf { it.amountBdt } + visaFees.values.sumOf { it.known }

    fun assess(rules: CountryFile): Assessment = VisaEngine.assess(rules, trip, today, rates, visits.find { it.country == rules.id }, visits.count { it.country == rules.id }.coerceAtLeast(1))
    fun steps(rules: CountryFile): List<EntryStep> = visits.first { it.country == rules.id }.let { VisaEngine.steps(rules, Dates.parse(it.first), Dates.parse(it.last)) }
    fun edit(change: (Trip) -> Trip) = stage.book.editTrip(id, change)
    fun edit(said: String, change: (Trip) -> Trip) = stage.change(id, said, change)
    fun nameOf(account: String?) = link?.members?.find { it.id == account }?.name
}

internal enum class Phase { BEFORE, DURING, AFTER }

/** The day it is, also after midnight or a flight. */
@Composable internal fun today(): LocalDate {
    val life = LocalLifecycleOwner.current.lifecycle
    return produceState(LocalDate.now(), life) { life.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { value = LocalDate.now(); delay(20_000) } } }.value
}

/** The trip an open page is about, or null when it was deleted meanwhile. */
@Composable internal fun tripView(id: String): TripView? {
    val stage = stage()
    val shelf by stage.book.view.collectAsState()
    val state = (shelf as? Shelf.Open)?.state ?: return null
    val trip = state.trips.find { it.id == id }
    val link = state.links[id]
    val rates by stage.home.rates.table.collectAsState()
    val today = today()
    return remember(stage, trip, link, rates, today) { trip?.let { TripView(stage, it, link, rates?.taka.orEmpty(), today) } }
}
