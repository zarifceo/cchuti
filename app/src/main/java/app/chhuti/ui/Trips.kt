package app.chhuti.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

@Composable internal fun TripsTab() {
    val stage = stage()
    val shelf by stage.book.view.collectAsState()
    val state = (shelf as? Shelf.Open)?.state ?: return
    val today = LocalDate.now()
    var binned by rememberSaveable { mutableStateOf(false) }
    val groups = state.trips.groupBy { trip -> when { today > Dates.parse(trip.endDate) -> Phase.AFTER; today < Dates.parse(trip.startDate) -> Phase.BEFORE; else -> Phase.DURING } }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text(t(R.string.tab_trips), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge) }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton(t(R.string.plan_a_trip), Modifier.weight(1f), icon = Icons.Rounded.Add) { stage.nav.open(Page.NewTrip()) }
                if (stage.desk.cloud != null) SoftButton(t(R.string.join), Modifier.heightIn(min = 54.dp), icon = Icons.Rounded.GroupAdd) { stage.nav.open(Page.Joining()) }
            }
        }
        if (stage.desk.who != null) item { LooseTrips() }
        if (state.trips.isEmpty()) item { Empty(Icons.Rounded.Luggage, t(R.string.trips_empty_title), t(R.string.trips_empty_text), t(R.string.tab_explore)) { stage.nav.home(Tab.DISCOVER) } }
        fun trips(title: Int, list: List<Trip>) {
            if (list.isEmpty()) return
            item(title) { Section(t(title)) }
            items(list, key = { it.id }) { TripCard(it, state.links[it.id], today) }
        }
        trips(R.string.trips_now, groups[Phase.DURING].orEmpty().sortedBy { it.startDate })
        trips(R.string.trips_next, groups[Phase.BEFORE].orEmpty().sortedBy { it.startDate })
        trips(R.string.trips_past, groups[Phase.AFTER].orEmpty().sortedByDescending { it.startDate })
        if (state.deleted.isNotEmpty()) {
            item { Section(t(R.string.recently_deleted), action = t(if (binned) R.string.show_less else R.string.show_all)) { binned = !binned } }
            if (binned) items(state.deleted.sortedByDescending { it.at }, key = { "bin" + it.trip.id }) { old ->
                Line(old.trip.name, detail = t(R.string.kept_30_days), icon = Icons.Rounded.DeleteOutline, end = { TextButton({ stage.book.undelete(old.trip.id) }) { Text(t(R.string.bring_back)) } })
            }
        }
    }
}

