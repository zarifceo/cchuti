package app.chhuti

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@Composable
internal fun TravelTools(trip: Trip, close: () -> Unit) {
    val context = LocalContext.current
    val places = (trip.days.mapNotNull { it.city ?: trip.basePlace() } + trip.stops.map { it.place }).distinct()
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val place = places.getOrNull(selected)
    Sheet("Travel tools",close) {
        ChoiceIndex(listOf("Explore","Weather","Money","Safety"),tab) { tab = it }
        if (tab == 2) {
            Converter()
            return@Sheet
        }
        if (place == null) {
            Caption("Choose a destination or add a stop to see local tools.")
            return@Sheet
        }
        Caption("Choose a destination or stop")
        ChoiceIndex(places.map { it.name },selected) { selected = it }
        key(place) {
            Heading(place.name)
            Caption(place.area)
            when (tab) {
                0 -> {
                    ListingButton(place)
                    Heading("Getting around")
                    val destination = "${place.lat},${place.lon}"
                    listOf("Transit" to "transit", "Walk" to "walking", "Drive" to "driving").forEach { (label,mode) ->
                        OutlinedButton({
                            context.openOfficialPage("https://www.google.com/maps/dir/?api=1&destination=$destination&travelmode=$mode")
                        },Modifier.fillMaxWidth()) { Text("$label · directions in Maps") }
                    }
                    TextButton({ context.openOfficialPage("https://translate.google.com/") }) { Text("Open Google Translate") }
                    Caption("Routes open in Maps. Confirm schedules with the operator.")
                }
                1 -> WeatherPanel(place,trip)
                3 -> {
                    Caption("This is the selected place, not your current location. For urgent help, call the local emergency services.")
                    Panel {
                        Text("${place.lat}, ${place.lon}",fontWeight = FontWeight.Bold)
                        Button({
                            val text = "${place.name}\nhttps://www.google.com/maps/search/?api=1&query=${place.lat},${place.lon}"
                            context.launchDraft(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT,text),"Share meeting point"))
                        }) { Text("Share meeting point") }
                    }
                    Heading("Find help in Maps")
                    listOf("Hospital","Pharmacy","Police station","Bangladesh embassy or consulate").forEach { query ->
                        OutlinedButton({
                            val term = "$query near ${place.lat},${place.lon}".webQuery()
                            context.openOfficialPage("https://www.google.com/maps/search/?api=1&query=$term")
                        }, Modifier.fillMaxWidth()) { Text(query) }
                    }
                    Caption("Before departure, save verified emergency numbers and your insurer’s contact offline.")
                }
            }
        }
    }
}

@Composable
private fun WeatherPanel(place: Place, trip: Trip) {
    val context = LocalContext.current
    var report by remember { mutableStateOf<Forecast?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Caption("Next seven days · sends these coordinates to Open-Meteo.")
    Button({
        failed = false
        busy = true
        scope.launch {
            try { report = weather(place) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    },enabled = !busy) { Text(if (busy) "Loading…" else "Check forecast") }
    if (failed) Caption("Forecast unavailable. Try again later.", ChhutiRedDark)
    report?.let { forecast ->
        var now by remember(forecast.zone) { mutableStateOf(ZonedDateTime.now(forecast.zone)) }
        LaunchedEffect(forecast.zone) {
            while (true) { delay(15000); now = ZonedDateTime.now(forecast.zone) }
        }
        Heading("${now.format(DateTimeFormatter.ofPattern("HH:mm"))} · ${forecast.zone.id}")
        if (forecast.days.none { it.date in trip.startDate..trip.endDate }) Caption("Your trip falls outside this forecast window.")
        forecast.days.forEach { day ->
            Panel {
                Text(day.date.shortDate(),fontWeight = FontWeight.Bold)
                Caption("${day.low}° to ${day.high}°C" + (day.rain?.let { "  ·  $it% precipitation risk" } ?: ""))
            }
        }
    }
    TextButton({ context.openOfficialPage("https://open-meteo.com/") }) { Text("Weather data by Open-Meteo") }
}

@Composable
private fun Converter() {
    var from by rememberSaveable { mutableStateOf("USD") }
    var to by rememberSaveable { mutableStateOf("BDT") }
    var amount by rememberSaveable { mutableStateOf("1") }
    var rate by rememberSaveable { mutableStateOf("") }
    var rates by remember { mutableStateOf<Rates?>(null) }
    Heading("Currency converter")
    Caption("From")
    ChoiceRow(currencies,from) { from = it; rate = rates?.quote(it,to).orEmpty() }
    Caption("To")
    ChoiceRow(currencies,to) { to = it; rate = rates?.quote(from,it).orEmpty() }
    Field("Amount in $from",amount) { amount = it }
    Field("$to per $from", rate) { rate = it }
    converted(amount,rate)?.let { Panel { Heading("$it $to") } }
        ?: Caption("Enter a positive rate manually or load a reference rate.")
    RateButton(from,to) { table, value -> rates = table; rate = value }
}

@Composable
internal fun RateButton(from: String,to: String, apply: (Rates,String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var message by remember(from,to) { mutableStateOf("") }
    val latest by rememberUpdatedState(from to to)
    OutlinedButton({
        busy = true
        scope.launch {
            try {
                val table = dailyRates()
                if (latest == (from to to)) {
                    val value = requireNotNull(table.quote(from,to))
                    apply(table,value)
                    message = "Reference rate · ${table.updated}. Check card fees."
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "Rate unavailable. Enter your own rate." }
            finally { busy = false }
        }
    }, enabled = !busy) { Text(if (busy) "Loading…" else "Load reference rate") }
    if (message.isNotEmpty()) Caption(message)
    TextButton({ context.openOfficialPage("https://www.exchangerate-api.com/") }) { Text("Rates by ExchangeRate-API") }
}
