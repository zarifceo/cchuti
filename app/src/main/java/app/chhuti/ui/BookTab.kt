package app.chhuti.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.launch
import java.time.LocalDate

private val side = Modifier.padding(horizontal = 20.dp).widthIn(max = 640.dp)

/** Everything there is to book, for a trip or just to look: a search, what the next trip still lacks, and every ticket. */
@Composable internal fun BookTab() {
    val stage = stage()
    val shelf by stage.book.view.collectAsState()
    val state = (shelf as? Shelf.Open)?.state ?: return
    val today = LocalDate.now()
    val now = Dates.format(today)
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var need by rememberSaveable { mutableStateOf(Need.FLIGHT) }
    var wanted by rememberSaveable(stateSaver = Saver({ it.item() }, { Wanted.of(it) })) { mutableStateOf(Wanted.blank(stage.home.airport, today)) }
    val ahead = remember(state.trips, now) { state.trips.filter { it.endDate >= now }.sortedWith(compareBy({ it.startDate }, { it.name })) }
    var focus by rememberSaveable { mutableStateOf<String?>(null) }
    val trip = ahead.find { it.id == focus } ?: ahead.firstOrNull()
    val tickets = remember(state.trips) { state.trips.flatMap { t -> t.bookings.map { t to it } }.sortedWith(compareBy({ it.second.date }, { it.second.time })) }
    val (coming, gone) = tickets.partition { it.second.date >= now }
    var older by rememberSaveable { mutableStateOf(false) }
    var all by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf<List<String>?>(null) }

    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = LocalRoom.current)) {
        item("search") {
            Box {
                Sky(Modifier.matchParentSize())
                Column(Modifier.statusBarsPadding().padding(top = 18.dp, bottom = 10.dp)) {
                    Title(t(R.string.shop_where_to), side, t(R.string.shop_line))
                    Kinds(need, Modifier.padding(top = 14.dp, bottom = 12.dp)) { need = it }
                    BoardingPass(need, wanted, side, { wanted = it }) { ask ->
                        BigButton(t(find(need)), Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp), icon = Icons.Rounded.Search) { if (wanted.to == null) ask() else stage.nav.open(Page.Booking(need.name, null, wanted.item())) }
                    }
                }
            }
        }
        if (trip != null) item("trip") { Column(Modifier.padding(top = 20.dp)) {
            if (ahead.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 12.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { ahead.take(8).forEach { other -> Pill(other.name, on = other.id == trip.id) { focus = other.id } } }
            key(trip.id) { StillOpen(trip, today) }
        } }
        item("import") { ImportCard(side.padding(top = 22.dp)) { stage.nav.open(Page.Import(trip?.id)) } }
        item("mine") { Column(side.padding(top = 22.dp)) { Section(t(R.string.shop_mine)); if (tickets.isEmpty()) Hint(t(R.string.shop_mine_none)) else if (coming.isEmpty()) Hint(t(R.string.shop_mine_past)) } }
        items(if (all) coming else coming.take(4), key = { "${it.first.id}/${it.second.id}" }) { (of, booking) -> StubTicket(booking, of, side.padding(top = 10.dp), whose = true) { opened = listOf(of.id, booking.id) } }
        if (coming.size > 4 && !all) item("all") { SoftButton(t(R.string.shop_show_all, num(coming.size)), side.padding(top = 10.dp).fillMaxWidth(), icon = Icons.Rounded.ExpandMore) { all = true } }
        if (gone.isNotEmpty()) item("older") { TextButton({ older = !older }, side.padding(top = 6.dp)) { Text(t(R.string.shop_older, num(gone.size))); Icon(if (older) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) } }
        if (older) items(gone.asReversed(), key = { "${it.first.id}/${it.second.id}" }) { (of, booking) -> StubTicket(booking, of, side.padding(top = 10.dp), whose = true, past = true) { opened = listOf(of.id, booking.id) } }
        item("ideas") { SeasonIdeas(wanted.start, wanted.end ?: wanted.start, Modifier.padding(top = 22.dp)) { wanted = wanted.copy(to = it.place); scope.launch { list.animateScrollToItem(0) } } }
        item("honest") { Row(side.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Icon(Icons.Rounded.Info, null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Hint(t(R.string.shop_honest)) } }
    }
    opened?.let { (of, id) ->
        val view = tripView(of)
        val booking = view?.trip?.bookings?.find { it.id == id }
        if (view != null && booking != null) ReservationSheet(view, booking, null, Reservation(booking.kind, "", booking.date)) { opened = null } else opened = null
    }
}

