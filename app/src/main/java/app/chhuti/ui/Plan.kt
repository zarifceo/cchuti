package app.chhuti.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.io.IOException
import java.time.ZoneId
import java.util.UUID

/** The day number that stands for places without a day. */
internal const val UNPLANNED = -1

/** Travel between the stops of a day: what the phone already knows first, then the rest from the routing service. */
@Composable internal fun rememberLegs(route: List<Stop>): List<Leg?> {
    val router = stage().home.router
    val hops = route.zipWithNext { a, b -> Triple(a.place, b.place, b.modeFrom(a)) }
    val legs = remember(hops) { mutableStateListOf<Leg?>().apply { repeat(hops.size) { add(null) } } }
    LaunchedEffect(hops) {
        hops.forEachIndexed { i, (from, to, mode) -> legs[i] = router.saved(from, to, mode) }
        var failures = 0
        hops.forEachIndexed { i, (from, to, mode) ->
            if (legs[i] == null && failures < 2 && from.distance(to) <= Router.MAX_KM) try { legs[i] = router.route(from, to, mode) } catch (_: IOException) { failures++ }
        }
    }
    return legs
}

@Composable internal fun DayChips(trip: Trip, day: Int, all: Boolean = false, pick: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val list = rememberLazyListState(maxOf(0, day))
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(listOf(UNPLANNED) + trip.days.indices) { _, index ->
            val on = index == day
            val stops = trip.stops.count { it.date == (trip.days.getOrNull(index)?.date ?: "") }
            val said = if (index == UNPLANNED) t(if (all) R.string.all_days else R.string.unplanned) else t(R.string.day_number, index + 1) + ", " + shortDate(trip.days[index].date)
            val count = many(R.plurals.stops, if (index == UNPLANNED && all) trip.stops.size else stops)
            Surface({ pick(index) }, Modifier.heightIn(min = 60.dp).widthIn(min = 58.dp).clearAndSetSemantics { contentDescription = "$said, $count"; selected = on; role = Role.Tab; onClick { pick(index); true } },
                shape = MaterialTheme.shapes.small, color = if (on) scheme.secondary else scheme.surfaceContainerLowest, contentColor = if (on) scheme.onSecondary else scheme.onSurface,
                border = if (on) null else androidx.compose.foundation.BorderStroke(1.dp, scheme.outlineVariant)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    if (index == UNPLANNED) { Icon(if (all) Icons.Rounded.Layers else Icons.Rounded.BookmarkBorder, null, Modifier.size(20.dp)); Text(if (all) t(R.string.all_days) else t(R.string.unplanned_short, stops), style = MaterialTheme.typography.labelSmall) }
                    else { Text(Dates.show(Dates.parse(trip.days[index].date), "EEE", locale()), style = MaterialTheme.typography.labelSmall); Text(Dates.show(Dates.parse(trip.days[index].date), "d", locale()), style = MaterialTheme.typography.titleMedium)
                        Box(Modifier.size(5.dp).background(if (stops == 0) androidx.compose.ui.graphics.Color.Transparent else if (on) scheme.onSecondary else scheme.primary, CircleShape)) }
                }
            }
        }
    }
}

