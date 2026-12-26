package app.chhuti.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable internal fun PrepareTab(view: TripView) {
    val stage = stage()
    val trip = view.trip
    var booking by rememberSaveable { mutableStateOf<String?>(null) }
    var helping by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (view.borders.isEmpty()) NoRules(view)
        view.borders.forEach { Entry(view, it) }
        SoftButton(t(R.string.compare_entry), Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.CompareArrows) { stage.nav.open(Page.Compare(trip.id)) }
        Bookings(view) { booking = it }
        PackingList(view)
        val countries = view.visits.map { it.country }.distinct().ifEmpty { listOfNotNull(trip.mainCountry(stage.atlas)) }.mapNotNull(stage.atlas::country)
        countries.forEach { country ->
            Section(if (countries.size == 1) t(R.string.emergency) else t(R.string.emergency_in, country.label()))
            Emergency(country.facts)
        }
        SoftButton(t(R.string.find_help), Modifier.fillMaxWidth(), icon = Icons.Rounded.HealthAndSafety) { helping = true }
    }
    if (helping) ToolSheet(Tool.HELP, trip) { helping = false }
    booking?.let { id -> BookingSheet(view, trip.bookings.find { it.id == id }) { booking = null } }
}

// Getting in

@Composable internal fun NoRules(view: TripView) {
    val atlas = view.content.atlas
    val home = view.trip.mainCountry(atlas) == HOME_COUNTRY
    when {
        home -> Banner(t(R.string.home_country), tone = Tone.GOOD)
        view.trip.basePlace() == null -> Banner(t(R.string.entry_needs_place), title = t(R.string.entry))
        else -> Banner(t(R.string.no_rules_text), tone = Tone.WARN, title = t(R.string.no_rules_yet))
    }
}

