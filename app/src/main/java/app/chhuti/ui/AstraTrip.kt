package app.chhuti.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.time.LocalDate
import kotlinx.coroutines.flow.first

// Astra on a trip that is there. One proposal at a time, always as a before and after that the person accepts or refuses.

private enum class Move(val icon: ImageVector) { ADD(Icons.Rounded.Add), MOVE(Icons.AutoMirrored.Rounded.ArrowForward), TIME(Icons.Rounded.Schedule), REMOVE(Icons.Rounded.Close), WORDS(Icons.Rounded.Edit), PACK(Icons.Rounded.Luggage), IDEA(Icons.Rounded.Lightbulb), BOOK(Icons.Rounded.ConfirmationNumber) }
/** One operation as the person sees it. [at] is its number in the proposal. */
private class Bit(val at: Int, val move: Move, val date: String, val before: Stop? = null, val after: Stop? = null, val text: String = "", val why: String = "", val booking: AstraOp.TodoBooking? = null)

/** What each operation would do to the trip as it is now. What no longer fits isn't shown. */
private fun bits(trip: Trip, ops: List<AstraOp>, places: Candidates): List<Bit> = ops.mapIndexedNotNull { i, op ->
    val change = trip.apply(listOf(op), places)
    if (change.isEmpty) return@mapIndexedNotNull null
    fun stop(id: String) = trip.stops.find { it.id == id }
    fun next(id: String) = change.after.stops.find { it.id == id }
    when (op) {
        is AstraOp.AddStop -> change.days.flatMap { it.added }.firstOrNull()?.let { Bit(i, Move.ADD, it.date, after = it, why = op.why) }
        is AstraOp.MoveStop -> stop(op.stop)?.let { Bit(i, Move.MOVE, next(op.stop)?.date.orEmpty(), it, next(op.stop)) }
        is AstraOp.SetMinutes -> stop(op.stop)?.let { Bit(i, Move.TIME, it.date, it, next(op.stop)) }
        is AstraOp.RemoveStop -> stop(op.stop)?.let { Bit(i, Move.REMOVE, it.date, it, why = op.why) }
        is AstraOp.Day -> Bit(i, Move.WORDS, op.date, text = listOf(op.title, op.note).filter { it.isNotBlank() }.joinToString(". "))
        is AstraOp.Pack -> Bit(i, Move.PACK, "", text = op.item)
        is AstraOp.Idea -> Bit(i, Move.IDEA, "", text = op.text)
        is AstraOp.TodoBooking -> Bit(i, Move.BOOK, "", text = op.name, booking = op)
    }
}

/** A reply with its changes. [accept] gets the ones that stayed ticked. Somebody who may only look sees the same without the buttons. */
@Composable internal fun ProposalCard(trip: Trip, turn: Proposal, canEdit: Boolean, refuse: () -> Unit, accept: (List<AstraOp>) -> Unit) {
    val stage = stage()
    val all = remember(trip, turn) { bits(trip, turn.ops, turn.places) }
    var left by rememberSaveable(turn.id) { mutableStateOf(listOf<Int>()) }
    val changes = all.filter { it.booking == null }
    val chosen = changes.filter { it.at !in left }
    val result = remember(trip, turn, left) { trip.apply(turn.ops.filterIndexed { i, _ -> i !in left }, turn.places) }
    Column(Modifier.fillMaxWidth().lift(MaterialTheme.shapes.large, 18.dp).auroraEdge(MaterialTheme.shapes.large).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(18.dp).animateContentSize(), Arrangement.spacedBy(14.dp)) {
        Reply(turn.reply)
        if (turn.open) {
            changes.filter { it.date.isNotEmpty() }.groupBy { it.date }.toSortedMap().forEach { (date, list) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayBeforeAfter(trip, result.after, date)
                    list.forEach { Change(it, it.at !in left, canEdit && changes.size > 1) { on -> left = if (on) left - it.at else left + it.at } }
                }
            }
            val loose = changes.filter { it.date.isEmpty() }
            if (loose.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t(R.string.astra_also), style = MaterialTheme.typography.titleSmall)
                loose.forEach { Change(it, it.at !in left, canEdit && changes.size > 1) { on -> left = if (on) left - it.at else left + it.at } }
            }
            if (changes.isEmpty() && all.isEmpty()) Hint(t(R.string.astra_no_longer))
            else if (changes.isNotEmpty() && canEdit) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BigButton(if (chosen.size == changes.size) t(R.string.astra_accept) else many(R.plurals.astra_accept_some, chosen.size), enabled = chosen.isNotEmpty(), icon = Icons.Rounded.Check) { accept(chosen.map { turn.ops[it.at] }) }
                TextButton(refuse, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t(R.string.astra_refuse)) }
            } else if (changes.isNotEmpty()) Hint(t(R.string.astra_viewer))
        }
        if (turn.refused) Hint(t(R.string.astra_was_refused))
        all.filter { it.booking != null }.forEach { piece ->
            Line(piece.text, detail = t(R.string.astra_to_book), icon = bookingIcon(piece.booking!!.kind)) { stage.nav.open(Page.Booking(needFor(piece.booking.kind).name, trip.id)) }
        }
    }
}