@Composable internal fun PlanTab(view: TripView, day: Int, pick: (Int) -> Unit) {
    val trip = view.trip
    val stage = stage()
    val index = day.coerceIn(UNPLANNED, trip.days.lastIndex)
    val date = trip.days.getOrNull(index)?.date.orEmpty()
    val route = trip.stops.filter { it.date == date }
    val city = trip.days.getOrNull(index)?.city ?: trip.basePlace()
    var adding by rememberSaveable { mutableStateOf(false) }
    var around by rememberSaveable { mutableStateOf(false) }
    var ordering by rememberSaveable { mutableStateOf(false) }
    var writing by rememberSaveable { mutableStateOf<String?>(null) }
    var travelling by rememberSaveable { mutableStateOf<String?>(null) }
    val legs = if (index == UNPLANNED) emptyList() else rememberLegs(route)
    val plan = timeline(route, legs.toList())
    val large = LocalConfiguration.current.fontScale > 1.3f
    Column(Modifier.fillMaxSize()) {
        DayChips(trip, index, pick = pick)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 32.dp)) {
            item {
                if (index == UNPLANNED) { Section(t(R.string.unplanned)); Hint(t(R.string.unplanned_text), Modifier.padding(bottom = 8.dp)) }
                else DayHead(view, index) { writing = date }
            }
            if (view.canEdit) item {
                FlowRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton(t(R.string.add_place), icon = Icons.Rounded.Add) { adding = true }
                    if (city != null) SoftButton(t(R.string.tool_nearby), icon = Icons.Rounded.NearMe) { around = true }
                    if (route.size > 2 && index != UNPLANNED) SoftButton(t(R.string.best_order), icon = Icons.Rounded.AutoAwesome) { ordering = true }
                    if (route.size > 1 && index != UNPLANNED) MapsRoute(route)
                }
            }
            if (route.isEmpty()) item {
                Empty(if (index == UNPLANNED) Icons.Rounded.BookmarkBorder else Icons.Rounded.WbSunny, t(if (index == UNPLANNED) R.string.unplanned_empty else R.string.day_empty), t(if (index == UNPLANNED) R.string.unplanned_empty_text else R.string.day_empty_text))
            }
            if (index == UNPLANNED) itemsIndexed(route.sortedByDescending { it.votes.values.sum() }, key = { _, stop -> stop.id }) { _, stop -> StopCard(view, stop, Modifier.padding(vertical = 5.dp)) }
            else itemsIndexed(plan, key = { _, item -> item.stop.id }) { i, item ->
                Column(Modifier.animateItem()) {
                    if (item.leg != null) LegRow(item, if (view.canEdit) ({ travelling = item.stop.id }) else null)
                    // Large text leaves no room for a time beside the card, so it goes above.
                    if (large) Row(Modifier.padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(clock(item.arrive), style = MaterialTheme.typography.titleSmall)
                        Hint(t(if (item.fixed) R.string.time_set else R.string.time_guess))
                    }
                    if (large) StopCard(view, item.stop, Modifier, i, route)
                    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.width(66.dp).padding(top = 12.dp), horizontalAlignment = Alignment.End) {
                            Text(clock(item.arrive), style = MaterialTheme.typography.titleSmall, fontWeight = if (item.fixed) FontWeight.Bold else FontWeight.Normal, color = if (item.fixed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
                            Hint(t(if (item.fixed) R.string.time_set else R.string.time_guess), align = TextAlign.End)
                        }
                        StopCard(view, item.stop, Modifier.weight(1f), i, route)
                    }
                    if (item.late > 0) Banner(t(R.string.late_by, duration(item.late), item.stop.place.label()), Modifier.padding(start = if (large) 0.dp else 76.dp, top = 6.dp), Tone.WARN)
                }
            }
            if (plan.isNotEmpty() && index != UNPLANNED) item {
                val moving = plan.mapNotNull { it.leg }
                if (moving.isNotEmpty()) Hint(t(R.string.day_sum, duration(moving.sumOf { it.minutes }), clock(plan.last().leave)) + if (moving.any { !it.routed }) " " + t(R.string.some_estimates) else "", Modifier.padding(top = 14.dp))
                if (moving.any { it.routed }) Hint(t(R.string.route_credit))
            }
        }
    }
    val saidAdded = t(R.string.added_to_day)
    if (adding) {
        val shelf by stage.book.view.collectAsState()
        val saved = (shelf as? Shelf.Open)?.state?.saved.orEmpty().filter { it.guide == null || '/' in it.guide }.filter { city != null && it.distance(city) < 80 }
        val ideas = (saved + stage.atlas.guideFor(city)?.stops.orEmpty()).filter { idea -> trip.stops.none { it.place.sameAs(idea) } }.distinctBy { it.name }
        PlaceSearch(t(R.string.add_place), city, { adding = false }, ideas) { place ->
            adding = false
            view.edit(saidAdded) { it.putStop(Stop(place, date, minutes = stage.atlas.pointFor(place)?.minutes ?: 60)) }
        }
    }
    if (around && city != null) NearbySheet((listOf(city) + route.map { it.place }).distinct(), route.lastOrNull()?.place ?: city, trip.id, date) { around = false }
    if (ordering) OrderSheet(view, date, route) { ordering = false }
    writing?.let { on -> if (trip.days.any { it.date == on }) DaySheet(view, on) { writing = null } else LaunchedEffect(on) { writing = null } }
    travelling?.let { id -> plan.find { it.stop.id == id }?.let { TravelSheet(view, it) { travelling = null } } ?: run { travelling = null } }
}

