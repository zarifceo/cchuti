package app.chhuti.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.time.temporal.ChronoUnit

/** What this trip needs now: before it the way there, during it today, after it what stays. */
@Composable internal fun Overview(view: TripView, go: (Part, Int?) -> Unit) {
    val stage = stage()
    val trip = view.trip
    var tool by rememberSaveable { mutableStateOf<Tool?>(null) }
    Scrolling {
        ShareNotices(view)
        ShutNotices(view)
        when (view.phase) {
            Phase.BEFORE -> NextStep(view, go)
            Phase.DURING -> Today(view, go)
            Phase.AFTER -> Afterwards(view, go)
        }
        if (view.phase != Phase.AFTER) {
            RouteLine(view)
            ForecastStrip(view)
        }
        Dials(view, go)
        Tools(view) { tool = it }
        if (stage.desk.cloud != null) PeopleCard(view)
        if (view.phase == Phase.AFTER) RouteLine(view)
        if (view.shared) Together { Polls(view) }
        Together { Notes(view) }
        if (trip.kept.isNotEmpty()) Together { KeptJournal(view) }
        if (view.shared) Together { Talk(view, "") }
    }
    tool?.let { ToolSheet(it, trip) { tool = null } }
}

/** A heading and what belongs to it, closer to each other than to the rest. */
@Composable internal fun Together(body: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = body)

/** The bookings of this trip. The list with links to book stands here once it is built. */
@Composable internal fun TripBookings(view: TripView) = Bookings(view)

/** A city's cover. A place without a guide gets its own drawn landscape instead of a plain sign. */
@Composable internal fun CityPhoto(city: Place?, seed: String, modifier: Modifier = Modifier) {
    val atlas = stage().atlas
    val guide = remember(city) { atlas.guideFor(city) }
    Cover(guide?.id, city?.name ?: seed, guide?.themes ?: listOf("city"), modifier)
}

/** For a picture beside words: it takes their height instead of asking for its own, which a drawn tile can't tell. */
internal fun Modifier.beside(): Modifier = this.then(Beside)
private object Beside : LayoutModifier {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints) = measurable.measure(constraints).let { layout(it.width, it.height) { it.place(0, 0) } }
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = 0
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) = 0
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = 0
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = 0
}

