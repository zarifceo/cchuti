package app.chhuti.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.delay
import java.time.LocalTime

/** What a day looks like at one moment: where the group is or goes next, and what follows. */
internal class Moment(val at: TimedStop?, val here: Boolean, val rest: List<TimedStop>)
internal fun momentOf(plan: List<TimedStop>, now: Int): Moment {
    val left = plan.filter { it.leave > now }
    return Moment(left.firstOrNull(), left.firstOrNull()?.let { it.arrive <= now } == true, left.drop(1))
}

/** The rest of today, with the place that matters now first. */
@Composable internal fun Today(view: TripView, go: (Part, Int?) -> Unit) {
    val stage = stage()
    val trip = view.trip
    val today = Dates.format(view.today)
    val index = trip.days.indexOfFirst { it.date == today }
    val route = trip.stops.filter { it.date == today }
    val legs = rememberLegs(route)
    val now by produceState(LocalTime.now().toSecondOfDay() / 60) { while (true) { delay(20_000); value = LocalTime.now().toSecondOfDay() / 60 } }
    val moment = momentOf(timeline(route, legs.toList()), now)
    val city = trip.cityOn(today)
    val (forecast) = rememberForecast(city)
    val weather = forecast?.days?.find { it.date == today }
    Section(trip.days.getOrNull(index)?.title?.ifBlank { null } ?: city?.label() ?: shortDate(today), action = t(R.string.whole_day)) { go(Part.PLAN, index) }
    val feature = moment.at
    if (feature != null) NowCard(view, feature, moment.here, now, weather)
    else PhotoCard(t(if (route.isEmpty()) R.string.today_open else R.string.today_done), Modifier.fillMaxWidth().height(230.dp), city?.label(), MaterialTheme.shapes.large, true, { CityPhoto(city, trip.name, it) }, { weather?.let { Sky(it, Modifier.padding(14.dp)) } }) { go(Part.PLAN, index) }

    if (moment.rest.isNotEmpty()) Column {
        Hint(t(R.string.trip_later_today), Modifier.padding(bottom = 6.dp))
        moment.rest.forEach { item ->
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { stage.nav.open(Page.OfStop(trip.id, item.stop.id)) }.padding(vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                PlacePhoto(item.stop.place, Modifier.size(58.dp).clip(MaterialTheme.shapes.small), 200)
                Column(Modifier.weight(1f)) { Text(item.stop.place.label(), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis); Hint(clock(item.arrive) + " · " + duration(item.stop.minutes)) }
                Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    val bookings = trip.bookings.filter { it.date == today }.sortedBy { it.time }
    if (bookings.isNotEmpty()) Card(padding = 6.dp, gap = 0.dp) {
        bookings.forEach { Line(it.name, Modifier.padding(horizontal = 12.dp), listOfNotNull(Dates.minutes(it.time)?.let { at -> clock(at) }, it.details.lineSequence().first().ifBlank { null }).joinToString(" · "), bookingIcon(it.kind)) { go(Part.BOOK, null) } }
    }
    if (view.canEdit) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigButton(t(R.string.trip_quick_bill), Modifier.weight(1f), icon = Icons.Rounded.Add) { stage.nav.open(Page.OfBill(trip.id)) }
        val scan = t(R.string.trip_scan)
        FilledTonalIconButton({ stage.nav.open(Page.Import(trip.id)) }, Modifier.size(54.dp), shape = MaterialTheme.shapes.medium) { Icon(Icons.Rounded.DocumentScanner, scan) }
    }
    trip.days.getOrNull(index + 1)?.let { Tomorrow(view, it, index + 1, go) }
}

@Composable private fun Sky(day: ForecastDay, modifier: Modifier = Modifier) =
    Tag(t(R.string.low_high, day.low, day.high) + if ((day.rain ?: 0) >= 40) " · " + t(R.string.percent, day.rain!!) else "", modifier, skyIcon(day.code), MaterialTheme.colorScheme.surfaceContainerLowest)

@Composable private fun NowCard(view: TripView, item: TimedStop, here: Boolean, now: Int, weather: ForecastDay?) {
    val stage = stage()
    val context = LocalContext.current
    val name = item.stop.place.label()
    Box(Modifier.fillMaxWidth().heightIn(min = 300.dp).lift(MaterialTheme.shapes.large).clip(MaterialTheme.shapes.large).clickable(role = Role.Button) { stage.nav.open(Page.OfStop(view.id, item.stop.id)) }) {
        PlacePhoto(item.stop.place, Modifier.matchParentSize(), 960)
        Box(Modifier.matchParentSize().background(shade))
        Row(Modifier.padding(14.dp), Arrangement.spacedBy(8.dp)) {
            Tag(t(if (here) R.string.trip_now else R.string.trip_next), back = MaterialTheme.colorScheme.primary, front = MaterialTheme.colorScheme.onPrimary)
            weather?.let { Sky(it) }
        }
        Row(Modifier.align(Alignment.BottomStart).caption(72.dp * LocalConfiguration.current.fontScale).padding(18.dp), Arrangement.spacedBy(12.dp), Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(if (here) t(R.string.trip_until, clock(item.leave)) else clock(item.arrive) + " · " + t(R.string.trip_in, duration((item.arrive - now).coerceAtLeast(1))), color = Color.White, style = MaterialTheme.typography.titleSmall)
                Text(name, color = Color.White, style = MaterialTheme.typography.headlineLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (item.stop.notes.isNotBlank()) Text(item.stop.notes, color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            FilledIconButton({ context.openPage(item.stop.place.directionsUrl("transit")) }, Modifier.size(56.dp)) { Icon(Icons.Rounded.Directions, t(R.string.directions_to, name), Modifier.size(28.dp)) }
        }
    }
}

@Composable private fun Tomorrow(view: TripView, day: DayPlan, index: Int, go: (Part, Int?) -> Unit) {
    val stops = view.trip.stops.filter { it.date == day.date }
    val city = view.trip.cityOn(day.date)
    Card(onClick = { go(Part.PLAN, index) }, padding = 12.dp) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            stops.firstOrNull()?.let { PlacePhoto(it.place, Modifier.size(72.dp).clip(MaterialTheme.shapes.small), 300) } ?: CityPhoto(city, view.trip.name, Modifier.size(72.dp).clip(MaterialTheme.shapes.small))
            Column(Modifier.weight(1f)) {
                Hint(t(R.string.trip_tomorrow) + (city?.let { " · " + it.label() } ?: ""))
                Strong(day.title.ifBlank { stops.firstOrNull()?.place?.label() ?: t(R.string.day_empty) }, lines = 2)
                if (stops.isNotEmpty()) Hint(listOfNotNull(many(R.plurals.stops, stops.size), Dates.minutes(stops.first().time)?.let { t(R.string.trip_starts, clock(it)) }).joinToString(" · "))
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Home again: the story, the pictures, and what is still to be settled. */
@Composable internal fun Afterwards(view: TripView, go: (Part, Int?) -> Unit) {
    val stage = stage()
    val trip = view.trip
    RecapCard(view)
    val open = trip.stops.count { it.date.isNotEmpty() && it.stars == 0 && it.reflection.isBlank() }
    if (open > 0) StepCard(t(R.string.how_was_it), t(R.string.trip_rate_text), Icons.AutoMirrored.Rounded.MenuBook, Tone.WARN, t(R.string.trip_part_memories)) { go(Part.MEMORIES, null) }
    val debts = remember(trip) { trip.settlements() }
    if (debts.isNotEmpty()) StepCard(t(R.string.settle_up), t(R.string.pays, debts.first().from.name, debts.first().to.name) + ": " + taka(debts.first().amount), Icons.Rounded.Handshake, Tone.WARN, t(R.string.part_money)) { go(Part.MONEY, null) }
}

@Composable internal fun RecapCard(view: TripView) {
    val stage = stage()
    Box(Modifier.fillMaxWidth().heightIn(min = 210.dp).lift(MaterialTheme.shapes.large).clip(MaterialTheme.shapes.large).auroraEdge(MaterialTheme.shapes.large, 2.dp).clickable(role = Role.Button) { stage.nav.open(Page.Recap(view.id)) }) {
        val own = view.trip.photos.lastOrNull()
        if (own != null) OwnPhoto(own, Modifier.matchParentSize()) else CityPhoto(view.trip.basePlace(), view.trip.name, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(shade))
        Row(Modifier.align(Alignment.BottomStart).caption(56.dp).padding(18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Orb(46.dp)
            Column(Modifier.weight(1f)) {
                Text(t(R.string.trip_recap), color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Text(t(R.string.trip_recap_text), color = Color.White, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
