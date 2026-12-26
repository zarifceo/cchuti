package app.chhuti.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chhuti.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

internal enum class Part { OVERVIEW, PLAN, MAP, MONEY, PREPARE }
private fun title(part: Part) = when (part) { Part.OVERVIEW -> R.string.part_overview; Part.PLAN -> R.string.part_plan; Part.MAP -> R.string.part_map; Part.MONEY -> R.string.part_money; Part.PREPARE -> R.string.part_prepare }

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun TripPage(view: TripView) {
    val stage = stage()
    val context = LocalContext.current
    val trip = view.trip
    var part by rememberSaveable { mutableStateOf(Part.OVERVIEW) }
    var menu by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var day by rememberSaveable { mutableStateOf(trip.days.indexOfFirst { it.date == Dates.format(view.today) }.coerceAtLeast(0)) }
    val copyName = t(R.string.copy_of, trip.name)
    val deleted = t(R.string.trip_deleted)
    val undo = t(R.string.undo)
    Scaffold(topBar = {
        Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
            TopAppBar({ Column { Text(trip.name, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge); Hint(dates(trip.startDate, trip.endDate)) } },
                navigationIcon = { IconButton({ stage.nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back)) } },
                actions = {
                    if (stage.desk.cloud != null) IconButton({ stage.nav.open(Page.Together(trip.id)) }) {
                        BadgedBox({ if (view.link?.clashes?.isNotEmpty() == true) Badge() }) { Icon(if (view.shared) Icons.Rounded.Group else Icons.Rounded.GroupAdd, t(R.string.plan_together)) }
                    }
                    IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, t(R.string.more)) }
                    DropdownMenu(menu, { menu = false }) {
                        @Composable fun item(text: Int, icon: ImageVector, action: () -> Unit) = DropdownMenuItem({ Text(t(text)) }, { menu = false; action() }, leadingIcon = { Icon(icon, null) })
                        if (view.canEdit) item(R.string.edit_trip, Icons.Rounded.Edit) { stage.nav.open(Page.EditTrip(trip.id)) }
                        item(R.string.export_pdf, Icons.Rounded.PictureAsPdf) { ExportTrip.share(context, trip, view.content, pdf = true) }
                        item(R.string.export_text, Icons.Rounded.Share) { ExportTrip.share(context, trip, view.content, pdf = false) }
                        item(R.string.duplicate, Icons.Rounded.ContentCopy) {
                            val copy = trip.privateCopy(copyName)
                            stage.book.put(copy)
                            stage.nav.open(Page.OfTrip(copy.id))
                        }
                        if (view.shared) item(R.string.history, Icons.Rounded.History) { stage.nav.open(Page.History(trip.id)) }
                        if (view.shared) item(R.string.leave_or_stop, Icons.Rounded.GroupRemove) { stage.nav.open(Page.Together(trip.id)) }
                        else item(R.string.delete_trip, Icons.Rounded.DeleteOutline) { deleting = true }
                    }
                }, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface))
            PrimaryScrollableTabRow(part.ordinal, Modifier.fillMaxWidth(), edgePadding = 12.dp, containerColor = MaterialTheme.colorScheme.surface, minTabWidth = 66.dp) {
                Part.entries.forEach { item -> Tab(part == item, { part = item }, text = { Text(t(title(item)), style = MaterialTheme.typography.labelLarge, maxLines = 1) }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }) { inside ->
        Box(Modifier.fillMaxSize().padding(inside).consumeWindowInsets(inside)) {
            when (part) {
                Part.OVERVIEW -> Overview(view) { to, at -> part = to; if (at != null) day = at }
                Part.PLAN -> PlanTab(view, day) { day = it }
                Part.MAP -> MapTab(view, day) { day = it }
                Part.MONEY -> MoneyTab(view)
                Part.PREPARE -> PrepareTab(view)
            }
        }
    }
    if (deleting) Ask(t(R.string.delete_trip), t(R.string.delete_trip_text), t(R.string.delete), danger = true, dismiss = { deleting = false }) {
        deleting = false
        stage.nav.leave(trip.id)
        stage.book.delete(trip.id)
        stage.say(deleted, undo) { stage.book.undelete(trip.id) }
    }
}