@Composable private fun DayHead(view: TripView, index: Int, edit: () -> Unit) {
    val day = view.trip.days[index]
    val city = view.trip.cityOn(day.date)
    val (forecast) = rememberForecast(city.takeIf { day.date in Dates.format(view.today)..Dates.format(view.today.plusDays(15)) })
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).then(if (view.canEdit) Modifier.clickable(role = Role.Button, onClick = edit) else Modifier).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Hint(t(R.string.day_number, index + 1) + " · " + shortDate(day.date) + (city?.let { " · " + it.label() } ?: ""))
            Text(day.title.ifBlank { t(R.string.name_this_day) }, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = if (day.title.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        }
        if (view.canEdit) Icon(Icons.Rounded.Edit, t(R.string.change), Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    forecast?.days?.find { it.date == day.date }?.let { weather ->
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Tag(t(R.string.low_high, weather.low, weather.high) + " " + t(skyName(weather.code)), icon = skyIcon(weather.code))
            if (weather.rain != null && weather.rain >= 40) Tag(t(R.string.percent, weather.rain), icon = Icons.Rounded.Umbrella)
            Dates.minutes(weather.sunset)?.let { Tag(t(R.string.sunset, clock(it)), icon = Icons.Rounded.WbTwilight) }
        }
    }
    if (day.notes.isNotBlank()) Text(day.notes, Modifier.padding(top = 4.dp))
    view.trip.bookings.filter { it.date == day.date }.sortedBy { it.time }.forEach { booking ->
        Line((Dates.minutes(booking.time)?.let { clock(it) + " · " } ?: "") + booking.name, detail = booking.details, icon = bookingIcon(booking.kind))
    }
}

@Composable private fun LegRow(item: TimedStop, change: (() -> Unit)?) {
    val leg = item.leg ?: return
    val words = duration(leg.minutes) + " · " + distance(leg.km) + if (leg.routed) "" else " · " + t(R.string.estimate)
    val icon = when (leg.mode) { "walk" -> Icons.AutoMirrored.Rounded.DirectionsWalk; "flight" -> Icons.Rounded.Flight; else -> Icons.Rounded.DirectionsCar }
    Row(Modifier.fillMaxWidth().padding(start = if (LocalConfiguration.current.fontScale > 1.3f) 0.dp else 64.dp).clip(MaterialTheme.shapes.small).then(if (change != null && leg.mode != "flight") Modifier.clickable(role = Role.Button, onClick = change) else Modifier).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.padding(start = 20.dp).width(2.dp).height(38.dp).background(MaterialTheme.colorScheme.outlineVariant))
        Icon(icon, t(when (leg.mode) { "walk" -> R.string.by_walk; "flight" -> R.string.by_flight; else -> R.string.by_car }), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column {
            Text(words, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (leg.noRoad) Hint(t(R.string.no_road), color = MaterialTheme.colorScheme.tertiary)
            item.leaveBy?.let { Text(t(R.string.leave_by, clock(it)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary) }
        }
    }
}

/** A stop in a list. With [route] it can be moved within its day. */
@Composable private fun StopCard(view: TripView, stop: Stop, modifier: Modifier = Modifier, at: Int = 0, route: List<Stop>? = null) {
    val stage = stage()
    var menu by remember { mutableStateOf(false) }
    var moving by rememberSaveable { mutableStateOf(false) }
    val point = stage.atlas.pointFor(stop.place)
    val removed = t(R.string.stop_removed)
    val moved = t(R.string.stop_moved)
    Card(modifier, { stage.nav.open(Page.OfStop(view.id, stop.id)) }, padding = 12.dp, gap = 4.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(if (point != null) kindIcon(point.kind) else Icons.Rounded.Place, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) { Text(stop.place.label(), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis); Hint(duration(stop.minutes) + if (route == null && stop.place.area.isNotBlank()) " · " + stop.place.area else "") }
            if (view.canEdit) Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, t(R.string.more_for, stop.place.label())) }
                DropdownMenu(menu, { menu = false }) {
                    @Composable fun item(text: Int, action: () -> Unit) = DropdownMenuItem({ Text(t(text)) }, { menu = false; action() })
                    fun swap(with: Int) = view.edit { trip -> trip.replaceDay(stop.date, trip.stops.filter { it.date == stop.date }.let { day -> if (day.map { it.id } == route?.map { it.id }) day.swapped(at, with) else day }).let { it.copy(stops = it.stops.ordered()) } }
                    if (route != null && at > 0) item(R.string.move_earlier) { swap(at - 1) }
                    if (route != null && at < route.lastIndex) item(R.string.move_later) { swap(at + 1) }
                    item(if (route == null) R.string.put_on_day else R.string.move_day) { moving = true }
                    if (route != null) item(R.string.unplan) { view.edit(moved) { it.putStop(stop.copy(date = "", time = "")) } }
                    item(R.string.remove_stop) { view.edit(removed) { trip -> trip.copy(stops = trip.stops.filterNot { it.id == stop.id }) } }
                }
            }
        }
        if (stop.notes.isNotBlank()) Hint(stop.notes.take(160))
        if (view.shared && stop.votes.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            stop.votes.values.count { it > 0 }.takeIf { it > 0 }?.let { n -> val said = t(R.string.vote_yes, n); Tag(num(n), Modifier.clearAndSetSemantics { contentDescription = said }, Icons.Rounded.ThumbUp) }
            stop.votes.values.count { it < 0 }.takeIf { it > 0 }?.let { n -> val said = t(R.string.vote_no, n); Tag(num(n), Modifier.clearAndSetSemantics { contentDescription = said }, Icons.Rounded.ThumbDown) }
        }
        if (stop.stars > 0) { val said = many(R.plurals.stars, stop.stars); Text("★".repeat(stop.stars), Modifier.clearAndSetSemantics { contentDescription = said }, color = MaterialTheme.colorScheme.tertiary) }
    }
    if (moving) DaySheetPick(view.trip, stop.date, { moving = false }) { date -> moving = false; view.edit(moved) { trip -> (trip.stops.find { it.id == stop.id })?.let { trip.putStop(it.copy(date = date, time = "")) } ?: trip } }
}

