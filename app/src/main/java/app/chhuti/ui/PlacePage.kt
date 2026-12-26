package app.chhuti.ui

import android.text.Html
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.io.IOException

/** The ways to look around a place that people from here ask for first. */
private val firstLooks = listOf(Category.Halal, Category.Prayer, Category.Cafes, Category.Sights, Category.Essentials)

/** One place: what it looks like, why to go, and how. [trip] is the trip somebody came from, so adding needs no question. */
@Composable internal fun PlacePage(place: Place, trip: String?) {
    val stage = stage()
    val atlas = stage.atlas
    val context = LocalContext.current
    val city = remember(place) { atlas.guideFor(place) }
    val point = remember(place) { atlas.pointFor(place) }
    if (city != null && point == null && (place.guide == city.id || place.sameAs(city.place))) { GuidePage(city.id); return }
    val home = remember(point) { point?.let { p -> atlas.guides.find { guide -> guide.places.any { it === p } } } }
    val shot = remember(home, point) { if (home != null && point != null) stage.content.gallery.place("${home.id}/${point.id}") else null }
    // Without a photo of the place itself, credited ones taken close by say more than a coloured tile.
    val around by produceState<List<AreaPhoto>>(emptyList(), place) { if (shot == null) value = try { areaPhotos(place, stage.home.fetch) } catch (_: IOException) { emptyList() } }
    val view = trip?.let { tripView(it) }?.takeIf { it.canEdit }
    val there = view?.trip?.stops.orEmpty().any { it.place.sameAs(place) }
    val name = place.label()
    val bengali = bengali()
    var adding by rememberSaveable { mutableStateOf(false) }
    var looking by rememberSaveable { mutableStateOf<Category?>(null) }
    val area = if (home != null) listOfNotNull(if (bengali) home.nameBn else home.name, atlas.country(home.country)?.let { if (bengali) it.nameBn else it.name }).joinToString(", ") else place.area
    val added = t(R.string.added_to_trip, name)
    val faces = if (shot != null || around.isEmpty()) listOf(Face("own", name) { PlacePhoto(place, it, 960) }) else around.map { photo -> Face(photo.source, photo.title) { UrlPhoto(photo.thumbnail, null, it) { PlacePhoto(place, Modifier.fillMaxSize()) } } }

    Scaffold(bottomBar = {
        BottomAction(t(if (there) R.string.disc_in_trip else R.string.add_to_trip), if (there) Icons.Rounded.Check else Icons.Rounded.Add, enabled = !there) {
            if (view != null) view.edit(added) { it.putStop(Stop(place, minutes = point?.minutes ?: 60)) } else adding = true
        }
    }) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(bottom = inside.calculateBottomPadding()), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "head") {
                PhotoHeader(name, area, faces, stage.nav::back, 420.dp, point?.let { { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { PhotoTag(t(kindName(it.kind)), kindIcon(it.kind)); PhotoTag(t(R.string.about_time, duration(it.minutes)), Icons.Rounded.Schedule) } } }) { SaveRound(place, name) }
            }
            if (shot == null && around.isNotEmpty()) item(key = "nearby") { Hint(t(R.string.photos_note), Modifier.padding(horizontal = 20.dp)) }
            item(key = "do") {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SaveButton(place)
                    SoftButton(t(R.string.google_maps), icon = Icons.Rounded.Map) { context.openPage(place.mapsUrl()) }
                }
            }
            if (point != null) item(key = "tip") { Aside(Icons.Rounded.Lightbulb, t(R.string.disc_tip), if (bengali) point.tipBn else point.tip, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            item(key = "story") { Box(Modifier.padding(horizontal = 20.dp)) { PlaceStory(place) } }
            item(key = "map") { Block(t(R.string.getting_there)) { SmallMap(place, name); WaysThere(place) } }
            item(key = "around") {
                Column(Modifier.padding(vertical = 10.dp)) {
                    Section(t(R.string.disc_around), Modifier.padding(horizontal = 20.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { firstLooks.forEach { Pill(t(categoryName(it)), icon = categoryIcon(it)) { looking = it } } }
                }
            }
            item(key = "tickets") {
                Card(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), gap = 6.dp) {
                    Line(t(R.string.tours), detail = t(R.string.disc_tickets_text), icon = Icons.Rounded.ConfirmationNumber, tint = MaterialTheme.colorScheme.primary) {
                        // The page would look around the trip's own place, so any other one has to be named.
                        val here = home?.place ?: place
                        val planned = trip?.let { stage.book.trip(it) }
                        stage.nav.open(Page.Booking("ACTIVITY", trip, if (planned?.basePlace()?.sameAs(here) == true) null else (planned?.wanted(stage.home.airport, here) ?: Wanted.blank(stage.home.airport).copy(to = here)).item()))
                    }
                    WebLink(t(R.string.disc_tours_named, name), place.toursUrl())
                }
            }
            if (home != null) {
                val others = home.places.filter { it.id != point?.id }.map { it to home.stop(it) }.sortedBy { it.second.distance(place) }.take(8)
                item(key = "more") {
                    Rail(t(R.string.disc_more_in, if (bengali) home.nameBn else home.name), Modifier.padding(top = 8.dp), t(R.string.disc_open_guide), { stage.nav.open(Page.OfGuide(home.id)) }) {
                        items(others, key = { it.first.id }) { (other, stop) ->
                            PhotoCard(other.label(), Modifier.width(168.dp).height(tall(196.dp)), distance(stop.distance(place)), picture = { PlacePhoto(stop, it) }) { stage.nav.open(Page.OfPlace(stop, trip)) }
                        }
                    }
                }
            }
            item(key = "photos") { Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { if (shot != null) PlaceInfo(place) else PlaceListing(place) } }
            item(key = "credits") {
                PhotoCredits(Modifier.padding(horizontal = 20.dp)) { bn ->
                    (if (shot == null && around.isNotEmpty()) around.map { Shown(it.title, note = Credit(it.title, Html.fromHtml(it.artist, Html.FROM_HTML_MODE_COMPACT).toString().trim(), it.license, it.licenseUrl, it.source)) } else listOfNotNull(stage.shownOf(place, bn))) +
                        home?.places.orEmpty().map { home!!.shown(it, stage.content, bn) }
                }
            }
        }
    }
    if (adding) AddToTrip(place) { adding = false }
    looking?.let { first -> NearbySheet(listOf(place), place, trip, null, first) { looking = null } }
}

/** Where it is. The map stands still, so the page scrolls over it, and a tap opens the full one. */
@Composable private fun SmallMap(place: Place, name: String) {
    val context = LocalContext.current
    val picture = remember(place) { Picture(listOf(Pin("place", place, "")), center = place) }
    val said = t(R.string.disc_map_of, name)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(190.dp).lift(MaterialTheme.shapes.medium).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            LocalMapCanvas.current(picture, null, 0, remember { MapEvents({}, {}) }, Modifier.fillMaxSize())
            Box(Modifier.matchParentSize().clickable(role = Role.Button) { context.openPage(place.mapsUrl()) }.semantics { contentDescription = said })
        }
        Text(t(R.string.map_credit), Modifier.clip(MaterialTheme.shapes.extraSmall).clickable(role = Role.Button) { context.openPage("https://www.openstreetmap.org/copyright") }.heightIn(min = 44.dp).wrapContentHeight(Alignment.CenterVertically), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
    }
}
