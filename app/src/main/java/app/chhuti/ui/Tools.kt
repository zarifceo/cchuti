package app.chhuti.ui

import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Currency

internal enum class Tool { NEARBY, WEATHER, CONVERTER, HELP }
internal fun toolName(tool: Tool) = when (tool) { Tool.NEARBY -> R.string.tool_nearby; Tool.WEATHER -> R.string.source_weather; Tool.CONVERTER -> R.string.tool_converter; Tool.HELP -> R.string.tool_help }
internal fun toolIcon(tool: Tool) = when (tool) { Tool.NEARBY -> Icons.Rounded.NearMe; Tool.WEATHER -> Icons.Rounded.WbSunny; Tool.CONVERTER -> Icons.Rounded.CurrencyExchange; Tool.HELP -> Icons.Rounded.HealthAndSafety }

/** The places a tool can be about: every city of the trip, then its stops. */
private fun Trip.centers() = (days.mapNotNull { it.city } + listOfNotNull(basePlace()) + stops.map { it.place }).distinctBy { it.name to it.lat }

@Composable internal fun ToolSheet(tool: Tool, trip: Trip, close: () -> Unit) {
    val centers = remember(trip) { trip.centers() }
    val today = Dates.format(LocalDate.now())
    val start = trip.cityOn(today) ?: centers.firstOrNull()
    if (tool == Tool.NEARBY && start != null) { NearbySheet(centers, start, trip.id, null, close); return }
    Sheet(t(toolName(tool)), close) {
        if (tool == Tool.CONVERTER) { Converter(trip); return@Sheet }
        if (start == null) { Hint(t(R.string.tool_needs_place)); return@Sheet }
        var place by rememberSaveable { mutableStateOf(start) }
        val cities = centers.filter { it.guide?.contains('/') != true }.take(12)
        if (cities.size > 1) Chips(cities, place, label = { it.label() }) { place = it }
        key(place) { if (tool == Tool.WEATHER) WeatherPanel(place) else HelpPanel(place) }
    }
}

// Weather

@Composable internal fun rememberForecast(place: Place?): Pair<Forecast?, Boolean> {
    val weather = stage().home.weather
    var failed by remember(place) { mutableStateOf(false) }
    val forecast by produceState<Forecast?>(null, place) {
        value = null
        if (place != null) try { value = weather.forecast(place) } catch (_: IOException) { failed = true }
    }
    return forecast to failed
}

@Composable private fun WeatherPanel(place: Place) {
    val (forecast, failed) = rememberForecast(place)
    val stage = stage()
    if (forecast != null) {
        var now by remember { mutableStateOf(ZonedDateTime.now(forecast.zone)) }
        LaunchedEffect(Unit) { while (true) { delay(15_000); now = ZonedDateTime.now(forecast.zone) } }
        Text(t(R.string.local_time, clock(now.hour * 60 + now.minute)), style = MaterialTheme.typography.titleMedium)
        forecast.days.forEach { day ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(skyIcon(day.code), null, tint = MaterialTheme.colorScheme.secondary)
                Column(Modifier.weight(1f)) { Text(shortDate(day.date), style = MaterialTheme.typography.titleSmall); Hint(t(skyName(day.code)) + (day.rain?.let { " · " + t(R.string.rain_chance, it) } ?: "")) }
                Text(t(R.string.low_high, day.low, day.high), style = MaterialTheme.typography.titleSmall)
            }
        }
    } else if (failed) Banner(t(R.string.weather_failed), tone = Tone.WARN) else LinearProgressIndicator(Modifier.fillMaxWidth())
    val guide = stage.atlas.guideFor(place)
    stage.content.climate[guide?.id]?.let { Section(t(R.string.through_year)); ClimateChart(it, guide?.bestMonths.orEmpty()) }
    WebLink("Open-Meteo", "https://open-meteo.com/")
}