private fun needFor(kind: String) = when (kind) { "Flight" -> Need.FLIGHT; "Stay" -> Need.STAY; "Train", "Bus", "Ferry" -> Need.TRAIN_BUS; "Transfer" -> Need.TRANSFER; "Insurance" -> Need.INSURANCE; else -> Need.ACTIVITY }

@Composable private fun Reply(text: String) = Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
    Orb(38.dp)
    Text(text, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
}

/** The same day twice, as rows of small photos, so the difference is seen before anything is read. */
@Composable private fun DayBeforeAfter(before: Trip, after: Trip, date: String) {
    val was = before.stops.filter { it.date == date }
    val now = after.stops.filter { it.date == date }
    val index = before.days.indexOfFirst { it.date == date }
    val said = many(R.plurals.astra_stops, was.size) + " → " + many(R.plurals.astra_stops, now.size)
    Text(t(R.string.astra_day, index + 1) + " · " + shortDate(date), style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.small).padding(10.dp).clearAndSetSemantics { contentDescription = said }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Strip(was, Modifier.weight(1f).alpha(0.62f))
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Strip(now, Modifier.weight(1f))
    }
}

@Composable private fun Strip(stops: List<Stop>, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    if (stops.isEmpty()) Box(Modifier.size(38.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape))
    else Row(horizontalArrangement = Arrangement.spacedBy((-9).dp)) { stops.take(4).forEach { Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape).padding(2.dp)) { PlacePhoto(it.place, Modifier.size(34.dp).clip(CircleShape), 330) } } }
    Hint(many(R.plurals.astra_stops, stops.size) + if (stops.isEmpty()) "" else " · " + duration(stops.sumOf { it.minutes }))
}

@Composable private fun Change(piece: Bit, on: Boolean, choose: Boolean, toggle: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val (back, front) = when (piece.move) { Move.ADD -> scheme.secondary to scheme.onSecondary; Move.REMOVE -> scheme.error to scheme.onError; Move.MOVE, Move.TIME -> scheme.tertiary to scheme.onTertiary; else -> scheme.surfaceContainerHighest to scheme.onSurface }
    val stop = piece.after ?: piece.before
    @Composable fun at(s: Stop) = listOfNotNull(s.date.takeIf { it.isNotEmpty() && piece.before?.date != piece.after?.date && piece.move == Move.MOVE }?.let { shortDate(it) }, Dates.minutes(s.time)?.let { clock(it) }).joinToString(" ").ifEmpty { t(R.string.astra_no_time) }
    val line = when (piece.move) {
        Move.ADD -> listOf(at(stop!!), duration(stop.minutes)).joinToString(" · ")
        Move.REMOVE -> t(R.string.astra_comes_out)
        Move.MOVE -> at(piece.before!!) + " → " + at(piece.after!!)
        Move.TIME -> duration(piece.before!!.minutes) + " → " + duration(piece.after!!.minutes)
        Move.WORDS -> t(R.string.astra_day_words); Move.PACK -> t(R.string.astra_pack); Move.IDEA -> t(R.string.astra_note); Move.BOOK -> ""
    }
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).then(if (choose) Modifier.toggleable(on, role = Role.Checkbox, onValueChange = toggle) else Modifier).alpha(if (on) 1f else 0.5f).padding(vertical = 5.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Box(Modifier.size(62.dp)) {
            if (stop != null) PlacePhoto(stop.place, Modifier.size(58.dp).clip(MaterialTheme.shapes.small).alpha(if (piece.move == Move.REMOVE) 0.5f else 1f), 330)
            else Box(Modifier.size(58.dp).background(scheme.surfaceContainerHigh, MaterialTheme.shapes.small), Alignment.Center) { Icon(piece.move.icon, null, tint = scheme.onSurfaceVariant) }
            if (stop != null) Box(Modifier.align(Alignment.BottomEnd).size(24.dp).background(scheme.surfaceContainerLowest, CircleShape).padding(2.dp).background(back, CircleShape), Alignment.Center) { Icon(piece.move.icon, null, Modifier.size(14.dp), tint = front) }
        }
        Column(Modifier.weight(1f)) {
            Text(stop?.place?.label() ?: piece.text, style = MaterialTheme.typography.titleSmall, textDecoration = if (piece.move == Move.REMOVE) TextDecoration.LineThrough else null)
            Text(line, color = when (piece.move) { Move.ADD -> scheme.secondary; Move.REMOVE -> scheme.error; Move.MOVE, Move.TIME -> scheme.tertiary; else -> scheme.onSurfaceVariant }, style = MaterialTheme.typography.labelMedium)
            if (piece.why.isNotBlank()) Hint(piece.why)
        }
        if (choose) Checkbox(on, null, colors = CheckboxDefaults.colors(checkedColor = scheme.secondary, checkmarkColor = scheme.onSecondary))
    }
}

