package app.chhuti.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.chhuti.*
import app.chhuti.R
import kotlinx.serialization.Serializable
import java.io.IOException
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

// One kind of thing to book: the search as a boarding pass, what helps to decide, and the sellers, who open filled in.

// The search

/** What somebody is looking for. [ages] has one entry per child, -1 while nobody said. Without [end] a flight is one way. */
@Serializable internal data class Wanted(val to: Place? = null, val from: Place? = null, val start: String, val end: String? = null, val adults: Int = 1, val children: Int = 0, val ages: List<Int> = emptyList()) {
    /** A search travels to [BookingPage] in the page's own item field, so it also survives the app being put away. */
    fun item() = PREFIX + tripJson.encodeToString(this)
    /** The same search from [today] on: no seller has anything for a day that is over. */
    fun since(today: LocalDate) = Dates.format(today).let { now -> if (start >= now) this else copy(start = now, end = end?.let { maxOf(it, now) }) }
    val agesMissing get() = children > 0 && (ages.size != children || ages.any { it < 0 })
    fun query(atlas: Atlas): BookingQuery? = to?.let { BookingQuery(atlas.spot(it), from?.let(atlas::spot), start, end, adults, children, if (agesMissing) emptyList() else ages) }

    companion object {
        private const val PREFIX = "search:"
        fun of(item: String?): Wanted? = item?.takeIf { it.startsWith(PREFIX) }?.let { runCatching { tripJson.decodeFromString<Wanted>(it.removePrefix(PREFIX)) }.getOrNull() }
        fun blank(airport: String, today: LocalDate = LocalDate.now()) = Wanted(from = homeAirports[airport] ?: homeAirports.getValue("DAC"), start = Dates.format(today.plusDays(30)), end = Dates.format(today.plusDays(34)))
    }
}

internal fun Spot.place() = Place(name, countryName, lat, lon, file, guide)
private fun BookingQuery.wanted(back: String?) = Wanted(to.place(), from?.place(), start!!, back, adults, children, List(children) { -1 })
/** A search for the days and people of a trip, to its own place or another one on the way. */
internal fun Trip.wanted(airport: String, to: Place? = basePlace()): Wanted {
    val children = travellers.count { it.kind == "Child" }
    return Wanted(to, homeAirports[airport], startDate, endDate, (travellers.size - children).coerceAtLeast(1), children, List(children) { -1 })
}
internal val Home.airport get() = settings.wish?.airport ?: "DAC"

/** Everything a trip needs, worked out again only when the trip changes. */
@Composable internal fun rememberNeeds(trip: Trip): List<ToBook> {
    val stage = stage()
    return remember(trip.days, trip.bookings, trip.travellers, trip.destination, trip.startDate, trip.endDate, stage.content, stage.home.airport) { trip.needs(stage.atlas, stage.home.airport, stage.content::country) }
}

internal fun needIcon(need: Need): ImageVector = when (need) {
    Need.FLIGHT -> Icons.Rounded.Flight; Need.STAY -> Icons.Rounded.Hotel; Need.TRAIN_BUS -> Icons.Rounded.Train; Need.TRANSFER -> Icons.Rounded.LocalTaxi; Need.CAR -> Icons.Rounded.DirectionsCar
    Need.ACTIVITY -> Icons.Rounded.Attractions; Need.ESIM -> Icons.Rounded.SimCard; Need.INSURANCE -> Icons.Rounded.HealthAndSafety
}
internal fun needName(need: Need) = when (need) {
    Need.FLIGHT -> R.string.book_need_flight; Need.STAY -> R.string.book_need_stay; Need.TRAIN_BUS -> R.string.book_need_train_bus; Need.TRANSFER -> R.string.book_need_transfer; Need.CAR -> R.string.book_need_car
    Need.ACTIVITY -> R.string.book_need_activity; Need.ESIM -> R.string.book_need_esim; Need.INSURANCE -> R.string.book_need_insurance
}

/** Chattogram is an airport to leave from but has no guide, so its Bengali name comes from the words of the app. */
@Composable internal fun Place.cityLabel() = if (guide == null && name == "Chattogram") t(R.string.city_chattogram) else label()
@Composable private fun Place.countryLabel(): String = stage().atlas.countryOf(this)?.label() ?: area.substringAfterLast(',').trim().ifEmpty { name }

/** What a [ToBook] is, in the words of the person who has to do it. */
@Composable internal fun ToBook.title(): String {
    val to = query.to.place()
    return when (need) {
        Need.STAY -> t(R.string.shop_go_stay, to.cityLabel())
        Need.TRANSFER -> t(R.string.shop_go_transfer, to.cityLabel())
        Need.ESIM -> t(R.string.shop_go_esim, to.countryLabel())
        Need.INSURANCE -> t(R.string.book_need_insurance)
        Need.FLIGHT -> if (id == "back") t(R.string.shop_go_home) else t(if (roundTrip) R.string.shop_go_flight_return else R.string.shop_go_flight, to.cityLabel())
        Need.CAR -> t(R.string.shop_go_car, to.cityLabel())
        else -> t(when (mode) { "Train" -> R.string.shop_go_train; "Bus" -> R.string.shop_go_bus; "Ferry" -> R.string.shop_go_ferry; else -> R.string.shop_go_any }, to.cityLabel())
    }
}
@Composable internal fun ToBook.whenText(): String = until?.takeIf { it != date }?.let { dates(date, it) } ?: shortDate(date)

/** A rule of thumb, said so that it helps and doesn't press. The flag is set once the day has come. */
@Composable internal fun ToBook.byText(today: LocalDate): Pair<String, Boolean> {
    val left = ChronoUnit.DAYS.between(today, Dates.parse(bookBy))
    return if (left <= 0) t(R.string.shop_book_now) to true else t(R.string.shop_book_by, shortDate(bookBy)) to (left <= 7)
}

// The boarding pass

private fun Need.routed() = this == Need.FLIGHT || this == Need.TRAIN_BUS
private fun Need.oneDay() = this == Need.TRAIN_BUS || this == Need.TRANSFER
private fun Need.asksAges() = this == Need.FLIGHT || this == Need.STAY

