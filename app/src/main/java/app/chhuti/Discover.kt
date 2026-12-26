package app.chhuti

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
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

val pine = Color(0xFF075D57)
val pale = Color(0xFFE1F3ED)
val rounded = RoundedCornerShape(20.dp)
val artwork = listOf(R.drawable.guide_0, R.drawable.guide_1, R.drawable.guide_2, R.drawable.guide_3,
    R.drawable.japan_0, R.drawable.guide_5, R.drawable.guide_6, R.drawable.guide_7, R.drawable.japan_1, R.drawable.japan_2, R.drawable.japan_3)

@Composable
fun Poster(index: Int, modifier: Modifier) {
    if (index !in artwork.indices) {
        Box(modifier.background(Brush.linearGradient(listOf(pine, Color(0xff55a99d)))), contentAlignment = Alignment.CenterEnd) {
            Icon(Icons.Outlined.TravelExplore, null, Modifier.fillMaxHeight().aspectRatio(1f), tint = Color.White.copy(alpha = .28f))
        }
        return
    }
    Image(painterResource(artwork[index]), null, modifier, contentScale = ContentScale.Crop)
}

@Composable
fun Heading(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier, fontWeight = FontWeight.Bold, color = ChhutiInk, fontSize = 21.sp,
        lineHeight = 27.sp, letterSpacing = (-0.5).sp)
}

@Composable
fun Caption(value: String, color: Color = ChhutiMuted) {
    Text(value, color = color, fontSize = 13.sp, lineHeight = 18.sp)
}

@Composable
fun Nav(labels: List<String>, icons: List<ImageVector>, selected: Int, pick: (Int) -> Unit) {
    Surface(shadowElevation = 8.dp, color = Color.White) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 9.dp)) {
            labels.forEachIndexed { i, label ->
                val tint = if (selected == i) ChhutiRed else ChhutiMuted
                Column(Modifier.weight(1f).clickable { pick(i) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.background(if (i == selected) ChhutiSoftRed else Color.Transparent, CircleShape)
                        .padding(horizontal = 17.dp, vertical = 4.dp)) {
                        Icon(icons[i], null, tint = tint, modifier = Modifier.size(22.dp))
                    }
                    Text(label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun ChoiceIndex(labels: List<String>, current: Int, select: (Int) -> Unit) {
    val scroll = rememberScrollState()
    Row(Modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, name ->
            FilterChip(selected = i == current, onClick = { select(i) }, label = { Text(name) },
                shape = CircleShape, colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = ChhutiInk, selectedLabelColor = Color.White))
        }
    }
}

@Composable
fun ChoiceRow(labels: List<String>, current: String, select: (String) -> Unit) =
    ChoiceIndex(labels, labels.indexOf(current)) { select(labels[it]) }

@Composable
fun Sheet(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().systemBarsPadding().imePadding().clickable(
            interactionSource = null, indication = null, onClick = close), contentAlignment = Alignment.BottomCenter) {
            Surface(shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = Color.White,
                modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth().fillMaxHeight(0.91f)) {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 9.dp)) {
                        Heading(title, Modifier.weight(1f))
                        IconButton(onClick = close) { Icon(Icons.Outlined.Close,"Close") }
                    }
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
                }
            }
        }
    }
}

@Composable
fun Field(label: String, value: String, lines: Int = 1, change: (String) -> Unit) {
    OutlinedTextField(value, change, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp), singleLine = lines == 1, minLines = lines)
}

@Composable
fun PlaceRow(place: Place, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (place.guideIndex() >= 0) Poster(place.guideIndex(), Modifier.size(52.dp).clip(RoundedCornerShape(13.dp)))
        else Icon(Icons.Outlined.Place, null, Modifier.background(pale, CircleShape).padding(10.dp), tint = pine)
        Column(Modifier.weight(1f)) {
            Text(place.name, fontWeight = FontWeight.SemiBold)
            Caption(place.area.ifBlank { "${place.lat}, ${place.lon}" })
        }
        Icon(Icons.Outlined.AddCircleOutline, null, tint = ChhutiRed)
    }
}

@Composable
fun DestinationField(city: Place?, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(rounded).background(ChhutiWash).clickable(onClick = click)
        .padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.TravelExplore, null, tint = pine)
        Column(Modifier.weight(1f)) {
            Text(city?.name ?: "Choose a destination", fontWeight = FontWeight.Bold)
            Caption(city?.area ?: "Or compare visas before deciding")
        }
        Icon(Icons.Outlined.Search, "Search places")
    }
}