@Composable private fun DaySheetPick(trip: Trip, now: String, close: () -> Unit, pick: (String) -> Unit) = Sheet(t(R.string.which_day), close) {
    trip.days.forEachIndexed { i, day -> Line(t(R.string.day_number, i + 1) + " · " + shortDate(day.date), detail = day.title.ifBlank { null } ?: trip.cityOn(day.date)?.label(), end = { if (day.date == now) Icon(Icons.Rounded.Check, null) else Hint(many(R.plurals.stops, trip.stops.count { it.date == day.date })) }, selected = day.date == now) { pick(day.date) } }
}

@Composable private fun DaySheet(view: TripView, date: String, close: () -> Unit) = Sheet(t(R.string.day_number, view.trip.days.indexOfFirst { it.date == date } + 1) + " · " + shortDate(date), close) {
    val opened = remember { view.trip }
    val day = opened.days.first { it.date == date }
    var title by rememberSaveable { mutableStateOf(day.title) }
    var notes by rememberSaveable { mutableStateOf(day.notes) }
    Input(t(R.string.day_title), title, limit = 120) { title = it }
    Input(t(R.string.notes_short), notes, lines = 4, limit = 5000) { notes = it }
    BigButton(t(R.string.save_changes)) { view.edit { it.saving(opened, opened.copy(days = opened.days.map { d -> if (d.date == day.date) d.copy(title = title.trim(), notes = notes.trim()) else d })) }; close() }
    Spacer(Modifier.height(80.dp))
}

@Composable private fun TravelSheet(view: TripView, item: TimedStop, close: () -> Unit) = Sheet(t(R.string.way_to, item.stop.place.label()), close) {
    fun choose(by: String) = view.edit { trip -> trip.copy(stops = trip.stops.map { if (it.id == item.stop.id) it.copy(by = by) else it }) }
    WrapChips(listOf("", "walk", "car"), listOf(item.stop.by), single = true, icon = { when (it) { "walk" -> Icons.AutoMirrored.Rounded.DirectionsWalk; "car" -> Icons.Rounded.DirectionsCar; else -> Icons.Rounded.AutoAwesome } },
        label = { t(when (it) { "walk" -> R.string.by_walk; "car" -> R.string.car_or_taxi; else -> R.string.automatic }) }) { choose(it) }
    Hint(t(R.string.travel_note))
    Section(t(R.string.open_in_maps))
    WaysThere(item.stop.place)
}

