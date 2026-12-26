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


@Composable
fun Overview(trip: Trip, country: CountryFile?, openDay: (Int) -> Unit, change: (Trip) -> Unit) {
    val context = LocalContext.current
    var sheet by rememberSaveable { mutableStateOf("") }
    val close = { sheet = "" }
    val base = trip.basePlace()
    val cities = trip.days.mapNotNull { it.city ?: base }.distinct()
    val until = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), Dates.parse(trip.startDate))
    val countdown = when {
        until > 0 -> "IN $until DAYS"
        LocalDate.now() > Dates.parse(trip.endDate) -> "PAST TRIP"
        else -> "ON THE ROAD"
    }
    Box(Modifier.fillMaxWidth().height(192.dp).clip(rounded)) {
        Poster(if (cities.size > 1 && trip.coverIndex() == 4) 10 else trip.coverIndex(), Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xe003181e)))))
        Text(countdown, Modifier.padding(14.dp).background(Color.White, CircleShape).padding(12.dp,5.dp),
            fontSize = 11.sp, fontWeight = FontWeight.Bold, color = pine, letterSpacing = 1.sp)
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            Text(cities.joinToString(" → ") { it.name }.ifBlank { trip.name }, color = Color.White,
                fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${trip.startDate.shortDate()} – ${trip.endDate.shortDate()}  ·  ${trip.days.size-1} nights",
                color = Color.White, fontSize = 13.sp)
        }
    }
    Row(Modifier.fillMaxWidth()) {
        listOf("Route" to Icons.Outlined.Route, "Ideas" to Icons.Outlined.Lightbulb,
            "Notes" to Icons.Outlined.Description, "PDF" to Icons.Outlined.PictureAsPdf).forEach { (name,icon) ->
            Column(Modifier.weight(1f).clickable { sheet = name }, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, Modifier.background(pale,CircleShape).padding(11.dp), tint = pine)
                Text(name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    OutlinedButton({ sheet = "Tools" }, Modifier.fillMaxWidth()) { Text("Travel tools · weather, money & more") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Heading("Your journey", Modifier.weight(1f))
        Caption("${trip.stops.count { it.date.isNotBlank() }} stops", pine)
    }
    val stops = trip.stops.groupBy { it.date }
    trip.days.forEachIndexed { i, day ->
        val city = day.city ?: base
        if (day.transport.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.South, null, Modifier.padding(horizontal = 18.dp).size(18.dp), tint = pine)
                Caption("${day.transport} to ${city?.name.orEmpty()}", pine)
            }
        }
        Row(Modifier.fillMaxWidth().clip(rounded).background(ChhutiWash).clickable { openDay(i) }.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Poster(city?.guideIndex() ?: -1, Modifier.size(60.dp).clip(RoundedCornerShape(14.dp)))
            Column(Modifier.weight(1f)) {
                Caption("DAY ${i+1}   ·   ${day.date.shortDate()}", pine)
                Text(day.title.ifBlank { city?.name ?: "Open day" }, fontWeight = FontWeight.Bold)
                Text(stops[day.date]?.joinToString(" · ") { it.place.name } ?: "Add places", maxLines = 1,
                    overflow = TextOverflow.Ellipsis, fontSize = 13.sp, color = ChhutiMuted)
            }
            Icon(Icons.Outlined.ChevronRight,null,tint = pine)
        }
    }
    if (cities.isNotEmpty()) {
        Heading("Find a stay")
        Caption("Open Booking.com with your city and dates. Add confirmed reservations in Details.")
        trip.days.forEachIndexed { i, day ->
            val city = day.city ?: base ?: return@forEachIndexed
            if (i == trip.days.lastIndex || i > 0 && (trip.days[i-1].city ?: base) == city) return@forEachIndexed
            val end = trip.days.drop(i+1).firstOrNull { (it.city ?: base) != city }?.date ?: trip.endDate
            OutlinedButton({
                val query = android.net.Uri.encode("${city.name}, ${city.area}")
                context.openOfficialPage("https://www.booking.com/searchresults.html?ss=$query&checkin=${day.date}&checkout=$end")
            }) { Text("${city.name} · ${day.date.shortDate()} – ${end.shortDate()}") }
        }
    }
    val memories = trip.stops.filter { it.stars in 1..5 || it.reflection.isNotBlank() }.sortedBy { it.date }
    if (memories.isNotEmpty()) {
        Heading("Trip journal")
        memories.forEach { stop ->
            Panel {
                Text(stop.place.name,fontWeight = FontWeight.Bold)
                if (stop.stars in 1..5) Caption("★".repeat(stop.stars),pine)
                if (stop.reflection.isNotBlank()) Text(stop.reflection)
            }
        }
    }
    if (trip.memo.isNotBlank()) Panel { Heading("Trip notes"); Text(trip.memo) }
    when (sheet) {
        "Tools" -> TravelTools(trip,close)
        "PDF" -> Sheet("Share a copy",close) {
            Caption("Includes traveller names, places, reservations, notes and costs. Only share with people you trust.")
            PrimaryButton("Share PDF") { ExportTrip.share(context,trip,country,true); close() }
        }
        "Route" -> CityEditor(trip,close) { change(it); close() }
        "Notes" -> Sheet("Trip notes",close) {
            var memo by rememberSaveable { mutableStateOf(trip.memo) }
            Field("Meeting points, tips and reminders", memo, 6) { memo = it }
            PrimaryButton("Save notes") { change(trip.copy(memo = memo.trim())); close() }
        }
        "Ideas" -> Sheet("Ideas & links", close) {
            var draft by rememberSaveable { mutableStateOf("") }
            Field("Paste one idea or link per line",draft,3) { draft = it }
            if (draft.isNotBlank()) PrimaryButton("Save ideas") {
                change(trip.copy(ideas = (trip.ideas + draft.lines().map { it.trim() }.filter { it.isNotEmpty() }).distinct()))
                draft = ""
            }
            trip.ideas.forEach { idea ->
                Panel {
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(idea) }
                    Row {
                        if (idea.startsWith("https://") && !android.net.Uri.parse(idea).host.isNullOrEmpty())
                            TextButton({ context.openOfficialPage(idea) }) { Text("Open link") }
                        TextButton({ change(trip.copy(ideas = trip.ideas - idea)) }) { Text("Remove") }
                    }
                }
            }
        }
    }
}