/** What she can do on this trip as it is now. Each is a whole request. */
@Composable internal fun tripPrompts(view: TripView): List<String> {
    val trip = view.trip
    val open = trip.days.indexOfFirst { day -> trip.stops.none { it.date == day.date } }
    val full = trip.days.indices.maxByOrNull { i -> trip.stops.count { it.date == trip.days[i].date } }?.takeIf { i -> trip.stops.count { it.date == trip.days[i].date } > 2 }
    val at = if (view.phase == Phase.DURING) trip.days.indexOfFirst { it.date == Dates.format(view.today) } else full ?: 0
    return listOfNotNull(if (open >= 0) t(R.string.astra_say_fill, open + 1) else null, full?.let { t(R.string.astra_say_lighter, it + 1) }, t(R.string.astra_say_rain, at + 1), t(R.string.astra_say_halal, at + 1), t(R.string.astra_say_pack))
}

@Composable internal fun AstraOnTrip(view: TripView, ask: String) {
    val stage = stage()
    val desk = stage.astra
    val trip = view.trip
    val bengali = bengali()
    val talk = remember(trip.id) { desk.talk(trip.id) }
    val turns by talk.turns.collectAsState()
    val asking by talk.asking.state.collectAsState()
    val asked by talk.asked.collectAsState()
    val checked by talk.checked.collectAsState()
    val checking by talk.checking.state.collectAsState()
    var sent by rememberSaveable { mutableStateOf(false) }
    var older by rememberSaveable { mutableStateOf(false) }
    val gate = rememberGate()
    val list = rememberLazyListState()
    val saved = stage.book.state?.saved.orEmpty()
    val accepted = t(R.string.astra_accepted)
    val takenBack = t(R.string.astra_taken_back)
    val undo = t(R.string.undo)
    /** Only once, wherever it is tapped: here or on the message at the foot. */
    fun takeBack(id: String, after: Trip) {
        val turn = talk.turns.value.find { it.id == id }?.takeIf { it.after === after } ?: return
        stage.book.editTrip(trip.id) { it.undo(turn.before!!, after) }
        talk.settle(turn.settled())
        stage.say(takenBack)
    }
    fun send(text: String) = gate.pass { desk.ask(trip, text, stage.content, bengali, "trip", saved) { stage.home.forecastFor(it, trip.startDate) } }
    fun check() = gate.pass { desk.check(trip, stage.content, bengali, saved) { stage.home.forecastFor(it, trip.startDate) } }
    LaunchedEffect(Unit) {
        if (sent) return@LaunchedEffect
        sent = true
        if (ask == CHECK_TRIP) { if (checking != Work.Busy && checked?.stamp != trip.planStamp()) check() } else if (ask.isNotBlank() && (asking != Work.Busy || asked != ask)) {
            // The question before gets its answer first. Starting over would lose it.
            talk.asking.state.first { it != Work.Busy }
            send(ask)
        }
    }
    val now = turns.lastOrNull()
    // The answer belongs at the top of the page, not somewhere below what was read before.
    LaunchedEffect(now?.id, asking == Work.Busy) { if (now != null || asking == Work.Busy) list.animateScrollToItem(0) }
    val lookFirst = ask == CHECK_TRIP && now == null

    PageFrame(trip.name, stage.nav::back, bottom = { AskField(t(R.string.astra_ask_hint), enabled = asking != Work.Busy) { send(it) } }) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(inside), list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item(key = "now") {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val problem = asking.problem
                    when {
                        asking == Work.Busy -> { Asked(asked); Thinking(listOf(t(R.string.astra_reading_plan), t(R.string.astra_looking), t(R.string.astra_checking_answer))) }
                        problem != null -> { Asked(asked); Trouble(problem, retry = { send(asked) }, other = t(R.string.astra_open_plan).takeIf { view.canEdit }) { stage.nav.open(Page.OfTrip(trip.id, "plan")) } }
                        now != null -> {
                            Asked(now.asked)
                            val after = now.after
                            if (after != null) Settled(now) { takeBack(now.id, after) }
                            else ProposalCard(trip, now, view.canEdit, { talk.settle(now.settled(refused = true)) }) { ops ->
                                // A second tap can arrive before the page shows the first.
                                if (talk.turns.value.any { it.id == now.id && it.open }) stage.carryOut(trip.id, ops, now.places, accepted, undo) { takeBack(now.id, it.after) }
                                    ?.let { talk.settle(now.settled(before = it.before, after = it.after)) }
                            }
                        }
                        !lookFirst -> Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                            Halo(96)
                            Text(t(if (view.canEdit) R.string.astra_trip_hello else R.string.astra_trip_hello_viewer), style = MaterialTheme.typography.headlineSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                    if (asking != Work.Busy) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        (now?.follow.orEmpty().ifEmpty { if (lookFirst) emptyList() else tripPrompts(view) }).forEach { text -> Pill(text) { send(text) } }
                    }
                }
            }
            item(key = "check") { CheckPanel(view, talk, checked, checking, ::check) }
            val before = turns.dropLast(1).reversed()
            if (before.isNotEmpty()) item(key = "older") { TextButton({ older = !older }, Modifier.heightIn(min = 48.dp)) { Text(if (older) t(R.string.show_less) else many(R.plurals.astra_older, before.size)) } }
            if (older) items(before, key = { it.id }) { turn ->
                Card(gap = 4.dp) { Text(turn.asked, style = MaterialTheme.typography.titleSmall); Hint(turn.reply); Hint(t(when { turn.after != null -> R.string.astra_accepted; turn.refused -> R.string.astra_was_refused; turn.ops.isEmpty() -> R.string.astra_answered; else -> R.string.astra_left_open })) }
            }
        }
    }
}