/** Google Maps takes five stops at a time, so a longer day opens in parts. */
@Composable private fun MapsRoute(route: List<Stop>) {
    val context = LocalContext.current
    var choosing by rememberSaveable { mutableStateOf(false) }
    val parts = if (route.size <= 5) listOf(route) else (0 until route.lastIndex step 4).map { route.subList(it, minOf(it + 5, route.size)) }
    SoftButton(t(R.string.open_route), icon = Icons.Rounded.Directions) { if (parts.size == 1) context.openPage(route.directions()) else choosing = true }
    if (choosing) Sheet(t(R.string.open_route), { choosing = false }) { parts.forEach { part -> Line(part.first().place.label() + " → " + part.last().place.label(), detail = many(R.plurals.stops, part.size), icon = Icons.Rounded.Directions) { context.openPage(part.directions()) } } }
}

@Composable private fun OrderSheet(view: TripView, date: String, route: List<Stop>, close: () -> Unit) = Sheet(t(R.string.best_order), close) {
    val router = stage().home.router
    var locked by rememberSaveable { mutableStateOf(listOf<String>()) }
    val walk = route.zipWithNext { a, b -> b.modeFrom(a) }.all { it == "walk" }
    val stops = route.map { it.place }
    // Kept together with its places: the day can change under the open sheet, and an older table has other rows.
    val table by produceState<Triple<List<Place>, List<List<Double>>, Boolean>?>(null, stops) {
        val places = stops
        val (minutes, real) = try { (if (places.size <= Router.MAX_TABLE) router.matrix(places, if (walk) "walk" else "car") else throw IOException("Too many")) to true }
            catch (_: IOException) { places.map { from -> places.map { to -> if (from === to) 0.0 else guess(if (walk) "walk" else "car", from, to).minutes.toDouble() } } to false }
        value = Triple(places, minutes, real)
    }
    val done = t(R.string.order_changed)
    val (_, minutes, real) = table?.takeIf { it.first == stops } ?: run { LinearProgressIndicator(Modifier.fillMaxWidth()); return@Sheet }
    val kept = route.indices.filter { route[it].id in locked }.toSet()
    val order = remember(minutes, kept) { bestOrder(minutes, kept) }
    fun length(list: List<Int>) = list.zipWithNext { a, b -> minutes[a][b] }.sum().toInt()
    val before = length(route.indices.toList())
    val after = length(order)
    if (after >= before) Banner(t(R.string.order_fine), tone = Tone.GOOD) else Banner(t(R.string.order_saves, duration(before - after), duration(before), duration(after)), tone = Tone.GOOD)
    if (!real) Hint(t(R.string.order_estimate))
    order.forEachIndexed { i, index ->
        val stop = route[index]
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(30.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), Alignment.Center) { Text(num(i + 1), style = MaterialTheme.typography.labelMedium) }
            Text(stop.place.label(), Modifier.weight(1f))
            if (i > 0 && stop.time.isNotEmpty()) Chip(t(R.string.keep_time, clock(Dates.minutes(stop.time) ?: 0)), stop.id in locked) { locked = if (stop.id in locked) locked - stop.id else locked + stop.id }
        }
    }
    Hint(t(R.string.order_text))
    BigButton(t(R.string.use_order), enabled = after < before) {
        view.edit(done) { trip ->
            val day = trip.stops.filter { it.date == date }
            if (day.map { it.id } != route.map { it.id }) trip else trip.replaceDay(date, day.inOrder(order, kept)).let { it.copy(stops = it.stops.ordered()) }
        }
        close()
    }
}

/** Text that is saved while it is typed. */
internal class LiveText(private val typed: MutableState<String>, private val stored: MutableState<String>) {
    val text get() = typed.value
    fun type(value: String, stored: Boolean = true) { typed.value = value; if (stored) this.stored.value = value }
    fun follow(value: String) { if (value != stored.value) { typed.value = value; stored.value = value } }
}