/** Minutes in the air at an airliner's usual speed, with take-off and landing. Only a feeling for how far it is. */
internal fun airMinutes(km: Double) = ((km / 820 * 60 + 35) / 15).roundToInt().coerceAtLeast(3) * 15

/** From, to, days and people in one card. Every part opens its own small picker. [foot] goes below the last line and can ask for the place. */
@Composable internal fun BoardingPass(need: Need, wanted: Wanted, modifier: Modifier = Modifier, change: (Wanted) -> Unit, foot: @Composable ColumnScope.(ask: () -> Unit) -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val atlas = stage().atlas
    val large = density.fontScale > 1.3f
    var picking by rememberSaveable { mutableStateOf("") }
    var top by remember { mutableIntStateOf(1) }
    var all by remember { mutableIntStateOf(2) }
    val shape = remember(top, all, density) { ticketShape(top / all.toFloat().coerceAtLeast(1f), 28.dp, 12.dp, density) }
    val query = remember(wanted, atlas) { wanted.query(atlas) }
    val from = remember(wanted.from, atlas) { wanted.from?.let(atlas::spot) }
    Column(modifier.fillMaxWidth().lift(shape, 20.dp).clip(shape).background(scheme.surfaceContainerLowest).onSizeChanged { all = it.height }) {
        Column(Modifier.fillMaxWidth().onSizeChanged { top = it.height }) {
            val (strip, words) = if (LocalDark.current) scheme.secondaryContainer to scheme.onSecondaryContainer else scheme.secondary to scheme.onSecondary
            Row(Modifier.fillMaxWidth().background(strip).padding(horizontal = 20.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Icon(needIcon(need), null, Modifier.size(19.dp), tint = words)
                Text(t(needName(need)), Modifier.weight(1f), color = words, style = MaterialTheme.typography.labelLarge)
            }
            if (need == Need.FLIGHT) Row(Modifier.padding(start = 14.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(t(R.string.shop_return), wanted.end != null, single = true) { if (wanted.end == null) change(wanted.copy(end = plus(wanted.start, 4))) }
                Chip(t(R.string.shop_one_way), wanted.end == null, single = true) { change(wanted.copy(end = null)) }
            }
            Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp)) {
                if (!need.routed()) End(t(R.string.shop_where), wanted.to?.let { if (need == Need.ESIM || need == Need.INSURANCE) it.countryLabel() else it.cityLabel() } ?: t(R.string.shop_pick_place),
                    wanted.to?.takeIf { need != Need.ESIM && need != Need.INSURANCE }?.countryLabel().orEmpty(), wanted.to != null, Modifier.fillMaxWidth()) { picking = "to" }
                else {
                    val code = need == Need.FLIGHT
                    val start = @Composable { m: Modifier, end: Boolean -> End(t(R.string.shop_from), from?.airport?.takeIf { code } ?: wanted.from?.cityLabel() ?: t(R.string.shop_from_where), if (code) wanted.from?.cityLabel().orEmpty() else "", wanted.from != null, m, end) { picking = "from" } }
                    val goal = @Composable { m: Modifier, end: Boolean -> End(t(R.string.shop_to), query?.to?.airport?.takeIf { code } ?: wanted.to?.cityLabel() ?: t(R.string.shop_pick_day), if (!code) "" else if (query?.to?.airport != null) wanted.to?.cityLabel().orEmpty() else " ", wanted.to != null, m, end) { picking = "to" } }
                    val swap = t(R.string.swap)
                    if (large) { start(Modifier.fillMaxWidth(), false); goal(Modifier.fillMaxWidth(), false) }
                    else Row {
                        start(Modifier.weight(1f), false)
                        Column(Modifier.width(92.dp).clip(MaterialTheme.shapes.small).clickable(enabled = wanted.to != null && wanted.from != null, onClickLabel = swap, role = Role.Button) { change(wanted.copy(from = wanted.to, to = wanted.from)) }.padding(top = if (code) 36.dp else 18.dp, bottom = 6.dp).semantics { contentDescription = swap }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Dashes(Modifier.weight(1f)); Icon(needIcon(need), null, Modifier.padding(horizontal = 5.dp).size(24.dp).then(if (code) Modifier.graphicsLayer { rotationZ = 90f } else Modifier), tint = scheme.primary); Dashes(Modifier.weight(1f))
                            }
                            val km = if (from != null && query != null) Place("", "", from.lat, from.lon).distance(query.to.place()) else 0.0
                            if (km > 40) Text(distance(km), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        goal(Modifier.weight(1f), true)
                    }
                }
            }
        }
        Dashes(Modifier.fillMaxWidth().padding(horizontal = 22.dp))
        Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (large) 1 else 3) {
                val cell = Modifier.weight(1f)
                val first = when (need) { Need.STAY -> R.string.shop_check_in; Need.FLIGHT -> R.string.shop_leave; Need.TRAIN_BUS, Need.TRANSFER -> R.string.shop_day; else -> R.string.shop_from_day }
                Cell(t(first), shortDate(wanted.start), cell) { picking = "start" }
                if (!need.oneDay() && !(need == Need.FLIGHT && wanted.end == null)) Cell(t(when (need) { Need.STAY -> R.string.shop_check_out; Need.FLIGHT -> R.string.shop_back; else -> R.string.shop_to_day }), wanted.end?.let { shortDate(it) } ?: t(R.string.shop_pick_day), cell) { picking = "end" }
                if (need != Need.ESIM) Cell(t(R.string.shop_people), party(wanted.adults, wanted.children, short = true), cell) { picking = "people" }
            }
            if (need.asksAges() && wanted.agesMissing) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(MaterialTheme.shapes.small).background(scheme.tertiaryContainer).clickable(role = Role.Button) { picking = "people" }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.ChildCare, null, Modifier.size(22.dp), tint = scheme.onTertiaryContainer)
                Text(t(R.string.book_ages_needed), Modifier.weight(1f), color = scheme.onTertiaryContainer, style = MaterialTheme.typography.labelMedium)
                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = scheme.onTertiaryContainer)
            }
            foot { picking = "to" }
        }
    }
    val close = { picking = "" }
    val today = LocalDate.now()
    when (picking) {
        "from" -> PlaceSearch(t(R.string.shop_from_where), null, close, homeAirports.values.toList()) { change(wanted.copy(from = it)); close() }
        "to" -> PlaceSearch(t(R.string.shop_where_to), wanted.to, close, remember { atlas.guides.filter { it.state == null && today.plusDays(30).monthValue in it.bestMonths }.take(6).map { it.place } }) { change(wanted.copy(to = it)); close() }
        "start" -> DayPicker(Dates.parse(wanted.start), close, today) { day ->
            val length = wanted.end?.let { ChronoUnit.DAYS.between(Dates.parse(wanted.start), Dates.parse(it)) }
            val start = Dates.format(day)
            change(wanted.copy(start = start, end = wanted.end?.takeIf { it > start } ?: length?.let { plus(start, it) }))
        }
        "end" -> DayPicker(wanted.end?.let(Dates::parse), close, Dates.parse(wanted.start).plusDays(if (need == Need.STAY) 1 else 0)) { change(wanted.copy(end = Dates.format(it))) }
        "people" -> PeopleSheet(wanted, need.asksAges(), close, change)
    }
}

