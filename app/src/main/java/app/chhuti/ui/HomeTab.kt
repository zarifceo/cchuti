package app.chhuti.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

private val side = Modifier.padding(horizontal = 20.dp)

/** Cards on a rail grow with the text in them, up to most of a narrow screen. */
@Composable internal fun wide(width: Dp): Dp = width * LocalConfiguration.current.fontScale.coerceIn(1f, 1.45f)

@Composable internal fun HomeTab() {
    val stage = stage()
    val shelf by stage.book.view.collectAsState()
    val state = (shelf as? Shelf.Open)?.state ?: return
    val today = LocalDate.now()
    val now = Dates.format(today)
    val ahead = remember(state.trips, now) { state.trips.filter { it.endDate >= now }.sortedWith(compareBy({ it.startDate }, { it.name })) }
    val past = remember(state.trips, now) { state.trips.filter { it.endDate < now }.sortedByDescending { it.endDate } }
    val main = ahead.firstOrNull()
    val fresh = past.firstOrNull()?.takeIf { ChronoUnit.DAYS.between(Dates.parse(it.endDate), today) <= 30 }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalRoom.current)) {
        item("top") { Top(main, past.firstOrNull(), today) }
        if (stage.desk.who != null) item("loose") { Box(side) { LooseTrips() } }
        if (main == null && past.isEmpty()) item("first") { FirstTrip() }
        if (main != null) item("main") { tripView(main.id)?.let { MainTrip(it, side.padding(top = 6.dp)) } }
        item("doors") { Doors(main) }
        if (ahead.size == 2) item("second") {
            Section(t(R.string.home_more_trips), side.padding(top = 14.dp, bottom = 8.dp))
            SmallTrip(ahead[1], state.links[ahead[1].id], today, side.fillMaxWidth().height(wide(180.dp)))
        } else if (ahead.size > 2) item("ahead") {
            Rail(t(R.string.home_more_trips), Modifier.padding(top = 14.dp)) { items(ahead.drop(1), key = { it.id }) { SmallTrip(it, state.links[it.id], today, Modifier.width(wide(212.dp)).height(wide(250.dp))) } }
        }
        if (fresh != null) item("fresh") { JustBack(fresh, side.padding(top = 22.dp)) }
        if (main != null || past.isNotEmpty()) item("new") { NewTrip(side.padding(top = 22.dp)) }
        item("ideas") { Ideas(state.trips, today) }
        if (past.isNotEmpty()) item("past") {
            Rail(t(R.string.trips_past), Modifier.padding(top = 18.dp)) { items(past, key = { it.id }) { PastTrip(it) } }
        }
        if (state.deleted.isNotEmpty()) item("bin") { Bin(state.deleted) }
    }
}

// The top

@Composable private fun Top(main: Trip?, last: Trip?, today: LocalDate) {
    val stage = stage()
    val name = stage.home.settings.name.trim()
    val called = name.substringBefore(' ')
    val hour = LocalTime.now().hour
    val hello = when (hour) {
        in 4..11 -> if (called.isEmpty()) t(R.string.home_morning) else t(R.string.home_morning_name, called)
        in 12..16 -> if (called.isEmpty()) t(R.string.home_noon) else t(R.string.home_noon_name, called)
        else -> if (called.isEmpty()) t(R.string.home_evening) else t(R.string.home_evening_name, called)
    }
    val city = main?.basePlace()?.label() ?: main?.name
    val travelling = main != null && main.startDate <= Dates.format(today)
    Box {
        Sky(Modifier.matchParentSize())
        Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Title(hello, line = when { travelling -> t(R.string.home_line_there, city!!); main != null -> t(R.string.home_line_soon, city!!); else -> t(R.string.home_line_none) }) {
                val label = t(R.string.home_your_profile)
                Box(Modifier.size(50.dp).lift(CircleShape, 10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest).clickable(role = Role.Button) { stage.nav.open(Page.Profile) }.semantics { contentDescription = label }, Alignment.Center) {
                    if (name.isEmpty()) Icon(Icons.Rounded.Person, null, tint = MaterialTheme.colorScheme.secondary) else Avatar(name, 44.dp, Modifier.clearAndSetSemantics { })
                }
            }
            Astra(main, last, today)
        }
    }
}