@Composable
fun PlaceSearch(near: Place?, close: () -> Unit, pick: (Place) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    var coords by rememberSaveable { mutableStateOf(false) }
    var lat by rememberSaveable { mutableStateOf("") }
    var lon by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>?>(null) }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val places = guides.map { it.city } + guides.flatMap { it.highlights }
    Sheet(if (near == null) "Where to?" else "Find a stop", close) {
        Field("City, landmark or address", q) { q = it; results = null; error = false }
        ChoiceIndex(listOf("Search", "Coordinates"), if (coords) 1 else 0) { coords = it == 1 }
        if (coords) {
            Field("Latitude", lat) { lat = it }
            Field("Longitude", lon) { lon = it }
            val y = lat.toDoubleOrNull()
            val x = lon.toDoubleOrNull()
            if (q.isNotBlank() && y != null && y in -90.0..90.0 && x != null && x in -180.0..180.0) {
                PrimaryButton("Use this place") { pick(Place(q.trim(), "Custom pin", y, x)) }
            } else Caption("Enter a name and decimal coordinates, e.g. 23.81 and 90.41.")
        } else {
            Button(onClick = {
                val text = q
                busy = true
                error = false
                scope.launch {
                    try {
                        val found = findPlaces(text, near)
                        if (q == text) results = found
                    } catch (_: java.io.IOException) {
                        if (q == text) error = true
                    } catch (_: IllegalArgumentException) {
                        error = true
                    } finally { busy = false }
                }
            }, enabled = !busy && q.trim().length >= 2, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text(if (busy) "Looking up places…" else "Search worldwide")
            }
            Caption("Photon · © OpenStreetMap contributors. Search sends your query" +
                if (near != null) " and nearby map coordinates." else ".")
            if (error) Caption("Search unavailable. Try again or use the guides or coordinates.", ChhutiRedDark)
            results?.let { list ->
                if (list.isEmpty()) Caption("No matches. Try including a city or country.")
                list.forEach { PlaceRow(it) { pick(it) } }
            }
            val local = if (q.isBlank() && near == null) guides.map { it.city }
                else places.filter { it != near && "${it.name} ${it.area}".contains(q.trim(), true) }
                    .sortedBy { near?.distance(it) }.take(10)
            if (local.isNotEmpty()) {
                Heading("In your guides")
                local.forEach { PlaceRow(it) { pick(it) } }
            }
        }
    }
}