/** What has to be done for one country, with the dates that matter and the group's own papers. */
@Composable private fun Entry(view: TripView, rules: CountryFile) {
    val stage = stage()
    val context = LocalContext.current
    val trip = view.trip
    fun toggle(key: String) = view.edit { it.copy(checkedDocuments = if (key in it.checkedDocuments) it.checkedDocuments - key else it.checkedDocuments + key) }
    val times = view.visits.count { it.country == rules.id }
    Section(flag(rules.iso) + " " + t(R.string.entry_to, rules.label()), action = t(R.string.all_rules)) { stage.nav.open(Page.OfCountry(rules.id, trip.id)) }
    Verdict(view, rules)
    if (times > 1) Banner(t(R.string.enters_again, rules.label(), times), tone = Tone.WARN)
    if (!trip.rulesApply) return
    RulesOld(rules)
    val steps = view.steps(rules)
    val ready = rules.documents.count { rules.tick(it) in trip.checkedDocuments }
    Card(padding = 12.dp, gap = 0.dp) {
        steps.filter { it.kind != StepKind.WINDOW_OPENS || it.date > view.today }.sortedBy { it.date }.forEach { step ->
            val key = rules.tick(step)
            Ticked(stepText(step), key in trip.checkedDocuments, if (step.kind == StepKind.PASSPORT || !step.opens) null else whenDue(step.date, view.today), struck = true, end = {
                if (step.url.isNotBlank()) IconButton({ context.openPage(step.url) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, t(R.string.open_official, step.name.ifBlank { rules.label() }), tint = MaterialTheme.colorScheme.secondary) }
            }) { toggle(key) }
        }
        if (steps.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Hint(t(R.string.documents_ready, ready, rules.documents.size), Modifier.padding(vertical = 6.dp))
        rules.documents.forEach { document -> Ticked(document.text, rules.tick(document) in trip.checkedDocuments, if (document.confirmed) null else t(R.string.not_confirmed), struck = true) { toggle(rules.tick(document)) } }
        if (view.shared) Hint(t(R.string.documents_private), Modifier.padding(top = 6.dp))
    }
}

@Composable internal fun whenDue(date: LocalDate, today: LocalDate): String {
    val days = ChronoUnit.DAYS.between(today, date).toInt()
    return when { days == 0 -> t(R.string.today); days > 0 -> many(R.plurals.in_days, days); else -> many(R.plurals.days_ago, -days) }
}

// Bookings

@Composable private fun Bookings(view: TripView, open: (String) -> Unit) {
    val trip = view.trip
    Section(t(R.string.bookings), action = if (view.canEdit) t(R.string.add) else null) { open("") }
    if (trip.bookings.isEmpty()) { Hint(t(R.string.bookings_text)); return }
    Card(padding = 4.dp, gap = 0.dp) {
        trip.bookings.sortedWith(compareBy({ it.date }, { it.time })).forEach { booking ->
            val at = Dates.minutes(booking.time)?.let { clock(it) }
            Line(booking.name, Modifier.padding(horizontal = 12.dp), listOfNotNull(shortDate(booking.date), at, booking.details.lineSequence().first().ifBlank { null }).joinToString(" · "), bookingIcon(booking.kind)) { open(booking.id) }
        }
    }
}

@Composable private fun BookingSheet(view: TripView, old: Booking?, close: () -> Unit) = Sheet(t(R.string.booking), close) {
    val context = LocalContext.current
    val stage = stage()
    val opened = remember { view.trip }
    val id = rememberSaveable { old?.id ?: newId() }
    var kind by rememberSaveable { mutableStateOf(old?.kind ?: "Flight") }
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(old?.date ?: view.trip.startDate) }
    var time by rememberSaveable { mutableStateOf(old?.time.orEmpty()) }
    var address by rememberSaveable { mutableStateOf(old?.address.orEmpty()) }
    var details by rememberSaveable { mutableStateOf(old?.details.orEmpty()) }
    var picking by rememberSaveable { mutableIntStateOf(0) }
    val removed = t(R.string.booking_removed)
    if (!view.canEdit && old != null) {
        Strong(old.name)
        Text(listOfNotNull(longDate(old.date), Dates.minutes(old.time)?.let { clock(it) }, old.address.ifBlank { null }, old.details.ifBlank { null }).joinToString("\n"))
    } else {
        WrapChips(bookingKinds, listOf(kind), single = true, icon = ::bookingIcon, label = { t(bookingName(it)) }) { kind = it }
        Input(t(if (kind == "Stay") R.string.booking_stay_name else R.string.booking_label), name, limit = 200) { name = it }
        PickField(t(R.string.date), longDate(date)) { picking = 1 }
        PickField(t(R.string.time), Dates.minutes(time)?.let { clock(it) } ?: t(R.string.time_open), icon = Icons.Rounded.Schedule, onClear = if (time.isEmpty()) null else ({ time = "" })) { picking = 2 }
        Input(t(R.string.address), address, limit = 300) { address = it }
        Input(t(R.string.notes_short), details, lines = 3, limit = 2000, help = t(R.string.booking_help)) { details = it }
        BigButton(t(R.string.save_booking), enabled = name.isNotBlank()) {
            val next = Booking(kind, name.trim(), date, details.trim(), id, time, address.trim())
            val edited = opened.copy(bookings = if (old == null) opened.bookings + next else opened.bookings.map { if (it.id == id) next else it })
            view.edit { it.saving(opened, edited) }
            close()
        }
    }
    if (old != null) {
        SoftButton(t(R.string.to_calendar), Modifier.fillMaxWidth(), icon = Icons.Rounded.Event) {
            context.start(calendarDraft(date, name, address, time, if (kind == "Stay") 60 else 120, view.trip.bookingZone(kind, date, stage.atlas)))
        }
        if (address.isNotBlank()) SoftButton(t(R.string.google_maps), Modifier.fillMaxWidth(), icon = Icons.Rounded.Map) { context.openPage("https://www.google.com/maps/search/?api=1&query=" + address.urlEncoded()) }
        if (view.canEdit) TextButton({ close(); view.edit(removed) { it.copy(bookings = it.bookings.filterNot { b -> b.id == id }) } }) { Text(t(R.string.remove_booking), color = MaterialTheme.colorScheme.error) }
    }
    if (picking == 1) DayPicker(Dates.parse(date), { picking = 0 }) { date = Dates.format(it) }
    if (picking == 2) ClockPicker(time.ifEmpty { "10:00" }, { picking = 0 }) { time = it }
}

