package app.chhuti.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable private fun ownPhotos(): OwnPhotos { val stage = stage(); return remember(stage.desk) { stage.home.photos(stage.desk) } }

/** One of the traveller's own pictures. [whole] shows all of it instead of filling the space. */
@Composable internal fun OwnPhoto(photo: DayPhoto, modifier: Modifier = Modifier, label: String? = null, edge: Int = 700, whole: Boolean = false) {
    val store = ownPhotos()
    val picture by produceState<ImageBitmap?>(null, photo.id, edge) {
        value = withContext(Dispatchers.IO) {
            val path = store.file(photo).path
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(path, it) }
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = OwnPhotos.sample(maxOf(size.outWidth, size.outHeight), edge) })?.asImageBitmap()
        }
    }
    Box(modifier.background(if (whole) Color.Black else MaterialTheme.colorScheme.surfaceContainerHigh).then(if (label == null) Modifier else Modifier.semantics { contentDescription = label })) {
        picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = if (whole) ContentScale.Fit else ContentScale.Crop) }
    }
}

/** What stays of a trip, day by day: own pictures, stars and words. All of it lives on this phone only. */
@Composable internal fun MemoriesTab(view: TripView) {
    val stage = stage()
    val trip = view.trip
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = ownPhotos()
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    var looking by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableIntStateOf(0) }
    val failed = t(R.string.trip_photo_failed)
    val full = t(R.string.trip_photo_full, OwnPhotos.MOST)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { picked ->
        val date = target
        val room = (OwnPhotos.MOST - trip.photos.size).coerceAtLeast(0)
        if (picked.size > room) stage.say(full)
        val list = picked.take(room)
        busy += list.size
        scope.launch {
            var lost = 0
            list.forEach { uri ->
                try {
                    val photo = withContext(Dispatchers.IO) { store.add(context.applicationContext.contentResolver, uri, date, trip.days.map { it.date }) }
                    view.edit { it.copy(photos = it.photos + photo) }
                } catch (_: IOException) { lost++ }
                busy--
            }
            if (lost > 0) stage.say(failed)
        }
    }
    fun choose(date: String?) { target = date; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    LaunchedEffect(store) { (stage.book.view.value as? Shelf.Open)?.state?.let { state -> withContext(Dispatchers.IO) { store.sweep(state) } } }

    val byDay = remember(trip.photos) { trip.photos.groupBy { it.date } }
    val lost = trip.photos.filter { photo -> trip.days.none { it.date == photo.date } }
    val today = Dates.format(view.today)
    // Days that are still ahead have nothing to remember yet.
    val days = trip.days.withIndex().filter { (_, day) -> day.date <= today || byDay[day.date] != null }
    val wide = Modifier.padding(horizontal = 20.dp)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = LocalRoom.current), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item(key = "top") {
            Column(wide, Arrangement.spacedBy(14.dp)) {
                if (view.phase == Phase.BEFORE && trip.photos.isEmpty()) {
                    if (trip.stops.none { it.stars > 0 }) Prints(3, Modifier.fillMaxWidth().padding(vertical = 10.dp)) { i, m -> trip.stops.getOrNull(i)?.let { PlacePhoto(it.place, m) } ?: CityPhoto(trip.basePlace(), trip.name + i, m) }
                    Text(t(R.string.trip_memories_wait), style = MaterialTheme.typography.headlineSmall)
                    Hint(t(R.string.trip_memories_wait_text))
                } else RecapCard(view)
                BigButton(t(R.string.trip_add_photos), icon = Icons.Rounded.AddPhotoAlternate, busy = busy > 0) { choose(null) }
                Hint(if (busy > 0) many(R.plurals.trip_photos_coming, busy) else t(R.string.trip_photos_private), live = busy > 0)
            }
        }
        if (view.phase != Phase.BEFORE && view.visits.isNotEmpty()) item(key = "stamps") { Stamps(view, wide) }
        items(days, key = { it.value.date }) { (index, day) -> MemoryDay(view, index, day, byDay[day.date].orEmpty(), { looking = it }) { choose(day.date) } }
        if (lost.isNotEmpty()) item(key = "lost") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Section(t(R.string.trip_other_days), wide); Prints(lost, null, { looking = it }) } }
        if (stage.desk.cloud != null) item(key = "album") { Album(view, wide) }
        item(key = "kept") { Column(wide, Arrangement.spacedBy(14.dp)) { KeptJournal(view) } }
    }
    looking?.let { id -> if (trip.photos.any { it.id == id }) Viewer(view, id, store) { looking = null } else looking = null }
}

@Composable private fun Prints(photos: List<DayPhoto>, add: (() -> Unit)?, open: (String) -> Unit) = LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    itemsIndexed(photos, key = { _, photo -> photo.id }) { i, photo ->
        OwnPhoto(photo, Modifier.size(if (photos.size == 1) 236.dp else 156.dp, 176.dp).clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) { open(photo.id) }, t(R.string.trip_photo_number, i + 1))
    }
    if (add != null) item(key = "add") {
        val label = t(R.string.trip_add_day_photo)
        Box(Modifier.size(if (photos.isEmpty()) 120.dp else 76.dp, if (photos.isEmpty()) 76.dp else 176.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(role = Role.Button, onClick = add), Alignment.Center) { Icon(Icons.Rounded.AddAPhoto, label, tint = MaterialTheme.colorScheme.secondary) }
    }
}