/**
 * Follows the stored text when another phone changes it, so that the next letter typed here doesn't undo that.
 * [current] reads what is stored right now: what this screen was drawn with can be a letter behind.
 */
@Composable internal fun rememberLive(shown: String, current: () -> String?): LiveText {
    val typed = rememberSaveable { mutableStateOf(shown) }
    val stored = rememberSaveable { mutableStateOf(shown) }
    val live = remember { LiveText(typed, stored) }
    LaunchedEffect(shown) { current()?.let(live::follow) }
    return live
}

// One stop

@Composable internal fun StopPage(view: TripView, id: String) {
    val stage = stage()
    val context = LocalContext.current
    val trip = view.trip
    val stop = trip.stops.find { it.id == id }
    if (stop == null) { LaunchedEffect(Unit) { if (stage.nav.top.page == Page.OfStop(trip.id, id)) stage.nav.back() }; return }
    val place = stop.place
    val point = stage.atlas.pointFor(place)
    fun now() = stage.book.trip(trip.id)?.stops?.find { it.id == id }
    val name = rememberLive(place.name) { now()?.place?.name }
    val notes = rememberLive(stop.notes) { now()?.notes }
    var picking by rememberSaveable { mutableStateOf(false) }
    var around by rememberSaveable { mutableStateOf(false) }
    val removed = t(R.string.stop_removed)
    fun edit(change: (Stop) -> Stop) = view.edit { old -> old.stops.find { it.id == id }?.let { old.putStop(change(it)) } ?: old }
    val route = trip.stops.filter { it.date == stop.date && stop.date.isNotEmpty() }
    val plan = timeline(route, rememberLegs(route).toList())
    val at = plan.indexOfFirst { it.stop.id == id }
    Page(place.label(), stage.nav::back, actions = {
        if (view.canEdit) IconButton({ stage.nav.back(); view.edit(removed) { old -> old.copy(stops = old.stops.filterNot { it.id == id }) } }) { Icon(Icons.Rounded.DeleteOutline, t(R.string.remove_stop)) }
    }) {
        if (place.area.isNotBlank()) Hint(place.area)
        if (point != null) Banner(if (bengali()) point.tipBn else point.tip)
        if (view.canEdit) {
            Hint(t(R.string.day))
            Chips(listOf("") + trip.days.map { it.date }, stop.date, label = { if (it.isEmpty()) t(R.string.unplanned) else shortDate(it) }) { date -> edit { it.copy(date = date, time = if (date.isEmpty()) "" else it.time) } }
            if (stop.date.isNotEmpty()) PickField(t(R.string.time), Dates.minutes(stop.time)?.let { clock(it) } ?: t(R.string.time_open), icon = Icons.Rounded.Schedule, onClear = if (stop.time.isEmpty()) null else ({ edit { it.copy(time = "") } })) { picking = true }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(t(R.string.time_there), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                FilledTonalIconButton({ edit { it.copy(minutes = (it.minutes - 15).coerceAtLeast(15)) } }, enabled = stop.minutes > 15) { Icon(Icons.Rounded.Remove, t(R.string.fewer, t(R.string.time_there))) }
                Text(duration(stop.minutes), Modifier.widthIn(min = 86.dp).semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
                FilledTonalIconButton({ edit { it.copy(minutes = (it.minutes + 15).coerceAtMost(720)) } }, enabled = stop.minutes < 720) { Icon(Icons.Rounded.Add, t(R.string.more_of, t(R.string.time_there))) }
            }
        } else Line(if (stop.date.isEmpty()) t(R.string.unplanned) else shortDate(stop.date), detail = listOfNotNull(Dates.minutes(stop.time)?.let { clock(it) }, duration(stop.minutes)).joinToString(" · "), icon = Icons.Rounded.Schedule)
        plan.getOrNull(at)?.let { item ->
            if (item.late > 0) Banner(t(R.string.late_by, duration(item.late), place.label()), tone = Tone.WARN)
            else if (item.leaveBy != null) Hint(t(R.string.leave_by, clock(item.leaveBy)))
        }
        plan.getOrNull(at + 1)?.takeIf { at >= 0 && it.late > 0 }?.let { next -> Banner(t(R.string.late_by, duration(next.late), next.stop.place.label()), tone = Tone.WARN) }
        if (view.shared) Votes(view, stop)
        if (view.canEdit) Input(t(R.string.notes_short), notes.text, lines = 3, limit = 5000, help = t(R.string.stop_notes_help)) { value -> notes.type(value); edit { it.copy(notes = value) } }
        else if (stop.notes.isNotBlank()) Card { Text(stop.notes) }

        Section(t(R.string.getting_there))
        WaysThere(place)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton(t(R.string.google_maps), icon = Icons.Rounded.Map) { context.openPage(place.mapsUrl()) }
            SoftButton(t(R.string.tool_nearby), icon = Icons.Rounded.NearMe) { around = true }
            SoftButton(t(R.string.tours), icon = Icons.Rounded.ConfirmationNumber) { context.openPage(place.toursUrl()) }
            if (stop.date.isNotEmpty()) SoftButton(t(R.string.to_calendar), icon = Icons.Rounded.Event) { context.start(calendarDraft(stop.date, place.name, "${place.lat},${place.lon}", stop.time, stop.minutes, stage.atlas.zoneOf(place))) }
        }
        PlaceInfo(place)
        if (view.shared) Talk(view, stop.id)
        Journal(stop, { now()?.reflection }) { change -> edit(change) }
        if (view.canEdit) {
            Section(t(R.string.details))
            Input(t(R.string.place_name), name.text, limit = 200, error = if (name.text.isBlank()) t(R.string.need_place_name) else null) { value -> name.type(value, stored = value.isNotBlank()); if (value.isNotBlank()) edit { it.copy(place = it.place.copy(name = value)) } }
        }
    }
    if (picking) ClockPicker(stop.time.ifEmpty { plan.getOrNull(at)?.let { Dates.clock(it.arrive) } ?: "10:00" }, { picking = false }) { time -> edit { it.copy(time = time) } }
    if (around) NearbySheet(listOf(place), place, trip.id, stop.date) { around = false }
}