@Composable private fun TripCard(trip: Trip, link: ShareLink?, today: LocalDate) {
    val stage = stage()
    Box(Modifier.fillMaxWidth().heightIn(min = 196.dp).clip(MaterialTheme.shapes.large).clickable(role = Role.Button) { stage.nav.open(Page.OfTrip(trip.id)) }) {
        Cover(trip, stage.atlas, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(shade))
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Tag(countdown(trip, today), back = MaterialTheme.colorScheme.surfaceContainerLowest)
            if (link != null && link.clashes.isNotEmpty()) Tag(many(R.plurals.clashes, link.clashes.size), icon = Icons.Rounded.ErrorOutline, back = MaterialTheme.colorScheme.tertiaryContainer, front = MaterialTheme.colorScheme.onTertiaryContainer)
            Spacer(Modifier.weight(1f))
            if (link != null) Faces(link.members.map { it.name })
        }
        Column(Modifier.align(Alignment.BottomStart).caption(72.dp).padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            Text(trip.name, color = Color.White, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(trip.stays().mapNotNull { it.city }.distinctBy { it.name }.map { it.label() }.joinToString(" → ").ifBlank { null }, dates(trip.startDate, trip.endDate)).joinToString(" · "),
                color = Color.White.copy(alpha = 0.94f), style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Trips saved on this phone before it had an account. They only move after the phone's own lock was opened. */
@Composable internal fun LooseTrips() {
    val stage = stage()
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf(stage.home.looseTrips()) }
    var problem by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    if (files.isEmpty()) return
    val moved = t(R.string.loose_done)
    val ask = rememberScreenLock(t(R.string.loose_title), stage.desk.who?.email.orEmpty()) { right ->
        if (right != true) { problem = if (right == null) R.string.no_screen_lock else null; return@rememberScreenLock }
        busy = true
        scope.launch {
            try { stage.home.adoptLooseTrips(stage.desk); stage.say(moved) } catch (_: Exception) { problem = R.string.loose_failed } finally { busy = false; files = stage.home.looseTrips() }
        }
    }
    Card(color = MaterialTheme.colorScheme.secondaryContainer) {
        Strong(t(R.string.loose_title))
        Text(t(R.string.loose_text), style = MaterialTheme.typography.bodySmall)
        problem?.let { Text(t(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        SoftButton(t(R.string.loose_move), busy = busy, onClick = ask)
    }
}

/** Creates a trip, or edits [old]. */
@Composable internal fun TripForm(now: Trip?, start: Page.NewTrip) {
    // The trip as it was when the form opened. Other phones may change it meanwhile.
    val old = remember { now }
    val stage = stage()
    val atlas = stage.atlas
    val me = stage.home.settings.name.ifBlank { t(R.string.me) }
    val traveller = t(R.string.traveller)
    val locale = locale()
    fun newcomer(kind: String, count: Int) = Traveller(UUID.randomUUID().toString(), if (count == 1) me else "$traveller $count".digits(locale), kind)

    var place by rememberSaveable { mutableStateOf(old?.basePlace() ?: start.place) }
    var route by rememberSaveable { mutableStateOf(start.route) }
    var suggested by rememberSaveable { mutableStateOf(true) }
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    val soon = LocalDate.now().plusDays(30)
    val length = (route?.let { id -> atlas.routes.find { it.id == id }?.days } ?: atlas.guideFor(place)?.days ?: 4).coerceAtLeast(1)
    var from by rememberSaveable { mutableStateOf(old?.startDate ?: start.from.ifEmpty { Dates.format(soon) }) }
    var to by rememberSaveable { mutableStateOf(old?.endDate ?: start.to.ifEmpty { Dates.format(soon.plusDays(length - 1L)) }) }
    var datesChosen by rememberSaveable { mutableStateOf(old != null || start.from.isNotEmpty()) }
    var budget by rememberSaveable { mutableStateOf((old?.budgetBdt ?: start.budget).takeIf { it > 0 }?.toString().orEmpty()) }
    // Whoever has another passport has to say which one, because the rules here are for Bangladeshi ones.
    val group = start.adults.coerceAtLeast(1) + start.children
    var people by rememberSaveable { mutableStateOf(ArrayList(old?.travellers ?: List(group) { i ->
        newcomer(if (i < group - start.children) "Adult" else "Child", i + 1).let { if (i >= group - start.otherPassports) it.copy(passport = "") else it }
    })) }
    // What a new trip looked like before anything was typed.
    val blank = rememberSaveable { listOf(from, to, budget) }
    val blankPeople = rememberSaveable { people }
    val blankPlace = rememberSaveable { mutableStateOf(place) }
    var moving by rememberSaveable { mutableStateOf(true) }
    var tried by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var dropping by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var passportOf by rememberSaveable { mutableStateOf<String?>(null) }

    val guide = atlas.guideFor(place)
    val routes = atlas.routes.filter { r -> guide != null && r.guides.firstOrNull() == guide.id }
    val chosenRoute = routes.find { it.id == route }
    val days = Dates.tripDays(from, to)
    val money = Money.parse(budget)?.toLong()
    val usedPeople = now?.let { trip -> trip.costs.flatMap { listOfNotNull(it.payerId) + it.participants + it.shares.keys } + trip.payments.flatMap { listOf(it.from, it.to) } }.orEmpty().toSet()
    val suggestedName = t(R.string.trip_name_for, place?.label() ?: "").takeIf { place != null }.orEmpty()
    val problems = listOfNotNull(
        t(R.string.need_name).takeIf { name.isBlank() && suggestedName.isBlank() },
        t(R.string.need_budget).takeIf { budget.isNotBlank() && money == null },
        t(R.string.need_people).takeIf { people.any { it.name.isBlank() } },
        people.filter { it.passport.isBlank() }.takeIf { it.isNotEmpty() }?.let { t(R.string.choose_passport, it.joinToString { person -> person.name }) },
        t(R.string.route_needs_days, (chosenRoute?.guides?.size ?: 0) * 2).takeIf { chosenRoute != null && suggested && old == null && days < chosenRoute.guides.size },
    )
    val changed = old == null && (name.isNotBlank() || listOf(from, to, budget) != blank || people != blankPeople || place != blankPlace.value || route != start.route) || old != null && (name != old.name || from != old.startDate || to != old.endDate || budget != (old.budgetBdt.takeIf { it > 0 }?.toString().orEmpty()) || people != old.travellers || place != old.basePlace())

    fun save() {
        val title = name.trim().ifBlank { suggestedName }.take(120)
        if (old == null) {
            var trip = Trip(UUID.randomUUID().toString(), title, from, to, money ?: 0, people, destination = place, countryId = atlas.countryOf(place)?.id).onDates(from, to)
            if (suggested && chosenRoute != null) trip = trip.withRoute(chosenRoute, atlas) else if (suggested && guide != null) trip = trip.withGuide(guide)
            stage.book.put(trip)
            stage.nav.replace(Page.OfTrip(trip.id))
        } else {
            stage.book.editTrip(old.id) { trip ->
                val country = atlas.countryOf(place)?.id
                val placed = if (place == old.basePlace()) old else old.copy(destination = place, countryId = country)
                val saved = trip.saving(old, placed.copy(name = title, budgetBdt = money ?: 0, travellers = people))
                when {
                    from == old.startDate && to == old.endDate -> saved
                    moving && from != old.startDate -> saved.movedTo(from, to)
                    else -> saved.onDates(from, to)
                }
            }
            stage.nav.back()
        }
    }
    fun submit() {
        tried = true
        if (problems.isNotEmpty()) return
        if (old != null && (if (moving && from != old.startDate) old.movedTo(from, Dates.format(Dates.parse(from).plusDays(old.days.size - 1L))) else old).outside(from, to) > 0) dropping = true else save()
    }
    fun leave() { if (changed) leaving = true else stage.nav.back() }

    BackHandler(changed) { leaving = true }
    Page(t(if (old == null) R.string.plan_a_trip else R.string.edit_trip), ::leave, bottom = { BigButton(t(if (old == null) R.string.create_trip else R.string.save_changes), onClick = ::submit) }) {
        PickField(t(R.string.destination), place?.let { it.label() + if (it.area.isNotBlank()) ", " + it.area else "" } ?: t(R.string.choose_place), icon = Icons.Rounded.Place,
            onClear = if (place != null) ({ place = null; route = null }) else null) { searching = true }
        if (old == null && guide != null) {
            Switched(t(R.string.suggested_plan), suggested, t(R.string.suggested_plan_text)) { suggested = it }
            if (suggested && routes.isNotEmpty()) WrapChips(listOf(null) + routes, listOf(chosenRoute), single = true, label = { it?.let { r -> r.label() + " · " + many(R.plurals.days_or_more, r.guides.size * 2) } ?: t(R.string.only_here, guide.label()) }) { choice ->
                route = choice?.id
                if (!datesChosen) to = Dates.format(Dates.parse(from).plusDays((choice?.days ?: guide.days) - 1L))
            }
        }
        if (guide != null && people.any { it.passport == "BD" }) guide.shutDuring(from, to)?.let { Banner(t(R.string.shut_during, guide.label(), longDate(it.from), longDate(it.to)), tone = Tone.ERROR) }
        Input(t(R.string.trip_name), name, limit = 120, help = suggestedName.takeIf { name.isBlank() && it.isNotBlank() }) { name = it }
        PickField(t(R.string.dates), dates(from, to) + " · " + many(R.plurals.days, days)) { picking = true }
        if (old != null && from != old.startDate && old.stops.any { it.date.isNotEmpty() }) Switched(t(R.string.move_plan), moving, t(R.string.move_plan_text)) { moving = it }
        Input(t(R.string.budget_total), budget, typing = Typing.NUMBER, prefix = "৳", limit = 12, help = money?.let { taka(it) + " · " + t(R.string.per_person, taka(it / people.size.coerceAtLeast(1))) } ?: t(R.string.budget_help),
            error = if (budget.isNotBlank() && money == null) t(R.string.need_budget) else null) { budget = it.asciiDigits().filter { c -> c.isDigit() } }
        Section(t(R.string.travellers))
        fun count(kind: String, value: Int) {
            val current = people.count { it.kind == kind }
            people = ArrayList(if (value > current) people + newcomer(kind, people.size + 1) else people - people.last { it.kind == kind && it.id !in usedPeople })
        }
        for ((kind, title) in listOf("Adult" to R.string.adults, "Child" to R.string.children)) {
            val group = people.filter { it.kind == kind }
            val free = group.count { it.id !in usedPeople }
            Counter(t(title), group.size, (if (kind == "Adult") maxOf(1, group.size - free) else group.size - free)..(40 - people.size + group.size).coerceAtLeast(group.size), if (kind == "Child") t(R.string.children_help) else null) { count(kind, it) }
        }
        people.forEachIndexed { i, person ->
            Card(padding = 12.dp, gap = 2.dp) {
                Input(t(if (person.kind == "Child") R.string.child_name else R.string.person_name), person.name, typing = Typing.NAME, limit = 60, error = if (tried && person.name.isBlank()) t(R.string.need_people) else null) { value ->
                    people = ArrayList(people.toMutableList().apply { this[i] = person.copy(name = value) })
                }
                TextButton({ passportOf = person.id }) { Text(if (person.passport.isBlank()) t(R.string.passport_unset) else t(R.string.passport_is, countryName(person.passport))) }
            }
        }
        if (tried) problems.forEach { Banner(it, tone = Tone.ERROR) }
    }
    if (searching) PlaceSearch(t(R.string.destination), null, { searching = false }) { found ->
        searching = false
        place = found
        route = null
        if (!datesChosen && old == null) to = Dates.format(Dates.parse(from).plusDays((atlas.guideFor(found)?.days ?: 4) - 1L))
    }
    if (picking) RangePicker(Dates.parse(from), Dates.parse(to), { picking = false }) { first, last ->
        from = Dates.format(first)
        to = Dates.format(minOf(last, first.plusDays(364)))
        datesChosen = true
    }
    if (dropping) Ask(t(R.string.shorten_title), t(R.string.shorten_text), t(R.string.save_changes), dismiss = { dropping = false }) { dropping = false; save() }
    if (leaving) Ask(t(R.string.discard_title), t(R.string.discard_text), t(R.string.discard), danger = true, no = t(R.string.keep_editing), dismiss = { leaving = false }) { leaving = false; stage.nav.back() }
    passportOf?.let { id ->
        CountryPicker({ passportOf = null }) { iso -> people = ArrayList(people.map { if (it.id == id) it.copy(passport = iso) else it }); passportOf = null }
    }
}

private fun region(iso: String) = Locale.Builder().setRegion(iso).build()
@Composable internal fun countryName(iso: String): String = region(iso).getDisplayCountry(locale()).ifBlank { iso }

@Composable private fun CountryPicker(close: () -> Unit, pick: (String) -> Unit) = Sheet(t(R.string.passport_country), close) {
    var text by rememberSaveable { mutableStateOf("") }
    val locale = locale()
    val all = remember(locale) { Locale.getISOCountries().map { it to region(it).getDisplayCountry(locale) }.sortedWith(compareBy({ it.first != "BD" }, { it.second })) }
    Hint(t(R.string.passport_text))
    Input(t(R.string.search_country), text, icon = Icons.Rounded.Search, limit = 60) { text = it }
    all.filter { (iso, name) -> text.isBlank() || name.contains(text.trim(), true) || region(iso).getDisplayCountry(Locale.ENGLISH).contains(text.trim(), true) }.take(if (text.isBlank()) 12 else 30)
        .forEach { (iso, name) -> Line(flag(iso) + "  " + name) { pick(iso) } }
    Spacer(Modifier.height(200.dp))
}
