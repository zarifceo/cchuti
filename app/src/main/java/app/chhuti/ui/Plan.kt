package app.chhuti.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.zIndex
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

/** The city of a day is its picture. */
@Composable private fun DayCover(trip: Trip, date: String, modifier: Modifier) =
    CityPhoto(trip.cityOn(date), trip.name, modifier)

/** The days of the trip as small round pictures. A dot below says that something is planned. */
@Composable internal fun DayStrip(trip: Trip, day: Int, pick: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val list = rememberLazyListState(maxOf(0, day))
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        items(listOf(UNPLANNED) + trip.days.indices, key = { it }) { index ->
            val on = index == day
            val date = trip.days.getOrNull(index)?.date.orEmpty()
            val stops = trip.stops.count { it.date == date }
            val said = dayLabel(trip, index, all = false) + ", " + many(R.plurals.stops, stops)
            Column(Modifier.widthIn(min = 62.dp).clip(MaterialTheme.shapes.small).clickable(role = Role.Tab) { pick(index) }.clearAndSetSemantics { contentDescription = said; selected = on; role = Role.Tab; onClick { pick(index); true } }.padding(vertical = 5.dp),
                Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
                Box(Modifier.size(54.dp).then(if (on) Modifier.border(2.5.dp, scheme.primary, CircleShape) else Modifier).padding(5.dp).clip(CircleShape), Alignment.Center) {
                    if (index == UNPLANNED) Box(Modifier.fillMaxSize().background(scheme.tertiaryContainer), Alignment.Center) { Icon(Icons.Rounded.Bookmark, null, Modifier.size(21.dp), tint = scheme.onTertiaryContainer) }
                    else {
                        DayCover(trip, date, Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)), Alignment.Center) { Text(Dates.show(Dates.parse(date), "d", locale()), color = Color.White, style = MaterialTheme.typography.titleMedium.fitted()) }
                    }
                }
                Text(if (index == UNPLANNED) t(R.string.unplanned_short, stops) else Dates.show(Dates.parse(date), "EEE", locale()), style = MaterialTheme.typography.labelMedium, color = if (on) scheme.onSurface else scheme.onSurfaceVariant, fontWeight = if (on) FontWeight.SemiBold else null)
                Box(Modifier.size(5.dp).background(if (stops == 0 || index == UNPLANNED) Color.Transparent else scheme.primary, CircleShape))
            }
        }
    }
}

@Composable private fun dayLabel(trip: Trip, index: Int, all: Boolean) = if (index == UNPLANNED) t(if (all) R.string.all_days else R.string.unplanned) else t(R.string.day_number, index + 1) + ", " + shortDate(trip.days[index].date)