/** Whose clock a booking's time is on. A ticket says when it leaves, which is where the group woke up that day. */
internal fun Trip.bookingZone(kind: String, date: String, atlas: Atlas): java.time.ZoneId {
    val leaving = kind == "Flight" || kind == "Train" || kind == "Bus"
    if (leaving && date <= startDate) return java.time.ZoneId.of("Asia/Dhaka")
    return cityOn(if (leaving) Dates.format(Dates.parse(date).minusDays(1)) else date)?.let(atlas::zoneOf) ?: java.time.ZoneId.systemDefault()
}

// Packing

private fun packName(item: Pack) = when (item) {
    Pack.PASSPORT -> R.string.pack_passport; Pack.VISA_COPY -> R.string.pack_visa; Pack.INSURANCE -> R.string.pack_insurance; Pack.MEDICINE -> R.string.pack_medicine
    Pack.CHARGERS -> R.string.pack_chargers; Pack.TICKETS -> R.string.pack_tickets; Pack.CARDS -> R.string.pack_cards; Pack.ADAPTER -> R.string.pack_adapter; Pack.SIM -> R.string.pack_sim
    Pack.UMBRELLA -> R.string.pack_umbrella; Pack.WARM -> R.string.pack_warm; Pack.HEAVY -> R.string.pack_heavy; Pack.SUN -> R.string.pack_sun; Pack.SWIM -> R.string.pack_swim
    Pack.SHOES -> R.string.pack_shoes; Pack.MODEST -> R.string.pack_modest; Pack.SNACKS -> R.string.pack_snacks
}

