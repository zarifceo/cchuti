package app.chhuti

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

import java.time.LocalTime
import java.time.temporal.ChronoUnit

internal fun String.shortDate() = Dates.parse(this).format(DateTimeFormatter.ofPattern("EEE d MMM"))
internal fun Double.distanceText() = if (this < 1) "${(1000*this).toInt()} m" else "%.1f km".format(this)

@Composable
fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(rounded).background(ChhutiWash).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun TripHomeScreen(trip: Trip, country: CountryFile?, onBack: () -> Unit, onEdit: () -> Unit,
                   onDestinations: () -> Unit, onDay: (String) -> Unit, onCosts: () -> Unit, onChange: (Trip) -> Unit) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(4) }
    var day by rememberSaveable { mutableIntStateOf(0) }
    var all by rememberSaveable { mutableStateOf(false) }
    val saved = day < 0
    val current = if (saved) null else trip.days.getOrNull(day) ?: trip.days.firstOrNull()
    val date = current?.date.orEmpty()
    val route = trip.stops.filter { it.date == date }
    var editing by rememberSaveable { mutableStateOf<Stop?>(null) }
    var search by rememberSaveable { mutableStateOf(false) }
    var explore by rememberSaveable { mutableStateOf(false) }
    var optimize by remember { mutableStateOf<List<Stop>?>(null) }
    val base = current?.city ?: trip.basePlace()
    val select: (Place) -> Unit = { place ->
        search = false
        editing = Stop(place, if (tab == 1 && all) "" else date)
    }
    BackHandler(tab != 4) { tab = 4 }
    Scaffold(bottomBar = {
        Nav(listOf("Overview", "Itinerary", "Map", "Budget", "Details"),
            listOf(Icons.Outlined.Dashboard, Icons.Outlined.Route, Icons.Outlined.Map, Icons.Outlined.AccountBalanceWallet, Icons.Outlined.Inventory2),
            (tab+1)%5) { tab = (it+4)%5 }
    }) { inset ->
        Column(Modifier.padding(inset).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(5.dp),verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                Column(Modifier.weight(1f)) {
                    Text(trip.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Caption("${trip.days.size} days  ·  ${trip.travellers.size} travellers")
                }
                IconButton(onEdit) { Icon(Icons.Outlined.Edit, "Edit trip") }
                IconButton({ ExportTrip.share(context, trip, country) }) { Icon(Icons.Outlined.IosShare, "Export trip", tint = pine) }
            }
            if (tab <= 1) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (tab == 1) FilterChip(selected = all, onClick = { all = !all }, label = { Text("All days") })
                    (listOf("Saved") + trip.days.mapIndexed { i, _ -> "Day ${i+1}" }).forEachIndexed { i, title ->
                        val active = if (tab == 1 && all) false else if (saved) i == 0 else i == trip.days.indexOf(current)+1
                        Column(Modifier.clip(RoundedCornerShape(14.dp)).background(if (active) pine else ChhutiWash)
                            .clickable { all = false; day = i-1 }.padding(13.dp,9.dp)) {
                            Text(title, color = if (active) Color.White else ChhutiInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Caption(if (i==0) "${routeCount(trip)} places" else trip.days[i-1].date.shortDate(),
                                if (active) pale else ChhutiMuted)
                        }
                    }
                }
            }
            if (tab == 1) {
                val pins = if (all) trip.stops.filter { it.date.isNotEmpty() }.sortedBy { it.date } else route
                RouteMap(pins, base, { editing = it }, select, { search = true }, { explore = true })
            } else key(tab, date) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (tab) {
                        4 -> Overview(trip, country, { day = it; tab = 0 }, onChange)
                        0 -> {
                            trip.bookings.filter { it.date == date }.forEach {
                                Panel { Caption(it.kind, pine); Text(it.name); Caption(it.details) }
                            }
                            if (current != null) {
                                Box(Modifier.fillMaxWidth().height(126.dp).clip(rounded).clickable { onDay(date) }) {
                                    Poster(base?.guideIndex() ?: -1, Modifier.matchParentSize())
                                    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0xDA052525),Color.Transparent))))
                                    Column(Modifier.align(Alignment.CenterStart).padding(16.dp)) {
                                        Text(current.date.shortDate().uppercase(), color = Color.White, fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp, letterSpacing = 1.sp)
                                        Text(current.title.ifBlank { base?.name ?: "Day plan" }, color = Color.White,
                                            fontWeight = FontWeight.Bold, fontSize = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(if (current.title.isBlank()) "Add the day’s plan" else "Edit day notes",
                                            color = Color.White, fontSize = 13.sp)
                                    }
                                }
                                if (current.notes.isNotBlank()) Text(current.notes)
                            } else Caption("Collect places here, then tap one to schedule it.")
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Heading(if (saved) "Saved places" else "Your route", Modifier.weight(1f))
                                if (!saved && route.size > 2) TextButton({ optimize = route.shorterRoute() }) {
                                    Icon(Icons.Outlined.AutoAwesome,null,Modifier.size(17.dp))
                                    Text(" Optimize")
                                }
                            }
                            if (route.isNotEmpty() && !saved) {
                                Caption("${route.size} stops  ·  ${route.sumOf { it.minutes }} min at places  ·  ${route.km().distanceText()} direct")
                            }
                            route.forEachIndexed { i, stop ->
                                val previous = route.getOrNull(i-1)
                                if (previous != null && !saved) {
                                    Caption("     ↳   ${previous.place.distance(stop.place).distanceText()} straight line")
                                }
                                StopCard(stop, i, !saved, { editing = stop }) { delta ->
                                    val order = route.toMutableList()
                                    order.add(i+delta, order.removeAt(i))
                                    onChange(trip.replaceDay(date, route.withOrder(order)))
                                }
                            }
                            DiscoverButton { explore = true }
                            PrimaryButton(if (saved) "Save a place" else "Add a stop") { search = true }
                            if (!saved && route.size in 2..5) {
                                OutlinedButton({ context.openOfficialPage(route.directions()) }, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Outlined.Directions, null)
                                    Text("  Get directions in Maps")
                                }
                            }
                            if (!saved) {
                                val wish = trip.stops.filter { it.date.isEmpty() }
                                if (wish.isNotEmpty()) {
                                    Heading("From saved places")
                                    wish.forEach { stop -> PlaceRow(stop.place) { editing = stop.copy(date = date) } }
                                }
                            }
                            val nearby = guides.getOrNull(base?.guideIndex() ?: -1)?.highlights.orEmpty()
                                .filterNot { p -> trip.stops.any { it.place == p } }
                            if (nearby.isNotEmpty()) {
                                Heading("Highlights in ${base?.name}")
                                nearby.forEach { PlaceRow(it) { select(it) } }
                            }
                        }
                        2 -> Budget(trip, country, onCosts)
                        3 -> Organizer(trip, country, onDestinations, onChange)
                    }
                }
            }
        }
    }
    if (explore) {
        val anchors = if (tab == 1 && all) trip.days.mapNotNull { it.city ?: trip.basePlace() } + trip.stops.map { it.place }
            else listOfNotNull(base) + route.map { it.place }
        NearbySheet(anchors, { explore = false }, "Choose place") {
            explore = false
            select(it)
        }
    }
    if (search) PlaceSearch(route.lastOrNull()?.place ?: base, { search = false }, select)
    editing?.let { stop ->
        StopEditor(trip, stop, { editing = null }, { changed ->
            onChange(trip.putStop(changed))
            day = trip.days.indexOfFirst { it.date == changed.date }
            editing = null
        }, {
            onChange(trip.copy(stops = trip.stops.filterNot { it.id == stop.id }))
            editing = null
        })
    }
    optimize?.let { sorted ->
        val shorter = sorted.km() < route.km() - 0.001
        AlertDialog(onDismissRequest = { optimize = null }, title = { Text(if (shorter) "Shorten your route?" else "Keep this order") },
            text = { Text(if (shorter) "${route.km().distanceText()} → ${sorted.km().distanceText()} straight line. Times stay in their slots. Check transport and opening hours.\n\n" +
                sorted.joinToString(" → ") { it.place.name } else "No shorter order found from your first stop.") },
            confirmButton = { TextButton({ if (shorter) onChange(trip.replaceDay(date, sorted)); optimize = null }) { Text(if (shorter) "Reorder" else "Done") } },
            dismissButton = { if (shorter) TextButton({ optimize = null }) { Text("Cancel") } })
    }
}