/** What Astra can do for this person right now. Each line is a whole request, so a tap is enough. */
@Composable private fun Astra(main: Trip?, last: Trip?, today: LocalDate) {
    val nav = stage().nav
    if (main == null) {
        val month = monthName(today.plusDays(50).monthValue)
        val hint = if (last?.basePlace() != null) t(R.string.home_ask_after, last.basePlace()!!.label()) else t(R.string.home_ask_where, num(4), month, taka(60_000))
        AstraBar(hint, prompts = listOf(t(R.string.home_ask_beach), t(R.string.home_ask_no_visa, num(5)), t(R.string.home_ask_parents), t(R.string.home_ask_mountains)), onPrompt = { nav.open(Page.Dream(words = it)) }) { nav.open(Page.Dream(words = hint)) }
        return
    }
    val now = Dates.format(today)
    val travelling = main.startDate <= now
    val city = (if (travelling) main.cityOn(now) else main.basePlace())?.label() ?: main.name
    val byDay = main.stops.filter { it.date.isNotEmpty() }.groupBy { it.date }
    val full = main.days.indexOfFirst { byDay[it.date].orEmpty().size >= 5 }
    val empty = main.days.indexOfFirst { byDay[it.date].isNullOrEmpty() }
    val prompts = if (travelling) listOf(t(R.string.home_ask_tired), t(R.string.home_ask_dinner), t(R.string.home_ask_rain))
        else listOfNotNull(if (full >= 0) t(R.string.home_ask_lighter, num(full + 1)) else null, if (empty >= 0) t(R.string.home_ask_fill, num(empty + 1)) else null, t(R.string.home_ask_pack, city), t(R.string.home_ask_halal, city)).take(3)
    AstraBar(if (travelling) t(R.string.home_hint_there, city) else t(R.string.home_hint_before, city), prompts = prompts, onPrompt = { nav.open(Page.Guide(main.id, it)) }) { nav.open(Page.Guide(main.id)) }
}

// The trip that matters now

/** A ticket for the next trip: its picture, what to do next, and the ways in. While it is under way, today's plan takes the place of the next step. */
@Composable private fun MainTrip(view: TripView, modifier: Modifier) {
    val stage = stage()
    val trip = view.trip
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val roomy = LocalConfiguration.current.fontScale <= 1.3f
    var top by remember { mutableIntStateOf(3) }
    var all by remember { mutableIntStateOf(5) }
    val shape = remember(top, all, density) { ticketShape(top / all.toFloat().coerceAtLeast(1f), 28.dp, density = density) }
    val left = ChronoUnit.DAYS.between(view.today, Dates.parse(trip.startDate)).toInt()
    Column(modifier.fillMaxWidth().lift(shape, 18.dp).clip(shape).background(scheme.surfaceContainerLowest).onSizeChanged { all = it.height }) {
        Box(Modifier.fillMaxWidth().heightIn(min = if (view.phase == Phase.DURING) 230.dp else 300.dp).onSizeChanged { top = it.height }.clickable(role = Role.Button) { stage.nav.open(Page.OfTrip(trip.id)) }) {
            Cover(trip, stage.atlas, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(shade))
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!roomy || left < 2) Tag(countdown(trip, view.today), back = scheme.surfaceContainerLowest)
                view.link?.clashes?.size?.takeIf { it > 0 }?.let { Tag(many(R.plurals.clashes, it), icon = Icons.Rounded.ErrorOutline, back = scheme.tertiaryContainer, front = scheme.onTertiaryContainer) }
                Spacer(Modifier.weight(1f))
                val names = view.link?.members?.map { it.name }?.takeIf { it.size > 1 } ?: trip.travellers.map { it.name }
                if (names.size > 1) Faces(if (LocalConfiguration.current.fontScale > 1.3f) names.take(2) else names, wide(32.dp))
            }
            Row(Modifier.align(Alignment.BottomStart).caption(72.dp).padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(trip.name, color = Color.White, style = MaterialTheme.typography.headlineLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(route(trip), color = Color.White.copy(alpha = 0.94f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (roomy && left >= 2) Column(Modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(num(left), color = Color.White, style = MaterialTheme.typography.displayLarge)
                    Text(t(R.string.home_days_to_go), color = Color.White.copy(alpha = 0.94f), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        val line = scheme.outlineVariant
        Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp)) { drawLine(line, Offset.Zero, Offset(size.width, 0f), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 9f))) }
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (view.phase == Phase.DURING) TodayPlan(view) else NextThing(view)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Shortcut(Icons.AutoMirrored.Rounded.EventNote, t(R.string.part_plan), Modifier.weight(1f)) { stage.nav.open(Page.OfTrip(trip.id, "plan")) }
                Shortcut(Icons.Rounded.Map, t(R.string.part_map), Modifier.weight(1f)) { stage.nav.open(Page.OfTrip(trip.id, "map")) }
                Shortcut(Icons.Rounded.ConfirmationNumber, t(R.string.home_book), Modifier.weight(1f)) { stage.nav.open(Page.OfTrip(trip.id, "book")) }
            }
        }
    }
}

