package app.chhuti.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.chhuti.*
import app.chhuti.R

// The Book part of a trip: what is still open in travel order, what is settled as tickets, and the form behind both.

/** Papers that embassies and borders want and that only exist once something is booked. */
private val bookedPapers = setOf("ticket", "flight", "hotel", "accommodation", "itinerary", "insurance", "onward", "embassy-papers")

/**
 * Stands in a column that scrolls and spaces its children. [money] and [prepare] go to those parts of the trip; a trip page
 * that already shows them can switch instead of opening itself again.
 */
@Composable internal fun TripBookings(view: TripView, money: (() -> Unit)? = null, prepare: (() -> Unit)? = null) {
    val stage = stage()
    val trip = view.trip
    val needs = rememberNeeds(trip)
    val now = Dates.format(view.today)
    val open = needs.filter { it.open(now) }
    val settled = needs.count { it.booked != null }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var noting by rememberSaveable { mutableStateOf<String?>(null) }
    fun toMoney() = money?.invoke() ?: stage.nav.open(Page.OfTrip(trip.id, "money"))

    if (view.phase != Phase.AFTER && settled + open.size > 0) Summary(view, settled, settled + open.size, open.minByOrNull { it.bookBy }, ::toMoney)
    else if (needs.isEmpty() && trip.basePlace() == null) Banner(t(R.string.shop_needs_place), title = t(R.string.shop_needs_place_title), action = if (view.canEdit) t(R.string.edit_trip) else null) { stage.nav.open(Page.EditTrip(trip.id)) }

    if (open.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Section(t(R.string.shop_to_book))
        open.forEach { item -> key(item.id) { ToBookCard(item, view, { stage.nav.open(Page.Booking(item.need.name, trip.id, item.id)) }) { noting = item.id } } }
        Hint(t(R.string.shop_rule_note))
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Section(t(R.string.shop_booked), action = if (view.canEdit) t(R.string.add) else null) { editing = "" }
        if (trip.bookings.isEmpty()) Hint(t(R.string.shop_booked_none))
        trip.bookings.sortedWith(compareBy({ it.date }, { it.time })).forEach { booking -> key(booking.id) { StubTicket(booking, trip, past = booking.date < now) { editing = booking.id } } }
        if (view.canEdit) ImportCard { stage.nav.open(Page.Import(trip.id)) }
    }

    val papers = remember(view.borders, trip.checkedDocuments) { view.borders.map { rules -> rules to rules.documents.filter { it.id in bookedPapers && rules.tick(it) !in trip.checkedDocuments } }.filter { it.second.isNotEmpty() } }
    if (papers.isNotEmpty() && trip.rulesApply && view.phase == Phase.BEFORE) Papers(papers) { prepare?.invoke() ?: stage.nav.open(Page.OfTrip(trip.id, "prepare")) }
    Hint(t(R.string.shop_honest))

    editing?.let { id -> ReservationSheet(view, trip.bookings.find { it.id == id }, null, Reservation("Flight", "", trip.startDate)) { editing = null } }
    noting?.let { id -> needs.find { it.id == id }?.let { item -> ReservationSheet(view, null, item, Reservation(bookingKind(item), item.title(), item.date, back = item.until)) { noting = null } } }
}

internal fun bookingKind(item: ToBook) = when (item.need) { Need.FLIGHT -> "Flight"; Need.STAY -> "Stay"; Need.TRAIN_BUS -> when (item.mode) { "Train" -> "Train"; "Ferry" -> "Other"; else -> "Bus" }; Need.ACTIVITY -> "Activity"; else -> "Other" }

/** How far the bookings are, drawn as a ring with the count inside. */
@Composable internal fun Ring(done: Int, of: Int, size: Dp = 92.dp, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val part = if (of == 0) 0f else done / of.toFloat()
    val shown by animateFloatAsState(part, tween(800), label = "ring")
    val said = t(R.string.shop_progress, num(done), num(of))
    Box(modifier.size(size).clearAndSetSemantics { contentDescription = said; progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f) }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val wide = this.size.minDimension * 0.12f
            val box = Size(this.size.width - wide, this.size.height - wide)
            drawArc(scheme.surfaceContainerHigh, 0f, 360f, false, Offset(wide / 2, wide / 2), box, style = Stroke(wide))
            if (shown > 0f) drawArc(scheme.secondary, -90f, 360f * shown, false, Offset(wide / 2, wide / 2), box, style = Stroke(wide, cap = StrokeCap.Round))
        }
        if (done == of) Icon(Icons.Rounded.Check, null, Modifier.size(size * 0.42f), tint = scheme.secondary)
        else Text(num(done) + "/" + num(of), style = if (LocalDensity.current.fontScale > 1.3f) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge)
    }
}