/** A separate private trip with the same plan. Votes, comments and money that changed hands belong to the original. */
internal fun Trip.privateCopy(name: String) = copy(id = UUID.randomUUID().toString(), name = name.take(120), polls = emptyList(), comments = emptyList(),
    stops = stops.map { it.copy(id = UUID.randomUUID().toString(), votes = emptyMap(), stars = 0, reflection = "") }, travellers = travellers.map { it.copy(member = null) })

@Composable private fun Overview(view: TripView, go: (Part, Int?) -> Unit) {
    val stage = stage()
    val trip = view.trip
    var tool by rememberSaveable { mutableStateOf<Tool?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.fillMaxWidth().height(200.dp).clip(MaterialTheme.shapes.large)) {
            Cover(trip, stage.atlas, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(shade))
            Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                Text(countdown(trip, view.today), color = Color.White, style = MaterialTheme.typography.displaySmall)
                Text((trip.stays().mapNotNull { it.city }.distinctBy { it.name }.map { it.label() }.joinToString(" → ").ifBlank { t(R.string.no_place_yet) }) + " · " + many(R.plurals.people, trip.travellers.size),
                    color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        ShareNotices(view)
        when (view.phase) {
            Phase.BEFORE -> NextStep(view) { go(Part.PREPARE, null) }
            Phase.DURING -> Today(view) { go(Part.PLAN, trip.days.indexOfFirst { it.date == Dates.format(view.today) }) }
            Phase.AFTER -> if (trip.stops.any { it.stars == 0 && it.reflection.isBlank() }) Banner(t(R.string.how_was_it_text), title = t(R.string.how_was_it), action = t(R.string.part_plan)) { go(Part.PLAN, 0) }
        }
        ForecastStrip(view)
        Tools { tool = it }
        if (stage.desk.cloud != null) PeopleCard(view)
        Stays(view)
        if (view.shared) Polls(view)
        Notes(view)
        if (view.shared) Talk(view, "")
    }
    tool?.let { ToolSheet(it, trip) { tool = null } }
}

// What comes next

@Composable internal fun stepText(step: EntryStep): String = when (step.kind) {
    StepKind.PASSPORT -> t(R.string.passport_until, longDate(Dates.format(step.date)))
    StepKind.WINDOW_OPENS -> t(R.string.apply_from, longDate(Dates.format(step.date)))
    StepKind.APPLY -> t(R.string.apply_by, longDate(Dates.format(step.date)))
    StepKind.ARRIVAL_FORM -> t(R.string.fill_form, step.name, longDate(Dates.format(step.date)))
}
internal fun EntryStep.key() = "step:" + kind.name.lowercase() + if (name.isEmpty()) "" else ":$name"

/** The one thing to look at before leaving: a border that says no, the nearest deadline, or the nearest booking. */
@Composable private fun NextStep(view: TripView, open: () -> Unit) {
    val blocking = setOf(Fit.NOT_OPEN, Fit.TOO_LATE, Fit.STAY_TOO_LONG, Fit.LIMITED)
    val blocked = view.borders.firstOrNull { view.assess(it).fit in blocking }
    val (step, rules) = view.borders.flatMapIndexed { i, rules ->
        val first = view.visits.first { it.country == rules.id }.first
        VisaEngine.steps(rules, Dates.parse(first)).filter { it.kind == StepKind.APPLY || it.kind == StepKind.ARRIVAL_FORM }
            .filter { (if (i == 0) "" else rules.id + "/") + it.key() !in view.trip.checkedDocuments }.map { it to rules }
    }.minByOrNull { it.first.date } ?: (null to null)
    val booking = view.trip.bookings.filter { it.date >= Dates.format(view.today) }.minByOrNull { it.date + it.time }
    when {
        blocked != null -> Verdict(view, blocked, Modifier.clickable(onClick = open))
        step != null -> Banner(stepText(step), tone = if (step.date <= view.today.plusDays(VisaEngine.CLOSE_DAYS)) Tone.WARN else Tone.INFO, title = if (view.borders.size > 1) t(R.string.entry_to, rules!!.label()) else t(R.string.next_step), action = t(R.string.part_prepare)) { open() }
        view.borders.isEmpty() && view.trip.basePlace() != null -> NoRules(view)
        booking != null -> Banner(longDate(booking.date) + " · " + booking.name, title = t(R.string.next_booking), action = t(R.string.part_prepare)) { open() }
        view.borders.isNotEmpty() -> Banner(t(R.string.entry_ready), tone = Tone.GOOD)
    }
}

/** The rest of today, with the next stop first. */
@Composable private fun Today(view: TripView, open: () -> Unit) {
    val context = LocalContext.current
    val today = Dates.format(view.today)
    val route = view.trip.stops.filter { it.date == today }
    val plan = remember(route) { timeline(route, emptyList()) }
    val now = LocalTime.now().toSecondOfDay() / 60
    val rest = plan.filter { it.leave > now }
    Card(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Hint(t(R.string.today), color = MaterialTheme.colorScheme.onSecondaryContainer); Strong(view.trip.days.find { it.date == today }?.title?.ifBlank { null } ?: view.trip.cityOn(today)?.label() ?: shortDate(today)) }
            TextButton(open) { Text(t(R.string.whole_day)) }
        }
        if (rest.isEmpty()) Text(t(if (route.isEmpty()) R.string.today_open else R.string.today_done))
        rest.take(3).forEachIndexed { i, item ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(clock(item.arrive), Modifier.widthIn(min = 58.dp), style = MaterialTheme.typography.titleSmall)
                Text(item.stop.place.label(), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (i == 0) RoundButton(Icons.Rounded.Directions, t(R.string.directions_to, item.stop.place.label())) { context.openPage(item.stop.place.directionsUrl("transit")) }
            }
        }
        view.trip.bookings.filter { it.date == today }.sortedBy { it.time }.forEach { Line(it.name, detail = listOf(it.time.ifBlank { null }?.let { time -> clock(Dates.minutes(time) ?: 0) }, it.details.ifBlank { null }).filterNotNull().joinToString(" · "), icon = bookingIcon(it.kind)) }
    }
}