/** The same days as short pills, for lying on a map. */
@Composable internal fun DayPills(trip: Trip, day: Int, modifier: Modifier = Modifier, pick: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val list = rememberLazyListState(maxOf(0, day))
    LazyRow(modifier, list, PaddingValues(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(listOf(UNPLANNED) + trip.days.indices, key = { it }) { index ->
            val on = index == day
            val stops = if (index == UNPLANNED) trip.stops.size else trip.stops.count { it.date == trip.days[index].date }
            val said = dayLabel(trip, index, all = true) + ", " + many(R.plurals.stops, stops)
            Surface({ pick(index) }, Modifier.lift(CircleShape, 8.dp).clearAndSetSemantics { contentDescription = said; selected = on; role = Role.Tab; onClick { pick(index); true } }, shape = CircleShape, color = if (on) scheme.onSurface else scheme.surfaceContainerLowest, contentColor = if (on) scheme.surface else scheme.onSurface) {
                Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 15.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    if (index == UNPLANNED) { Icon(Icons.Rounded.Layers, null, Modifier.size(18.dp)); Text(t(R.string.all_days), style = MaterialTheme.typography.labelLarge) }
                    else Text(Dates.show(Dates.parse(trip.days[index].date), "EEE d", locale()), style = MaterialTheme.typography.labelLarge)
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
    val saidAdded = t(R.string.added_to_day)
    val saidMoved = t(R.string.stop_moved)
    fun add(place: Place) = view.edit(saidAdded) { it.putStop(Stop(place, date, minutes = stage.atlas.pointFor(place)?.minutes ?: 60)) }
    // Near the day's own stops first, so that a tap on + doesn't send anybody across town.
    val ideas = remember(trip.stops, city, date) {
        val middle = route.lastOrNull()?.place ?: city
        stage.atlas.guideFor(city)?.stops.orEmpty().filter { idea -> trip.stops.none { it.place.sameAs(idea) } }.sortedBy { idea -> middle?.distance(idea) ?: 0.0 }
    }
    val waiting = remember(trip.stops, city) { trip.stops.filter { stop -> stop.date.isEmpty() && (city == null || stop.place.distance(city) < 80) }.sortedByDescending { it.votes.values.sum() } }
    val list = rememberLazyListState()
    var held by remember { mutableStateOf<String?>(null) }
    var pulled by remember { mutableFloatStateOf(0f) }

    /** Moves a stop past its neighbours one by one, so that times go over as they do with the menu. */
    fun drop(id: String) {
        val rows = list.layoutInfo.visibleItemsInfo
        val own = rows.find { it.key == id }
        val from = route.indexOfFirst { it.id == id }
        val middle = own?.let { it.offset + it.size / 2 + pulled }
        val to = middle?.let { at -> rows.filter { row -> route.any { it.id == row.key } }.minByOrNull { kotlin.math.abs(it.offset + it.size / 2 - at) } }?.let { row -> route.indexOfFirst { it.id == row.key } } ?: from
        held = null
        pulled = 0f
        if (from < 0 || to == from) return
        view.edit(saidMoved) { old ->
            var now = old.stops.filter { it.date == date }
            if (now.map { it.id } != route.map { it.id }) return@edit old
            var at = from
            while (at != to) { val next = if (to > at) at + 1 else at - 1; now = now.swapped(at, next); at = next }
            old.replaceDay(date, now).let { it.copy(stops = it.stops.ordered()) }
        }
    }
    val wide = Modifier.padding(horizontal = 20.dp)
    Column(Modifier.fillMaxSize()) {
        DayStrip(trip, index, pick)
        LazyColumn(Modifier.weight(1f), list, PaddingValues(top = 8.dp, bottom = LocalRoom.current)) {
            item(key = "head") {
                if (index == UNPLANNED) Column(wide) { Section(t(R.string.unplanned)); Hint(t(R.string.unplanned_text), Modifier.padding(bottom = 8.dp)) }
                else DayHead(view, index, plan, wide) { writing = date }
            }
            if (view.canEdit) item(key = "ways") {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp)) {
                    Pill(t(R.string.add_place), icon = Icons.Rounded.Add, on = true) { adding = true }
                    if (route.size > 2 && index != UNPLANNED) Pill(t(R.string.best_order), icon = Icons.Rounded.Route) { ordering = true }
                    if (city != null) Pill(t(R.string.tool_nearby), icon = Icons.Rounded.NearMe) { around = true }
                    if (route.size > 1 && index != UNPLANNED) MapsRoute(route)
                }
            }
            if (route.isEmpty()) item(key = "empty") {
                Empty(if (index == UNPLANNED) Icons.Rounded.BookmarkBorder else Icons.Rounded.WbSunny, t(if (index == UNPLANNED) R.string.unplanned_empty else R.string.day_empty), t(if (index == UNPLANNED) R.string.unplanned_empty_text else R.string.day_empty_text))
            }
            if (index == UNPLANNED) items(route.sortedByDescending { it.votes.values.sum() }, key = { it.id }) { stop -> StopCard(view, stop, null, wide.padding(vertical = 6.dp)) }
            else itemsIndexed(plan, key = { _, item -> item.stop.id }) { i, item ->
                val mine = held == item.stop.id
                Column((if (mine) Modifier else Modifier.animateItem()).zIndex(if (mine) 1f else 0f).graphicsLayer { if (mine) { translationY = pulled; scaleX = 1.02f; scaleY = 1.02f } }.then(wide)) {
                    if (item.leg != null) LegRow(item, if (view.canEdit) ({ travelling = item.stop.id }) else null)
                    val drag = if (!view.canEdit || route.size < 2) Modifier else Modifier.pointerInput(item.stop.id, route) {
                        detectDragGesturesAfterLongPress({ held = item.stop.id; pulled = 0f }, { drop(item.stop.id) }, { held = null; pulled = 0f }) { change, by -> change.consume(); pulled += by.y }
                    }
                    if (tight()) StopCard(view, item.stop, item, drag, i, route)
                    else Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
                        Thread(i, i < plan.lastIndex)
                        StopCard(view, item.stop, item, Modifier.weight(1f).then(drag), i, route)
                    }
                    if (item.late > 0) Banner(t(R.string.late_by, duration(item.late), item.stop.place.label()), Modifier.padding(start = if (tight()) 0.dp else 42.dp, top = 8.dp), Tone.WARN)
                }
            }
            if (plan.any { it.leg?.routed == true } && index != UNPLANNED) item(key = "credit") { Hint(t(R.string.route_credit), wide.padding(top = 12.dp)) }
            if (view.canEdit && index != UNPLANNED && waiting.isNotEmpty()) item(key = "waiting") {
                Rail(t(R.string.trip_shelf), Modifier.padding(top = 18.dp), t(R.string.show_all), { pick(UNPLANNED) }) {
                    items(waiting, key = { it.id }) { stop -> IdeaCard(stop.place, null, { stage.nav.open(Page.OfStop(trip.id, stop.id)) }) { view.edit(saidAdded) { old -> old.stops.find { it.id == stop.id }?.let { old.putStop(it.copy(date = date, time = "")) } ?: old } } }
                }
            }
            if (view.canEdit && ideas.isNotEmpty()) item(key = "ideas") {
                val from = route.lastOrNull()?.place
                Rail(t(R.string.trip_ideas_near, (route.lastOrNull()?.place ?: city)!!.label()), Modifier.padding(top = 18.dp)) {
                    items(ideas.take(12), key = { it.guide ?: it.name }) { idea -> IdeaCard(idea, from?.let { distance(it.distance(idea)) }, { stage.nav.open(Page.OfPlace(idea, trip.id)) }) { add(idea) } }
                }
            }
        }
    }
    if (adding) {
        val shelf by stage.book.view.collectAsState()
        val saved = (shelf as? Shelf.Open)?.state?.saved.orEmpty().filter { it.guide == null || '/' in it.guide }.filter { city != null && it.distance(city) < 80 }
        PlaceSearch(t(R.string.add_place), city, { adding = false }, (saved + stage.atlas.guideFor(city)?.stops.orEmpty()).filter { idea -> trip.stops.none { it.place.sameAs(idea) } }.distinctBy { it.name }) { place -> adding = false; add(place) }
    }
    if (around && city != null) NearbySheet((listOf(city) + route.map { it.place }).distinct(), route.lastOrNull()?.place ?: city, trip.id, date) { around = false }
    if (ordering) OrderSheet(view, date, route) { ordering = false }
    writing?.let { on -> if (trip.days.any { it.date == on }) DaySheet(view, on) { writing = null } else LaunchedEffect(on) { writing = null } }
    travelling?.let { id -> plan.find { it.stop.id == id }?.let { TravelSheet(view, it) { travelling = null } } ?: run { travelling = null } }
}

/** The line that ties a day together, with the stop's place in it. */
@Composable private fun Thread(at: Int, more: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.width(30.dp).fillMaxHeight().clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.padding(top = 14.dp).size(30.dp).background(scheme.primary, CircleShape), Alignment.Center) { Text(num(at + 1), color = scheme.onPrimary, style = MaterialTheme.typography.labelLarge.fitted()) }
        if (more) Box(Modifier.padding(top = 6.dp).width(2.dp).weight(1f).background(scheme.outlineVariant))
    }
}