private fun plus(date: String, days: Long) = Dates.format(Dates.parse(date).plusDays(days))

@Composable private fun Dashes(modifier: Modifier) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.height(2.dp)) { drawLine(line, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 9f))) }
}

@Composable private fun End(label: String, big: String, small: String, known: Boolean, modifier: Modifier, right: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val align = if (right) TextAlign.End else TextAlign.Start
    Column(modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = if (right) Alignment.End else Alignment.Start) {
        Hint(label)
        Text(big, color = if (known) scheme.onSurface else scheme.primary, textAlign = align, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = if (big.length <= 4) MaterialTheme.typography.displaySmall else if (big.length <= 12) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge)
        if (small.isNotEmpty()) Text(small, color = scheme.onSurfaceVariant, textAlign = align, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun Cell(label: String, value: String, modifier: Modifier, onClick: () -> Unit) =
    Column(modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = 7.dp)) { Hint(label); Text(value, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }

/** "2 adults, 1 child". The short form counts heads. */
@Composable internal fun party(adults: Int, children: Int, short: Boolean = false): String =
    if (short) many(R.plurals.people, adults + children) else listOfNotNull(many(R.plurals.shop_adults, adults), if (children > 0) many(R.plurals.shop_children, children) else null).joinToString(", ")

@Composable private fun PeopleSheet(wanted: Wanted, ages: Boolean, close: () -> Unit, change: (Wanted) -> Unit) = Sheet(t(R.string.shop_people), close) {
    val known = List(wanted.children) { wanted.ages.getOrElse(it) { -1 } }
    Counter(t(R.string.adults), wanted.adults, 1..30) { change(wanted.copy(adults = it)) }
    Counter(t(R.string.children), wanted.children, 0..10) { count -> change(wanted.copy(children = count, ages = List(count) { known.getOrElse(it) { -1 } })) }
    if (ages && known.isNotEmpty()) {
        Hint(t(R.string.shop_ages_why))
        known.forEachIndexed { i, age ->
            var open by remember { mutableStateOf(false) }
            val child = t(R.string.shop_child, num(i + 1))
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(child, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Box {
                    val said = if (age < 0) t(R.string.shop_age_pick) else ageText(age)
                    Pill(said, Modifier.semantics { contentDescription = "$child, $said" }, Icons.Rounded.Cake) { open = true }
                    DropdownMenu(open, { open = false }, Modifier.heightIn(max = 320.dp)) { (0..17).forEach { years -> DropdownMenuItem({ Text(ageText(years)) }, { open = false; change(wanted.copy(ages = known.toMutableList().also { it[i] = years })) }) } }
                }
            }
        }
    }
    BigButton(t(R.string.done), onClick = close)
}
@Composable private fun ageText(age: Int) = if (age == 0) t(R.string.shop_age_baby) else many(R.plurals.shop_years, age)

// The page

@Composable internal fun BookingPage(page: Page.Booking) {
    val stage = stage()
    val atlas = stage.atlas
    val context = LocalContext.current
    val today = LocalDate.now()
    val view = page.trip?.let { tripView(it) }
    val needs = view?.let { rememberNeeds(it.trip) }.orEmpty()
    var need by rememberSaveable { mutableStateOf(Need.entries.find { it.name == page.need } ?: Need.FLIGHT) }
    val asked = remember { Need.entries.find { it.name == page.need } ?: Need.FLIGHT }
    val item = needs.find { it.id == page.item } ?: if (Wanted.of(page.item) != null) null else needs.filter { it.need == asked || asked in it.also }.let { all -> all.find { it.booked == null } ?: all.firstOrNull() }
    var search by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.Saver({ it.item() }, { Wanted.of(it) })) {
        mutableStateOf(Wanted.of(page.item) ?: item?.let { it.query.wanted(it.until) } ?: view?.trip?.wanted(stage.home.airport) ?: Wanted.blank(stage.home.airport, today))
    }
    val wanted = search.since(today)
    // Whoever looks for somewhere else now isn't booking what the trip was missing.
    val settles = item?.takeIf { need == it.need || need in it.also }?.takeIf { wanted.to != null && (it.query.to.place().distance(wanted.to) < 30 || it.need == Need.ESIM && it.query.to.country == atlas.spot(wanted.to).country || it.need == Need.INSURANCE) }
    // A bus or a ride is for one day, so a way back that a flight search left behind must not go along.
    val carried = if (need.oneDay()) wanted.copy(end = null) else wanted
    val query = remember(carried, atlas) { carried.query(atlas) }
    val mayNote = view?.canEdit != false
    val offers = remember(query, need) { query?.let { Bookings().offers(need, it) }.orEmpty() }
    var more by rememberSaveable { mutableStateOf(false) }
    // Who was opened last, and whether the person has been away since.
    var visited by rememberSaveable { mutableStateOf("") }
    var away by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var noting by rememberSaveable { mutableStateOf(false) }
    var hotel by rememberSaveable { mutableStateOf<Place?>(null) }
    var mapped by rememberSaveable { mutableStateOf(false) }
    val mayNoteNow by rememberUpdatedState(mayNote)
    val life = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(life) {
        val watch = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && visited.isNotEmpty()) away = true
            if (event == Lifecycle.Event.ON_RESUME && away) { away = false; if (!refused && !noting && visited.isNotEmpty() && mayNoteNow) asking = true }
        }
        life.addObserver(watch)
        onDispose { life.removeObserver(watch) }
    }
    fun go(offer: Offer) { visited = offer.partner.name; context.openPage(offer.url) }
    /** The question after coming back from a seller, and the form behind it. Once it is answered, the next pause means nothing. */
    @Composable fun Return() {
        if (asking) Sheet(t(R.string.shop_did_you), { asking = false; refused = true }) {
            Text(t(R.string.shop_did_you_text, visited), color = MaterialTheme.colorScheme.onSurfaceVariant)
            BigButton(t(R.string.shop_yes), icon = Icons.Rounded.Check) { asking = false; noting = true }
            SoftButton(t(R.string.shop_from_file), Modifier.fillMaxWidth(), icon = Icons.Rounded.DocumentScanner) { asking = false; visited = ""; stage.nav.open(Page.Import(view?.id)) }
            TextButton({ asking = false; refused = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t(R.string.shop_not_yet)) }
        }
        Noting(noting, view, settles, need, wanted, visited, hotel) { noting = false; hotel = null; visited = "" }
    }
    val hotels = if (need == Need.STAY && wanted.to != null) rememberHotels(wanted, view?.trip) else null
    // Without an answer the page says so and offers to ask again, which an empty map can't.
    if (mapped && hotels != null && !hotels.failed) { HotelMap(hotels, { mapped = false }) { hotel = it.place }; HotelChosen(hotels, hotel, wanted, view, { hotel = null }, ::go) { noting = true }; Return(); return }

    val side = Modifier.padding(horizontal = 20.dp).widthIn(max = 640.dp)
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding(), contentPadding = PaddingValues(bottom = 40.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
        item("top") {
            Top(need, wanted, view)
            BoardingPass(need, wanted, Modifier.overlap(44.dp).then(side), { search = it })
        }
        val other = when { need == Need.TRANSFER -> listOf(Need.TRANSFER, Need.CAR); need == Need.CAR && asked != Need.TRAIN_BUS -> listOf(Need.TRANSFER, Need.CAR); need == Need.FLIGHT || need == Need.TRAIN_BUS -> listOf(Need.FLIGHT, Need.TRAIN_BUS); else -> emptyList() }
        if (other.isNotEmpty()) item("ways") { Row(side.padding(top = 14.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { other.forEach { way -> Chip(t(needName(way)), way == need, needIcon(way), single = true) { need = way } } } }
        if (item?.booked != null && item.need == need) item("booked") { Banner(item.booked.name + " · " + shortDate(item.booked.date), side.padding(top = 14.dp), Tone.GOOD, t(R.string.shop_already_booked), t(R.string.shop_see_bookings)) { stage.nav.open(Page.OfTrip(view!!.id, "book")) } }
        if (query == null) {
            item("where") { Text(t(R.string.shop_choose_first), side.padding(top = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge) }
            item("ideas") { SeasonIdeas(wanted.start, wanted.end ?: wanted.start, Modifier.padding(top = 12.dp)) { search = wanted.copy(to = it.place) } }
            return@LazyColumn
        }
        item("facts") { Column(side.padding(top = 16.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) { Facts(need, wanted, query, item, view) } }
        if (need == Need.ACTIVITY) item("places") { Places(wanted.to!!, view, offers, ::go) }
        val (filled, plain) = offers.partition { it.carries.isNotEmpty() }
        val first = if (filled.isEmpty()) plain else filled
        item("sellers") {
            Column(side.padding(top = 18.dp, bottom = 4.dp)) {
                Section(t(if (need == Need.STAY) R.string.shop_all_hotels else R.string.shop_compare))
                Hint(t(R.string.shop_honest))
            }
        }
        if (offers.isEmpty()) item("nobody") { Hint(t(R.string.shop_nobody), side.padding(top = 6.dp)) }
        if (need == Need.STAY) item("rail") {
            LazyRow(Modifier.padding(top = 6.dp), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(offers, key = { it.partner.id }) { PartnerCard(it, carried, query, Modifier.width(wideCard())) { go(it) } }
            }
        } else {
            items(first, key = { it.partner.id }) { PartnerCard(it, carried, query, side.padding(top = 12.dp)) { go(it) } }
            if (filled.isNotEmpty() && plain.isNotEmpty()) item("plain") {
                Column(side.padding(top = 14.dp).animateContentSize()) {
                    if (!more) SoftButton(many(R.plurals.shop_more_sites, plain.size), Modifier.fillMaxWidth(), icon = Icons.Rounded.ExpandMore) { more = true }
                    else {
                        Section(t(R.string.shop_more_title)); Hint(t(R.string.book_only_page), Modifier.padding(bottom = 4.dp))
                        plain.forEach { offer -> Line(offer.partner.name, detail = t(offer.partner.note), end = { Icon(Icons.Rounded.ArrowOutward, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.secondary) }) { go(offer) } }
                    }
                }
            }
        }
        if (hotels != null) hotelList(hotels, { mapped = true }) { hotel = it.place }
        if (mayNote) item("done") {
            Column(side.padding(top = 26.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Section(t(R.string.shop_have_it))
                Hint(t(R.string.shop_have_it_text))
                BigButton(t(R.string.shop_note_it), icon = Icons.Rounded.Check) { noting = true }
                SoftButton(t(R.string.shop_from_file), Modifier.fillMaxWidth(), icon = Icons.Rounded.DocumentScanner) { stage.nav.open(Page.Import(view?.id)) }
            }
        }
    }
    hotels?.let { HotelChosen(it, hotel, wanted, view, { hotel = null }, ::go) { noting = true } }
    Return()
}

/** Pulls something up over what comes before it, without leaving a hole below. */
private fun Modifier.overlap(by: Dp) = layout { what, room -> what.measure(room).let { layout(it.width, it.height - by.roundToPx()) { it.place(0, -by.roundToPx()) } } }
@Composable private fun wideCard() = 272.dp * LocalConfiguration.current.fontScale.coerceIn(1f, 1.2f)

@Composable private fun Top(need: Need, wanted: Wanted, view: TripView?) {
    val stage = stage()
    val guide = remember(wanted.to) { stage.atlas.guideFor(wanted.to) }
    Box(Modifier.fillMaxWidth().heightIn(min = 264.dp)) {
        if (wanted.to == null) Sky(Modifier.matchParentSize()) else { Cover(guide?.id, wanted.to.name, guide?.themes ?: listOf("city"), Modifier.matchParentSize()); Box(Modifier.matchParentSize().background(shade)) }
        RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), Modifier.statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp)) { stage.nav.back() }
        val white = wanted.to != null
        Column(Modifier.align(Alignment.BottomStart).statusBarsPadding().then(if (white) Modifier.caption(72.dp) else Modifier.padding(top = 72.dp)).padding(start = 20.dp, end = 20.dp, bottom = 60.dp)) {
            val ink = if (white) Color.White else MaterialTheme.colorScheme.onSurface
            Text(wanted.to?.let { if (need == Need.ESIM || need == Need.INSURANCE) it.countryLabel() else it.cityLabel() } ?: t(R.string.shop_where_to), Modifier.semantics { heading() }, color = ink, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(view?.let { t(R.string.shop_for_trip, it.trip.name) } ?: t(needName(need)), color = ink, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

// Sellers

/** A seller by name. What their page already knows is said with the real values, so there is nothing to guess. */
@Composable internal fun PartnerCard(offer: Offer, wanted: Wanted, query: BookingQuery, modifier: Modifier = Modifier, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val said = offer.carries.sorted().mapNotNull { carry -> when (carry) {
        Carry.ROUTE -> query.from?.let { from -> (from.airport?.takeIf { Need.FLIGHT in offer.partner.needs } ?: from.place().cityLabel()) + " → " + (query.to.airport?.takeIf { Need.FLIGHT in offer.partner.needs } ?: query.to.place().cityLabel()) }
        Carry.PLACE -> query.to.place().cityLabel()
        Carry.COUNTRY -> query.to.place().countryLabel()
        Carry.DATES -> wanted.end?.let { dates(wanted.start, it) } ?: longDate(wanted.start)
        Carry.ADULTS -> many(R.plurals.shop_adults, wanted.adults)
        Carry.CHILDREN -> many(R.plurals.shop_children, wanted.children)
    } }
    val gaps = listOfNotNull(t(R.string.shop_gap_dates).takeIf { Carry.DATES !in offer.carries && offer.partner.needs.any { it == Need.FLIGHT || it == Need.STAY || it == Need.TRAIN_BUS } },
        t(R.string.shop_gap_children).takeIf { wanted.children > 0 && Carry.ADULTS in offer.carries && Carry.CHILDREN !in offer.carries })
    Card(modifier, open, padding = 18.dp, gap = 7.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(offer.partner.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 2)
            Box(Modifier.size(40.dp).background(scheme.primary, CircleShape), Alignment.Center) { Icon(Icons.Rounded.ArrowOutward, null, Modifier.size(21.dp), tint = scheme.onPrimary) }
        }
        Hint(t(offer.partner.note))
        if (said.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.CheckCircle, null, Modifier.padding(top = 1.dp).size(18.dp), tint = scheme.secondary)
            Text(t(R.string.book_filled_in, said.joinToString("\u00a0· ")), color = scheme.secondary, style = MaterialTheme.typography.labelMedium)
        } else Hint(t(R.string.book_only_page), color = scheme.tertiary)
        if (said.isNotEmpty() && gaps.isNotEmpty()) Hint(gaps.joinToString(" "), color = scheme.tertiary)
        if (offer.proof == Proof.REPORTED) Hint(t(R.string.book_check_there), color = scheme.tertiary)
    }
}

// What helps to decide

@Composable private fun Facts(need: Need, wanted: Wanted, query: BookingQuery, item: ToBook?, view: TripView?) {
    val stage = stage()
    val from = wanted.from
    val to = wanted.to!!
    val km = from?.distance(to) ?: 0.0
    when (need) {
        Need.FLIGHT -> when {
            query.to.airport == null -> Banner(t(R.string.shop_no_airport, to.cityLabel()), tone = Tone.WARN)
            query.from?.airport == query.to.airport -> Banner(t(R.string.shop_same_airport), tone = Tone.WARN)
            else -> Big(Icons.Rounded.Schedule, t(R.string.shop_about, duration(airMinutes(km))), t(R.string.shop_air_text))
        }
        Need.TRAIN_BUS -> if (from != null) {
            val router = stage.home.router
            val leg by produceState<Leg?>(null, from, to) {
                if (km > Router.MAX_KM) return@produceState
                value = router.saved(from, to, "car") ?: try { router.route(from, to, "car") } catch (_: IOException) { null }
            }
            val road = leg?.takeIf { it.routed }
            if (road != null) Big(Icons.Rounded.DirectionsBus, t(R.string.shop_road, distance(road.km), duration(road.minutes)), t(R.string.shop_road_text))
            else Big(Icons.Rounded.Straighten, distance(km), t(R.string.shop_straight_text))
            if (item?.mode?.isNotEmpty() == true) Hint(t(R.string.shop_plan_says, t(transportName(item.mode))))
        }
        Need.STAY -> wanted.end?.let { val nights = ChronoUnit.DAYS.between(Dates.parse(wanted.start), Dates.parse(it)).toInt(); if (nights > 0) Hint(many(R.plurals.shop_nights, nights) + " · " + party(wanted.adults, wanted.children)) }
        Need.ESIM -> Big(Icons.Rounded.PhoneAndroid, t(R.string.shop_esim_check), t(R.string.shop_esim_text))
        Need.INSURANCE -> InsuranceFacts(to, item, wanted, view)
        else -> Unit
    }
}

/** One fact large, and what it does and doesn't mean below. */
@Composable private fun Big(icon: ImageVector, value: String, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.small), Alignment.Center) { Icon(icon, null, Modifier.size(25.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
    Column(Modifier.weight(1f)) { Text(value, style = MaterialTheme.typography.titleLarge); Hint(text) }
}

/** What the reviewed entry rules say about insurance. Where nobody reviewed them, that is said instead. */
@Composable private fun InsuranceFacts(to: Place, item: ToBook?, wanted: Wanted, view: TripView?) {
    val stage = stage()
    val spot = remember(to) { stage.atlas.spot(to) }
    val rules = stage.content.country(spot.file)
    val paper = rules?.documents?.find { it.id == "insurance" }
    val land = to.countryLabel()
    val sure = item?.required == true || paper?.confirmed == true
    val words = (item?.rule ?: paper?.text)?.let { if (sure) it else it + "\n" + t(R.string.not_confirmed) }
    when {
        words != null -> Banner(words, tone = if (sure) Tone.WARN else Tone.INFO, title = t(R.string.book_required), action = t(R.string.all_rules)) { rules?.let { stage.nav.open(Page.OfCountry(it.id, view?.id)) } }
        spot.country in schengen -> Banner(t(R.string.book_required_schengen), tone = Tone.WARN, title = t(R.string.book_required))
        rules != null -> Banner(t(R.string.shop_cover_not_asked, land), title = t(R.string.shop_cover_good), action = t(R.string.all_rules)) { stage.nav.open(Page.OfCountry(rules.id, view?.id)) }
        else -> Banner(t(R.string.shop_cover_unknown, land), title = t(R.string.shop_cover_good))
    }
    Hint(t(R.string.shop_cover_tip, dates(wanted.start, wanted.end ?: wanted.start)))
}

/** The guide's own places, each with a search for its tickets. */
@Composable private fun Places(city: Place, view: TripView?, offers: List<Offer>, go: (Offer) -> Unit) {
    val stage = stage()
    val guide = remember(city) { stage.atlas.guideFor(city) } ?: return
    val planned = view?.trip?.stops.orEmpty().map { it.place }
    val places = remember(guide, planned) { guide.places.sortedByDescending { point -> planned.any { it.sameAs(guide.stop(point)) } } }
    val seller = offers.find { it.partner.id == "getyourguide" }
    Rail(t(R.string.shop_places, city.cityLabel()), Modifier.padding(top = 8.dp)) {
        items(places, key = { it.id }) { point ->
            val place = guide.stop(point)
            val name = point.label()
            Column(Modifier.width(212.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PhotoCard(name, Modifier.fillMaxWidth().height(236.dp), duration(point.minutes), picture = { PlacePhoto(place, it) }, top = {
                    if (planned.any { it.sameAs(place) }) Tag(t(R.string.shop_in_plan), Modifier.padding(12.dp), Icons.Rounded.Check, MaterialTheme.colorScheme.surfaceContainerLowest)
                }) { stage.nav.open(Page.OfPlace(place, view?.id)) }
                if (seller != null) SoftButton(t(R.string.shop_tickets), Modifier.fillMaxWidth()) { go(seller.copy(url = "https://www.getyourguide.com/s?q=" + "${point.name} ${guide.name}".webQuery())) }
            }
        }
    }
}

/** One city per country, so that a rail of eight shows eight different journeys. Countries that give few visas now are no ideas. */
internal fun seasonIdeas(content: Content, from: String, to: String): List<Guide> {
    val first = Dates.parse(from); val last = maxOf(first, Dates.parse(to))
    val days = Dates.tripDays(from, Dates.format(last))
    return content.atlas.guides.filter { it.state == null && it.shutDuring(from, Dates.format(last)) == null && it.season(first, last) == Season.GOOD && it.days <= days + 2 && it.airport != "DAC" && (content.country(it.country)?.visa?.status ?: "open") == "open" && content.advice?.countries?.get(it.country)?.wholeCountry != true }
        .sortedByDescending { (if (content.credits.containsKey(it.id)) 2 else 0) + if (content.country(it.country) != null) 1 else 0 }.distinctBy { it.country }.take(8)
}

/** Countries whose season fits these days, as cities to look for. */
@Composable internal fun SeasonIdeas(from: String, to: String, modifier: Modifier = Modifier, pick: (Guide) -> Unit) {
    val stage = stage()
    val guides = remember(from, to, stage.content) { seasonIdeas(stage.content, from, to) }
    if (guides.isEmpty()) return
    val month = mainMonth(Dates.parse(from), maxOf(Dates.parse(from), Dates.parse(to)))
    Rail(t(R.string.shop_ideas, dates(from, maxOf(from, to))), modifier) {
        items(guides, key = { it.id }) { guide ->
            val weather = stage.content.climate[guide.id]
            PhotoCard(guide.label(), Modifier.width(188.dp).height(244.dp), listOfNotNull(stage.atlas.country(guide.country)?.label(), stage.content.country(guide.country)?.let { t(visaName(it.visa.kind)) }).joinToString(" · "), picture = { Cover(guide, it) }, top = {
                if (weather != null) Tag(t(R.string.shop_warm, num(weather.high[month - 1])), Modifier.padding(12.dp), Icons.Rounded.WbSunny, MaterialTheme.colorScheme.surfaceContainerLowest)
            }) { pick(guide) }
        }
    }
}

// Hotels

/** Hotels around the middle of what is planned, or around the city while nothing is. */
@Stable internal class Hotels(val center: Place, val stops: List<Stop>) {
    var radius by mutableIntStateOf(3000)
    var found by mutableStateOf<List<Hotel>?>(null)
    var failed by mutableStateOf(false)
    var again by mutableIntStateOf(0)
    var order by mutableStateOf("near")
    val kinds = mutableStateListOf<String>()
    var all by mutableStateOf(false)
    val shown get() = found.orEmpty().filter { ("halal" !in kinds || it.halal) && ("free" !in kinds || it.stepFree) }.let { list -> when (order) { "stars" -> list.sortedWith(compareByDescending<Hotel> { it.stars ?: 0 }.thenBy { it.distance }); "near" -> list.sortedBy { it.distance }; else -> list } }
}

/** Kept while the app runs, so going back and forth doesn't ask the free service again. */
private val hotelsSeen = object : LinkedHashMap<String, List<Hotel>>() { override fun removeEldestEntry(eldest: Map.Entry<String, List<Hotel>>) = size > 12 }

/** The stops somebody would sleep near: those of these nights, or else everything planned around the city. */
internal fun Trip.near(city: Place, from: String, to: String): List<Stop> = stops.filter { it.place.distance(city) < 40 }.let { near -> near.filter { it.date in from..to }.ifEmpty { near } }
internal fun List<Stop>.middle(city: Place) = if (isEmpty()) city else city.copy(lat = sumOf { it.place.lat } / size, lon = sumOf { it.place.lon } / size, guide = null)

@Composable private fun rememberHotels(wanted: Wanted, trip: Trip?): Hotels {
    val stage = stage()
    val city = wanted.to!!
    val stops = remember(trip?.stops, city, wanted.start, wanted.end) { trip?.near(city, wanted.start, wanted.end ?: wanted.start).orEmpty() }
    val center = remember(stops, city) { stops.middle(city) }
    val hotels = remember(center) { Hotels(center, stops) }
    LaunchedEffect(hotels, hotels.radius, hotels.again) {
        val request = HotelRequest(hotels.center, hotels.radius)
        val key = request.query()
        hotels.failed = false
        hotels.found = hotelsSeen[key]
        if (hotels.found == null) try { hotels.found = hotelsNear(request, stage.home.fetch).also { hotelsSeen[key] = it } } catch (_: IOException) { hotels.failed = true }
    }
    return hotels
}

private fun LazyListScope.hotelList(hotels: Hotels, map: () -> Unit, open: (Hotel) -> Unit) {
    val side = Modifier.padding(horizontal = 20.dp).widthIn(max = 640.dp)
    item("hotels") {
        Column(side.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Section(t(if (hotels.stops.isEmpty()) R.string.shop_hotels_city else R.string.shop_hotels_plan), Modifier.weight(1f))
                if (hotels.shown.isNotEmpty()) Pill(t(R.string.shop_map), icon = Icons.Rounded.Map, onClick = map)
            }
            Hint(t(R.string.shop_hotels_text))
            if (!hotels.found.isNullOrEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(t(R.string.shop_nearest), hotels.order == "near", single = true) { hotels.order = "near" }
                Chip(t(R.string.shop_most_stars), hotels.order == "stars", single = true) { hotels.order = "stars" }
                for ((id, name) in listOf("halal" to R.string.halal_listed, "free" to R.string.step_free_listed)) if (hotels.found.orEmpty().any { if (id == "halal") it.halal else it.stepFree }) Chip(t(name), id in hotels.kinds) { if (!hotels.kinds.remove(id)) hotels.kinds += id }
            }
        }
    }
    if (hotels.failed) item("failed") { Banner(t(R.string.shop_hotels_failed), side.padding(top = 10.dp), Tone.WARN, action = t(R.string.try_again)) { hotels.again++ } }
    else if (hotels.found == null) items(3) { Loading(side.padding(top = 10.dp).fillMaxWidth().height(104.dp)) }
    else if (hotels.shown.isEmpty()) item("none") { Hint(t(R.string.shop_hotels_none), side.padding(top = 10.dp), live = true) }
    val shown = hotels.shown.let { if (hotels.all) it else it.take(6) }
    items(shown, key = { it.url }) { HotelCard(it, hotels, side.padding(top = 10.dp).animateItem()) { open(it) } }
    item("wider") {
        FlowRow(side.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hotels.shown.size > shown.size) SoftButton(t(R.string.shop_show_all, num(hotels.shown.size)), icon = Icons.Rounded.ExpandMore) { hotels.all = true }
            if (hotels.found != null && hotels.radius < 6000) SoftButton(t(R.string.shop_wider), icon = Icons.Rounded.ZoomOutMap) { hotels.radius = 6000 }
        }
        if (!hotels.found.isNullOrEmpty()) Hint(t(R.string.book_from_map) + " " + t(R.string.search_credit), side.padding(top = 8.dp))
    }
}

@Composable private fun hotelKind(kind: String) = t(when (kind) { "hostel" -> R.string.shop_kind_hostel; "guest_house" -> R.string.shop_kind_guest; "apartment", "chalet" -> R.string.shop_kind_flat; "motel" -> R.string.shop_kind_motel; "resort" -> R.string.shop_kind_resort; else -> R.string.shop_kind_hotel })
@Composable private fun Hotel.away(hotels: Hotels) = if (hotels.stops.isEmpty()) t(R.string.shop_from_center, distance(distance)) else {
    val stop = hotels.stops.minBy { it.place.distance(place) }
    t(R.string.shop_from_stop, distance(stop.place.distance(place)), stop.place.label())
}

/** There are no photos of these hotels that we may show, so the card doesn't pretend: the name leads, a sign says what it is. */
@Composable private fun HotelCard(hotel: Hotel, hotels: Hotels, modifier: Modifier = Modifier, on: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(modifier, onClick, if (on) scheme.secondaryContainer else scheme.surfaceContainerLowest, padding = 14.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(56.dp).background(scheme.primaryContainer, MaterialTheme.shapes.small), Alignment.Center) { Icon(if (hotel.kind == "apartment" || hotel.kind == "chalet") Icons.Rounded.Apartment else Icons.Rounded.Hotel, null, Modifier.size(28.dp), tint = scheme.onPrimaryContainer) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(hotel.place.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    hotel.stars?.let { val said = many(R.plurals.stars, it); Text("★".repeat(it), Modifier.clearAndSetSemantics { contentDescription = said }, color = scheme.tertiary, style = MaterialTheme.typography.labelMedium) }
                    Hint(hotelKind(hotel.kind))
                }
                Hint(hotel.away(hotels))
                if (hotel.halal || hotel.stepFree) FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Marks(hotel) }
            }
        }
    }
}
@Composable private fun Marks(hotel: Hotel) {
    val scheme = MaterialTheme.colorScheme
    if (hotel.halal) Tag(t(R.string.halal_listed), icon = Icons.Rounded.Check, back = scheme.secondaryContainer, front = scheme.onSecondaryContainer)
    if (hotel.stepFree) Tag(t(R.string.step_free_listed), icon = Icons.AutoMirrored.Rounded.Accessible)
}

/** The same hotels on a map that has the whole screen, with the plan's own stops as small dots. */
@Composable private fun HotelMap(hotels: Hotels, close: () -> Unit, open: (Hotel) -> Unit) {
    BackHandler(onBack = close)
    val shown = hotels.shown.take(25)
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var fit by rememberSaveable { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    val labels = shown.mapIndexed { i, _ -> num(i + 1) }
    val picture = remember(shown, labels, hotels.stops) { Picture(shown.mapIndexed { i, hotel -> Pin(hotel.url, hotel.place, labels[i]) } + hotels.stops.map { Pin("stop:${it.id}", it.place, "") }, center = hotels.center) }
    val events = remember { MapEvents({ if (!it.startsWith("stop:")) picked = it }, { }) }
    LaunchedEffect(picked) { shown.indexOfFirst { it.url == picked }.takeIf { it >= 0 }?.let { list.animateScrollToItem(it) } }
    val said = t(R.string.shop_map_of, num(shown.size))
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LocalMapCanvas.current(picture, picked, fit, events, Modifier.fillMaxSize().semantics { contentDescription = said })
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.SpaceBetween) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), onClick = close)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { RoundButton(Icons.Rounded.CenterFocusStrong, t(R.string.map_fit)) { picked = null; fit++ }; Pill(t(R.string.shop_list), icon = Icons.AutoMirrored.Rounded.FormatListBulleted, onClick = close) }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp)) {
            Text(t(R.string.map_credit), Modifier.padding(start = 14.dp, bottom = 4.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.86f)).clickable(role = Role.Button) { context.openPage("https://www.openstreetmap.org/copyright") }.padding(horizontal = 8.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall)
            LazyRow(state = list, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(shown, key = { it.url }) { hotel -> HotelCard(hotel, hotels, Modifier.width(300.dp), hotel.url == picked) { if (picked == hotel.url) open(hotel) else picked = hotel.url } }
            }
        }
    }
}

