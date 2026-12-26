package app.chhuti.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.delay
import java.io.IOException
import java.time.LocalDate

@Composable internal fun ExploreTab() {
    val stage = stage()
    val atlas = stage.atlas
    var theme by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var allCountries by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf<Place?>(null) }
    val today = LocalDate.now()
    val shelf by stage.book.view.collectAsState()
    val next = (shelf as? Shelf.Open)?.state?.trips.orEmpty().filter { Dates.parse(it.endDate) >= today }.minByOrNull { it.startDate }
    val month = today.plusDays(21).monthValue
    val home = atlas.country("bangladesh")

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(t(R.string.explore_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                SearchBox(t(R.string.search_hint)) { searching = true }
            }
        }
        if (next != null) item { NextTrip(next, today, Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) }
        item {
            Surface({ stage.nav.home(Tab.WHERE) }, Modifier.fillMaxWidth().padding(20.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondary, contentColor = MaterialTheme.colorScheme.onSecondary) {
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(t(R.string.where_card_title), style = MaterialTheme.typography.titleLarge)
                        Text(t(R.string.where_card_text), style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(Icons.Rounded.TravelExplore, null, Modifier.size(38.dp))
                }
            }
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(themes.filter { it in atlas.guides.flatMap(Guide::themes) }) { item -> Chip(t(themeName(item)), theme == item, themeIcon(item)) { theme = if (theme == item) null else item } }
            }
        }
        val chosen = theme
        if (chosen != null) {
            val found = atlas.guides.filter { chosen in it.themes }.sortedWith(compareBy({ it.state != null }, { it.themes.indexOf(chosen) }))
            items(found.chunked(2)) { pair ->
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { GuideCard(it, Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        } else {
            guides(atlas.guides.filter { month in it.bestMonths && it.country != home?.id && it.state == null }.shuffled(kotlin.random.Random(today.toEpochDay())).take(12)) { t(R.string.good_in, monthName(month)) }
            if (home != null) guides(home.guides.sortedWith(compareBy({ it.state != null }, { month !in it.bestMonths }))) { t(R.string.in_bangladesh) }
            val routes = atlas.routes
            if (routes.isNotEmpty()) item {
                Section(t(R.string.ready_trips), Modifier.padding(start = 20.dp, end = 12.dp, top = 18.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(routes, key = { it.id }) { RouteCard(it) } }
            }
            for (name in listOf("faith", "beach", "mountains", "city")) {
                val list = atlas.guides.filter { it.themes.take(2).contains(name) && it.country != home?.id && it.state == null }.sortedByDescending { month in it.bestMonths }.take(12)
                if (list.size > 2) guides(list) { t(themeName(name)) }
            }
            item { Section(t(R.string.countries), Modifier.padding(start = 20.dp, end = 12.dp, top = 18.dp), if (atlas.countries.size > 8) t(if (allCountries) R.string.show_less else R.string.show_all) else null) { allCountries = !allCountries } }
            items(if (allCountries) atlas.countries else atlas.countries.filter { stage.content.country(it.id) != null }.take(8), key = { it.id }) { country ->
                val rules = stage.content.country(country.id)
                Line(country.label(), Modifier.padding(horizontal = 20.dp), detail = when {
                    country.id == "bangladesh" -> t(R.string.home_country)
                    rules != null -> t(visaName(rules.visa.kind))
                    else -> t(R.string.no_rules_yet)
                }, end = { Text(flag(country.iso), style = MaterialTheme.typography.headlineMedium) }) { stage.nav.open(Page.OfCountry(country.id)) }
            }
        }
    }
    if (searching) PlaceSearch(t(R.string.search_hint), null, { searching = false }) { place ->
        searching = false
        val guide = place.guide?.let(atlas::guide) ?: atlas.guideFor(place)
        if (guide != null && (place.guide == guide.id || place.sameAs(guide.place))) stage.nav.open(Page.OfGuide(guide.id)) else picked = place
    }
    picked?.let { place -> PlaceSheet(place) { picked = null } }
}

private fun androidx.compose.foundation.lazy.LazyListScope.guides(list: List<Guide>, title: @Composable () -> String) {
    if (list.isEmpty()) return
    item {
        Section(title(), Modifier.padding(start = 20.dp, end = 12.dp, top = 18.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(list, key = { it.id }) { GuideCard(it, Modifier.width(168.dp)) } }
    }
}

@Composable internal fun SearchBox(hint: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier.fillMaxWidth().heightIn(min = 54.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.primary)
            Text(hint, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable private fun NextTrip(trip: Trip, today: LocalDate, modifier: Modifier) {
    val stage = stage()
    Card(modifier, { stage.nav.open(Page.OfTrip(trip.id)) }, padding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Cover(trip, stage.atlas, Modifier.size(66.dp).clip(MaterialTheme.shapes.small))
            Column(Modifier.weight(1f)) {
                Hint(countdown(trip, today), color = MaterialTheme.colorScheme.primary)
                Strong(trip.name, lines = 1)
                Hint(dates(trip.startDate, trip.endDate))
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "In 12 days", "Day 2 of 6" or "Finished". */
@Composable internal fun countdown(trip: Trip, today: LocalDate): String {
    val start = Dates.parse(trip.startDate)
    val left = java.time.temporal.ChronoUnit.DAYS.between(today, start).toInt()
    return when {
        left > 1 -> many(R.plurals.in_days, left)
        left == 1 -> t(R.string.starts_tomorrow)
        today > Dates.parse(trip.endDate) -> t(R.string.finished)
        else -> t(R.string.day_of, 1 - left, trip.days.size)
    }
}

@Composable internal fun GuideCard(guide: Guide, modifier: Modifier = Modifier, height: Dp = 214.dp, onClick: (() -> Unit)? = null) {
    val stage = stage()
    val rules = stage.content.country(guide.country)
    Box(modifier.height(height).clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) { onClick?.invoke() ?: stage.nav.open(Page.OfGuide(guide.id)) }) {
        Cover(guide, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(shade))
        guide.state?.let { Tag(t(stateName(it)), Modifier.align(Alignment.TopStart).padding(9.dp), Icons.Rounded.Block, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer) }
        Column(Modifier.align(Alignment.BottomStart).caption().padding(start = 13.dp, end = 13.dp, bottom = 13.dp)) {
            Text(guide.label(), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stage.atlas.country(guide.country)?.label() ?: guide.countryName, color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            if (rules != null) Text(t(visaName(rules.visa.kind)), color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable internal fun RouteCard(route: GuideRoute, modifier: Modifier = Modifier.width(268.dp)) {
    val stage = stage()
    Box(modifier.height(180.dp).clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) { stage.nav.open(Page.OfRoute(route.id)) }) {
        RouteCover(route, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(shade))
        Column(Modifier.align(Alignment.BottomStart).caption().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
            Text(route.label(), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(many(R.plurals.days, route.days) + " · " + route.guides.mapNotNull { stage.atlas.guide(it) }.map { it.label() }.joinToString(" → "),
                color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable internal fun RouteCover(route: GuideRoute, modifier: Modifier) {
    val stage = stage()
    val own = stage.content.credits.containsKey(route.id) || route.id == "japan-by-rail"
    val first = stage.atlas.guide(route.guides.firstOrNull())
    if (own || first == null) Cover(route.id, route.id, emptyList(), modifier) else Cover(first, modifier)
}

// Search

/** [ideas] are shown before anything is typed. */
@Composable internal fun PlaceSearch(title: String, near: Place?, close: () -> Unit, ideas: List<Place> = emptyList(), pick: (Place) -> Unit) = Sheet(title, close) {
    val stage = stage()
    val atlas = stage.atlas
    var text by rememberSaveable { mutableStateOf("") }
    var world by remember { mutableStateOf<List<Place>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    val known = remember(text) { atlas.search(text) }
    val pin = remember(text) { typedCoordinates(text) }
    LaunchedEffect(text, again) {
        world = null
        failed = false
        busy = text.trim().length >= 3 && pin == null
        if (!busy) return@LaunchedEffect
        delay(500)
        try { world = findPlaces(text, near, atlas, stage.home.fetch).filterNot { found -> known.any { it.sameAs(found) } } } catch (_: IOException) { failed = true } finally { busy = false }
    }
    Input(t(R.string.search_label), text, limit = 120, icon = Icons.Rounded.Search, help = t(R.string.search_help)) { text = it }
    if (pin != null) Line(t(R.string.use_coordinates), detail = pin.name, icon = Icons.Rounded.PinDrop) { pick(pin) }
    if (text.isBlank()) ideas.forEach { place -> PlaceLine(place) { pick(place) } }
    known.forEach { place -> PlaceLine(place) { pick(place) } }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (failed) Banner(t(R.string.search_failed), tone = Tone.WARN, action = t(R.string.try_again)) { again++ }
    val found = world
    if (found != null && found.size + known.size > 0) Hint(many(R.plurals.places_found, found.size + known.size), live = true)
    if (found != null && found.isNotEmpty()) { Hint(t(R.string.worldwide)); found.forEach { place -> PlaceLine(place) { pick(place) } } }
    if (found != null && found.isEmpty() && known.isEmpty()) Hint(t(R.string.search_empty), live = true)
    if (found != null) Hint(t(R.string.search_credit))
    Spacer(Modifier.height(260.dp))
}

@Composable internal fun PlaceLine(place: Place, onClick: () -> Unit) {
    val atlas = stage().atlas
    val point = remember(place) { atlas.point(place) }
    Line(place.label(), detail = if (place.guide != null && point == null) atlas.countryOf(place)?.label() ?: place.area else place.area,
        icon = if (point != null) kindIcon(point.kind) else if (place.guide != null) Icons.Rounded.LocationCity else Icons.Rounded.Place, onClick = onClick)
}

/** A place that isn't a guide: what can be done with it from outside a trip. */
@Composable internal fun PlaceSheet(place: Place, close: () -> Unit) = Sheet(place.label(), close) {
    val stage = stage()
    var adding by rememberSaveable { mutableStateOf(false) }
    if (place.area.isNotBlank()) Hint(place.area)
    SaveButton(place, Modifier.fillMaxWidth())
    SoftButton(t(R.string.add_to_trip), Modifier.fillMaxWidth(), icon = Icons.Rounded.Add) { adding = true }
    BigButton(t(R.string.plan_here), icon = Icons.Rounded.Luggage) { close(); stage.nav.open(Page.NewTrip(place)) }
    PlaceLinks(place)
    if (adding) AddToTrip(place) { adding = false }
}

@Composable internal fun SaveButton(place: Place, modifier: Modifier = Modifier) {
    val stage = stage()
    val shelf by stage.book.view.collectAsState()
    val saved = (shelf as? Shelf.Open)?.state?.saved.orEmpty().any { it.sameAs(place) }
    SoftButton(t(if (saved) R.string.saved_already else R.string.save_place), modifier, icon = if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder) { stage.book.toggleSaved(place) }
}

internal fun TripBook.toggleSaved(place: Place) = edit { state ->
    if (state.saved.any { it.sameAs(place) }) state.copy(saved = state.saved.filterNot { it.sameAs(place) }) else state.copy(saved = listOf(place) + state.saved)
}

/** Puts a place among a trip's unscheduled stops. */
@Composable internal fun AddToTrip(place: Place, close: () -> Unit) = Sheet(t(R.string.add_to_trip), close) {
    val stage = stage()
    val shelf by stage.book.view.collectAsState()
    val state = (shelf as? Shelf.Open)?.state ?: return@Sheet
    val today = Dates.format(LocalDate.now())
    val trips = state.trips.filter { it.endDate >= today && (state.links[it.id]?.role ?: "owner") != "viewer" }.sortedBy { it.startDate }
    val message = t(R.string.added_to_trip, place.label())
    if (trips.isEmpty()) Hint(t(R.string.no_open_trips))
    trips.forEach { trip ->
        Line(trip.name, detail = dates(trip.startDate, trip.endDate), icon = Icons.Rounded.Luggage) { close(); stage.change(trip.id, message) { it.putStop(Stop(place)) } }
    }
    BigButton(t(R.string.new_trip_here), icon = Icons.Rounded.Add) { close(); stage.nav.open(Page.NewTrip(stage.atlas.guide(place.guide)?.place ?: place)) }
}

/** Links that open a place elsewhere. */
@Composable internal fun PlaceLinks(place: Place) {
    val context = LocalContext.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SoftButton(t(R.string.google_maps), icon = Icons.Rounded.Map) { context.openPage(place.mapsUrl()) }
        SoftButton(t(R.string.tours), icon = Icons.Rounded.ConfirmationNumber) { context.openPage(place.toursUrl()) }
    }
}

// Saved places

@Composable internal fun SavedTab() {
    val stage = stage()
    val shelf by stage.book.view.collectAsState()
    val saved = (shelf as? Shelf.Open)?.state?.saved.orEmpty()
    var shown by remember { mutableStateOf<Place?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val removed = t(R.string.removed_saved)
    val undo = t(R.string.undo)
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { Text(t(R.string.saved_title), Modifier.padding(bottom = 10.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge) }
        if (saved.isEmpty()) item { Empty(Icons.Rounded.BookmarkBorder, t(R.string.saved_empty_title), t(R.string.saved_empty_text), t(R.string.find_place)) { searching = true } }
        else item { SearchBox(t(R.string.find_place), Modifier.padding(bottom = 8.dp)) { searching = true } }
        saved.groupBy { stage.atlas.countryOf(it) }.toSortedMap(compareBy({ it == null }, { it?.name })).forEach { (country, places) ->
            item { Section(country?.let { flag(it.iso) + "  " + it.label() } ?: t(R.string.elsewhere), Modifier.padding(top = 10.dp)) }
            items(places) { place ->
                Line(place.label(), detail = if (place.guide != null && '/' !in place.guide) stage.atlas.guide(place.guide)?.line() else place.area,
                    icon = stage.atlas.point(place)?.let { kindIcon(it.kind) } ?: Icons.Rounded.Place, end = {
                        IconButton({ stage.book.toggleSaved(place); stage.say(removed, undo) { stage.book.toggleSaved(place) } }) { Icon(Icons.Rounded.BookmarkRemove, t(R.string.remove_saved, place.label())) }
                    }) { if (place.guide != null && '/' !in place.guide) stage.nav.open(Page.OfGuide(place.guide)) else shown = place }
            }
        }
    }
    shown?.let { PlaceSheet(it) { shown = null } }
    if (searching) PlaceSearch(t(R.string.find_place), null, { searching = false }) { searching = false; if (saved.none { old -> old.sameAs(it) }) stage.book.toggleSaved(it) }
}