/** A place that could join the day: a look at it, and one tap to take it. */
@Composable private fun IdeaCard(place: Place, line: String?, open: () -> Unit, add: () -> Unit) = Box {
    PhotoCard(place.label(), Modifier.size(156.dp, 176.dp), line, picture = { PlacePhoto(place, it) }, onClick = open)
    FilledIconButton(add, Modifier.align(Alignment.TopEnd).padding(8.dp).size(44.dp)) { Icon(Icons.Rounded.Add, t(R.string.trip_add_named, place.label())) }
}

/** The city behind the day, what it is about, its weather and how full it is. */
@Composable private fun DayHead(view: TripView, index: Int, plan: List<TimedStop>, modifier: Modifier, edit: () -> Unit) {
    val trip = view.trip
    val day = trip.days[index]
    val city = trip.cityOn(day.date)
    val (forecast) = rememberForecast(city.takeIf { day.date in Dates.format(view.today)..Dates.format(view.today.plusDays(15)) })
    val weather = forecast?.days?.find { it.date == day.date }
    val shape = MaterialTheme.shapes.large
    Column(modifier, Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 156.dp).lift(shape).clip(shape).then(if (view.canEdit) Modifier.clickable(role = Role.Button, onClick = edit) else Modifier)) {
            DayCover(trip, day.date, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(shade))
            // One under the other, so with large text the card grows and nothing lies on the title.
            Column(Modifier.fillMaxWidth().heightIn(min = 156.dp), Arrangement.SpaceBetween) {
                FlowRow(Modifier.padding(14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(6.dp)) {
                    if (weather != null) {
                        val back = MaterialTheme.colorScheme.surfaceContainerLowest
                        Tag(t(R.string.low_high, weather.low, weather.high) + " " + t(skyName(weather.code)), icon = skyIcon(weather.code), back = back)
                        if (weather.rain != null && weather.rain >= 40) Tag(t(R.string.percent, weather.rain), icon = Icons.Rounded.Umbrella, back = back)
                        Dates.minutes(weather.sunset)?.let { Tag(t(R.string.sunset, clock(it)), icon = Icons.Rounded.WbTwilight, back = back) }
                    }
                }
                Row(Modifier.caption(60.dp * LocalConfiguration.current.fontScale).padding(start = 18.dp, end = 14.dp, bottom = 16.dp), Arrangement.spacedBy(10.dp), Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(t(R.string.day_number, index + 1) + " · " + shortDate(day.date) + (city?.let { " · " + it.label() } ?: ""), color = Color.White, style = MaterialTheme.typography.labelLarge)
                        Text(day.title.ifBlank { t(if (view.canEdit) R.string.name_this_day else R.string.trip_a_day) }, Modifier.semantics { heading() }, color = Color.White, style = MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    if (view.canEdit) Icon(Icons.Rounded.Edit, t(R.string.change), Modifier.padding(bottom = 5.dp).size(20.dp), tint = Color.White)
                }
            }
        }
        if (day.notes.isNotBlank()) Text(day.notes)
        if (plan.isNotEmpty()) {
            val moving = plan.mapNotNull { it.leg }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                @Composable fun fact(icon: ImageVector, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary); Text(text, style = MaterialTheme.typography.labelLarge) }
                fact(Icons.Rounded.Place, many(R.plurals.stops, plan.size))
                if (moving.isNotEmpty()) fact(Icons.Rounded.Route, t(R.string.trip_on_the_way, duration(moving.sumOf { it.minutes })) + if (moving.any { !it.routed }) " · " + t(R.string.estimate) else "")
                fact(Icons.Rounded.Flag, t(R.string.trip_until, clock(plan.last().leave)))
            }
        }
        val bookings = trip.bookings.filter { it.date == day.date }.sortedBy { it.time }
        if (bookings.isNotEmpty()) Card(padding = 2.dp, gap = 0.dp) { bookings.forEach { booking -> Line((Dates.minutes(booking.time)?.let { clock(it) + " · " } ?: "") + booking.name, Modifier.padding(horizontal = 14.dp), booking.details.lineSequence().first(), icon = bookingIcon(booking.kind)) } }
    }
}

