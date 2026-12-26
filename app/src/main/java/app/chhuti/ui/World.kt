package app.chhuti.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.time.LocalDate

/** Everywhere somebody has been, worked out from their own trips and nothing else. [ahead] are the journeys still to come. */
internal class Been(val stats: TripStats, val stamps: List<StampArt>, val pins: List<GlobePin>, val arcs: List<GlobeArc>, val aheadPins: List<GlobePin>, val aheadArcs: List<GlobeArc>, val visits: List<CityVisit>) {
    val countries = stats.countries.toSet()
    val km get() = stats.flownKm + stats.overlandKm + stats.otherKm
}

/** Null while it is being worked out. */
@Composable internal fun rememberBeen(trips: List<Trip>): Been? {
    val context = LocalContext.current
    val atlas = stage().atlas
    val locale = locale()
    val today = LocalDate.now()
    val been by produceState<Been?>(null, trips, atlas, locale, today) {
        val map = World.region(context.assets)
        value = withContext(Dispatchers.Default) {
            val locate = { place: Place -> map.countryAt(place.lat, place.lon, 0.3f) }
            val bengali = locale.language == "bn"
            val now = Dates.format(today)
            val home = atlas.guide("dhaka")?.place
            val (gone, ahead) = trips.partition { it.startDate <= now }
            fun pins(list: List<Pair<String, Place>>) = list.distinctBy { atlas.guideFor(it.second)?.id ?: plain(it.second.name) }.mapIndexed { i, (_, city) -> GlobePin(atlas.guideFor(city)?.id ?: city.name, city.lat, city.lon, atlas.nameOf(city, bengali), if (i < 14) context.face(atlas.guideFor(city)?.id) else null) }
            val visits = gone.flatMap { it.visited(atlas, today, locate) }.sortedByDescending { it.from }
            Been(tripStats(trips, atlas, today, home, locate), trips.stamps(atlas, bengali, today, locale, locate), pins(visits.map { it.trip to it.city }), gone.flatMap { it.arcs(home, now) }.distinct(),
                pins(ahead.flatMap { trip -> trip.stays().mapNotNull { it.city }.map { trip.id to it } }), ahead.flatMap { it.arcs(home, "9") }.distinct(), visits)
        }
    }
    return been
}

/** From home through the cities reached by [until]. What the plan doesn't say is drawn as a flight only over distances nobody drives. */
private fun Trip.arcs(home: Place?, until: String): List<GlobeArc> {
    val stays = stays().filter { it.city != null && days[it.first].date <= until }
    fun arc(from: Place, to: Place, by: String) = GlobeArc(from.lat, from.lon, to.lat, to.lon, if (by.isBlank() || by == "None") from.distance(to) > 500 else by == "Flight").takeIf { from.distance(to) > 30 }
    return listOfNotNull(home?.let { start -> stays.firstOrNull()?.let { arc(start, it.city!!, it.arriveBy) } }) + stays.zipWithNext { a, b -> arc(a.city!!, b.city!!, b.arriveBy) }.filterNotNull()
}

/** A guide's bundled cover, small enough for a pin. */
private fun Context.face(id: String?): ImageBitmap? = if (id == null) null else try {
    assets.open("destinations/covers/$id.webp").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 }) }?.asImageBitmap()
} catch (_: FileNotFoundException) { null }

/** Big numbers side by side. With large text they stand in two rows. */
@Composable internal fun Numbers(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface, quiet: Color = MaterialTheme.colorScheme.onSurfaceVariant, vararg numbers: Pair<String, String>) {
    val each = if (LocalConfiguration.current.fontScale >= 1.3f) 2 else 4
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = each) {
        numbers.forEach { (value, label) ->
            Column(Modifier.weight(value.length.coerceIn(3, 6).toFloat()).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value, color = color, style = if (numbers.any { it.first.length > 5 }) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, maxLines = 1, softWrap = false)
                Text(label, color = quiet, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            }
        }
    }
}

