package app.chhuti.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** Trips saved on this phone before it had an account. They only move after the phone's own lock was opened. */
@Composable internal fun LooseTrips() {
    val stage = stage()
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf(stage.home.looseTrips()) }
    var problem by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    if (files.isEmpty()) return
    val moved = t(R.string.loose_done)
    fun move() {
        busy = true
        scope.launch {
            try { stage.home.adoptLooseTrips(stage.desk); stage.say(moved) } catch (_: Exception) { problem = R.string.loose_failed } finally { busy = false; files = stage.home.looseTrips() }
        }
    }
    val ask = rememberScreenLock(t(R.string.loose_title), stage.desk.who?.email.orEmpty()) { right -> if (right == true) move() else problem = if (right == null) R.string.no_screen_lock else null }
    // Trips made as a guest were never behind a lock. A file from an older version still is.
    val open = remember(files) { stage.home.settings.guestTrips && files.size == 1 && !stage.home.oldestTrips }
    Card(color = MaterialTheme.colorScheme.secondaryContainer) {
        Strong(t(R.string.loose_title))
        Text(t(if (open) R.string.guest_loose_text else R.string.loose_text), style = MaterialTheme.typography.bodySmall)
        problem?.let { Text(t(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        SoftButton(t(R.string.loose_move), busy = busy, onClick = { if (open) move() else ask() })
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
    var naming by rememberSaveable { mutableStateOf(false) }
    // A name or passport that is missing has to be seen.
    val names = naming || people.any { it.passport.isBlank() } || tried && people.any { it.name.isBlank() }
    Page(t(if (old == null) R.string.plan_a_trip else R.string.edit_trip), ::leave, bottom = { BigButton(t(if (old == null) R.string.create_trip else R.string.save_changes), onClick = ::submit) }, gap = 12.dp) {
        Question(t(R.string.home_form_where))
        val chosen = place
        Box(Modifier.fillMaxWidth().heightIn(min = if (chosen == null) 132.dp else 200.dp).lift(MaterialTheme.shapes.large).clip(MaterialTheme.shapes.large).clickable(role = Role.Button) { searching = true }) {
            if (chosen == null) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).heightIn(min = 132.dp).padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Rounded.TravelExplore, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Column(Modifier.weight(1f)) { Text(t(R.string.choose_place), color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.titleLarge); Hint(t(R.string.home_form_where_text), color = MaterialTheme.colorScheme.onSecondaryContainer) }
            } else {
                PlacePhoto(chosen, Modifier.matchParentSize(), 960)
                Box(Modifier.matchParentSize().background(shade))
                Column(Modifier.align(Alignment.BottomStart).caption(64.dp).padding(start = 18.dp, end = 18.dp, bottom = 16.dp)) {
                    Text(chosen.label(), color = Color.White, style = MaterialTheme.typography.headlineLarge)
                    Text((atlas.countryOf(chosen)?.label() ?: chosen.area).ifBlank { t(R.string.change) }, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                }
                RoundButton(Icons.Rounded.Close, t(R.string.clear_field, t(R.string.destination)), Modifier.align(Alignment.TopEnd).padding(12.dp)) { place = null; route = null }
            }
        }
        if (guide != null && people.any { it.passport == "BD" }) guide.shutDuring(from, to)?.let { Banner(t(R.string.shut_during, guide.label(), longDate(it.from), longDate(it.to)), tone = Tone.ERROR) }
        if (old == null && guide != null) {
            Switched(t(R.string.suggested_plan), suggested, t(R.string.suggested_plan_text)) { suggested = it }
            if (suggested && routes.isNotEmpty()) WrapChips(listOf(null) + routes, listOf(chosenRoute), single = true, label = { it?.let { r -> r.label() + " · " + many(R.plurals.days_or_more, r.guides.size * 2) } ?: t(R.string.only_here, guide.label()) }) { choice ->
                route = choice?.id
                if (!datesChosen) to = Dates.format(Dates.parse(from).plusDays((choice?.days ?: guide.days) - 1L))
            }
        }

        Question(t(R.string.home_form_when))
        Card(onClick = { picking = true }, padding = 18.dp) {
            val length = @Composable { Tag(many(R.plurals.days, days), back = MaterialTheme.colorScheme.secondaryContainer, front = MaterialTheme.colorScheme.onSecondaryContainer) }
            // Large text needs the whole width for each date.
            if (LocalConfiguration.current.fontScale > 1.3f) { DateBlock(t(R.string.home_form_leave), from, Modifier); DateBlock(t(R.string.home_form_return), to, Modifier); length() }
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DateBlock(t(R.string.home_form_leave), from, Modifier.weight(1f))
                length()
                DateBlock(t(R.string.home_form_return), to, Modifier.weight(1f), end = true)
            }
        }
        if (old != null && from != old.startDate && old.stops.any { it.date.isNotEmpty() }) Switched(t(R.string.move_plan), moving, t(R.string.move_plan_text)) { moving = it }

        Question(t(R.string.home_form_who))
        fun count(kind: String, value: Int) {
            val current = people.count { it.kind == kind }
            people = ArrayList(if (value > current) people + newcomer(kind, people.size + 1) else people - people.last { it.kind == kind && it.id !in usedPeople })
        }
        Card(Modifier.animateContentSize(), gap = 4.dp) {
            for ((kind, title) in listOf("Adult" to R.string.adults, "Child" to R.string.children)) {
                val group = people.filter { it.kind == kind }
                val free = group.count { it.id !in usedPeople }
                Counter(t(title), group.size, (if (kind == "Adult") maxOf(1, group.size - free) else group.size - free)..(40 - people.size + group.size).coerceAtLeast(group.size), if (kind == "Child") t(R.string.children_help) else null) { count(kind, it) }
            }
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { naming = !naming }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Faces(people.map { it.name }, 30.dp)
                Text(t(R.string.home_form_names), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Icon(if (names) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (names) people.forEachIndexed { i, person ->
                Input(t(if (person.kind == "Child") R.string.child_name else R.string.person_name), person.name, typing = Typing.NAME, limit = 60, error = if (tried && person.name.isBlank()) t(R.string.need_people) else null) { value ->
                    people = ArrayList(people.toMutableList().apply { this[i] = person.copy(name = value) })
                }
                TextButton({ passportOf = person.id }) { Text(if (person.passport.isBlank()) t(R.string.passport_unset) else t(R.string.passport_is, countryName(person.passport))) }
            }
        }

        Question(t(R.string.home_form_budget))
        Input(t(R.string.budget_total), budget, typing = Typing.NUMBER, prefix = "৳", limit = 12, help = money?.let { taka(it) + " · " + t(R.string.per_person, taka(it / people.size.coerceAtLeast(1))) } ?: t(R.string.budget_help),
            error = if (budget.isNotBlank() && money == null) t(R.string.need_budget) else null) { budget = it.asciiDigits().filter { c -> c.isDigit() } }

        Question(t(R.string.home_form_name))
        Input(t(R.string.trip_name), name, limit = 120, help = suggestedName.takeIf { name.isBlank() && it.isNotBlank() }) { name = it }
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

@Composable private fun Question(text: String) = Text(text, Modifier.padding(top = 14.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)

@Composable private fun DateBlock(label: String, date: String, modifier: Modifier, end: Boolean = false) =
    Column(modifier, horizontalAlignment = if (end) Alignment.End else Alignment.Start) { Hint(label); Text(shortDate(date), style = MaterialTheme.typography.titleLarge); Hint(Dates.show(Dates.parse(date), "yyyy", locale())) }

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