@Composable private fun HotelChosen(hotels: Hotels, place: Place?, wanted: Wanted, view: TripView?, close: () -> Unit, go: (Offer) -> Unit, booked: () -> Unit) {
    val hotel = hotels.found?.find { it.place == place } ?: return
    val stage = stage()
    val context = LocalContext.current
    val shelf by stage.book.view.collectAsState()
    val kept = if (view != null) view.trip.stops.any { it.place.sameAs(hotel.place) } else (shelf as? Shelf.Open)?.state?.saved.orEmpty().any { it.sameAs(hotel.place) }
    val message = t(R.string.shop_idea_kept)
    Sheet(hotel.place.name, close) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Tag(hotelKind(hotel.kind)); hotel.stars?.let { Tag(many(R.plurals.stars, it), icon = Icons.Rounded.Star) }; Marks(hotel)
        }
        Text(listOf(hotel.away(hotels), hotel.place.area).filter { it.isNotBlank() }.joinToString("\n"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val query = wanted.query(stage.atlas)
        if (query != null) { BigButton(t(R.string.shop_rooms), icon = Icons.Rounded.ArrowOutward) { go(Bookings().hotel(hotel, query)) }; Hint(t(R.string.shop_rooms_text)) }
        if (view?.canEdit != false) SoftButton(t(if (kept) R.string.shop_kept else R.string.shop_keep), Modifier.fillMaxWidth(), enabled = view == null || !kept, icon = if (kept) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder) {
            if (view != null) view.edit(message) { it.putStop(Stop(hotel.place)) } else stage.book.toggleSaved(hotel.place)
        }
        if (view?.canEdit != false) SoftButton(t(R.string.shop_booked_this), Modifier.fillMaxWidth(), icon = Icons.Rounded.Check, onClick = booked)
        hotel.website?.let { WebLink(t(R.string.shop_website), it) }
        hotel.phone?.let { number -> Line(number, detail = t(R.string.shop_call), icon = Icons.Rounded.Call) { context.start(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + number.filter { it.isDigit() || it == '+' }))) } }
        WebLink(t(R.string.google_maps), hotel.place.mapsUrl())
        Hint(t(R.string.book_from_map))
    }
}