@Composable private fun PackingList(view: TripView) {
    val trip = view.trip
    var item by rememberSaveable { mutableStateOf("") }
    var carrying by rememberSaveable { mutableStateOf<String?>(null) }
    val gone = t(R.string.item_removed)
    fun change(id: String, edit: (PackingItem) -> PackingItem) = view.edit { it.copy(checklist = it.checklist.map { p -> if (p.id == id) edit(p) else p }) }
    fun add(names: List<String>) = view.edit { old -> old.copy(checklist = old.checklist + names.filter { name -> old.checklist.none { it.name.equals(name, true) } }.map { PackingItem(it, id = newId()) }) }
    Section(t(R.string.packing))
    if (trip.checklist.isNotEmpty()) {
        Hint(t(R.string.packed, trip.checklist.count { it.done }, trip.checklist.size))
        Meter(trip.checklist.count { it.done }.toFloat() / trip.checklist.size, height = 6.dp)
        Card(padding = 8.dp, gap = 0.dp) {
            trip.checklist.forEach { thing ->
                val who = trip.travellers.find { it.id == thing.who }
                val asked = t(R.string.who_carries, thing.name)
                Ticked(thing.name, thing.done, who?.let { t(R.string.carried_by, it.name) }, enabled = view.canEdit, struck = true, end = {
                    if (view.canEdit) {
                        if (trip.travellers.size > 1) IconButton({ carrying = thing.id }, Modifier.semantics { contentDescription = asked }) { if (who != null) Avatar(who.name, 28.dp, Modifier.clearAndSetSemantics { }) else Icon(Icons.Rounded.PersonAddAlt, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        IconButton({ view.edit(gone) { it.copy(checklist = it.checklist.filterNot { p -> p.id == thing.id }) } }) { Icon(Icons.Rounded.Close, t(R.string.remove_named, thing.name), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }) { on -> change(thing.id) { it.copy(done = on) } }
            }
        }
    }
    if (!view.canEdit) return
    val ideas = remember(trip.startDate, trip.days, trip.stops, trip.travellers, view.content) {
        trip.packingIdeas(view.content.atlas, view.content.climate, view.borders.any(VisaEngine::needsApplication))
    }.map { t(packName(it)) }.filter { name -> trip.checklist.none { it.name.equals(name, true) } }
    if (ideas.isNotEmpty()) {
        Hint(t(R.string.pack_ideas))
        WrapChips(ideas, emptyList(), icon = { Icons.Rounded.Add }, label = { it }) { add(listOf(it)) }
        if (ideas.size > 1) TextButton({ add(ideas) }) { Text(t(R.string.add_all)) }
    }
    fun save() { if (item.isNotBlank()) { add(listOf(item.trim())); item = "" } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Input(t(R.string.pack_add), item, Modifier.weight(1f), limit = 120, done = ::save) { item = it }
        RoundButton(Icons.Rounded.Add, t(R.string.pack_add), enabled = item.isNotBlank(), back = MaterialTheme.colorScheme.secondaryContainer, front = MaterialTheme.colorScheme.onSecondaryContainer, onClick = ::save)
    }
    carrying?.let { id ->
        val thing = trip.checklist.find { it.id == id } ?: return@let
        Sheet(t(R.string.who_carries, thing.name), { carrying = null }) {
            trip.travellers.forEach { person -> Line(person.name, end = { if (thing.who == person.id) Icon(Icons.Rounded.Check, null) }, selected = thing.who == person.id) { change(id) { it.copy(who = person.id) }; carrying = null } }
            Line(t(R.string.nobody_special), end = { if (thing.who == null) Icon(Icons.Rounded.Check, null) }, selected = thing.who == null) { change(id) { it.copy(who = null) }; carrying = null }
        }
    }
}

// Which country fits this trip

@Composable internal fun ComparePage(view: TripView) {
    val stage = stage()
    val results = remember(view) {
        val rank = listOf(Fit.CAN_GO, Fit.TIGHT, Fit.NEEDS_RATE, Fit.LIMITED, Fit.OVER_BUDGET, Fit.STAY_TOO_LONG, Fit.TOO_LATE, Fit.NOT_OPEN, Fit.NOT_CHECKED)
        view.content.catalog.countries.map { VisaEngine.assess(it, view.trip, view.today, view.rates) }.sortedWith(compareBy({ rank.indexOf(it.fit) }, { it.cost.taka ?: Long.MAX_VALUE }, { it.country.name }))
    }
    Page(t(R.string.compare_entry), stage.nav::back) {
        Hint(t(R.string.compare_text, dates(view.trip.startDate, view.trip.endDate), many(R.plurals.people, view.trip.travellers.size)))
        results.forEach { result ->
            val rules = result.country
            Card(onClick = { stage.nav.open(Page.OfCountry(rules.id, view.id)) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Strong(flag(rules.iso) + "  " + rules.label(), Modifier.weight(1f))
                    val (back, front) = tones(fitTone(result.fit))
                    Tag(t(fitName(result.fit)), back = back, front = front)
                }
                Text(t(visaName(rules.visa.kind)) + " · " + rules.visa.headline, style = MaterialTheme.typography.bodySmall)
                Hint(verdictText(result))
            }
        }
        Hint(t(R.string.rules_disclaimer))
    }
}

@Composable internal fun tones(tone: Tone) = with(MaterialTheme.colorScheme) {
    when (tone) { Tone.INFO -> surfaceContainerHigh to onSurface; Tone.WARN -> tertiaryContainer to onTertiaryContainer; Tone.ERROR -> errorContainer to onErrorContainer; Tone.GOOD -> secondaryContainer to onSecondaryContainer }
}