@Composable private fun route(trip: Trip): String =
    listOfNotNull(trip.stays().mapNotNull { it.city }.distinctBy { it.name }.map { it.label() }.joinToString(" → ").ifBlank { null }?.takeIf { it != trip.name }, dates(trip.startDate, trip.endDate)).joinToString(" · ")

@Composable private fun Shortcut(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.secondary)
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

private class Doing(val icon: ImageVector, val tone: Tone, val title: String, val text: String, val open: () -> Unit)

@Composable private fun NextThing(view: TripView) {
    val stage = stage()
    val trip = view.trip
    val next = remember(view) { trip.next(stage.atlas, stage.content::country, view.today, view.rates, stage.home.airport) }
    fun go(part: String): () -> Unit = { stage.nav.open(Page.OfTrip(trip.id, part)) }
    fun book(need: String): () -> Unit = { stage.nav.open(Page.Booking(need, trip.id)) }
    val now = Dates.format(view.today)
    val doing = when (next) {
        is Next.Blocked -> Doing(Icons.Rounded.ErrorOutline, Tone.ERROR, t(fitName(next.fit)), t(R.string.home_next_blocked, next.rules.label()), go("prepare"))
        is Next.Entry -> {
            val left = ChronoUnit.DAYS.between(view.today, next.step.date).toInt()
            Doing(if (next.step.kind == StepKind.APPLY) Icons.Rounded.Badge else Icons.AutoMirrored.Rounded.Assignment, if (left <= VisaEngine.CLOSE_DAYS) Tone.WARN else Tone.INFO,
                if (next.step.kind == StepKind.APPLY) t(R.string.home_next_visa, next.rules.label()) else next.step.name,
                if (next.step.kind != StepKind.APPLY) stepText(next.step) else if (left > 1) t(R.string.home_next_visa_days, shortDate(Dates.format(next.step.date)), many(R.plurals.days, left)) else t(R.string.home_next_visa_now, shortDate(Dates.format(next.step.date))), go("prepare"))
        }
        Next.Flight -> Doing(Icons.Rounded.Flight, Tone.INFO, t(R.string.home_next_flight), t(R.string.home_next_flight_text), book("FLIGHT"))
        is Next.Night -> Doing(Icons.Rounded.Hotel, Tone.INFO, t(R.string.home_next_stay, next.city.label()), t(R.string.home_next_stay_text), book("STAY"))
        Next.Days -> Doing(Icons.Rounded.EditCalendar, Tone.INFO, t(R.string.home_next_plan), t(R.string.home_next_plan_text)) { stage.nav.open(Page.Guide(trip.id)) }
        is Next.Reserved -> Doing(bookingIcon(next.booking.kind), Tone.GOOD, next.booking.name, listOfNotNull(if (next.booking.date == now) t(R.string.today) else shortDate(next.booking.date), Dates.minutes(next.booking.time)?.let { clock(it) }).joinToString(" · "), go("book"))
        is Next.Pack -> Doing(Icons.Rounded.Luggage, Tone.INFO, t(R.string.home_next_pack), many(R.plurals.home_left_to_pack, next.left), go("prepare"))
        Next.Ready -> Doing(Icons.Rounded.CheckCircle, Tone.GOOD, t(R.string.home_next_ready), t(R.string.home_next_ready_text), go(""))
    }
    val scheme = MaterialTheme.colorScheme
    val (back, front) = when (doing.tone) { Tone.ERROR -> scheme.errorContainer to scheme.onErrorContainer; Tone.WARN -> scheme.tertiaryContainer to scheme.onTertiaryContainer; Tone.GOOD -> scheme.secondaryContainer to scheme.onSecondaryContainer; else -> scheme.primaryContainer to scheme.onPrimaryContainer }
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = doing.open).padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(48.dp).background(back, MaterialTheme.shapes.small), Alignment.Center) { Icon(doing.icon, null, Modifier.size(25.dp), tint = front) }
        Column(Modifier.weight(1f)) {
            Hint(t(R.string.home_next))
            Text(doing.title, style = MaterialTheme.typography.titleMedium)
            Hint(doing.text)
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(22.dp), tint = scheme.onSurfaceVariant)
    }
}