@Composable private fun Summary(view: TripView, done: Int, of: Int, next: ToBook?, money: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Card(padding = 18.dp, gap = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Ring(done, of)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (next == null) t(R.string.shop_all_booked) else if (done == 0) t(R.string.shop_start) else many(R.plurals.shop_left, of - done), style = MaterialTheme.typography.titleLarge)
                if (next != null) { val (by, soon) = next.byText(view.today); Hint(t(R.string.shop_first, next.title())); Text(by, color = if (soon) scheme.tertiary else scheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium) }
                else Hint(t(R.string.shop_all_booked_text))
            }
        }
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(scheme.surfaceContainer).clickable(role = Role.Button, onClick = money).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.Payments, null, Modifier.size(21.dp), tint = scheme.secondary)
            Text(if (view.spent > 0) t(R.string.shop_spent, taka(view.spent)) else t(R.string.shop_spent_none), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
        }
    }
}

/** The colours of a kind of booking, the same wherever it shows. */
@Composable internal fun needColors(need: Need): Pair<Color, Color> = with(MaterialTheme.colorScheme) { when (need) {
    Need.FLIGHT, Need.ESIM -> secondaryContainer to onSecondaryContainer; Need.STAY, Need.ACTIVITY -> primaryContainer to onPrimaryContainer; else -> tertiaryContainer to onTertiaryContainer } }

@Composable private fun ToBookCard(item: ToBook, view: TripView, find: () -> Unit, note: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val (back, front) = needColors(item.need)
    val (by, soon) = item.byText(view.today)
    Card(onClick = find, padding = 14.dp, gap = 0.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(48.dp).background(back, MaterialTheme.shapes.small), Alignment.Center) { Icon(needIcon(item.need), null, Modifier.size(26.dp), tint = front) }
            Column(Modifier.weight(1f)) {
                Text(item.title(), style = MaterialTheme.typography.titleMedium)
                Hint(item.whenText())
                if (item.required) Tag(t(R.string.book_required), Modifier.padding(top = 6.dp), Icons.Rounded.Badge, scheme.tertiaryContainer, scheme.onTertiaryContainer)
            }
            Icon(Icons.Rounded.ChevronRight, null, Modifier.padding(top = 12.dp).size(22.dp), tint = scheme.onSurfaceVariant)
        }
        FlowRow(Modifier.fillMaxWidth().offset(y = 6.dp).padding(start = 62.dp), Arrangement.SpaceBetween, Arrangement.Center) {
            Text(by, Modifier.align(Alignment.CenterVertically), color = if (soon) scheme.tertiary else scheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            if (view.canEdit) TextButton(note, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(t(R.string.shop_have_short)) }
        }
    }
}

private fun stubShape(at: Dp, density: Density) = GenericShape { size, _ ->
    val c = with(density) { 22.dp.toPx() }; val n = with(density) { 8.dp.toPx() }; val x = with(density) { at.toPx() }
    addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(c)))
    op(this, Path().apply { addOval(Rect(Offset(x, 0f), n)); addOval(Rect(Offset(x, size.height), n)) }, PathOperation.Difference)
}