@Composable
private fun CityEditor(trip: Trip, close: () -> Unit, save: (Trip) -> Unit) {
    var first by rememberSaveable { mutableIntStateOf(0) }
    var last by rememberSaveable { mutableIntStateOf(0) }
    var place by rememberSaveable { mutableStateOf(trip.days.firstOrNull()?.city ?: trip.basePlace()) }
    var mode by rememberSaveable { mutableStateOf(trip.days.firstOrNull()?.transport.orEmpty()) }
    var search by rememberSaveable { mutableStateOf(false) }
    val labels = trip.days.mapIndexed { i, d -> "Day ${i+1} · ${d.date.shortDate()}" }
    Sheet("Edit route", close) {
        Caption("Assign a base to consecutive days. Existing stops stay on their dates. Visa guidance covers the main destination only.")
        Text("From")
        ChoiceIndex(labels,first) {
            first = it
            last = it
            place = trip.days[it].city ?: trip.basePlace()
            mode = trip.days[it].transport
        }
        Text("Through")
        key(first) { ChoiceIndex(labels.drop(first),last-first) { last = first+it } }
        DestinationField(place) { search = true }
        Text("Arrive by")
        ChoiceRow(listOf("None","Train","Flight","Car","Bus","Ferry","Walk"),mode.ifBlank { "None" }) {
            mode = if (it == "None") "" else it
        }
        place?.let { city -> PrimaryButton("Update route") { save(trip.assignCity(first,last,city,mode)) } }
    }
    if (search) PlaceSearch(null,{ search = false }) { place = it; search = false }
}