/** What is left of today, with pictures, the way to the next place, and what is booked. */
@Composable private fun TodayPlan(view: TripView) {
    val stage = stage()
    val context = LocalContext.current
    val today = Dates.format(view.today)
    val route = view.trip.stops.filter { it.date == today }
    val plan = remember(route) { timeline(route, emptyList()) }
    val minute by produceState(LocalTime.now().toSecondOfDay() / 60) { while (true) { delay(60_000); value = LocalTime.now().toSecondOfDay() / 60 } }
    val rest = plan.filter { it.leave > minute }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(view.trip.days.find { it.date == today }?.title?.ifBlank { null } ?: t(R.string.today), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Hint(shortDate(today))
        }
        if (rest.isEmpty()) Text(t(if (route.isEmpty()) R.string.home_today_free else R.string.today_done), Modifier.padding(6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val tomorrow = if (rest.isEmpty()) view.trip.stops.filter { it.date == Dates.format(view.today.plusDays(1)) }.let { timeline(it, emptyList()) }.take(1) else emptyList()
        (rest.take(3) + tomorrow).forEachIndexed { i, item ->
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { stage.nav.open(Page.OfStop(view.id, item.stop.id)) }.padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlacePhoto(item.stop.place, Modifier.size(if (i == 0) 68.dp else 48.dp).clip(MaterialTheme.shapes.small), 240)
                Column(Modifier.weight(1f)) {
                    Hint(if (rest.isEmpty()) t(R.string.home_tomorrow) + " · " + clock(item.arrive) else if (i == 0 && item.arrive <= minute) t(R.string.home_now) else clock(item.arrive), color = if (i == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(item.stop.place.label(), style = if (i == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (i == 0) RoundButton(Icons.Rounded.Directions, t(R.string.directions_to, item.stop.place.label()), back = MaterialTheme.colorScheme.primary, front = MaterialTheme.colorScheme.onPrimary) { context.openPage(item.stop.place.directionsUrl("transit")) }
            }
        }
        view.trip.bookings.filter { it.date == today }.sortedBy { it.time }.forEach { booking ->
            Line(booking.name, Modifier.padding(horizontal = 6.dp), listOfNotNull(Dates.minutes(booking.time)?.let { clock(it) }, booking.details.ifBlank { null }).joinToString(" · "), bookingIcon(booking.kind)) { stage.nav.open(Page.OfTrip(view.id, "book")) }
        }
    }
}

// Quick doors

@Composable private fun Doors(trip: Trip?) {
    val stage = stage()
    val scheme = MaterialTheme.colorScheme
    val door = Modifier.width(wide(84.dp))
    var asking by rememberSaveable { mutableStateOf(false) }
    val country = trip?.mainCountry(stage.atlas)?.takeIf { it != HOME_COUNTRY }
    fun book(need: String) = stage.nav.open(Page.Booking(need, trip?.id))
    LazyRow(Modifier.padding(top = 18.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Door(Icons.Rounded.Flight, t(R.string.home_door_flights), door) { book("FLIGHT") } }
        item { Door(Icons.Rounded.Hotel, t(R.string.home_door_stays), door, scheme.primaryContainer, scheme.onPrimaryContainer) { book("STAY") } }
        item { Door(Icons.Rounded.Train, t(R.string.home_door_transport), door, scheme.tertiaryContainer, scheme.onTertiaryContainer) { book("TRAIN_BUS") } }
        item { Door(Icons.Rounded.DocumentScanner, t(R.string.home_door_import), door) { stage.nav.open(Page.Import(trip?.id)) } }
        item { Door(Icons.Rounded.Translate, t(R.string.home_door_reader), door, scheme.primaryContainer, scheme.onPrimaryContainer) { stage.nav.open(Page.Reader(country)) } }
        item { Door(Icons.Rounded.RecordVoiceOver, t(R.string.home_door_phrases), door, scheme.tertiaryContainer, scheme.onTertiaryContainer) { if (country != null) stage.nav.open(Page.Phrases(country)) else asking = true } }
    }
    if (asking) Sheet(t(R.string.home_phrases_where), { asking = false }) {
        stage.atlas.countries.filter { it.id != HOME_COUNTRY }.map { it to it.label() }.sortedBy { it.second }.forEach { (land, name) -> Line(flag(land.iso) + "  " + name) { asking = false; stage.nav.open(Page.Phrases(land.id)) } }
    }
}

// Other trips

@Composable private fun SmallTrip(trip: Trip, link: ShareLink?, today: LocalDate, modifier: Modifier) {
    val stage = stage()
    PhotoCard(trip.name, modifier, route(trip), picture = { Cover(trip, stage.atlas, it) }, top = {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // A trip with nothing in it yet is still a draft.
            if (link != null && link.clashes.isNotEmpty()) Tag(many(R.plurals.clashes, link.clashes.size), back = MaterialTheme.colorScheme.tertiaryContainer, front = MaterialTheme.colorScheme.onTertiaryContainer)
            else Tag(if (trip.stops.isEmpty() && trip.bookings.isEmpty()) t(R.string.home_draft) else countdown(trip, today), Modifier.weight(1f, fill = false), back = MaterialTheme.colorScheme.surfaceContainerLowest)
            if (link != null && link.members.size > 1) { Spacer(Modifier.weight(1f)); Faces(link.members.map { it.name }.take(2), 26.dp) }
        }
    }) { stage.nav.open(Page.OfTrip(trip.id)) }
}

@Composable private fun PastTrip(trip: Trip) {
    val stage = stage()
    PhotoCard(trip.name, Modifier.width(wide(158.dp)).height(wide(190.dp)), dates(trip.startDate, trip.endDate), picture = { Cover(trip, stage.atlas, it) }) { stage.nav.open(Page.OfTrip(trip.id)) }
}

@Composable private fun JustBack(trip: Trip, modifier: Modifier) {
    val stage = stage()
    val stops = remember(trip) { trip.stops.filter { it.date.isNotEmpty() }.sortedByDescending { it.stars }.distinctBy { it.place.name }.take(3) }
    Card(modifier, { stage.nav.open(Page.Recap(trip.id)) }, color = MaterialTheme.colorScheme.secondaryContainer, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (LocalConfiguration.current.fontScale <= 1.3f) Prints(maxOf(1, stops.size), Modifier.size(118.dp)) { i, m -> stops.getOrNull(i)?.let { PlacePhoto(it.place, m, 300) } ?: Cover(trip, stage.atlas, m) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t(R.string.home_back_title, trip.basePlace()?.label() ?: trip.name), style = MaterialTheme.typography.titleLarge)
                Text(t(R.string.home_back_text), style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Rounded.ChevronRight, null)
        }
    }
}

/** Two ways to a new trip besides Astra, who sits at the top of the page. */
@Composable private fun NewTrip(modifier: Modifier) {
    val stage = stage()
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SoftButton(t(R.string.plan_a_trip), Modifier.weight(1f).heightIn(min = 54.dp), icon = Icons.Rounded.Add) { stage.nav.open(Page.NewTrip()) }
        if (stage.desk.cloud != null) SoftButton(t(R.string.home_join), Modifier.heightIn(min = 54.dp), icon = Icons.Rounded.GroupAdd) { stage.nav.open(Page.Joining()) }
    }
}

@Composable private fun Bin(deleted: List<DeletedTrip>) {
    val stage = stage()
    var open by rememberSaveable { mutableStateOf(false) }
    Column(side.padding(top = 18.dp).animateContentSize()) {
        TextButton({ open = !open }, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(t(R.string.recently_deleted) + " (" + num(deleted.size) + ")")
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
        }
        if (open) deleted.sortedByDescending { it.at }.forEach { old -> Line(old.trip.name, detail = t(R.string.kept_30_days), end = { TextButton({ stage.book.undelete(old.trip.id) }) { Text(t(R.string.bring_back)) } }) }
    }
}

// Nobody has been anywhere yet

@Composable private fun FirstTrip() {
    val stage = stage()
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Box(side.fillMaxWidth().heightIn(min = 390.dp).lift(MaterialTheme.shapes.extraLarge, 18.dp).clip(MaterialTheme.shapes.extraLarge)) {
            Cover("pokhara", "pokhara", listOf("mountains"), Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(shade))
            Column(Modifier.align(Alignment.BottomStart).caption(120.dp).padding(start = 22.dp, end = 22.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t(R.string.home_first_title), Modifier.semantics { heading() }, color = Color.White, style = MaterialTheme.typography.displaySmall)
                Text(t(R.string.home_first_text), color = Color.White, style = MaterialTheme.typography.bodyLarge)
                BigButton(t(R.string.home_first_go), Modifier.padding(top = 8.dp), icon = Icons.Rounded.AutoAwesome) { stage.nav.open(Page.Dream()) }
                Row(Modifier.fillMaxWidth(), Arrangement.Center) {
                    TextButton({ stage.nav.open(Page.NewTrip()) }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(t(R.string.home_first_self)) }
                    if (stage.desk.cloud != null) TextButton({ stage.nav.open(Page.Joining()) }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(t(R.string.home_join)) }
                }
            }
        }
        Rail(t(R.string.home_how)) {
            item { HowStep(1, "kyoto", t(R.string.home_how_1), t(R.string.home_how_1_text), Icons.Rounded.Forum) }
            item { HowStep(2, "japan-by-rail", t(R.string.home_how_2), t(R.string.home_how_2_text), Icons.Rounded.Badge) }
            item { HowStep(3, "nepal-valley-and-lakes", t(R.string.home_how_3), t(R.string.home_how_3_text), Icons.Rounded.Groups) }
        }
    }
}

@Composable private fun HowStep(number: Int, cover: String, title: String, text: String, icon: ImageVector) {
    Column(Modifier.width(wide(236.dp)).lift(MaterialTheme.shapes.medium).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerLowest).semantics(mergeDescendants = true) {}) {
        Box(Modifier.fillMaxWidth().height(124.dp)) {
            Cover(cover, cover, emptyList(), Modifier.fillMaxSize())
            Box(Modifier.padding(12.dp).size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary) }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(num(number) + ". " + title, style = MaterialTheme.typography.titleMedium)
            Hint(text)
        }
    }
}