/** A booking as a ticket with its date on the stub. [whose] names the trip where several are mixed. */
@Composable internal fun StubTicket(booking: Booking, trip: Trip, modifier: Modifier = Modifier, whose: Boolean = false, past: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val stub = 78.dp * density.fontScale.coerceIn(1f, 1.3f)
    val shape = remember(stub, density) { stubShape(stub, density) }
    val day = Dates.parseOrNull(booking.date) ?: return
    val price = trip.costs.find { it.id == costId(booking.id) }?.amountBdt
    Row(modifier.fillMaxWidth().lift(shape).clip(shape).background(scheme.surfaceContainerLowest).clickable(role = Role.Button, onClick = onClick).height(IntrinsicSize.Min)) {
        Column(Modifier.width(stub).fillMaxHeight().background(if (past) scheme.surfaceContainerHigh else scheme.secondaryContainer).padding(vertical = 14.dp, horizontal = 4.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            val ink = if (past) scheme.onSurfaceVariant else scheme.onSecondaryContainer
            Text(Dates.show(day, "EEE", locale()), color = ink, style = MaterialTheme.typography.labelMedium)
            Text(Dates.show(day, "d", locale()), color = ink, style = MaterialTheme.typography.headlineMedium)
            Text(Dates.show(day, "MMM", locale()), color = ink, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
        Column(Modifier.weight(1f).padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(bookingIcon(booking.kind), null, Modifier.size(17.dp), tint = scheme.secondary)
                Hint(listOfNotNull(t(bookingName(booking.kind)), Dates.minutes(booking.time)?.let { clock(it) }).joinToString(" · "), Modifier.weight(1f))
            }
            Text(booking.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val line = listOfNotNull(trip.name.takeIf { whose }, booking.address.ifBlank { null }, booking.details.lineSequence().firstOrNull()?.ifBlank { null }).take(2)
            if (line.isNotEmpty()) Text(line.joinToString(" · "), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (price != null) Text(taka(price), color = scheme.secondary, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Astra reads tickets, so this is one of her cards. */
@Composable internal fun ImportCard(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier.fillMaxWidth().lift(MaterialTheme.shapes.medium).auroraEdge(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = MaterialTheme.colorScheme.onSurface) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Orb(46.dp)
            Column(Modifier.weight(1f)) { Text(t(R.string.shop_import), style = MaterialTheme.typography.titleMedium); Hint(t(R.string.shop_import_text)) }
            Icon(Icons.Rounded.DocumentScanner, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun Papers(papers: List<Pair<CountryFile, List<DocumentItem>>>, prepare: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Card(Modifier.animateContentSize(), { open = !open }, scheme.tertiaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Badge, null)
            Column(Modifier.weight(1f)) { Text(t(R.string.shop_papers), style = MaterialTheme.typography.titleMedium); Hint(t(R.string.shop_papers_text), color = scheme.onTertiaryContainer) }
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, t(if (open) R.string.shop_less else R.string.shop_more))
        }
        if (open) {
            papers.forEach { (rules, list) ->
                Text(flag(rules.iso) + " " + rules.label(), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall)
                list.forEach { paper -> Text("•  " + paper.text + if (paper.confirmed) "" else " " + t(R.string.not_confirmed), style = MaterialTheme.typography.bodySmall) }
            }
            TextButton(prepare, Modifier.offset(x = (-10).dp), colors = ButtonDefaults.textButtonColors(contentColor = scheme.onTertiaryContainer), contentPadding = PaddingValues(horizontal = 10.dp)) { Text(t(R.string.part_prepare)) }
        }
    }
}

// The form

/** What a new reservation starts with. [back] only counts for a return ticket, and null then means that somebody took a single one. */
internal class Reservation(val kind: String, val name: String, val date: String, val address: String = "", val notes: String = "", val back: String? = null)

/** The bill that belongs to a booking. It carries the booking's id, so noting the same thing twice can't make two bills. */
internal fun costId(booking: String) = "booking:$booking"
private fun costKind(kind: String) = when (kind) { "Flight", "Train", "Bus" -> "Transport"; "Stay" -> "Stay"; "Activity" -> "Tickets"; else -> "Other" }

/**
 * Adds a reservation, or shows and changes an old one. With [item] it settles that part of the trip. A price becomes a bill
 * in Money, where it can be split and changed later.
 */
@Composable internal fun ReservationSheet(view: TripView, old: Booking?, item: ToBook?, draft: Reservation, close: () -> Unit) = Sheet(t(if (old == null) R.string.shop_add_booking else R.string.booking), close) {
    val context = LocalContext.current
    val stage = stage()
    val opened = remember { view.trip }
    val id = rememberSaveable { old?.id ?: newId() }
    var kind by rememberSaveable { mutableStateOf(old?.kind ?: draft.kind) }
    var name by rememberSaveable { mutableStateOf(old?.name ?: draft.name) }
    var date by rememberSaveable { mutableStateOf(old?.date ?: draft.date) }
    var time by rememberSaveable { mutableStateOf(old?.time.orEmpty()) }
    var back by rememberSaveable { mutableStateOf(draft.back?.takeIf { item?.roundTrip == true }) }
    var address by rememberSaveable { mutableStateOf(old?.address ?: draft.address) }
    var code by rememberSaveable { mutableStateOf("") }
    var details by rememberSaveable { mutableStateOf(old?.details ?: draft.notes) }
    var price by rememberSaveable { mutableStateOf("") }
    var payer by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableIntStateOf(0) }
    val said = t(R.string.shop_saved)
    val removed = t(R.string.booking_removed)
    val confirmation = t(R.string.shop_code_line, code.trim())
    val bill = (old?.id ?: item?.noteId())?.let { booking -> view.trip.costs.find { it.id == costId(booking) } }
    if (!view.canEdit) {
        if (old == null) return@Sheet
        Strong(old.name)
        Text(listOfNotNull(longDate(old.date), Dates.minutes(old.time)?.let { clock(it) }, old.address.ifBlank { null }, old.details.ifBlank { null }).joinToString("\n"))
    } else {
        if (item == null) WrapChips(bookingKinds, listOf(kind), single = true, icon = ::bookingIcon, label = { t(bookingName(it)) }) { kind = it }
        Input(t(if (kind == "Stay") R.string.booking_stay_name else R.string.booking_label), name, limit = 200) { name = it }
        PickField(t(if (kind == "Stay") R.string.shop_check_in else R.string.date), longDate(date)) { picking = 1 }
        if (item?.roundTrip == true) PickField(t(R.string.shop_way_back), back?.let { longDate(it) } ?: t(R.string.shop_one_way), onClear = if (back == null) null else ({ back = null })) { picking = 3 }
        PickField(t(R.string.time), Dates.minutes(time)?.let { clock(it) } ?: t(R.string.time_open), icon = Icons.Rounded.Schedule, onClear = if (time.isEmpty()) null else ({ time = "" })) { picking = 2 }
        if (old == null) Input(t(R.string.shop_code), code, typing = Typing.INVITE, limit = 60) { code = it }
        val amount = Money.parse(price)?.let { Money.convert(price, "1") }?.takeIf { it > 0 }
        val wrong = price.isNotBlank() && (amount == null || amount + view.trip.costs.sumOf { it.amountBdt } > MOST_TAKA)
        if (bill == null) {
            Input(t(R.string.shop_price), price, typing = Typing.NUMBER, limit = 16, prefix = "৳", help = t(R.string.shop_price_help), error = if (wrong) t(R.string.need_amount) else null) { price = it }
            if (amount != null && view.trip.travellers.size > 1) {
                Text(t(R.string.who_paid), style = MaterialTheme.typography.titleSmall)
                WrapChips(listOf(null) + view.trip.travellers.map { it.id }, listOf(payer), single = true, label = { who -> view.trip.travellers.find { it.id == who }?.name ?: t(R.string.nobody_yet) }) { payer = it }
            }
        } else Line(taka(bill.amountBdt), detail = t(R.string.shop_in_money), icon = Icons.Rounded.Payments) { close(); stage.nav.open(Page.OfBill(view.id, bill.id)) }
        Input(t(R.string.address), address, limit = 300) { address = it }
        Input(t(R.string.notes_short), details, lines = 2, limit = 2000, help = t(R.string.booking_help)) { details = it }
        BigButton(t(R.string.save_booking), enabled = name.isNotBlank() && !wrong) {
            val notes = listOf(if (code.isBlank()) "" else confirmation, details.trim()).filter { it.isNotEmpty() }.joinToString("\n").take(2000)
            fun Trip.paid(booking: String) = if (amount == null || costs.any { it.id == costId(booking) }) this else
                copy(costs = costs + CostItem(costId(booking), name.trim().take(120), amount, costKind(kind), payer, original = price.asciiDigits().trim(), rate = "1", date = date))
            if (old != null) {
                val edited = opened.copy(bookings = opened.bookings.map { if (it.id == id) Booking(kind, name.trim(), date, details.trim(), id, time, address.trim()) else it }).paid(id)
                view.edit { it.saving(opened, edited) }
            } else view.edit(said) { trip ->
                if (item == null) trip.copy(bookings = trip.bookings.filterNot { it.id == id } + Booking(kind, name.trim(), date, notes, id, time, address.trim())).paid(id)
                else trip.book(item, BookingDetails(name, date, time, address, notes, kind, back)).paid(item.noteId())
            }
            close()
        }
    }
    if (old != null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton(t(R.string.to_calendar), icon = Icons.Rounded.Event) { context.start(calendarDraft(date, name, address, time, if (kind == "Stay") 60 else 120, view.trip.bookingZone(kind, date, stage.atlas))) }
            if (address.isNotBlank()) SoftButton(t(R.string.google_maps), icon = Icons.Rounded.Map) { context.openPage("https://www.google.com/maps/search/?api=1&query=" + address.urlEncoded()) }
        }
        if (view.canEdit) {
            TextButton({ close(); view.edit(removed) { it.copy(bookings = it.bookings.filterNot { b -> b.id == id }) } }) { Text(t(R.string.remove_booking), color = MaterialTheme.colorScheme.error) }
            if (bill != null) Hint(t(R.string.shop_bill_stays))
        }
    }
    if (picking == 1) DayPicker(Dates.parse(date), { picking = 0 }) { day -> date = Dates.format(day); back = back?.let { maxOf(it, date) } }
    if (picking == 2) ClockPicker(time.ifEmpty { "10:00" }, { picking = 0 }) { time = it }
    if (picking == 3) DayPicker(Dates.parse(maxOf(back ?: view.trip.endDate, date)), { picking = 0 }, Dates.parse(date)) { back = Dates.format(it) }
}

/** Whose clock a booking's time is on. A ticket says when it leaves, which is where the group woke up that day. */
internal fun Trip.bookingZone(kind: String, date: String, atlas: Atlas): java.time.ZoneId {
    val leaving = kind == "Flight" || kind == "Train" || kind == "Bus"
    if (leaving && date <= startDate) return java.time.ZoneId.of("Asia/Dhaka")
    return cityOn(if (leaving) Dates.format(Dates.parse(date).minusDays(1)) else date)?.let(atlas::zoneOf) ?: java.time.ZoneId.systemDefault()
}