/** The trip's own days while a forecast reaches them, and what the month is usually like before that. */
@Composable internal fun ForecastStrip(view: TripView) {
    val trip = view.trip
    val last = Dates.format(view.today.plusDays(15))
    val days = trip.days.filter { it.date in Dates.format(view.today)..last }
    if (days.isEmpty()) {
        val guide = view.content.atlas.guideFor(trip.basePlace())
        val month = Dates.parse(trip.startDate).monthValue
        if (view.phase == Phase.BEFORE) view.content.climate[guide?.id]?.let { Hint(t(R.string.month_weather, monthName(month), it.high[month - 1], it.low[month - 1], many(R.plurals.rainy_days, it.rain[month - 1]))) }
        return
    }
    val weather = view.stage.home.weather
    val cities = days.mapNotNull { day -> trip.cityOn(day.date)?.let { day.date to it } }
    val found by produceState(emptyMap<String, ForecastDay>(), cities) {
        for ((city, dates) in cities.groupBy({ it.second }, { it.first })) try {
            val forecast = weather.forecast(city)
            value = value + forecast.days.filter { it.date in dates }.associateBy { it.date }
        } catch (_: IOException) { }
    }
    if (found.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        days.mapNotNull { found[it.date] }.forEach { day ->
            val said = shortDate(day.date) + ", " + t(skyName(day.code)) + ", " + t(R.string.low_high, day.low, day.high) + (day.rain?.let { ", " + t(R.string.rain_chance, it) } ?: "")
            Card(Modifier.width(92.dp).clearAndSetSemantics { contentDescription = said }, padding = 10.dp, gap = 4.dp) {
                Text(shortDate(day.date), style = MaterialTheme.typography.labelSmall, maxLines = 2)
                Icon(skyIcon(day.code), null, tint = MaterialTheme.colorScheme.secondary)
                Text(t(R.string.low_high, day.low, day.high), style = MaterialTheme.typography.labelLarge)
                if (day.rain != null) Hint(t(R.string.percent, day.rain))
            }
        }
    }
}

// Money

/** The currency a country's guide names, as in "Thai baht (THB)". */
internal fun Facts.code(): String? = Regex("\\b[A-Z]{3}\\b").findAll(currency).map { it.value }.firstOrNull { it in currencies }
@Composable internal fun currencyName(code: String): String = runCatching { Currency.getInstance(code).getDisplayName(locale()) }.getOrDefault(code)

@Composable internal fun CurrencySheet(first: List<String>, close: () -> Unit, pick: (String) -> Unit) = Sheet(t(R.string.currency), close) {
    var text by rememberSaveable { mutableStateOf("") }
    Input(t(R.string.search_currency), text, icon = Icons.Rounded.Search, limit = 40) { text = it }
    (first + currencies).distinct().map { it to currencyName(it) }.filter { (code, name) -> code.contains(text.trim(), true) || name.contains(text.trim(), true) }
        .forEach { (code, name) -> Line(code, detail = name.takeIf { it != code }) { pick(code) } }
}

/** Where a rate can come from besides the traveller: the daily reference table. */
@Composable internal fun RateSource(code: String, use: (String) -> Unit) {
    val home = stage().home
    val scope = rememberCoroutineScope()
    val table by home.rates.table.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val value = table?.quote(code, "BDT")
    Column {
        if (value != null) TextButton({ use(value) }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(t(R.string.use_reference, num(value))) }
        else TextButton({ busy = true; failed = false; scope.launch { try { home.rates.refresh() } catch (_: IOException) { failed = true } finally { busy = false } } }, enabled = !busy, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(t(if (busy) R.string.loading else R.string.load_reference)) }
        if (failed) Hint(t(R.string.rate_failed), color = MaterialTheme.colorScheme.error, live = true)
        table?.day?.let { Hint(t(R.string.reference_note, longDate(Dates.format(it)))) }
        WebLink("Rates By Exchange Rate API", "https://www.exchangerate-api.com")
    }
}