@Composable private fun Tools(pick: (Tool) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Tool.entries.forEach { tool ->
            Surface({ pick(tool) }, Modifier.weight(1f).heightIn(min = 82.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onSurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.padding(horizontal = 4.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(toolIcon(tool), null, tint = MaterialTheme.colorScheme.secondary)
                    Text(t(toolName(tool)), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
                }
            }
        }
    }
}

// Where the nights are

@Composable private fun Stays(view: TripView) {
    val context = LocalContext.current
    val trip = view.trip
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val stays = trip.stays()
    Section(t(R.string.route), action = if (view.canEdit) t(R.string.add_city) else null) { editing = -1 }
    val adults = trip.travellers.count { it.kind != "Child" }
    Card(padding = 0.dp, gap = 0.dp) {
        stays.forEachIndexed { i, stay ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val nights = trip.nights(stay)
            val booked = trip.bookings.filter { it.kind == "Stay" && it.date in trip.days[stay.first].date..trip.days[stay.last].date }
            Column(Modifier.fillMaxWidth().then(if (view.canEdit) Modifier.clickable(role = Role.Button) { editing = i } else Modifier).padding(16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (stay.arriveBy.isNotBlank() && stay.arriveBy != "None") Icon(transportIcon(stay.arriveBy), t(transportName(stay.arriveBy)), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.secondary)
                    Strong(stay.city?.label() ?: t(R.string.no_place_yet), Modifier.weight(1f))
                    if (view.canEdit) Icon(Icons.Rounded.Edit, t(R.string.change), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Hint(dates(trip.days[stay.first].date, trip.days[stay.last].date) + " · " + many(R.plurals.days, stay.last - stay.first + 1))
                booked.forEach { Text(it.name, style = MaterialTheme.typography.labelLarge) }
                if (stay.city != null && nights != null && booked.isEmpty()) TextButton({ context.openPage(stay.city.hotelsUrl(nights.first, nights.second, adults, trip.travellers.size - adults)) }, contentPadding = PaddingValues(0.dp)) { Text(t(R.string.find_stay)) }
            }
        }
    }
    editing?.let { index -> StaySheet(view, stays.getOrNull(index)) { editing = null } }
}

/** Changes where some days are spent. Null adds a city. */
@Composable private fun StaySheet(view: TripView, stay: Stay?, close: () -> Unit) = Sheet(t(if (stay == null) R.string.add_city else R.string.change_city), close) {
    val trip = view.trip
    val atlas = view.content.atlas
    var city by rememberSaveable { mutableStateOf(stay?.city) }
    var first by rememberSaveable { mutableIntStateOf(stay?.first ?: trip.days.lastIndex) }
    var last by rememberSaveable { mutableIntStateOf(stay?.last ?: trip.days.lastIndex) }
    var mode by rememberSaveable { mutableStateOf(stay?.arriveBy.orEmpty().takeIf { it != "None" }.orEmpty()) }
    var places by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val said = t(R.string.route_changed)
    PickField(t(R.string.city), city?.label() ?: t(R.string.choose_place), icon = Icons.Rounded.LocationCity) { searching = true }
    PickField(t(R.string.dates), dates(trip.days[first].date, trip.days[last].date)) { picking = true }
    Section(t(R.string.arrive_by))
    WrapChips(transports, listOf(mode), single = true, icon = ::transportIcon, label = { t(transportName(it)) }) { mode = if (mode == it) "" else it }
    val guide = atlas.guideFor(city)
    if (guide != null && (stay == null || stay.city == null || !stay.city.sameAs(guide.place))) Switched(t(R.string.suggested_plan), places, t(R.string.suggested_plan_text)) { places = it }
    BigButton(t(R.string.save_changes), enabled = city != null) {
        val place = requireNotNull(city)
        view.edit(said) { old ->
            // Where the whole trip is one stay, changing its city changes the destination too.
            val whole = first == 0 && last == old.days.lastIndex
            val next = old.assignCity(first, last, place, mode).let { if (whole || it.basePlace() == null) it.copy(destination = place, countryId = atlas.countryOf(place)?.id) else it }
            if (places && guide != null) next.withPlacesFrom(guide, next.days.subList(first, last + 1).map { it.date }) else next
        }
        close()
    }
    if (searching) PlaceSearch(t(R.string.city), trip.basePlace(), { searching = false }) { city = it; searching = false }
    if (picking) RangePicker(Dates.parse(trip.days[first].date), Dates.parse(trip.days[last].date), { picking = false }) { from, to ->
        first = trip.days.indexOfFirst { it.date == Dates.format(from) }.takeIf { it >= 0 } ?: 0
        last = trip.days.indexOfFirst { it.date == Dates.format(to) }.takeIf { it >= first } ?: trip.days.lastIndex
    }
}

// Notes

@Composable private fun Notes(view: TripView) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var idea by rememberSaveable { mutableStateOf("") }
    val trip = view.trip
    val gone = t(R.string.idea_removed)
    Section(t(R.string.notes), action = if (view.canEdit) t(if (trip.memo.isBlank()) R.string.write else R.string.change) else null) { editing = true }
    if (trip.memo.isNotBlank()) Card(onClick = if (view.canEdit) ({ editing = true }) else null) { Text(trip.memo) }
    else if (trip.ideas.isEmpty()) Hint(t(R.string.notes_text))
    trip.ideas.forEach { text ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lightbulb, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.tertiary)
            Text(text, Modifier.weight(1f).padding(horizontal = 10.dp))
            if (view.canEdit) IconButton({ view.edit(gone) { it.copy(ideas = it.ideas - text) } }) { Icon(Icons.Rounded.Close, t(R.string.remove_named, text)) }
        }
    }
    if (view.canEdit) {
        fun add() { val text = idea.trim(); if (text.isNotEmpty()) { view.edit { it.copy(ideas = (it.ideas + text).distinct()) }; idea = "" } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Input(t(R.string.add_idea), idea, Modifier.weight(1f), limit = 200, done = ::add) { idea = it }
            RoundButton(Icons.Rounded.Add, t(R.string.add_idea), enabled = idea.isNotBlank(), back = MaterialTheme.colorScheme.secondaryContainer, front = MaterialTheme.colorScheme.onSecondaryContainer, onClick = ::add)
        }
    }
    if (editing) Sheet(t(R.string.notes), { editing = false }) {
        var text by rememberSaveable { mutableStateOf(trip.memo) }
        Input(t(R.string.notes), text, lines = 6, limit = 10_000) { text = it }
        BigButton(t(R.string.save_changes)) { view.edit { it.copy(memo = text.trim()) }; editing = false }
        Spacer(Modifier.height(80.dp))
    }
}