/** Carries out [ops] on the trip as it is by now, and offers to take them back. [back] then puts the page right. */
private fun Stage.carryOut(trip: String, ops: List<AstraOp>, places: Candidates, said: String, undo: String, back: (TripChange) -> Unit): TripChange? {
    val change = book.trip(trip)?.apply(ops, places) ?: return null
    book.editTrip(trip) { it.saving(change.before, change.after) }
    say(said, undo) { back(change) }
    return change
}

@Composable private fun Asked(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)

@Composable private fun Settled(turn: Proposal, undo: () -> Unit) = Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer) {
    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Icon(Icons.Rounded.CheckCircle, null); Text(t(R.string.astra_accepted), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); TextButton(undo) { Text(t(R.string.undo), color = MaterialTheme.colorScheme.onSecondaryContainer) } }
        Text(turn.reply)
    }
}

// A look over the whole trip

@Composable private fun CheckPanel(view: TripView, talk: Talk, checked: Checked?, checking: Work<Unit>, check: () -> Unit) {
    val stage = stage()
    val trip = view.trip
    val fixed = t(R.string.astra_fixed)
    val undo = t(R.string.undo)
    /** A repair is what the look asked for, so it doesn't make the look old. What others did since does. */
    fun mark(look: Checked, card: Int, done: Boolean, wasFresh: Boolean) {
        val now = talk.checked.value?.takeIf { it.result === look.result } ?: return
        talk.checked.value = Checked(now.result, now.places, if (wasFresh) stage.book.trip(trip.id)?.planStamp() ?: now.stamp else now.stamp, if (done) now.fixed + card else now.fixed - card)
    }
    fun fresh() = stage.book.trip(trip.id)?.planStamp() == talk.checked.value?.stamp
    val problem = checking.problem
    when {
        checking == Work.Busy -> Thinking(listOf(t(R.string.astra_check_1), t(R.string.astra_check_2), t(R.string.astra_check_3)))
        problem != null -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { Trouble(problem, retry = check); OwnLook(view) }
        checked == null -> Card(onClick = check) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { ScoreRing(null, 60.dp); Column(Modifier.weight(1f)) { Strong(t(R.string.astra_check_whole)); Hint(t(R.string.astra_check_line)) }; Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val wide = androidx.compose.ui.platform.LocalConfiguration.current.fontScale < 1.5f
            FlowRow(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically, maxItemsInEachRow = if (wide) 2 else 1) {
                ScoreRing(checked.result.score, 104.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(t(when { checked.result.score >= 80 -> R.string.astra_score_high; checked.result.score >= 60 -> R.string.astra_score_mid; else -> R.string.astra_score_low }), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                    checked.result.good.take(3).forEach { Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { Icon(Icons.Rounded.Check, null, Modifier.padding(top = 1.dp).size(17.dp), tint = MaterialTheme.colorScheme.secondary); Hint(it, Modifier.weight(1f)) } }
                }
            }
            checked.result.cards.forEachIndexed { i, card ->
                val done = i in checked.fixed
                val (back, front, icon) = with(MaterialTheme.colorScheme) { when (card.level) { "stop" -> Triple(errorContainer, onErrorContainer, Icons.Rounded.ReportProblem); "warn" -> Triple(tertiaryContainer, onTertiaryContainer, Icons.Rounded.ErrorOutline); else -> Triple(secondaryContainer, onSecondaryContainer, Icons.Rounded.Lightbulb) } }
                Card(Modifier.alpha(if (done) 0.65f else 1f), gap = 10.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                        Box(Modifier.size(42.dp).background(back, MaterialTheme.shapes.small), Alignment.Center) { Icon(if (done) Icons.Rounded.Check else icon, t(when (card.level) { "stop" -> R.string.astra_level_stop; "warn" -> R.string.astra_level_warn; else -> R.string.astra_level_tip }), Modifier.size(22.dp), tint = front) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) { if (Dates.parseOrNull(card.date) != null) Hint(shortDate(card.date)); Strong(card.title); Text(card.text, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    val change = remember(trip, card) { trip.apply(card.ops, checked.places) }
                    val bits = remember(trip, card) { bits(trip, card.ops, checked.places) }
                    if (!done) bits.filter { it.booking == null }.forEach { Change(it, on = true, choose = false) {} }
                    if (!done && view.canEdit && !change.copy(toBook = emptyList()).isEmpty) SoftButton(t(R.string.astra_fix), Modifier.fillMaxWidth(), icon = Icons.Rounded.AutoFixHigh) {
                        if (i in talk.checked.value?.fixed.orEmpty()) return@SoftButton
                        val before = fresh()
                        stage.carryOut(trip.id, card.ops, checked.places, fixed, undo) { done ->
                            val now = fresh()
                            stage.book.editTrip(trip.id) { it.undo(done.before, done.after) }
                            mark(checked, i, false, now)
                        }
                        mark(checked, i, true, before)
                    }
                    if (!done) change.toBook.forEach { SoftButton(it.name, Modifier.fillMaxWidth(), icon = Icons.Rounded.ConfirmationNumber) { stage.nav.open(Page.Booking(needFor(it.kind).name, trip.id)) } }
                }
            }
            if (checked.result.cards.isEmpty()) Text(t(R.string.astra_check_fine), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (checked.stamp != trip.planStamp()) Hint(t(R.string.astra_check_old))
            SoftButton(t(R.string.astra_check_again), icon = Icons.Rounded.Refresh, onClick = check)
        }
    }
}

/** What the phone sees by itself, for when Astra can't be reached. */
@Composable private fun OwnLook(view: TripView) {
    val stage = stage()
    val trip = view.trip
    val open = trip.days.filter { day -> trip.stops.none { it.date == day.date } }
    val toBook = remember(trip) { trip.toBook(stage.atlas, stage.home.settings.wish?.airport ?: "DAC", stage.content::country).filter { it.open(Dates.format(LocalDate.now())) } }
    Section(t(R.string.astra_own_look))
    Card(gap = 2.dp) {
        Line(if (open.isEmpty()) t(R.string.astra_own_full) else many(R.plurals.astra_hi_open, open.size), icon = Icons.AutoMirrored.Rounded.EventNote) { stage.nav.open(Page.OfTrip(trip.id, "plan")) }
        Line(if (toBook.isEmpty()) t(R.string.astra_own_booked) else many(R.plurals.astra_hi_book, toBook.size), icon = Icons.Rounded.ConfirmationNumber) { stage.nav.open(Page.OfTrip(trip.id, "book")) }
    }
}