@Composable private fun MemoryDay(view: TripView, index: Int, day: DayPlan, photos: List<DayPhoto>, look: (String) -> Unit, add: () -> Unit) {
    val stage = stage()
    val stops = view.trip.stops.filter { it.date == day.date }
    val wide = Modifier.padding(horizontal = 20.dp)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(wide) {
            Hint(t(R.string.day_number, index + 1) + " · " + shortDate(day.date))
            Text(day.title.ifBlank { view.trip.cityOn(day.date)?.label() ?: t(R.string.trip_a_day) }, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        Prints(photos, add, look)
        stops.forEach { stop ->
            Row(wide.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { stage.nav.open(Page.OfStop(view.id, stop.id)) }.heightIn(min = 44.dp).padding(vertical = 4.dp), Arrangement.Center) {
                    Text(stop.place.label(), style = MaterialTheme.typography.titleSmall)
                    if (stop.reflection.isBlank()) Text(t(R.string.trip_write_words), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall) else Text(stop.reflection, style = MaterialTheme.typography.bodyMedium, maxLines = 4)
                }
                Stars(stop) { star -> view.edit { trip -> trip.stops.find { it.id == stop.id }?.let { trip.putStop(it.copy(stars = if (it.stars == star) 0 else star)) } ?: trip } }
            }
        }
    }
}

@Composable private fun Stars(stop: Stop, rate: (Int) -> Unit) = Row {
    for (star in 1..5) Box(Modifier.size(32.dp, 44.dp).clip(MaterialTheme.shapes.extraSmall).clickable(role = Role.RadioButton) { rate(star) }.semantics { selected = star == stop.stars }, Alignment.Center) {
        Icon(if (star <= stop.stars) Icons.Rounded.Star else Icons.Rounded.StarBorder, many(R.plurals.stars, star) + ", " + stop.place.label(), Modifier.size(26.dp), tint = if (star <= stop.stars) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline)
    }
}

/** The countries of this trip as passport stamps. All of them together are on the traveller's world map. */
@Composable private fun Stamps(view: TripView, modifier: Modifier) {
    val stage = stage()
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) { stage.nav.open(Page.World) }.padding(vertical = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        view.visits.distinctBy { it.country }.take(3).forEach { visit -> stage.atlas.country(visit.country)?.let { TripStamp(it.label(), shortDate(visit.first)) } }
        Text(t(R.string.trip_world), Modifier.weight(1f), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelLarge.fitted(1.5f))
        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun TripStamp(country: String, date: String) {
    val ink = MaterialTheme.colorScheme.primary
    Column(Modifier.padding(start = 6.dp, top = 6.dp, bottom = 6.dp).graphicsLayer { rotationZ = -7f }.border(2.dp, ink, MaterialTheme.shapes.small).padding(3.dp).border(1.dp, ink, MaterialTheme.shapes.extraSmall).padding(horizontal = 12.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(country, color = ink, style = MaterialTheme.typography.titleSmall)
        Text(date, color = ink, style = MaterialTheme.typography.labelSmall)
    }
}

/** All pictures large, one beside the other. */
@Composable private fun Viewer(view: TripView, first: String, store: OwnPhotos, close: () -> Unit) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    val trip = view.trip
    val photos = remember(trip.photos) { trip.photos.sortedWith(compareBy({ it.date }, { it.at })) }
    val pages = rememberPagerState(photos.indexOfFirst { it.id == first }.coerceAtLeast(0)) { photos.size }
    var moving by rememberSaveable { mutableStateOf(false) }
    val gone = t(R.string.trip_photo_removed)
    val now = photos.getOrNull(pages.currentPage)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pages, Modifier.fillMaxSize(), key = { photos[it].id }) { page -> OwnPhoto(photos[page], Modifier.fillMaxSize(), t(R.string.trip_photo_number, page + 1), OwnPhotos.EDGE, whole = true) }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            RoundButton(Icons.Rounded.Close, t(R.string.close), onClick = close)
            Text(now?.date?.let { shortDate(it) }.orEmpty(), Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleMedium)
            if (now != null) {
                RoundButton(Icons.Rounded.CalendarMonth, t(R.string.trip_photo_day)) { moving = true }
                RoundButton(Icons.Rounded.DeleteOutline, t(R.string.remove)) { store.release(now); close(); view.edit(gone) { it.copy(photos = it.photos.filterNot { p -> p.id == now.id }) } }
            }
        }
    }
    if (moving && now != null) DaySheetPick(trip, now.date, { moving = false }) { date -> moving = false; view.edit { it.copy(photos = it.photos.map { p -> if (p.id == now.id) p.copy(date = date) else p }) } }
}