/** Puts what was booked into the trip, and asks for the trip first when the search had none. */
@Composable private fun Noting(open: Boolean, view: TripView?, item: ToBook?, need: Need, wanted: Wanted, seller: String, hotel: Place?, close: () -> Unit) {
    if (!open) return
    val stage = stage()
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val trip = view ?: chosen?.let { tripView(it) }
    val kind = when (need) { Need.FLIGHT -> "Flight"; Need.STAY -> "Stay"; Need.TRAIN_BUS -> when (item?.mode) { "Train" -> "Train"; "Ferry" -> "Other"; else -> "Bus" }; Need.ACTIVITY -> "Activity"; else -> "Other" }
    val to = wanted.to
    if (trip != null) {
        // The trip somebody chose just now may have been waiting for exactly this.
        val needs = rememberNeeds(trip.trip)
        val match = item ?: needs.find { it.need == need && it.booked == null && it.date == wanted.start && to != null && Place("", "", it.query.to.lat, it.query.to.lon).distance(to) < 30 }
        val title = hotel?.name ?: match?.title() ?: listOfNotNull(t(needName(need)), to?.cityLabel()).joinToString(" · ")
        ReservationSheet(trip, null, match, Reservation(kind, title, wanted.start, hotel?.area.orEmpty(), if (seller.isEmpty()) "" else t(R.string.shop_booked_with, seller), wanted.end)) { close(); chosen = null }
        return
    }
    val shelf by stage.book.view.collectAsState()
    val state = (shelf as? Shelf.Open)?.state
    val now = Dates.format(LocalDate.now())
    val trips = state?.trips.orEmpty().filter { it.endDate >= now && (state?.links?.get(it.id)?.role ?: "owner") != "viewer" }.sortedBy { it.startDate }
    Sheet(t(R.string.shop_which_trip), close) {
        if (trips.isEmpty()) Hint(t(R.string.shop_no_trip))
        trips.forEach { Line(it.name, detail = dates(it.startDate, it.endDate), icon = Icons.Rounded.Luggage) { chosen = it.id } }
        BigButton(t(R.string.shop_new_trip), icon = Icons.Rounded.Add) { close(); stage.nav.open(Page.NewTrip(to, from = wanted.start, to = wanted.end ?: wanted.start, adults = wanted.adults, children = wanted.children)) }
    }
}