// Where the next free days can lead

@Composable internal fun occasionName(occasion: Occasion, from: LocalDate): String = when (occasion) {
    Occasion.LANGUAGE_DAY -> t(R.string.home_day_language); Occasion.INDEPENDENCE_DAY -> t(R.string.home_day_independence); Occasion.NEW_YEAR -> t(R.string.home_day_new_year); Occasion.MAY_DAY -> t(R.string.home_day_may)
    Occasion.JULY_DAY -> t(R.string.home_day_july); Occasion.VICTORY_DAY -> t(R.string.home_day_victory); Occasion.CHRISTMAS -> t(R.string.home_day_christmas); Occasion.EID_FITR -> t(R.string.home_day_fitr); Occasion.EID_ADHA -> t(R.string.home_day_adha)
    Occasion.SEASON -> t(R.string.home_day_season, monthName(from.monthValue))
}

@Composable private fun Ideas(trips: List<Trip>, today: LocalDate) {
    val stage = stage()
    val content = stage.content
    val rates by stage.home.rates.table.collectAsState()
    val breaks = remember(trips, today) { breaksAhead(today, trips.filter { it.endDate >= Dates.format(today) }) }
    if (breaks.isEmpty()) return
    var at by rememberSaveable { mutableIntStateOf(0) }
    val free = breaks[at.coerceAtMost(breaks.lastIndex)]
    val ideas by produceState<List<Suggestion>?>(null, free, content, rates) {
        value = withContext(Dispatchers.Default) { ideasFor(free, content.atlas, content::country, content.prices?.levels.orEmpty(), today, rates?.taka.orEmpty(), content.advice?.countries.orEmpty()) }
    }
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.padding(top = 26.dp)) {
        Text(t(R.string.home_free_title), side.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            breaks.forEachIndexed { i, one -> Pill(occasionName(one.occasion, one.from), on = one == free) { at = i } }
        }
        Hint(dates(Dates.format(free.from), Dates.format(free.to)) + " · " + many(R.plurals.days, free.days) + (if (free.leave > 0) " · " + many(R.plurals.home_leave, free.leave) else "") + if (free.moon) ". " + t(R.string.home_moon) else "", side.padding(top = 10.dp))
        val list = ideas
        if (list != null && list.isEmpty()) Text(t(R.string.home_free_none), side.padding(vertical = 14.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (list == null) items(3) { Loading(Modifier.width(wide(190.dp)).height(wide(238.dp))) }
            else items(list, key = { it.guide.id }) { idea ->
                PhotoCard(idea.guide.label(), Modifier.width(wide(190.dp)).height(wide(238.dp)), idea.country.label(), picture = { Cover(idea.guide, it) }, top = {
                    val by = idea.visa?.applyBy
                    val soon = by != null && by <= today.plusDays(VisaEngine.CLOSE_DAYS)
                    Tag(if (idea.visa == null) t(R.string.home_no_passport) else if (by != null) t(R.string.home_apply_by, Dates.show(by, "d MMM", locale())) else t(visaName(idea.visa.country.visa.kind)), Modifier.padding(12.dp),
                        back = if (soon) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest, front = if (soon) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface)
                }) { shown = idea.guide.id }
            }
        }
    }
    ideas?.find { it.guide.id == shown }?.let { IdeaSheet(it, free) { shown = null } }
}

