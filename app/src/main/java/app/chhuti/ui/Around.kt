package app.chhuti.ui

import android.graphics.BitmapFactory
import android.text.Html
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Accessible
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@Composable internal fun NearbySheet(centers: List<Place>, start: Place, trip: String?, date: String?, close: () -> Unit) = NearbySheet(centers, start, trip, date, Category.Sights, close)

/** What is around a place, from OpenStreetMap. It starts with [first]. Found places go to [trip], or to a day of it when [date] is given. */
@Composable internal fun NearbySheet(centers: List<Place>, start: Place, trip: String?, date: String?, first: Category, close: () -> Unit) = Sheet(t(R.string.tool_nearby), close) {
    val stage = stage()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var center by rememberSaveable { mutableStateOf(start) }
    var category by rememberSaveable { mutableStateOf(first) }
    var radius by rememberSaveable { mutableIntStateOf(1500) }
    var found by remember { mutableStateOf<Pair<NearbyRequest, List<NearbySpot>>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var added by rememberSaveable { mutableStateOf(listOf<String>()) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val view = trip?.let { tripView(it) }
    val request = NearbyRequest(center, category, radius)
    fun look() {
        busy = true
        failed = false
        scope.launch {
            try { found = request to nearbyPlaces(request, stage.home.fetch) } catch (_: IOException) { failed = true; found = null } finally { busy = false }
        }
    }
    if (centers.size > 1) Chips((listOf(center) + centers.take(20)).distinct(), center, label = { it.label() }) { center = it }
    PickField(t(R.string.around_what), center.label(), icon = Icons.Rounded.Place) { choosing = true }
    if (choosing) PlaceSearch(t(R.string.around_what), center, { choosing = false }) { center = it; choosing = false }
    WrapChips(Category.entries, listOf(category), single = true, icon = ::categoryIcon, label = { t(categoryName(it)) }) { category = it }
    WrapChips(NearbyRequest.RADII, listOf(radius), single = true, label = { distance(it / 1000.0) }) { radius = it }
    BigButton(t(R.string.look_around), busy = busy, icon = Icons.Rounded.Search) { look() }
    val google = @Composable { SoftButton(t(R.string.look_google), Modifier.fillMaxWidth(), icon = Icons.Rounded.Map) { context.openPage(center.searchNearUrl(request.words)) } }
    if (failed) { Banner(t(R.string.nearby_failed), tone = Tone.WARN); google() }
    val spots = found?.takeIf { it.first == request }?.second ?: return@Sheet
    if (spots.isEmpty()) { Hint(t(R.string.nearby_empty), live = true); google() } else Hint(many(R.plurals.places_found, spots.size), live = true)
    val message = t(R.string.added_to_day)
    spots.forEach { spot ->
        Card(gap = 4.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.small), Alignment.Center) { Icon(categoryIcon(category), null, tint = MaterialTheme.colorScheme.onSecondaryContainer) }
                Strong(spot.place.name, Modifier.weight(1f))
            }
            Hint(listOf(distance(spot.distance), spot.place.area).filter { it.isNotBlank() }.joinToString(" · "))
            if (spot.hours != null) Hint(t(R.string.hours_listed, spot.hours))
            if (spot.halal || spot.stepFree) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (spot.halal) Tag(t(R.string.halal_listed), icon = Icons.Rounded.Check)
                if (spot.stepFree) Tag(t(R.string.step_free_listed), icon = Icons.AutoMirrored.Rounded.Accessible)
            }
            Row {
                if (view?.canEdit == true) TextButton({
                    view.edit(message) { it.putStop(Stop(spot.place.copy(country = center.country), date.orEmpty())) }
                    added = added + spot.url
                }, enabled = spot.url !in added) { Text(t(if (spot.url in added) R.string.added else R.string.add)) }
                else if (view == null) TextButton({ stage.book.toggleSaved(spot.place); added = added + spot.url }, enabled = spot.url !in added) { Text(t(if (spot.url in added) R.string.saved_already else R.string.save_place)) }
                TextButton({ context.openPage(spot.place.mapsUrl()) }) { Text(t(R.string.google_maps)) }
            }
        }
    }
    if (spots.isNotEmpty()) { Hint(t(R.string.nearby_credit)); google() }
}

/** Photos and, where the build allows it, a Google listing. Nothing is asked until the traveller taps. */
@Composable internal fun PlaceInfo(place: Place) {
    val stage = stage()
    val scope = rememberCoroutineScope()
    var photos by remember(place) { mutableStateOf<List<AreaPhoto>?>(null) }
    var busy by remember(place) { mutableStateOf(false) }
    var failed by remember(place) { mutableStateOf(false) }
    Section(t(R.string.photos_near))
    val list = photos
    if (list == null) {
        SoftButton(t(R.string.load_photos), Modifier.fillMaxWidth(), busy = busy, icon = Icons.Rounded.PhotoLibrary) {
            busy = true
            failed = false
            scope.launch { try { photos = areaPhotos(place, stage.home.fetch) } catch (_: IOException) { failed = true } finally { busy = false } }
        }
        if (failed) Hint(t(R.string.photos_failed), color = MaterialTheme.colorScheme.error, live = true)
    } else if (list.isEmpty()) Hint(t(R.string.no_photos)) else {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.source }) { photo ->
                var broken by remember { mutableStateOf(false) }
                Column(Modifier.width(250.dp)) {
                    if (broken) Box(Modifier.fillMaxWidth().height(170.dp), Alignment.Center) { Hint(t(R.string.photo_broken)) }
                    else WebPicture(photo.thumbnail, photo.title, Modifier.fillMaxWidth().height(170.dp).clip(MaterialTheme.shapes.small)) { broken = true }
                    WebLink(photo.title, photo.source)
                    WebLink(Html.fromHtml(photo.artist, Html.FROM_HTML_MODE_COMPACT).toString().trim() + " · " + photo.license, photo.licenseUrl)
                }
            }
        }
        Hint(t(R.string.photos_note))
    }
    PlaceListing(place)
}