@Composable
internal fun HomeScreen(trips: List<Trip>, catalog: CountryCatalog, onOpen: (String) -> Unit,
               onNew: (Place?) -> Unit, onAbout: () -> Unit, onProfile: () -> Unit, onDelete: (String) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(if (trips.isEmpty()) 0 else 1) }
    var search by rememberSaveable { mutableStateOf(false) }
    var explore by rememberSaveable { mutableStateOf(false) }
    var guide by rememberSaveable { mutableIntStateOf(-1) }
    var deleting by remember { mutableStateOf<Trip?>(null) }
    BackHandler(tab != 0) { tab = 0 }
    Scaffold(bottomBar = {
        Nav(listOf("Explore","My trips","Sources","Account"),
            listOf(Icons.Outlined.Explore,Icons.Outlined.Luggage,Icons.AutoMirrored.Outlined.LibraryBooks,Icons.Outlined.AccountCircle),tab) {
            when (it) { 2 -> onAbout(); 3 -> onProfile(); else -> tab = it }
        }
    }) { inset ->
        Column(Modifier.padding(inset).fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            val margin = Modifier.padding(horizontal = 20.dp)
            Row(margin.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.FlightTakeoff, null, Modifier.background(ChhutiRed, CircleShape).padding(8.dp), tint = Color.White)
                Text("Chhuti", fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp,
                    modifier = Modifier.weight(1f).padding(start = 9.dp))
                FilledTonalButton(onClick = { onNew(null) }, colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = ChhutiSoftRed, contentColor = ChhutiRedDark)) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                    Text("Plan a trip", fontWeight = FontWeight.Bold)
                }
            }
            if (tab == 0) {
                Column(margin, verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Text("Where to next?", fontSize = 33.sp, lineHeight = 39.sp,
                        letterSpacing = (-1.4).sp, fontWeight = FontWeight.ExtraBold)
                    Row(Modifier.fillMaxWidth().clip(CircleShape).background(ChhutiWash).clickable { search = true }
                        .padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.Search,null,tint = pine)
                        Text("Search cities, islands, landmarks", color = ChhutiMuted, fontSize = 15.sp)
                    }
                    DiscoverButton { explore = true }
                    Box(Modifier.fillMaxWidth().height(222.dp).clip(rounded).clickable { guide = 0 }) {
                        Poster(0,Modifier.matchParentSize())
                        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xCB041E22)), startY = 100f)))
                        Text("ISLAND ESCAPE", Modifier.padding(15.dp).background(Color.White, CircleShape).padding(10.dp,5.dp),
                            fontSize = 10.sp, color = pine, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
                        Column(Modifier.align(Alignment.BottomStart).padding(17.dp)) {
                            Text("Krabi, Thailand", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 25.sp)
                            Text("2 days   •   4 stops", color = Color.White, fontSize = 14.sp)
                        }
                        Icon(Icons.Outlined.NorthEast, "Explore Krabi", Modifier.align(Alignment.BottomEnd).padding(16.dp)
                            .background(Color.White, CircleShape).padding(10.dp), tint = ChhutiInk)
                    }
                }
                Heading("Ready-made trips", margin)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    for (i in listOf(4,1,2,8,9,3,5,6,7)) {
                        val g = guides[i]
                        Column(Modifier.width(158.dp).clickable { guide = i }) {
                            Poster(i, Modifier.fillMaxWidth().height(126.dp).clip(rounded))
                            Text(if (i == 4) "Japan by rail" else g.city.name, Modifier.padding(top = 8.dp), fontWeight = FontWeight.Bold)
                            Caption(if (i == 4) "3 cities  ·  6 days" else "${g.city.area}  ·  ${g.highlights.size} stops")
                        }
                    }
                }
                Column(margin.clip(rounded).background(pale).clickable { onNew(null) }.padding(17.dp)) {
                    Text("Compare visa deadlines", color = pine, fontWeight = FontWeight.Bold)
                    Caption("Check ${catalog.countries.size} destinations for a Bangladeshi passport.")
                }
            } else {
                Heading("My trips", margin)
                if (trips.isEmpty()) Column(margin) {
                    Text("No trips yet")
                    Caption("Start with a guide or choose a place anywhere in the world.")
                }
                trips.forEach { trip ->
                    Row(margin.fillMaxWidth().clip(rounded).background(ChhutiWash).clickable { onOpen(trip.id) }
                        .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Poster(trip.coverIndex(), Modifier.size(78.dp).clip(RoundedCornerShape(14.dp)))
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(trip.name, fontWeight = FontWeight.Bold)
                            Caption(Dates.pretty(trip.startDate))
                            Caption("${trip.days.size} days  ·  ${trip.stops.size} stops")
                        }
                        IconButton({ deleting = trip }) { Icon(Icons.Outlined.DeleteOutline,"Delete trip") }
                    }
                }
            }
        }
    }
    if (explore) NearbySheet(guides.map { it.city }, { explore = false }, "Plan here") {
        explore = false
        onNew(it)
    }
    if (search) PlaceSearch(null, { search = false }) { search = false; onNew(it) }
    guides.getOrNull(guide)?.let { g ->
        Sheet(g.city.name, { guide = -1 }) {
            Poster(guide,Modifier.fillMaxWidth().height(174.dp).clip(rounded))
            Heading(g.tagline)
            Caption("${g.city.area}  ·  Suggested places, fully editable")
            val japan = guide == 4
            if (japan) Text("Tokyo → Kyoto → Osaka   ·   6 days", fontWeight = FontWeight.Bold)
            PrimaryButton(if (japan) "Plan Japan by rail" else "Plan ${g.city.name}") { guide = -1; onNew(g.city) }
            (if (japan) listOf(4,8,9) else listOf(guide)).forEach { index ->
                val city = guides[index]
                if (guide != index) Poster(index, Modifier.fillMaxWidth().height(130.dp).clip(rounded))
                Heading(city.city.name + " highlights")
                val tip = guideTips.getValue(city.city.name)
                Caption("When to go  ·  ${tip.first}", pine)
                Text("Try ${tip.second}")
                city.highlights.chunked(2).forEachIndexed { i, pair ->
                    Panel {
                        Caption("DAY ${i+1 + if (japan) listOf(4,8,9).indexOf(index)*2 else 0}", pine)
                        Text(pair.joinToString("  →  ") { it.name }, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
    deleting?.let { trip ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete this trip?") },
            text = { Text("${trip.name} and its itinerary will be removed from this device.") },
            confirmButton = { TextButton({ deleting = null; onDelete(trip.id) }) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Keep") } })
    }
}
