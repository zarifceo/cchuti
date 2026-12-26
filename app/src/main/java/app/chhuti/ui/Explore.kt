package app.chhuti.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate

@Composable internal fun SearchBox(hint: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier.fillMaxWidth().lift(CircleShape), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.primary)
            Text(hint, style = MaterialTheme.typography.bodyLarge)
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

/** [inCountry] is for lists of one country, where its name and visa on every card would say nothing new. */
@Composable internal fun GuideCard(guide: Guide, modifier: Modifier = Modifier, height: Dp = 214.dp, inCountry: Boolean = guide.country == HOME_COUNTRY, onClick: (() -> Unit)? = null) {
    val stage = stage()
    val country = stage.atlas.country(guide.country)
    PhotoCard(guide.label(), modifier.height(tall(height)), if (inCountry) guide.line() else country?.let { (flag(it.iso) + " " + it.label()).trim() } ?: guide.countryName, picture = { Cover(guide, it) }, top = {
        guide.state?.let { Tag(t(stateName(it)), Modifier.padding(9.dp), Icons.Rounded.Block, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer) }
            ?: if (!inCountry) VisaTag(guide.country, Modifier.padding(9.dp)) else Unit
    }) { onClick?.invoke() ?: stage.nav.open(Page.OfGuide(guide.id)) }
}

/** A ready-made journey: each stop's picture stands above its dot on the line. */
@Composable internal fun RouteCard(route: GuideRoute, modifier: Modifier = Modifier.width(316.dp)) {
    val stage = stage()
    val stops = route.guides.mapNotNull(stage.atlas::guide)
    Card(modifier, { stage.nav.open(Page.OfRoute(route.id)) }, padding = 0.dp, gap = 0.dp) {
        Row(Modifier.fillMaxWidth().height(138.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) { stops.forEach { Cover(it, Modifier.weight(1f).fillMaxHeight()) } }
        RouteLine(stops.map { it.label() }, Modifier.padding(top = 12.dp))
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(route.label(), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(transportIcon(route.mode), null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.secondary)
                Hint(many(R.plurals.days, route.days) + " · " + t(transportName(route.mode)))
            }
        }
    }
}