private fun find(need: Need) = when (need) {
    Need.FLIGHT -> R.string.shop_find_flight; Need.STAY -> R.string.shop_find_stay; Need.TRAIN_BUS -> R.string.shop_find_train; Need.TRANSFER, Need.CAR -> R.string.shop_find_transfer
    Need.ACTIVITY -> R.string.shop_find_activity; Need.ESIM -> R.string.shop_find_esim; Need.INSURANCE -> R.string.shop_find_insurance
}

/** The kinds as doors. The open one is filled, like a door with light behind it. */
@Composable private fun Kinds(need: Need, modifier: Modifier, pick: (Need) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val grow = LocalConfiguration.current.fontScale.coerceIn(1f, 1.4f)
    LazyRow(modifier.selectableGroup(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        items(listOf(Need.FLIGHT to R.string.shop_door_flight, Need.STAY to R.string.shop_door_stay, Need.TRAIN_BUS to R.string.shop_door_train, Need.TRANSFER to R.string.shop_door_transfer, Need.ACTIVITY to R.string.shop_door_activity, Need.ESIM to R.string.shop_door_esim, Need.INSURANCE to R.string.shop_door_insurance)) { (kind, name) ->
            val on = kind == need
            val shape = MaterialTheme.shapes.medium
            Column(Modifier.width(88.dp * grow).then(if (on) Modifier else Modifier.lift(shape, 6.dp)).clip(shape).background(if (on) scheme.primary else scheme.surfaceContainerLowest).selectable(on, role = Role.Tab) { pick(kind) }.height(104.dp * grow).padding(horizontal = 6.dp, vertical = 8.dp),
                Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Icon(needIcon(kind), null, Modifier.size(28.dp), tint = if (on) scheme.onPrimary else scheme.secondary)
                Text(t(name), color = if (on) scheme.onPrimary else scheme.onSurface, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** What one trip still lacks: its picture with how far it is, then the open things, the most pressing first. */
@Composable private fun StillOpen(trip: Trip, today: LocalDate) {
    val stage = stage()
    val needs = rememberNeeds(trip)
    val now = Dates.format(today)
    val open = remember(needs, now) { needs.filter { it.booked == null && (it.until ?: it.date) >= now }.sortedBy { it.bookBy } }
    val done = needs.count { it.booked != null }
    fun whole() = stage.nav.open(Page.OfTrip(trip.id, "book"))
    PhotoCard(if (open.isEmpty()) t(if (needs.isEmpty()) R.string.shop_open_trip else R.string.shop_all_for, trip.name) else t(R.string.shop_still, trip.name), side.fillMaxWidth().heightIn(min = 196.dp * LocalConfiguration.current.fontScale.coerceIn(1f, 1.7f)),
        listOf(countdown(trip, today), dates(trip.startDate, trip.endDate)).joinToString(" · "), MaterialTheme.shapes.large, true, { Cover(trip, stage.atlas, it) }, {
            if (needs.isNotEmpty()) Tag(t(R.string.shop_progress, num(done), num(done + open.size)), Modifier.padding(14.dp), Icons.Rounded.ConfirmationNumber, MaterialTheme.colorScheme.surfaceContainerLowest)
        }) { whole() }
    if (open.isNotEmpty()) LazyRow(Modifier.padding(top = 6.dp), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(open, key = { it.id }) { item ->
            val (back, front) = needColors(item.need)
            val (by, soon) = item.byText(today)
            val grow = LocalConfiguration.current.fontScale.coerceIn(1f, 1.4f)
            Card(Modifier.width(182.dp * grow).height(206.dp * grow), { stage.nav.open(Page.Booking(item.need.name, trip.id, item.id)) }, padding = 14.dp, gap = 3.dp) {
                Box(Modifier.size(42.dp).background(back, MaterialTheme.shapes.small), Alignment.Center) { Icon(needIcon(item.need), null, Modifier.size(23.dp), tint = front) }
                Text(item.title(), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Hint(item.whenText())
                Spacer(Modifier.weight(1f))
                Text(by, color = if (soon) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 2)
            }
        }
    }
}