@Composable private fun Converter(trip: Trip) {
    val stage = stage()
    val local = stage.atlas.country(trip.mainCountry(stage.atlas))?.facts?.code() ?: trip.rates.keys.firstOrNull() ?: "USD"
    val table by stage.home.rates.table.collectAsState()
    var from by rememberSaveable { mutableStateOf(local) }
    var to by rememberSaveable { mutableStateOf("BDT") }
    var amount by rememberSaveable { mutableStateOf("100") }
    var own by rememberSaveable { mutableStateOf("") }
    var choosing by rememberSaveable { mutableStateOf<Int?>(null) }
    // The rate this trip already counts with comes before the reference rate.
    val known = if (to == "BDT") trip.rates[from] else null
    val rate = own.ifBlank { known ?: table?.quote(from, to).orEmpty() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SoftButton(from, Modifier.weight(1f)) { choosing = 0 }
        IconButton({ val old = from; from = to; to = old; own = "" }) { Icon(Icons.Rounded.SwapHoriz, t(R.string.swap)) }
        SoftButton(to, Modifier.weight(1f)) { choosing = 1 }
    }
    Input(t(R.string.amount_in, from), amount, typing = Typing.NUMBER, limit = 14) { amount = it }
    val result = converted(amount, rate)
    if (result != null) Card(color = MaterialTheme.colorScheme.secondaryContainer) { Text(num(result.trimmed()) + " " + to, style = MaterialTheme.typography.displaySmall); Hint(t(R.string.at_rate, from, num(rate), to), color = MaterialTheme.colorScheme.onSecondaryContainer) }
    else Hint(t(R.string.enter_rate))
    Input(t(R.string.own_rate, from, to), own, typing = Typing.NUMBER, limit = 14, help = t(R.string.own_rate_help)) { own = it }
    if (rate.isNotEmpty()) {
        Section(t(R.string.quick_look))
        listOf("10", "50", "100", "500", "1000", "5000").chunked(2).forEach { pair -> Row { pair.forEach { n -> Text(num(n) + " " + from + " = " + num(converted(n, rate).orEmpty().trimmed()), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall) } } }
    }
    RateSource(if (from == "BDT") to else from) { if (to == "BDT") own = it }
    choosing?.let { side -> CurrencySheet(listOf(local, "BDT", "USD"), { choosing = null }) { code -> if (side == 0) from = code else to = code; own = ""; choosing = null } }
}

private fun String.trimmed() = if ('.' in this) trimEnd('0').trimEnd('.') else this

// Help

@Composable private fun HelpPanel(place: Place) {
    val stage = stage()
    val context = LocalContext.current
    val country = stage.atlas.countryOf(place)
    val facts = country?.facts
    Text(t(R.string.help_text), style = MaterialTheme.typography.bodySmall)
    if (facts != null) Emergency(facts) else Banner(t(R.string.no_numbers), tone = Tone.WARN)
    Section(t(R.string.find_help))
    for ((label, words) in listOf(R.string.hospital to "hospital", R.string.pharmacy to "pharmacy", R.string.police to "police station", R.string.mission to "Bangladesh embassy or consulate"))
        Line(t(label), icon = when (words) { "hospital" -> Icons.Rounded.LocalHospital; "pharmacy" -> Icons.Rounded.LocalPharmacy; "police station" -> Icons.Rounded.LocalPolice; else -> Icons.Rounded.AccountBalance }) { context.openPage(place.searchNearUrl(words)) }
    Section(t(R.string.meet_here))
    Hint(t(R.string.meet_text, place.label()))
    val title = t(R.string.share_meeting)
    SoftButton(title, icon = Icons.Rounded.Share) { context.shareText(place.name + "\n" + place.pinUrl(), title) }
    WebLink("Google Translate", "https://translate.google.com/")
}

@Composable internal fun Emergency(facts: Facts) {
    val context = LocalContext.current
    if (facts.emergency.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        facts.emergency.forEach { line -> SoftButton((if (bengali()) line.labelBn ?: line.label else line.label) + " · " + num(line.number), icon = Icons.Rounded.Call) { context.dial(line.number) } }
    }
    facts.mission?.let { mission ->
        Card(gap = 4.dp) {
            Hint(t(R.string.mission))
            Strong(mission.name)
            Text(mission.address, style = MaterialTheme.typography.bodySmall)
            mission.phone?.let { phone -> Line(num(phone), icon = Icons.Rounded.Call) { context.dial(phone) } }
            WebLink(t(R.string.mission_site), mission.url)
        }
    }
}

internal fun android.content.Context.dial(number: String) = start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' })))

// Calendar

/**
 * An entry for the phone's own calendar, which asks before saving it. Without a time it lasts the whole day, and a
 * calendar counts the end of a day as the start of the next. Times mean local time in [zone].
 */
internal fun calendarDraft(date: String, title: String, location: String = "", time: String = "", minutes: Int = 60, zone: ZoneId = ZoneId.systemDefault()): Intent {
    val day = LocalDate.parse(date)
    val at = Dates.minutes(time)
    val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, title)
        .putExtra(CalendarContract.Events.EVENT_LOCATION, location)
    val start = if (at == null) day.atStartOfDay(ZoneOffset.UTC).toInstant() else LocalDateTime.of(day, java.time.LocalTime.ofSecondOfDay(at * 60L)).atZone(zone).toInstant()
    return intent.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, at == null).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.toEpochMilli())
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start.plusSeconds(if (at == null) 86_400L else minutes * 60L).toEpochMilli())
}