/** Stops on a line, in travel order. */
@Composable internal fun RouteLine(names: List<String>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth()) {
        names.forEachIndexed { i, name ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                    val y = center.y
                    if (i > 0) drawLine(scheme.secondary, Offset(0f, y), Offset(center.x, y), 2.5.dp.toPx())
                    if (i < names.lastIndex) drawLine(scheme.secondary, Offset(center.x, y), Offset(size.width, y), 2.5.dp.toPx())
                    drawCircle(if (i == 0) scheme.primary else scheme.secondary, 7.dp.toPx())
                    drawCircle(scheme.surfaceContainerLowest, 3.dp.toPx())
                }
                Text(name, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable internal fun RouteCover(route: GuideRoute, modifier: Modifier) {
    val stage = stage()
    val own = stage.content.credits.containsKey(route.id)
    val first = stage.atlas.guide(route.guides.firstOrNull())
    if (own || first == null) Cover(route.id, route.id, emptyList(), modifier) else Cover(first, modifier)
}

// Who took the pictures

/** A picture on this screen: the bundled cover [cover] when the app has one, otherwise [shot] or the already credited [note]. */
internal class Shown(val name: String, val cover: String? = null, val shot: Shot? = null, val note: Credit? = null)
internal fun Guide.shown(content: Content, bengali: Boolean) = Shown(if (bengali) nameBn else name, id, content.gallery.guide(id))
internal fun Guide.shown(point: GuidePlace, content: Content, bengali: Boolean) = Shown(if (bengali) point.nameBn else point.name, shot = content.gallery.place("$id/${point.id}"))
internal fun DestinationFile.shown(content: Content, bengali: Boolean) = Shown(if (bengali) nameBn else name, shot = content.gallery.country(id))
internal fun Dish.shown(bengali: Boolean) = Shown(if (bengali) nameBn else name, shot = photo)

/** The page that explains a Creative Commons licence, from its short name. Empty for anything else. */
internal fun licenceUrl(name: String): String {
    if (name.startsWith("CC0")) return "https://creativecommons.org/publicdomain/zero/1.0/"
    val (kind, version, land) = Regex("""CC (BY(?:-SA)?) (\d\.\d)(?: ([A-Za-z]{2}))?""").matchEntire(name.trim())?.destructured ?: return ""
    return "https://creativecommons.org/licenses/${kind.lowercase()}/$version/" + if (land.isEmpty()) "" else land.lowercase() + "/"
}

/** What each picture's licence asks us to say. Covers drawn for the app have nobody to name. */
internal fun creditsOf(shown: List<Shown>, bundled: Set<String>, covers: Map<String, Credit>): List<Pair<String, Credit>> = shown.mapNotNull { item ->
    val credit = item.note ?: if (item.cover in bundled) covers[item.cover] else item.shot?.let { Credit(it.f, it.a, it.l, licenceUrl(it.l), it.page) }
    credit?.let { item.name to it }
}.distinctBy { it.second.source.ifEmpty { it.second.title } }

/** One quiet line that opens the makers and licences of every picture on the screen. */
@Composable internal fun PhotoCredits(modifier: Modifier = Modifier, shown: (bengali: Boolean) -> List<Shown>) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { open = true }.heightIn(min = 44.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Hint(t(R.string.disc_credits))
    }
    if (open) Sheet(t(R.string.disc_credits), { open = false }) {
        val stage = stage()
        val context = LocalContext.current
        val bengali = bengali()
        val list by produceState<List<Pair<String, Credit>>?>(null) {
            value = withContext(Dispatchers.IO) { creditsOf(shown(bengali), context.assets.list("destinations/covers").orEmpty().map { it.substringBeforeLast('.') }.toSet(), stage.content.credits) }
        }
        val credits = list ?: return@Sheet
        Hint(t(if (credits.isEmpty()) R.string.disc_credits_none else R.string.disc_credits_text))
        LazyColumn(Modifier.heightIn(max = 560.dp)) {
            items(credits) { (name, credit) ->
                Column(Modifier.padding(vertical = 6.dp)) {
                    Text(name, style = MaterialTheme.typography.titleSmall)
                    WebLink(credit.artist, credit.source)
                    WebLink(credit.license, credit.licenseUrl.ifEmpty { credit.source })
                }
            }
        }
    }
}

// Search

/** [ideas] are shown before anything is typed. Countries are only offered where [onCountry] can open one. */
@Composable internal fun PlaceSearch(title: String, near: Place?, close: () -> Unit, ideas: List<Place> = emptyList(), onCountry: ((String) -> Unit)? = null, pick: (Place) -> Unit) = Sheet(title, close) {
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
    if (onCountry != null) remember(text) { plain(text).let { word -> if (word.length < 2) emptyList() else atlas.countries.filter { plain(it.name).startsWith(word) || plain(it.nameBn).startsWith(word) } } }.forEach { country ->
        SearchLine(country.label(), t(R.string.disc_country), { onCountry(country.id) }) { CountryCover(country, it) }
    }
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
    SearchLine(place.label(), if (place.guide != null && point == null) atlas.countryOf(place)?.label() ?: place.area else place.areaLabel(), onClick) { PlacePhoto(place, it, 330) }
}

@Composable private fun SearchLine(title: String, detail: String, onClick: () -> Unit, picture: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        picture(Modifier.size(58.dp).clip(MaterialTheme.shapes.small))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Hint(detail)
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable internal fun isSaved(place: Place): Boolean {
    val shelf by stage().book.view.collectAsState()
    return (shelf as? Shelf.Open)?.state?.saved.orEmpty().any { it.sameAs(place) }
}

/** The bookmark on a picture. */
@Composable internal fun SaveRound(place: Place, name: String, modifier: Modifier = Modifier) {
    val book = stage().book
    val saved = isSaved(place)
    RoundButton(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, t(if (saved) R.string.remove_saved else R.string.save_named, name), modifier,
        front = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) { book.toggleSaved(place) }
}

@Composable internal fun SaveButton(place: Place, modifier: Modifier = Modifier) {
    val book = stage().book
    val saved = isSaved(place)
    SoftButton(t(if (saved) R.string.saved_already else R.string.save_place), modifier, icon = if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder) { book.toggleSaved(place) }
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

// Saved places

@Composable internal fun SavedPage() {
    val stage = stage()
    val shelf by stage.book.view.collectAsState()
    val saved = (shelf as? Shelf.Open)?.state?.saved.orEmpty()
    var searching by rememberSaveable { mutableStateOf(false) }
    val removed = t(R.string.removed_saved)
    val undo = t(R.string.undo)
    val columns = columns()
    PageFrame(t(R.string.saved_title), stage.nav::back) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(inside), contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp)) {
            if (saved.isEmpty()) item { Box(Modifier.padding(horizontal = 20.dp)) { Empty(Icons.Rounded.BookmarkBorder, t(R.string.saved_empty_title), t(R.string.saved_empty_text), t(R.string.find_place)) { searching = true } } }
            else item { SearchBox(t(R.string.find_place), Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { searching = true } }
            saved.groupBy { stage.atlas.countryOf(it) }.toSortedMap(compareBy({ it == null }, { it?.name })).forEach { (country, places) ->
                item { Section((country?.let { flag(it.iso) + "  " + it.label() } ?: t(R.string.elsewhere)).trim(), Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp)) }
                items(places.chunked(columns)) { row ->
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { place ->
                            PhotoCard(place.label(), Modifier.weight(1f).height(tall(178.dp)), place.areaLabel().takeIf { it.isNotBlank() && it != place.name }, picture = { PlacePhoto(place, it) }, top = {
                                RoundButton(Icons.Rounded.Bookmark, t(R.string.remove_saved, place.label()), Modifier.align(Alignment.TopEnd).padding(6.dp), front = MaterialTheme.colorScheme.primary) {
                                    stage.book.toggleSaved(place); stage.say(removed, undo) { stage.book.toggleSaved(place) }
                                }
                            }) { stage.openPlace(place) }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (saved.isNotEmpty()) item { PhotoCredits(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) { bn -> saved.mapNotNull { stage.shownOf(it, bn) } } }
        }
    }
    if (searching) PlaceSearch(t(R.string.find_place), null, { searching = false }) { searching = false; if (saved.none { old -> old.sameAs(it) }) stage.book.toggleSaved(it) }
}

/** What [PlacePhoto] shows for a place, for its credit. */
internal fun Stage.shownOf(place: Place, bengali: Boolean): Shown? {
    val point = atlas.pointFor(place) ?: return atlas.guideFor(place)?.takeIf { it.id == place.guide || it.place.sameAs(place) }?.shown(content, bengali)
    return atlas.guides.find { guide -> guide.places.any { it === point } }?.shown(point, content, bengali)
}
