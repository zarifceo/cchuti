package app.chhuti.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.util.Locale

/** A stop as the map shows it. [label] is written on its pin. */
@Immutable internal data class Pin(val id: String, val place: Place, val label: String)

/** A line between two stops. [streets] when it follows a real route, otherwise it is only the direction. */
@Immutable internal data class Way(val points: List<Pair<Double, Double>>, val streets: Boolean)

@Immutable internal data class Picture(val pins: List<Pin> = emptyList(), val ways: List<Way> = emptyList(), val center: Place? = null)

/** What the map tells the screen. A tapped shop or sight has a name, a held empty spot doesn't. */
internal class MapEvents(val pin: (String) -> Unit, val spot: (Place) -> Unit)

/** Draws a [Picture]. It moves so that everything is visible whenever [fit] changes. Screen tests put a simple one here. */
internal typealias MapCanvas = @Composable (picture: Picture, picked: String?, fit: Int, events: MapEvents, modifier: Modifier) -> Unit
internal val LocalMapCanvas = staticCompositionLocalOf<MapCanvas> { { picture, picked, fit, events, modifier -> StreetMap(picture, picked, fit, events, modifier) } }

@Composable internal fun MapTab(view: TripView, day: Int, pick: (Int) -> Unit) {
    val trip = view.trip
    val stage = stage()
    val context = LocalContext.current
    val index = day.coerceIn(UNPLANNED, trip.days.lastIndex)
    val date = trip.days.getOrNull(index)?.date
    val city = trip.days.getOrNull(index)?.city ?: trip.basePlace()
    val route = remember(trip.stops, date) { if (date == null) trip.stops.sortedBy { it.date.ifEmpty { "~" } } else trip.stops.filter { it.date == date } }
    val legs = if (date == null) emptyList() else rememberLegs(route)
    val plan = if (date == null) emptyList() else timeline(route, legs.toList())
    val labels = route.mapIndexed { i, stop -> if (date != null) num(i + 1) else trip.days.indexOfFirst { it.date == stop.date }.let { if (it < 0) "" else num(it + 1) } }
    val shapes = legs.toList()
    val picture = remember(route, labels, shapes, trip.days, city) {
        val ways = if (date != null) route.zipWithNext().mapIndexed { i, (a, b) -> way(a.place, b.place, shapes.getOrNull(i)) }
            else trip.stays().mapNotNull { it.city }.zipWithNext().map { (a, b) -> way(a, b, null) }
        Picture(route.mapIndexed { i, stop -> Pin(stop.id, stop.place, labels[i]) }, ways, city)
    }
    var picked by rememberSaveable(date) { mutableStateOf<String?>(null) }
    var fit by rememberSaveable { mutableIntStateOf(0) }
    var spot by rememberSaveable { mutableStateOf<Place?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var around by rememberSaveable { mutableStateOf(false) }
    val cards = rememberLazyListState()
    val events = remember(date) { MapEvents({ picked = it }, { spot = it }) }
    LaunchedEffect(picked, route) { route.indexOfFirst { it.id == picked }.takeIf { it >= 0 }?.let { cards.animateScrollToItem(it) } }
    val said = t(R.string.map_of, if (date == null) t(R.string.all_days) else shortDate(date), many(R.plurals.stops, route.size))

    Column(Modifier.fillMaxSize()) {
        DayChips(trip, index, all = true, pick = pick)
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
            LocalMapCanvas.current(picture, picked, fit, events, Modifier.fillMaxSize().semantics { contentDescription = said })
            Column(Modifier.align(Alignment.TopEnd).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RoundButton(Icons.Rounded.CenterFocusStrong, t(R.string.map_fit)) { picked = null; fit++ }
                if (view.canEdit) RoundButton(Icons.Rounded.Add, t(R.string.add_place)) { adding = true }
                if (city != null) RoundButton(Icons.Rounded.NearMe, t(R.string.tool_nearby)) { around = true }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                // The licences of the map data ask for this line, with a way to read more.
                Text(t(R.string.map_credit), Modifier.padding(start = 12.dp, bottom = 6.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.86f))
                    .clickable(role = Role.Button) { context.openPage("https://www.openstreetmap.org/copyright") }.padding(horizontal = 8.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall)
                if (route.isEmpty()) Card(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), gap = 3.dp) {
                    Text(t(R.string.map_empty), style = MaterialTheme.typography.titleSmall)
                    if (view.canEdit) Hint(t(R.string.map_empty_text))
                }
                LazyRow(state = cards, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(route, key = { _, stop -> stop.id }) { i, stop ->
                        val on = stop.id == picked
                        val timed = plan.getOrNull(i)
                        val detail = if (timed != null) clock(timed.arrive) + " · " + duration(stop.minutes) else if (stop.date.isEmpty()) t(R.string.unplanned) else shortDate(stop.date)
                        Surface({ if (on) stage.nav.open(Page.OfStop(trip.id, stop.id)) else picked = stop.id }, Modifier.width(248.dp), shape = MaterialTheme.shapes.medium,
                            color = if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                            contentColor = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface, shadowElevation = 3.dp) {
                            Row(Modifier.heightIn(min = 72.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.size(28.dp).background(if (stop.date.isEmpty()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) {
                                    if (labels[i].isEmpty()) Icon(Icons.Rounded.Bookmark, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.surface)
                                    else Text(labels[i], color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(stop.place.label(), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(detail, style = MaterialTheme.typography.labelMedium)
                                }
                                IconButton({ stage.nav.open(Page.OfStop(trip.id, stop.id)) }) { Icon(Icons.Rounded.ChevronRight, t(R.string.open_named, stop.place.label())) }
                            }
                        }
                    }
                }
            }
        }
    }
    val added = t(R.string.added_to_day)
    fun add(place: Place) = view.edit(added) { it.putStop(Stop(place, date.orEmpty(), minutes = stage.atlas.pointFor(place)?.minutes ?: 60)) }
    if (adding) PlaceSearch(t(R.string.add_place), city, { adding = false }, stage.atlas.guideFor(city)?.stops.orEmpty().filter { idea -> trip.stops.none { it.place.sameAs(idea) } }) { adding = false; add(it) }
    if (around && city != null) NearbySheet((listOf(city) + route.map { it.place }).distinct(), route.find { it.id == picked }?.place ?: city, trip.id, date) { around = false }
    spot?.let { at -> SpotSheet(view, at, date, { spot = null }) { spot = null; add(it) } }
}

private fun way(from: Place, to: Place, leg: Leg?): Way {
    val ends = listOf(from.lat to from.lon) to listOf(to.lat to to.lon)
    return if (leg != null && leg.routed && leg.shape.size > 1) Way(ends.first + leg.shape + ends.second, true) else Way(ends.first + ends.second, false)
}

/** A place somebody pointed at on the map. */
@Composable private fun SpotSheet(view: TripView, spot: Place, date: String?, close: () -> Unit, add: (Place) -> Unit) = Sheet(spot.name.ifBlank { t(R.string.pinned_place) }, close) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(spot.name) }
    val at = "%.5f, %.5f".format(Locale.ROOT, spot.lat, spot.lon)
    val place = spot.copy(name = name.trim().ifBlank { t(R.string.pinned_place) }, area = at)
    Hint(num(at))
    if (view.canEdit) {
        Input(t(R.string.place_name), name, limit = 200, help = if (spot.name.isBlank()) t(R.string.pinned_help) else null) { name = it }
        BigButton(if (date == null) t(R.string.save_place) else t(R.string.add_on, shortDate(date)), icon = Icons.Rounded.Add) { add(place) }
    }
    SoftButton(t(R.string.google_maps), Modifier.fillMaxWidth(), icon = Icons.Rounded.Map) { context.openPage(if (spot.name.isBlank()) place.pinUrl() else place.mapsUrl()) }
    Section(t(R.string.getting_there))
    WaysThere(place)
}

/** Says that the streets are missing without hiding the stops. */
@Composable internal fun BoxScope.NoStreets(shown: Boolean, retry: () -> Unit) {
    AnimatedVisibility(shown, Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 12.dp, end = 70.dp)) {
        Surface(retry, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                Text(t(R.string.map_offline), style = MaterialTheme.typography.bodySmall)
                Text(t(R.string.try_again), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Start)
            }
        }
    }
}