/** One thing to do, said large, with the way to do it. */
@Composable internal fun StepCard(label: String, text: String, icon: ImageVector, tone: Tone, action: String? = null, onAction: () -> Unit = {}) {
    val (back, front) = tones(tone)
    Card(onClick = if (action == null) null else onAction, padding = 18.dp, gap = 14.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(48.dp).background(back, MaterialTheme.shapes.small), Alignment.Center) { Icon(icon, null, Modifier.size(25.dp), tint = front) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Hint(label)
                Text(text, style = MaterialTheme.typography.titleMedium)
                if (action != null) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Text(action, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/** Stays in a city during days when visitors may not be there. */
@Composable private fun ShutNotices(view: TripView) {
    val trip = view.trip
    if (!trip.rulesApply) return
    trip.stays().forEach { stay ->
        val guide = view.content.atlas.guideFor(stay.city) ?: return@forEach
        guide.shutDuring(trip.days[stay.first].date, trip.days[stay.last].date)?.let { Banner(t(R.string.shut_during, guide.label(), longDate(it.from), longDate(it.to)), tone = Tone.ERROR, title = t(R.string.before_you_go)) }
    }
}

/** What this phone's owner wrote about places that somebody else has since taken out of the plan. */
@Composable internal fun KeptJournal(view: TripView) {
    if (view.trip.kept.isEmpty()) return
    val gone = t(R.string.journal_removed)
    Section(t(R.string.kept_journal))
    Hint(t(R.string.kept_journal_text))
    view.trip.kept.entries.sortedBy { it.value.date }.forEach { (id, note) ->
        Card(gap = 4.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Strong(note.name); if (note.date.isNotBlank()) Hint(shortDate(note.date)) }
                IconButton({ view.edit(gone) { it.copy(kept = it.kept - id) } }) { Icon(Icons.Rounded.Close, t(R.string.remove_named, note.name)) }
            }
            if (note.stars > 0) { val said = many(R.plurals.stars, note.stars); Text("★".repeat(note.stars), Modifier.clearAndSetSemantics { contentDescription = said }, color = MaterialTheme.colorScheme.tertiary) }
            if (note.reflection.isNotBlank()) Text(note.reflection)
        }
    }
}

// What comes next

@Composable internal fun stepText(step: EntryStep): String { val context = LocalContext.current; val locale = locale(); return remember(step, locale) { Words(context).step(step) } }

/** The one thing to look at before leaving: a border that says no, the nearest deadline, an empty plan, or the nearest booking. */
@Composable private fun NextStep(view: TripView, go: (Part, Int?) -> Unit) {
    val trip = view.trip
    val prepare = t(R.string.part_prepare)
    val blocking = setOf(Fit.NOT_OPEN, Fit.TOO_LATE, Fit.STAY_TOO_LONG, Fit.LIMITED)
    val blocked = view.borders.firstOrNull { view.assess(it).fit in blocking }
    val (step, rules) = view.borders.filter { trip.rulesApply }.flatMap { rules ->
        view.steps(rules).filter { (it.kind == StepKind.APPLY || it.kind == StepKind.ARRIVAL_FORM) && rules.tick(it) !in trip.checkedDocuments }.map { it to rules }
    }.minByOrNull { it.first.date } ?: (null to null)
    val booking = trip.bookings.filter { it.date >= Dates.format(view.today) }.minByOrNull { it.date + it.time }
    fun prepare() = go(Part.PREPARE, null)
    @Composable fun verdict(rules: CountryFile) {
        val result = remember(view, rules) { view.assess(rules) }
        StepCard(t(R.string.entry_to, rules.label()), t(fitName(result.fit)), Icons.Rounded.Badge, fitTone(result.fit), prepare, ::prepare)
    }
    when {
        blocked != null -> verdict(blocked)
        step != null -> StepCard(if (view.borders.size > 1) t(R.string.entry_to, rules!!.label()) else t(R.string.next_step), stepText(step), Icons.Rounded.Badge,
            if (step.date <= view.today.plusDays(VisaEngine.CLOSE_DAYS)) Tone.WARN else Tone.GOOD, prepare, ::prepare)
        view.borders.isEmpty() && trip.basePlace() != null && trip.mainCountry(view.content.atlas) != HOME_COUNTRY -> NoRules(view)
        trip.stops.isEmpty() -> StepCard(t(R.string.next_step), t(R.string.trip_no_plan), Icons.Rounded.EditCalendar, Tone.INFO, t(R.string.part_plan)) { go(Part.PLAN, 0) }
        booking != null -> StepCard(t(R.string.next_booking), booking.name + " · " + longDate(booking.date), bookingIcon(booking.kind), Tone.GOOD, t(R.string.trip_part_book)) { go(Part.BOOK, null) }
        view.borders.isNotEmpty() && !trip.rulesApply -> verdict(view.borders.first())
        view.borders.isNotEmpty() -> StepCard(t(R.string.next_step), t(R.string.entry_ready), Icons.Rounded.TaskAlt, Tone.GOOD)
        else -> NoRules(view)
    }
}

// Numbers at a glance

/** What is ticked off for the borders and in the bags. */
internal class Readiness(val papers: Int, val allPapers: Int, val packed: Int, val allPacked: Int) {
    val done get() = papers + packed
    val all get() = allPapers + allPacked
    val part get() = if (all == 0) 0f else done / all.toFloat()
}
internal fun TripView.readiness(): Readiness {
    val keys = if (!trip.rulesApply) emptyList() else borders.flatMap { rules -> steps(rules).filter { it.kind != StepKind.WINDOW_OPENS }.map(rules::tick) + rules.documents.map(rules::tick) }.distinct()
    return Readiness(keys.count { it in trip.checkedDocuments }, keys.size, trip.checklist.count { it.done }, trip.checklist.size)
}

/** A share of something as a thick open ring, with [inside] in its middle. */
@Composable internal fun Ring(part: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.secondary, inside: @Composable BoxScope.() -> Unit) {
    val shown by animateFloatAsState(part.coerceIn(0f, 1f), tween(800), label = "ring")
    val back = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(modifier.size(96.dp), Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val line = 10.dp.toPx()
            val box = Size(size.width - line, size.height - line)
            drawArc(back, -90f, 360f, false, Offset(line / 2, line / 2), box, style = Stroke(line))
            if (shown > 0.004f) drawArc(color, -90f, 360f * shown, false, Offset(line / 2, line / 2), box, style = Stroke(line, cap = StrokeCap.Round))
        }
        inside()
    }
}