/** The word that stands under a number. */
@Composable internal fun unit(@androidx.annotation.PluralsRes id: Int, count: Int) = androidx.compose.ui.res.pluralStringResource(id, count)

@Composable internal fun grouped(value: Int): String = num("%,d".format(java.util.Locale.ROOT, value))

@Composable private fun numbers(been: Been): Array<Pair<String, String>> = arrayOf(num(been.stats.countries.size) to unit(R.plurals.home_n_countries, been.stats.countries.size), num(been.stats.cities.size) to unit(R.plurals.home_n_cities, been.stats.cities.size), num(been.stats.days) to unit(R.plurals.home_n_days, been.stats.days), grouped(been.km) to t(R.string.home_km))

@Composable internal fun WorldPage() {
    val stage = stage()
    val shelf by stage.book.view.collectAsState()
    val trips = (shelf as? Shelf.Open)?.state?.trips ?: return
    val been = rememberBeen(trips)
    val globe = rememberGlobeState(20.0, 92.0)
    var ahead by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    val coming = been != null && been.aheadArcs.isNotEmpty()
    // Whoever hasn't been anywhere yet sees where they are going.
    val future = coming && (ahead || been!!.stats.trips == 0)
    val pins = if (been == null) emptyList() else if (future) been.aheadPins else been.pins
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentPadding = PaddingValues(bottom = 40.dp)) {
        item("globe") {
            Box {
                Sky(Modifier.matchParentSize())
                Column(Modifier.statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back)) { stage.nav.back() }
                        Text(t(R.string.home_world), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                        if (been != null && been.stats.trips > 0) RoundButton(Icons.Rounded.Share, t(R.string.home_share_world)) { sharing = true }
                    }
                    Globe(globe, been?.countries.orEmpty(), pins, if (been == null) emptyList() else if (future) been.aheadArcs else been.arcs, onCountry = { iso -> chosen = iso.takeIf { it != chosen } },
                        onPin = { pin -> globe.flyTo(pin.lat, pin.lon, 2.6f) }, modifier = Modifier.fillMaxWidth().height(390.dp), chosen = chosen, scrolls = true)
                    if (coming && been!!.stats.trips > 0) Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(t(R.string.home_been), on = !ahead) { ahead = false }
                        Pill(t(R.string.home_coming), on = ahead) { ahead = true }
                    }
                }
            }
        }
        item("chosen") { AnimatedVisibility(chosen != null) { chosen?.let { Country(it, been, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) } } }
        if (been == null) return@LazyColumn
        if (been.stats.trips == 0) item("none") {
            Column(Modifier.padding(horizontal = 28.dp, vertical = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                Text(t(R.string.home_world_empty), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
                Text(t(R.string.home_world_empty_text), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!coming) BigButton(t(R.string.home_first_go), icon = Icons.Rounded.AutoAwesome) { stage.nav.open(Page.Dream()) }
            }
        } else {
            item("numbers") {
                Card(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), padding = 18.dp) {
                    Numbers(numbers = numbers(been))
                    Hint(t(R.string.home_km_note), Modifier.fillMaxWidth(), align = TextAlign.Center)
                }
            }
            if (been.stamps.isNotEmpty()) item("stamps") {
                Section(t(R.string.home_stamps), Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp))
                StampPage(been.stamps.asReversed().take(30), Modifier.padding(horizontal = 16.dp)) { art -> chosen = art.iso.ifEmpty { null }; been.visits.find { it.from == art.from && it.iso.orEmpty() == art.iso }?.let { globe.flyTo(it.city.lat, it.city.lon, 2.6f) } }
            }
            if (been.stats.years.size > 1) item("years") {
                Rail(t(R.string.home_years), Modifier.padding(top = 16.dp)) {
                    items(been.stats.years, key = { it.year }) { year ->
                        Card(Modifier.width(wide(190.dp)), gap = 4.dp) {
                            Text(num(year.year), style = MaterialTheme.typography.headlineMedium)
                            Text(year.countries.joinToString(" ") { flag(it) }, style = MaterialTheme.typography.titleLarge)
                            Hint(many(R.plurals.home_trips, year.trips) + " · " + many(R.plurals.days, year.days))
                            Hint(t(R.string.kilometres, grouped(year.flownKm + year.overlandKm + year.otherKm)))
                        }
                    }
                }
            }
        }
    }
    if (sharing && been != null) SharePoster(been) { sharing = false }
}