/** Why this place works on those days, in the words of the reviewed rules. */
@Composable private fun IdeaSheet(idea: Suggestion, free: Break, close: () -> Unit) = Sheet(idea.guide.label(), close) {
    val stage = stage()
    Cover(idea.guide, Modifier.fillMaxWidth().height(190.dp).clip(MaterialTheme.shapes.medium))
    Text(idea.guide.line(), style = MaterialTheme.typography.bodyLarge)
    val month = mainMonth(free.from, free.to)
    val visa = idea.visa
    Fact(Icons.Rounded.Badge, if (visa == null) t(R.string.home_country) else t(visaName(visa.country.visa.kind)), visa?.let { verdictText(it) })
    Fact(Icons.Rounded.WbSunny, t(if (idea.season == Season.GOOD) R.string.season_good else R.string.season_mixed, monthName(month)),
        stage.content.climate[idea.guide.id]?.let { t(R.string.usual_weather, it.high[month - 1], many(R.plurals.rainy_days, it.rain[month - 1])) })
    Fact(Icons.Rounded.Route, t(R.string.home_far, distance(idea.km)), null)
    if (visa != null) Hint(t(R.string.checked_on, longDate(visa.country.checkedOn)) + ". " + t(R.string.rules_disclaimer))
    BigButton(t(R.string.home_plan_these), icon = Icons.Rounded.AutoAwesome) { close(); stage.nav.open(Page.Dream(idea.guide.place, Dates.format(free.from), Dates.format(free.to))) }
    SoftButton(t(R.string.home_see_guide), Modifier.fillMaxWidth()) { close(); stage.nav.open(Page.OfGuide(idea.guide.id)) }
}

@Composable private fun Fact(icon: ImageVector, title: String, text: String?) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, Modifier.padding(top = 1.dp).size(23.dp), tint = MaterialTheme.colorScheme.secondary)
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleSmall); if (!text.isNullOrBlank()) Hint(text) }
    }
}