@Composable private fun Dials(view: TripView, go: (Part, Int?) -> Unit) {
    val trip = view.trip
    val scheme = MaterialTheme.colorScheme
    val ready = remember(view) { view.readiness() }
    val left = trip.budgetBdt - view.spent
    @Composable fun dial(label: String, line: String, part: Float, color: Color, icon: ImageVector, inside: String?, modifier: Modifier, open: () -> Unit) = Card(modifier, open, padding = 16.dp, gap = 10.dp) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            Ring(part, color = color) { if (inside == null) Icon(icon, null, Modifier.size(28.dp), tint = scheme.onSurfaceVariant) else Text(inside, Modifier.padding(horizontal = 14.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                Hint(line, align = TextAlign.Center)
            }
        }
    }
    val money = @Composable { m: Modifier ->
        if (trip.budgetBdt <= 0) dial(t(R.string.trip_spent, taka(view.spent)), t(R.string.trip_no_budget), 0f, scheme.secondary, Icons.Rounded.Payments, null, m) { go(Part.MONEY, null) }
        else {
            val days = if (view.phase == Phase.DURING) ChronoUnit.DAYS.between(view.today, Dates.parse(trip.endDate)).toInt() + 1 else trip.days.size
            val used = view.spent.toFloat() / trip.budgetBdt
            dial(if (left < 0) t(R.string.trip_over, taka(-left)) else t(R.string.trip_left, taka(left)), if (left > 0 && view.phase != Phase.AFTER) t(R.string.trip_per_day, taka(left / days)) else t(R.string.trip_of_budget, taka(trip.budgetBdt)),
                used, if (left < 0) scheme.error else scheme.secondary, Icons.Rounded.Payments, t(R.string.trip_percent, (used * 100).toInt()), m) { go(Part.MONEY, null) }
        }
    }
    val bags = @Composable { m: Modifier ->
        if (ready.all == 0) dial(t(R.string.packing), t(R.string.trip_nothing_listed), 0f, scheme.tertiary, Icons.Rounded.Luggage, null, m) { go(Part.PREPARE, null) }
        else dial(t(R.string.trip_ready_of, ready.done, ready.all), t(R.string.trip_papers_bags), ready.part, scheme.tertiary, Icons.Rounded.Luggage, t(R.string.trip_percent, (ready.part * 100).toInt()), m) { go(Part.PREPARE, null) }
    }
    if (tight()) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { money(Modifier); if (view.phase != Phase.AFTER) bags(Modifier) }
    else Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(12.dp)) { money(Modifier.weight(1f).fillMaxHeight()); if (view.phase != Phase.AFTER) bags(Modifier.weight(1f).fillMaxHeight()) }
}

/** The countries a phrase list or a menu can be from. At home nobody needs either. */
internal fun TripView.abroad(): List<String> = visits.map { it.country }.distinct().ifEmpty { listOfNotNull(trip.mainCountry(content.atlas)) }.filter { it != HOME_COUNTRY }

@Composable private fun Tools(view: TripView, pick: (Tool) -> Unit) {
    val stage = stage()
    val scheme = MaterialTheme.colorScheme
    val country = view.abroad().firstOrNull()
    // Wider than the page's margins, so the last one is cut and shows that there is more.
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
        Tool.entries.forEach { tool -> Door(toolIcon(tool), t(toolName(tool)), Modifier.width(80.dp)) { pick(tool) } }
        Door(Icons.Rounded.DocumentScanner, t(R.string.trip_reader), Modifier.width(80.dp), scheme.primaryContainer, scheme.onPrimaryContainer) { stage.nav.open(Page.Reader(country)) }
        if (country != null) Door(Icons.Rounded.RecordVoiceOver, t(R.string.trip_phrases), Modifier.width(80.dp), scheme.primaryContainer, scheme.onPrimaryContainer) { stage.nav.open(Page.Phrases(country)) }
    }
}

// Where the nights are

/** Gives [stay] one night more or less, taken from or given to the city beside it. The trip's own dates stay. Null when there is none to move. */
internal fun Trip.movingNight(stay: Int, more: Boolean): NightMove? {
    val stays = stays()
    val now = stays.getOrNull(stay) ?: return null
    // The last city has nobody after it, so its nights come from the one before.
    val follows = stay < stays.lastIndex
    val other = stays.getOrNull(if (follows) stay + 1 else stay - 1) ?: return null
    val (giver, taker) = if (more) other to now else now to other
    // The trip's last day has no night, so the last city needs two days to keep one.
    if (giver.last - giver.first < (if (giver.last == days.lastIndex) 2 else 1) || taker.city == null || giver.city == null) return null
    val first = minOf(now.first, other.first)
    val second = maxOf(now.first, other.first)
    val later = if (follows == more) second + 1 else second - 1
    val (before, after) = if (now.first == first) now to other else other to now
    val end = after.last
    val trip = assignCity(first, later - 1, before.city!!, before.arriveBy).assignCity(later, end, after.city!!, after.arriveBy)
    return NightMove(trip, days[if (follows == more) second else second - 1].date)
}
/** [date] is the day that changes its city. */
internal class NightMove(val trip: Trip, val date: String)