/** A country somebody tapped: when they were there, or what it would take to go. */
@Composable private fun Country(iso: String, been: Been?, modifier: Modifier) {
    val stage = stage()
    val land = stage.atlas.countries.find { it.iso.equals(iso, true) }
    val visits = been?.visits?.filter { it.iso == iso }.orEmpty()
    val rules = stage.content.country(land?.id)
    Card(modifier, if (land != null) ({ stage.nav.open(Page.OfCountry(land.id)) }) else null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(flag(iso), style = MaterialTheme.typography.displaySmall)
            Column(Modifier.weight(1f)) {
                Strong(land?.label() ?: countryName(iso))
                Hint(if (visits.isNotEmpty()) visits.map { it.city }.distinctBy { it.name }.take(4).map { it.label() }.joinToString(", ") + " · " + Dates.show(Dates.parse(visits.first().from), "MMM yyyy", locale())
                    else if (land?.id == HOME_COUNTRY) t(R.string.home_country) else rules?.let { t(R.string.home_not_yet) + " " + t(visaName(it.visa.kind)) } ?: t(R.string.home_not_yet))
            }
            if (land != null) Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The world as one picture to send. It says how much somebody has seen, and nothing about who they are or when they travel next. */
@Composable private fun SharePoster(been: Been, close: () -> Unit) = Sheet(t(R.string.home_share_world), close) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val title = t(R.string.home_world)
    var busy by remember { mutableStateOf(false) }
    val newest = been.pins.firstOrNull()
    val globe = remember { GlobeState(newest?.lat ?: 20.0, newest?.lon ?: 92.0, spin = false) }
    // The words are part of a picture, so they don't follow the phone's text size.
    val density = androidx.compose.ui.platform.LocalDensity.current
    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 1f)) {
        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 340.dp).fillMaxWidth().clip(MaterialTheme.shapes.large).drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }
            .background(Brush.verticalGradient(listOf(Color(0xFF26292B), Color(0xFF101112)))).padding(vertical = 24.dp, horizontal = 18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            Text(title, color = Color.White, style = MaterialTheme.typography.headlineLarge)
            Globe(globe, been.countries, been.pins.map { it.copy(photo = null, label = "") }, been.arcs, modifier = Modifier.fillMaxWidth().height(290.dp), still = true)
            Numbers(color = Color.White, quiet = Color.White.copy(alpha = 0.8f), numbers = numbers(been))
            Text(been.stats.countries.take(24).joinToString(" ") { flag(it) }, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
            Text(t(R.string.art_made), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
        }
    }
    BigButton(t(R.string.art_share), icon = Icons.Rounded.Share, busy = busy, enabled = globe.ready) {
        busy = true
        scope.launch { try { sendPicture(context, layer.toImageBitmap().asAndroidBitmap(), title) } finally { busy = false } }
    }
}

private suspend fun sendPicture(context: Context, picture: android.graphics.Bitmap, title: String) = try {
    // Pictures straight from the screen live in the graphics chip's memory, where they can't be written to a file.
    val file = ShareCards.save(context, picture.copy(android.graphics.Bitmap.Config.ARGB_8888, false), title)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newUri(context.contentResolver, title, uri)
    context.start(Intent.createChooser(send, context.getString(R.string.art_share)))
} catch (_: java.io.IOException) { android.widget.Toast.makeText(context, R.string.art_failed, android.widget.Toast.LENGTH_LONG).show() }