@Composable private fun LegRow(item: TimedStop, change: (() -> Unit)?) {
    val leg = item.leg ?: return
    val tight = tight()
    val words = duration(leg.minutes) + " · " + distance(leg.km) + if (leg.routed) "" else " · " + t(R.string.estimate)
    val icon = when (leg.mode) { "walk" -> Icons.AutoMirrored.Rounded.DirectionsWalk; "flight" -> Icons.Rounded.Flight; else -> Icons.Rounded.DirectionsCar }
    val line = MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (!tight) Box(Modifier.width(30.dp).fillMaxHeight(), Alignment.Center) { Box(Modifier.width(2.dp).fillMaxHeight().background(line)) }
        Row(Modifier.clip(CircleShape).then(if (change != null && leg.mode != "flight") Modifier.clickable(role = Role.Button, onClick = change) else Modifier).heightIn(min = 44.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Icon(icon, t(when (leg.mode) { "walk" -> R.string.by_walk; "flight" -> R.string.by_flight; else -> R.string.by_car }), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column {
                Text(words, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (leg.noRoad) Hint(t(R.string.no_road), color = MaterialTheme.colorScheme.tertiary)
                item.leaveBy?.let { Text(t(R.string.leave_by, clock(it)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary) }
            }
        }
    }
}

/** A stop with its picture. With [route] it has its place [at] in a day, with [timed] a time. */
@Composable private fun StopCard(view: TripView, stop: Stop, timed: TimedStop?, modifier: Modifier = Modifier, at: Int = 0, route: List<Stop>? = null) {
    val stage = stage()
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    var moving by rememberSaveable { mutableStateOf(false) }
    var timing by rememberSaveable { mutableStateOf(false) }
    val removed = t(R.string.stop_removed)
    val moved = t(R.string.stop_moved)
    val name = stop.place.label()
    val large = tight()
    fun swap(with: Int) = view.edit { trip -> trip.replaceDay(stop.date, trip.stops.filter { it.date == stop.date }.let { day -> if (day.map { it.id } == route?.map { it.id }) day.swapped(at, with) else day }).let { it.copy(stops = it.stops.ordered()) } }
    val earlier = t(R.string.move_earlier)
    val later = t(R.string.move_later)
    // The same moves as in the menu, for whoever can't see or hold the card.
    val moves = if (!view.canEdit || route == null) emptyList() else listOfNotNull(if (at > 0) CustomAccessibilityAction(earlier) { swap(at - 1); true } else null, if (at < route.lastIndex) CustomAccessibilityAction(later) { swap(at + 1); true } else null)
    Surface({ stage.nav.open(Page.OfStop(view.id, stop.id)) }, modifier.fillMaxWidth().lift(MaterialTheme.shapes.medium, 10.dp).semantics { customActions = moves }, shape = MaterialTheme.shapes.medium, color = scheme.surfaceContainerLowest) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            if (!large) PlacePhoto(stop.place, Modifier.width(96.dp).fillMaxHeight().beside(), 320)
            Column(Modifier.weight(1f).heightIn(min = 104.dp).padding(start = 14.dp, top = 10.dp, bottom = 12.dp), Arrangement.spacedBy(4.dp)) {
                Row {
                    Column(Modifier.weight(1f).padding(top = 5.dp)) {
                        Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (route == null) Hint(listOf(duration(stop.minutes), stop.place.areaLabel()).filter { it.isNotBlank() }.joinToString(" · "))
                    }
                    if (view.canEdit) Box {
                        IconButton({ menu = true }, Modifier.size(44.dp)) { Icon(Icons.Rounded.MoreVert, t(R.string.more_for, name), tint = scheme.onSurfaceVariant) }
                        DropdownMenu(menu, { menu = false }) {
                            @Composable fun item(text: Int, action: () -> Unit) = DropdownMenuItem({ Text(t(text)) }, { menu = false; action() })
                            if (route != null && at > 0) item(R.string.move_earlier) { swap(at - 1) }
                            if (route != null && at < route.lastIndex) item(R.string.move_later) { swap(at + 1) }
                            item(if (route == null) R.string.put_on_day else R.string.move_day) { moving = true }
                            if (route != null) item(R.string.unplan) { view.edit(moved) { it.putStop(stop.copy(date = "", time = "")) } }
                            item(R.string.remove_stop) { view.edit(removed) { trip -> trip.copy(stops = trip.stops.filterNot { it.id == stop.id }) } }
                        }
                    }
                }
                if (stop.notes.isNotBlank()) Text(stop.notes, Modifier.padding(end = 12.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (timed != null) {
                    val told = clock(timed.arrive) + ", " + t(if (timed.fixed) R.string.time_set else R.string.time_guess)
                    FlowRow(Modifier.padding(end = 8.dp), Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        // A set time is solid. A time worked out from the stop before is only said to be about right.
                        Row(Modifier.clip(CircleShape).then(if (view.canEdit) Modifier.clickable(role = Role.Button) { timing = true } else Modifier).heightIn(min = 44.dp).semantics(mergeDescendants = true) { contentDescription = told }, verticalAlignment = Alignment.CenterVertically) {
                            Text(if (timed.fixed) clock(timed.arrive) else t(R.string.trip_about, clock(timed.arrive)), Modifier.clearAndSetSemantics { }.background(if (timed.fixed) scheme.secondaryContainer else Color.Transparent, CircleShape).then(if (timed.fixed) Modifier else Modifier.border(1.dp, scheme.outlineVariant, CircleShape)).padding(horizontal = 11.dp, vertical = 5.dp),
                                color = if (timed.fixed) scheme.onSecondaryContainer else scheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                        }
                        Hint(duration(stop.minutes))
                    }
                }
                Marks(view, stop)
            }
        }
    }
    if (moving) DaySheetPick(view.trip, stop.date, { moving = false }) { date -> moving = false; view.edit(moved) { trip -> (trip.stops.find { it.id == stop.id })?.let { trip.putStop(it.copy(date = date, time = "")) } ?: trip } }
    if (timing) ClockPicker(stop.time.ifEmpty { timed?.let { Dates.clock(it.arrive) } ?: "10:00" }, { timing = false }) { time -> view.edit { trip -> trip.stops.find { it.id == stop.id }?.let { trip.putStop(it.copy(time = time)) } ?: trip } }
}

/** What the group thinks of a stop, and the traveller's own stars. A thumb up is one tap. */
@Composable private fun Marks(view: TripView, stop: Stop) {
    val me = view.me
    val yes = stop.votes.values.count { it > 0 }
    val no = stop.votes.values.count { it < 0 }
    val words = view.trip.comments.count { it.about == stop.id }
    val scheme = MaterialTheme.colorScheme
    if (!view.shared && stop.stars == 0) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (view.shared && me != null) {
            val mine = stop.votes[me] == 1
            val said = t(R.string.vote_yes, yes)
            fun vote() = view.edit { trip -> trip.copy(stops = trip.stops.map { if (it.id == stop.id) it.copy(votes = if (mine) it.votes - me else it.votes + (me to 1)) else it }) }
            Row(Modifier.clip(CircleShape).clickable(view.canEdit) { vote() }.clearAndSetSemantics { contentDescription = said; toggleableState = ToggleableState(mine); role = Role.Checkbox; if (view.canEdit) onClick { vote(); true } }.heightIn(min = 44.dp).padding(end = 6.dp),
                Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Icon(if (mine) Icons.Rounded.ThumbUp else Icons.Outlined.ThumbUp, null, Modifier.size(18.dp), tint = if (mine) scheme.primary else scheme.onSurfaceVariant); Text(num(yes), style = MaterialTheme.typography.labelLarge) }
        }
        @Composable fun mark(icon: ImageVector, count: Int, said: String) = Tag(num(count), Modifier.clearAndSetSemantics { contentDescription = said }, icon)
        if (no > 0) mark(Icons.Rounded.ThumbDown, no, t(R.string.vote_no, no))
        if (words > 0) mark(Icons.Rounded.ChatBubbleOutline, words, many(R.plurals.trip_comments, words))
        if (stop.stars > 0) { val said = many(R.plurals.stars, stop.stars); Text("★".repeat(stop.stars), Modifier.clearAndSetSemantics { contentDescription = said }, color = scheme.tertiary) }
    }
}

@Composable internal fun DaySheetPick(trip: Trip, now: String, close: () -> Unit, pick: (String) -> Unit) = Sheet(t(R.string.which_day), close) {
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
    Pill(t(R.string.open_route), icon = Icons.Rounded.Directions) { if (parts.size == 1) context.openPage(route.directions()) else choosing = true }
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
        PlacePhoto(place, Modifier.fillMaxWidth().height(if (tight()) 140.dp else 210.dp).lift(MaterialTheme.shapes.large).clip(MaterialTheme.shapes.large), 960)
        place.areaLabel().let { if (it.isNotBlank()) Hint(it) }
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