/** Google's entry, only where the build has one. */
@Composable internal fun PlaceListing(place: Place) { if (BuildConfig.LISTINGS && stage().desk.cloud != null) Listing(place) }

/** Google's entry for a place, looked up by the server so that no Google key is in the app. */
@Composable private fun Listing(place: Place) {
    val cloud = stage().desk.cloud ?: return
    val scope = rememberCoroutineScope()
    var data by remember(place) { mutableStateOf<JsonObject?>(null) }
    var busy by remember(place) { mutableStateOf(false) }
    var problem by remember(place) { mutableStateOf<Int?>(null) }
    val listing = data
    if (listing == null) {
        SoftButton(t(R.string.load_listing), Modifier.fillMaxWidth(), busy = busy, icon = Icons.Rounded.Storefront) {
            busy = true
            problem = null
            scope.launch {
                try { data = cloud.signed { listing(it, place) } } catch (e: CancellationException) { throw e }
                catch (e: Exception) { problem = if (e is ServiceError && e.status == 429) R.string.listing_limit else R.string.listing_failed } finally { busy = false }
            }
        }
        Hint(t(R.string.listing_text))
        problem?.let { Hint(t(it), color = MaterialTheme.colorScheme.error, live = true) }
        return
    }
    fun JsonObject.items(key: String) = (get(key) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
    fun JsonObject.words(key: String) = (get(key) as? JsonObject)?.valueOfField("text").orEmpty()
    Card {
        Hint(t(R.string.listing_match))
        Strong(listing.words("displayName"))
        Text(listing.valueOfField("formattedAddress"), style = MaterialTheme.typography.bodySmall)
        val stars = listing.valueOfField("rating")
        if (stars.isNotBlank()) Text("★ " + num(stars) + " · " + t(R.string.ratings_count, num(listing.valueOfField("userRatingCount"))), style = MaterialTheme.typography.titleSmall)
        (listing["image"] as? JsonObject)?.let { image ->
            val picture by produceState<ImageBitmap?>(null, place) { value = googlePhoto(image.valueOfField("url")) }
            picture?.let { Image(it, listing.words("displayName"), Modifier.fillMaxWidth().height(200.dp).clip(MaterialTheme.shapes.small), contentScale = ContentScale.Crop) }
            if (picture != null) image.items("authors").forEach { WebLink(it.valueOfField("displayName"), it.valueOfField("uri")) }
        }
        WebLink(t(R.string.google_maps), listing.valueOfField("googleMapsUri"))
        listing.items("attributions").forEach { WebLink(it.valueOfField("provider"), it.valueOfField("providerUri")) }
        ((listing["regularOpeningHours"] as? JsonObject)?.get("weekdayDescriptions") as? JsonArray)?.forEach { Hint(it.jsonPrimitive.content) }
        if (listing.valueOfField("nationalPhoneNumber").isNotBlank()) Text(listing.valueOfField("nationalPhoneNumber"))
        if (listing.valueOfField("websiteUri").startsWith("https://")) WebLink(t(R.string.website), listing.valueOfField("websiteUri"))
    }
    if (listing.items("reviews").isNotEmpty()) Section(t(R.string.reviews))
    listing.items("reviews").forEach { review ->
        val author = review["authorAttribution"] as? JsonObject ?: return@forEach
        Card(gap = 4.dp) {
            WebLink(author.valueOfField("displayName"), author.valueOfField("uri"))
            Hint("★ " + num(review.valueOfField("rating")) + " · " + review.valueOfField("relativePublishTimeDescription"))
            Text(review.words("text").ifBlank { review.words("originalText") }, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Google's terms don't allow keeping its photos, so this one goes past the picture cache. */
private suspend fun googlePhoto(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
    try {
        val from = URL(url)
        if (from.protocol != "https" || !from.host.endsWith(".googleusercontent.com")) return@withContext null
        val conn = from.openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 7000
            conn.readTimeout = 10_000
            conn.useCaches = false
            conn.inputStream.use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
        } finally { conn.disconnect() }
    } catch (_: IOException) { null }
}

/** The ways to get to a place, opened in Google Maps because it knows the timetables. */
@Composable internal fun WaysThere(place: Place) {
    val context = LocalContext.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SoftButton(t(R.string.transit), icon = Icons.Rounded.DirectionsTransit) { context.openPage(place.directionsUrl("transit")) }
        SoftButton(t(R.string.by_walk), icon = Icons.AutoMirrored.Rounded.DirectionsWalk) { context.openPage(place.directionsUrl("walking")) }
        SoftButton(t(R.string.by_car), icon = Icons.Rounded.DirectionsCar) { context.openPage(place.directionsUrl("driving")) }
    }
}