private fun routeCount(trip: Trip) = trip.stops.count { it.date.isBlank() }

@Composable
private fun StopCard(stop: Stop, index: Int, scheduled: Boolean, edit: () -> Unit, move: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(rounded).border(1.dp, ChhutiLine, rounded).clickable(onClick = edit)
        .padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(34.dp).background(pine,CircleShape),contentAlignment = Alignment.Center) {
            Text("${index+1}", color = Color.White, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            if (scheduled) Caption("${stop.time.ifBlank { "Any time" }}  ·  ${stop.minutes} min", pine)
            Text(stop.place.name, fontWeight = FontWeight.Bold)
            Caption(stop.notes.ifBlank { stop.place.area })
            if (stop.stars in 1..5) Caption("My rating · " + "★".repeat(stop.stars),pine)
        }
        if (index > 0 && scheduled) IconButton({ move(-1) }) { Icon(Icons.Outlined.ArrowUpward, "Move earlier") }
        else Icon(Icons.Outlined.ChevronRight, null, tint = ChhutiMuted)
    }
}

@Composable
private fun StopEditor(trip: Trip, stop: Stop, close: () -> Unit, save: (Stop) -> Unit, delete: () -> Unit) {
    val context = LocalContext.current
    var date by rememberSaveable { mutableStateOf(stop.date) }
    var time by rememberSaveable { mutableStateOf(stop.time) }
    var minutes by rememberSaveable { mutableStateOf(stop.minutes.toString()) }
    var notes by rememberSaveable { mutableStateOf(stop.notes) }
    var title by rememberSaveable { mutableStateOf(stop.place.name) }
    var stars by rememberSaveable { mutableIntStateOf(stop.stars) }
    var reflection by rememberSaveable { mutableStateOf(stop.reflection) }
    var journaling by rememberSaveable { mutableStateOf(stars > 0 || reflection.isNotBlank()) }
    val existing = trip.stops.any { it.id == stop.id }
    Sheet(if (existing) "Edit stop" else "Add place", close) {
        Field("Place name", title) { title = it }
        Caption(stop.place.area)
        ListingButton(stop.place)
        Text("When", fontWeight = FontWeight.Bold)
        ChoiceIndex(listOf("Saved") + trip.days.map { it.date.shortDate() },
            trip.days.indexOfFirst { it.date == date } + 1) { date = trip.days.getOrNull(it-1)?.date.orEmpty() }
        if (date.isNotBlank()) {
            Field("Start time · HH:mm (optional)",time) { time = it.take(5) }
            Field("Duration in minutes",minutes) { minutes = it.filter(Char::isDigit).take(4) }
        }
        Field("Notes, tickets or reminders", notes, 2) { notes = it }
        TextButton({ journaling = !journaling }) { Text(if (journaling) "Hide journal" else "Rate & remember this place") }
        if (journaling) {
            Caption("Your journal is included in trip backups. It stays out of shared itineraries.")
            ChoiceIndex(listOf("Clear","1 ★","2 ★","3 ★","4 ★","5 ★"),stars) { stars = it }
            Field("What would you tell a friend?", reflection, 2) { reflection = it }
        }
        val valid = date.isBlank() || (time.isBlank() || time.matches(Regex("([01][0-9]|2[0-3]):[0-5][0-9]"))) &&
            (minutes.toIntOrNull() ?: 0) in 1..1440
        if (!valid) Caption("Use 24-hour time and a duration from 1 to 1440 minutes.",ChhutiRedDark)
        if (valid && date.isNotEmpty() && time.isNotBlank()) {
            val start = LocalTime.parse(time).toSecondOfDay()/60
            val conflicts = trip.stops.filter { it.id != stop.id && it.date == date && it.time.isNotBlank() }.any {
                val other = LocalTime.parse(it.time).toSecondOfDay()/60
                start < other + it.minutes && other < start + minutes.toInt()
            }
            if (conflicts) Caption("This overlaps another stop.", ChhutiRedDark)
        }
        Button(onClick = {
            save(stop.copy(place = stop.place.copy(name = title.trim()), stars = stars, reflection = reflection.trim(), date = date,
                time = if (date.isBlank()) "" else time.trim(), notes = notes.trim(),
                minutes = if (date.isBlank()) stop.minutes else minutes.toInt()))
        }, enabled = valid && title.isNotBlank(), modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Text(if (date.isBlank()) "Save for later" else "Save stop")
        }
        TextButton({ context.openOfficialPage("https://www.google.com/maps/dir/?api=1&destination=${stop.place.lat},${stop.place.lon}") }) {
            Text("Open directions in Maps")
        }
        if (existing && stop.date.isNotBlank()) TextButton({
            context.launchDraft(calendarDraft(stop.date,stop.place.name,"${stop.place.lat},${stop.place.lon}"))
        }) { Text("Add saved day to calendar") }
        if (existing) TextButton(delete) { Text("Remove place") }
    }
}
