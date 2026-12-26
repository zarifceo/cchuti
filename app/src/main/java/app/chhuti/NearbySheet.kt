package app.chhuti

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun DiscoverButton(open: () -> Unit) {
    OutlinedButton(open, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.TravelExplore, null)
        Spacer(Modifier.width(8.dp))
        Text("Explore nearby")
    }
}

@Composable
internal fun NearbySheet(
    anchors: List<Place>,
    close: () -> Unit,
    action: String,
    lookup: suspend (NearbyRequest) -> List<NearbySpot> = ::nearbyPlaces,
    pick: (Place) -> Unit
) {
    var custom by rememberSaveable { mutableStateOf<Place?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var anchor by rememberSaveable { mutableIntStateOf(0) }
    var category by rememberSaveable { mutableIntStateOf(0) }
    var radius by rememberSaveable { mutableIntStateOf(1) }
    val centers = (listOfNotNull(custom) + anchors).distinct()
    val center = centers.getOrNull(anchor) ?: centers.firstOrNull()
    val context = LocalContext.current
    Sheet("Explore nearby",close) {
        if (centers.size > 1) ChoiceIndex(centers.map { it.name },anchor) { anchor = it }
        OutlinedButton({ choosing = true }, Modifier.fillMaxWidth()) {
            Text(if (center == null) "Choose a city or landmark" else "Change area · ${center.name}")
        }
        Heading("What interests you?")
        Category.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { item ->
                    FilterChip(selected = category == item.ordinal, onClick = { category = item.ordinal },
                        modifier = Modifier.weight(1f), label = { Text(item.label) })
                }
            }
        }
        ChoiceIndex(listOf("500 m","1.5 km","3 km"),radius) { radius = it }
        Caption("Search sends the selected coordinates, category and radius to Overpass. © OpenStreetMap contributors. No GPS required.")
        if (center != null) {
            val request = NearbyRequest(center,Category.entries[category],listOf(500,1500,3000)[radius])
            val scope = rememberCoroutineScope()
            var busy by remember { mutableStateOf(false) }
            var result by remember { mutableStateOf<Pair<NearbyRequest,List<NearbySpot>>?>(null) }
            var failed by remember { mutableStateOf<NearbyRequest?>(null) }
            Button({
                busy = true
                failed = null
                result = null
                scope.launch {
                    try { result = request to lookup(request) }
                    catch (_: java.io.IOException) { failed = request }
                    catch (_: IllegalArgumentException) { failed = request }
                    finally { busy = false }
                }
            },enabled = !busy,modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "Searching…" else "Search near ${center.name}")
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failed == request) Caption("Nearby search unavailable. Try again later or open Maps.",ChhutiRedDark)
            val found = result?.takeIf { it.first == request }?.second
            if (found?.isEmpty() == true) Caption("No matches here. Try a larger area or another category.")
            if (failed == request || found?.isEmpty() == true) {
                TextButton({
                    val q = android.net.Uri.encode("${request.category.label} near ${center.lat},${center.lon}")
                    context.openOfficialPage("https://www.google.com/maps/search/?api=1&query=$q")
                }) { Text("Search in Google Maps") }
            }
            if (!found.isNullOrEmpty()) {
                Caption("${found.size} places · straight-line distances from ${center.name}. Confirm hours before visiting.",pine)
                found.forEach { spot ->
                    Panel {
                        Heading(spot.place.name)
                        Caption("${spot.distance.distanceText()} · ${spot.place.area}")
                        spot.hours?.let { Caption("Hours · $it") }
                        ListingButton(spot.place)
                        Row {
                            TextButton({ context.openOfficialPage(spot.url) }) { Text("View map") }
                            Button({ pick(spot.place) }) { Text(action) }
                        }
                    }
                }
            }
        }
    }
    if (choosing) PlaceSearch(null,{ choosing = false }) {
        custom = it
        anchor = 0
        choosing = false
    }
}