private fun nights(trip: Trip, stay: Stay) = trip.nights(stay)?.let { (a, b) -> ChronoUnit.DAYS.between(Dates.parse(a), Dates.parse(b)).toInt() } ?: 0

/** The journey as a line through its cities. */
@Composable private fun RouteLine(view: TripView) {
    val context = LocalContext.current
    val trip = view.trip
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var moving by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    val stays = remember(trip.days, trip.destination) { trip.stays() }
    val adults = trip.travellers.count { it.kind != "Child" }
    val said = t(R.string.route_changed)
    val snug = snug()
    fun shift(index: Int, more: Boolean) = view.edit(said) { old ->
        val move = old.movingNight(index, more) ?: return@edit old
        // What was planned that day belongs to the other city. It waits with the ideas until it has a day again.
        move.trip.copy(stops = move.trip.stops.map { if (it.date == move.date) it.copy(date = "", time = "") else it }.ordered())
    }
    Column {
        Section(t(R.string.route), action = if (view.canEdit) t(R.string.add_city) else null) { editing = -1 }
        stays.forEachIndexed { i, stay ->
            if (i > 0) Hop(stays[i - 1].city, stay)
            val booked = trip.bookings.filter { it.kind == "Stay" && it.date in trip.days[stay.first].date..trip.days[stay.last].date }
            val name = stay.city?.label() ?: t(R.string.no_place_yet)
            val change = t(R.string.trip_change_named, name)
            @Composable fun stepper() {
                val count = nights(trip, stay)
                if (stays.size > 1 && view.canEdit) Nights(name, count, trip.movingNight(i, false) != null, trip.movingNight(i, true) != null) { more ->
                    val date = trip.movingNight(i, more)?.date
                    if (trip.stops.any { it.date == date }) moving = i to more else shift(i, more)
                } else Tag(many(R.plurals.trip_nights, count), icon = Icons.Rounded.Bedtime)
            }
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).then(if (view.canEdit) Modifier.clickable(onClickLabel = change, role = Role.Button) { editing = i } else Modifier).padding(vertical = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                CityPhoto(stay.city, trip.name, Modifier.size(if (snug) 64.dp else if (stays.size == 1) 104.dp else 84.dp).lift(MaterialTheme.shapes.medium, 8.dp).clip(MaterialTheme.shapes.medium))
                Column(Modifier.weight(1f)) {
                    Strong(name, lines = 2)
                    Hint(dates(trip.days[stay.first].date, trip.days[stay.last].date))
                    booked.forEach { Row(Modifier.padding(top = 3.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Icon(Icons.Rounded.Hotel, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary); Text(it.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                    val span = trip.nights(stay)
                    if (stay.city != null && span != null && booked.isEmpty() && view.phase != Phase.AFTER) Text(t(R.string.find_stay), Modifier.clip(MaterialTheme.shapes.extraSmall).clickable(role = Role.Button) { context.openPage(stay.city.hotelsUrl(span.first, span.second, adults, trip.travellers.size - adults)) }.heightIn(min = 44.dp).wrapContentHeight(),
                        color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelLarge)
                    if (snug) stepper()
                }
                if (!snug) stepper()
            }
        }
    }
    moving?.let { (index, more) ->
        val date = trip.movingNight(index, more)?.date
        if (date == null) moving = null
        else Ask(t(R.string.trip_move_night), many(R.plurals.trip_move_night_text, trip.stops.count { it.date == date }, trip.stops.count { it.date == date }, shortDate(date)), t(R.string.trip_move_yes), dismiss = { moving = null }) { moving = null; shift(index, more) }
    }
    editing?.let { index -> StaySheet(view, stays.getOrNull(index)) { editing = null } }
}

@Composable private fun Nights(city: String, count: Int, less: Boolean, more: Boolean, change: (Boolean) -> Unit) {
    val label = t(R.string.trip_nights_in, city)
    Row(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ change(false) }, Modifier.size(44.dp), less) { Icon(Icons.Rounded.Remove, t(R.string.fewer, label), Modifier.size(18.dp)) }
        val said = many(R.plurals.trip_nights, count)
        Row(Modifier.clearAndSetSemantics { contentDescription = said; liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
            Text(num(count), style = MaterialTheme.typography.titleMedium)
            Icon(Icons.Rounded.Bedtime, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton({ change(true) }, Modifier.size(44.dp), more) { Icon(Icons.Rounded.Add, t(R.string.more_of, label), Modifier.size(18.dp)) }
    }
}

/** The way between two cities: how, and how far in a straight line. */
@Composable private fun Hop(from: Place?, to: Stay) {
    val line = MaterialTheme.colorScheme.outline
    val mode = to.arriveBy.takeIf { it.isNotBlank() && it != "None" }
    Row(Modifier.fillMaxWidth().padding(start = if (snug()) 31.dp else 41.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(2.dp).height(38.dp)) { drawLine(line, Offset(1f, 0f), Offset(1f, size.height), 2.dp.toPx(), StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(2f, 14f))) }
        Row(Modifier.padding(start = 16.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            Icon(if (mode == null) Icons.Rounded.MoreVert else transportIcon(mode), null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Hint(listOfNotNull(mode?.let { t(transportName(it)) }, if (from != null && to.city != null) t(R.string.trip_apart, distance(from.distance(to.city))) else null).joinToString(" · "))
        }
    }
}

/** Changes where some days are spent. Null adds a city. */
@Composable private fun StaySheet(view: TripView, stay: Stay?, close: () -> Unit) = Sheet(t(if (stay == null) R.string.add_city else R.string.change_city), close) {
    val trip = view.trip
    val atlas = view.content.atlas
    var city by rememberSaveable { mutableStateOf(stay?.city) }
    // Days by their date, because the trip can get longer or shorter on another phone meanwhile.
    var first by rememberSaveable { mutableStateOf(trip.days[stay?.first ?: trip.days.lastIndex].date) }
    var last by rememberSaveable { mutableStateOf(trip.days[stay?.last ?: trip.days.lastIndex].date) }
    var mode by rememberSaveable { mutableStateOf(stay?.arriveBy.orEmpty().takeIf { it != "None" }.orEmpty()) }
    var places by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val said = t(R.string.route_changed)
    PickField(t(R.string.city), city?.label() ?: t(R.string.choose_place), icon = Icons.Rounded.LocationCity) { searching = true }
    PickField(t(R.string.dates), dates(first, last)) { picking = true }
    Section(t(R.string.arrive_by))
    WrapChips(transports, listOf(mode), single = true, icon = ::transportIcon, label = { t(transportName(it)) }) { mode = if (mode == it) "" else it }
    val guide = atlas.guideFor(city)
    if (guide != null && (stay == null || stay.city == null || !stay.city.sameAs(guide.place))) Switched(t(R.string.suggested_plan), places, t(R.string.suggested_plan_text)) { places = it }
    BigButton(t(R.string.save_changes), enabled = city != null) {
        val place = requireNotNull(city)
        view.edit(said) { old ->
            // Where the whole trip is one stay, changing its city changes the destination too.
            val from = old.days.indexOfFirst { it.date >= first }.let { if (it < 0) old.days.lastIndex else it }
            val to = old.days.indexOfLast { it.date <= last }.coerceAtLeast(from)
            val whole = from == 0 && to == old.days.lastIndex
            val next = old.assignCity(from, to, place, mode).let { if (whole || it.basePlace() == null) it.copy(destination = place, countryId = atlas.countryOf(place)?.id) else it }
            if (places && guide != null) next.withPlacesFrom(guide, next.days.subList(from, to + 1).map { it.date }) else next
        }
        close()
    }
    if (searching) PlaceSearch(t(R.string.city), trip.basePlace(), { searching = false }) { city = it; searching = false }
    if (picking) RangePicker(Dates.parse(first), Dates.parse(last), { picking = false }, Dates.parse(trip.startDate), Dates.parse(trip.endDate)) { from, to -> first = Dates.format(from); last = Dates.format(to) }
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
        val before = rememberSaveable { trip.memo }
        var text by rememberSaveable { mutableStateOf(trip.memo) }
        Input(t(R.string.notes), text, lines = 6, limit = 10_000) { text = it }
        if (trip.memo != before) Banner(trip.memo.ifBlank { t(R.string.empty_value) }, tone = Tone.WARN, title = t(R.string.memo_changed))
        BigButton(t(R.string.save_changes)) { if (text.trim() != before) view.edit { it.copy(memo = text.trim()) }; editing = false }
        Spacer(Modifier.height(80.dp))
    }
}