/** The clock at a place, as far as the guides know. Otherwise the phone's own. */
internal fun Atlas.zoneOf(place: Place): ZoneId = runCatching { ZoneId.of((guideFor(place) ?: countryOf(place)?.guides?.minByOrNull { it.place.distance(place) })!!.zone) }.getOrDefault(ZoneId.systemDefault())

/** Stars and a few private lines. They never leave the phone with a shared trip or an export. */
@Composable private fun Journal(stop: Stop, current: () -> String?, edit: ((Stop) -> Stop) -> Unit) {
    val text = rememberLive(stop.reflection, current)
    Section(t(R.string.journal))
    Hint(t(R.string.journal_text))
    Row(Modifier.selectableGroup()) {
        for (star in 1..5) IconButton({ edit { it.copy(stars = if (it.stars == star) 0 else star) } }, Modifier.semantics { selected = star == stop.stars; role = Role.RadioButton }) {
            Icon(if (star <= stop.stars) Icons.Rounded.Star else Icons.Rounded.StarBorder, many(R.plurals.stars, star), Modifier.size(30.dp), tint = MaterialTheme.colorScheme.tertiary)
        }
    }
    Input(t(R.string.journal_label), text.text, lines = 3, limit = 5000) { value -> text.type(value); edit { it.copy(reflection = value) } }
}

@Composable private fun Votes(view: TripView, stop: Stop) {
    val me = view.me ?: return
    fun vote(value: Int) = view.edit { trip -> trip.copy(stops = trip.stops.map { if (it.id == stop.id) it.copy(votes = if (it.votes[me] == value) it.votes - me else it.votes + (me to value)) else it }) }
    val yes = stop.votes.filterValues { it > 0 }.keys
    val no = stop.votes.filterValues { it < 0 }.keys
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(t(R.string.vote_yes, yes.size), stop.votes[me] == 1, Icons.Rounded.ThumbUp, enabled = view.canEdit) { vote(1) }
        Chip(t(R.string.vote_no, no.size), stop.votes[me] == -1, Icons.Rounded.ThumbDown, enabled = view.canEdit) { vote(-1) }
    }
    val names = yes.mapNotNull { view.nameOf(it) }
    if (names.isNotEmpty()) Hint(t(R.string.wanted_by, names.joinToString(", ")))
}

internal fun newId() = UUID.randomUUID().toString()
