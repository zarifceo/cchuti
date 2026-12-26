package app.chhuti.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.launch
import java.util.UUID

internal enum class Part { OVERVIEW, PLAN, MAP, BOOK, MONEY, PREPARE, MEMORIES }
private fun title(part: Part, phase: Phase) = when (part) {
    Part.OVERVIEW -> if (phase == Phase.DURING) R.string.today else R.string.part_overview; Part.PLAN -> R.string.part_plan; Part.MAP -> R.string.part_map; Part.BOOK -> R.string.trip_part_book
    Part.MONEY -> R.string.part_money; Part.PREPARE -> R.string.part_prepare; Part.MEMORIES -> R.string.trip_part_memories
}
private fun icon(part: Part) = when (part) {
    Part.OVERVIEW -> Icons.Rounded.Dashboard; Part.PLAN -> Icons.Rounded.CalendarMonth; Part.MAP -> Icons.Rounded.Map; Part.BOOK -> Icons.Rounded.ConfirmationNumber
    Part.MONEY -> Icons.Rounded.Payments; Part.PREPARE -> Icons.Rounded.Checklist; Part.MEMORIES -> Icons.Rounded.PhotoLibrary
}

/** A phone this low, or text this large, has no room to spare for extras around the content. */
@Composable internal fun tight(): Boolean = LocalConfiguration.current.let { it.screenHeightDp < 700 || it.fontScale > 1.35f }

/** Words beside a picture and a control need about this much room. With less, the control goes below them. */
@Composable internal fun snug(): Boolean = LocalConfiguration.current.let { it.screenWidthDp / it.fontScale < 300 }

/** For a figure in a circle of a fixed size: it grows with the phone's text only as far as it fits. */
@Composable internal fun TextStyle.fitted(most: Float = 1.15f): TextStyle = LocalConfiguration.current.fontScale.let { if (it <= most) this else copy(fontSize = fontSize * (most / it), lineHeight = lineHeight * (most / it)) }

@Composable internal fun TripPage(view: TripView, start: String = "") {
    val stage = stage()
    val trip = view.trip
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val holder = rememberSaveableStateHolder()
    var part by rememberSaveable { mutableStateOf(Part.entries.find { it.name.equals(start, ignoreCase = true) } ?: Part.OVERVIEW) }
    var day by rememberSaveable { mutableStateOf(trip.days.indexOfFirst { it.date == Dates.format(view.today) }.coerceAtLeast(0)) }
    val tight = tight()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // Large text leaves the countdown out of the bar, so the bar needs no second line.
    val roof = if (LocalConfiguration.current.fontScale > 1.35f) 76.dp else barHeight()
    val low = top + roof
    val high = low + if (LocalConfiguration.current.fontScale > 1.35f) 186.dp else if (tight) 140.dp else 236.dp
    val way = with(density) { (high - low).toPx() }
    // How far the cover is pushed up, from 0 to 1. Only the overview has room for the whole picture.
    var pushed by rememberSaveable { mutableFloatStateOf(0f) }
    var asking by remember { mutableStateOf(true) }
    val scroll = remember(way) { object : NestedScrollConnection {
        fun push(by: Float): Float { val before = pushed; pushed = (pushed - by / way).coerceIn(0f, 1f); return (before - pushed) * way }
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (available.y < -3) asking = false else if (available.y > 3) asking = true
            return if (available.y < 0 && part == Part.OVERVIEW) Offset(0f, push(available.y)) else Offset.Zero
        }
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (available.y > 0 && part == Part.OVERVIEW) Offset(0f, push(available.y)) else Offset.Zero
    } }
    val lifted by animateFloatAsState(if (part == Part.OVERVIEW) 0f else 1f, tween(280), label = "cover")
    fun go(to: Part, at: Int? = null) { part = to; asking = true; if (at != null) day = at }

    var foot by remember { mutableStateOf(80.dp) }
    var bar by remember { mutableStateOf(80.dp) }
    val typing = WindowInsets.ime.getBottom(density) > 0
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        Column(Modifier.fillMaxSize().nestedScroll(scroll)) {
            Header(view, maxOf(pushed, lifted), low, high)
            Parts(part, view.phase) { go(it) }
            CompositionLocalProvider(LocalRoom provides if (typing) 24.dp else (if (part == Part.MAP) bar else foot) + 16.dp) {
                AnimatedContent(part, Modifier.weight(1f), { fadeIn(tween(200)) togetherWith fadeOut(tween(90)) using null }, label = "part") { shown ->
                    holder.SaveableStateProvider(shown) {
                        when (shown) {
                            Part.OVERVIEW -> Overview(view, ::go)
                            Part.PLAN -> PlanTab(view, day) { day = it }
                            Part.MAP -> MapTab(view, day) { day = it }
                            Part.BOOK -> Scrolling { TripBookings(view, { go(Part.MONEY) }, { go(Part.PREPARE) }) }
                            Part.MONEY -> MoneyTab(view)
                            Part.PREPARE -> PrepareTab(view)
                            Part.MEMORIES -> MemoriesTab(view)
                        }
                    }
                }
            }
        }
        if (!typing) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            val ground = MaterialTheme.colorScheme.background
            if (part != Part.MAP) Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground.copy(alpha = 0.92f), ground))))
            Column(Modifier.widthIn(max = 640.dp).align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 10.dp).onSizeChanged { with(density) { foot = maxOf(foot, it.height.toDp() + 10.dp) } }) {
                val asks = asks(view, part, day)
                fun ask(text: String) = stage.nav.open(Page.Guide(trip.id, text))
                AnimatedVisibility(asking && !tight && part != Part.MAP && asks.prompts.isNotEmpty()) {
                    Row(Modifier.padding(bottom = 10.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { asks.prompts.forEach { text -> Pill(text) { ask(text) } } }
                }
                AstraBar(if (tight) t(R.string.trip_ask_short) else asks.hint, Modifier.padding(horizontal = 16.dp).onSizeChanged { with(density) { bar = it.height.toDp() + 10.dp } }) { ask("") }
            }
        }
    }
    LaunchedEffect(part) { if (part == Part.OVERVIEW && pushed in 0.01f..0.99f) scope.launch { animate(pushed, 0f) { at, _ -> pushed = at } } }
}

/** A part of the trip that is one long page. */
@Composable internal fun Scrolling(body: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = LocalRoom.current), Arrangement.spacedBy(16.dp), content = body)

/** The cover with everything about the trip on it. Pushed up, only its name and the ways out stay. */
@Composable private fun Header(view: TripView, pushed: Float, low: Dp, high: Dp) {
    val stage = stage()
    val trip = view.trip
    val large = LocalConfiguration.current.fontScale > 1.35f
    val cities = trip.stays().mapNotNull { it.city }.distinctBy { it.name }.map { it.label() }.joinToString(" → ")
    Box(Modifier.fillMaxWidth().height(high - (high - low) * pushed).clipToBounds()) {
        if (pushed < 1f) {
            Cover(trip, stage.atlas, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(shade))
        }
        if (pushed < 0.6f) Column(Modifier.align(Alignment.BottomStart).alpha((1 - pushed * 1.8f).coerceIn(0f, 1f)).caption().padding(start = 20.dp, end = 20.dp, bottom = 16.dp), Arrangement.spacedBy(2.dp)) {
            Text(countdown(trip, view.today), color = Color.White, style = MaterialTheme.typography.titleSmall)
            Text(trip.name, Modifier.semantics { heading() }, color = Color.White, style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.displaySmall, maxLines = if (large) 1 else 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(listOf(dates(trip.startDate, trip.endDate), if (large) "" else cities).filter { it.isNotBlank() }.joinToString(" · "), Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val said = many(R.plurals.people, trip.travellers.size)
                if (!large) Box(Modifier.clearAndSetSemantics { contentDescription = said }) { Faces(trip.travellers.map { it.name }, 30.dp) }
            }
        }
        if (pushed > 0.6f) Box(Modifier.fillMaxSize().alpha(((pushed - 0.6f) / 0.4f)).background(MaterialTheme.colorScheme.background))
        Row(Modifier.fillMaxWidth().statusBarsPadding().height(if (large) 76.dp else barHeight()).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back)) { stage.nav.back() }
            if (pushed >= 0.6f) Column(Modifier.weight(1f).alpha((pushed - 0.6f) / 0.4f)) {
                Text(trip.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!large) Hint(countdown(trip, view.today))
            } else Spacer(Modifier.weight(1f))
            if (view.shared) {
                val unread = chatUnread(view)
                BadgedBox({ if (unread > 0) Badge { Text(if (unread > 99) "99+" else num(unread)) } }) { RoundButton(Icons.AutoMirrored.Rounded.Chat, t(R.string.trip_chat)) { stage.nav.open(Page.Chat(trip.id)) } }
            }
            if (stage.desk.cloud != null) BadgedBox({ if (view.link?.clashes?.isNotEmpty() == true) Badge() }) {
                RoundButton(if (view.shared) Icons.Rounded.Group else Icons.Rounded.GroupAdd, t(R.string.plan_together)) { stage.nav.open(Page.Together(trip.id)) }
            }
            Menu(view)
        }
    }
}

@Composable private fun Menu(view: TripView) {
    val stage = stage()
    val trip = view.trip
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val copyName = t(R.string.copy_of, trip.name)
    val deleted = t(R.string.trip_deleted)
    val undo = t(R.string.undo)
    Box {
        RoundButton(Icons.Rounded.MoreVert, t(R.string.more)) { open = true }
        DropdownMenu(open, { open = false }) {
            @Composable fun item(text: Int, icon: ImageVector, action: () -> Unit) = DropdownMenuItem({ Text(t(text)) }, { open = false; action() }, leadingIcon = { Icon(icon, null) })
            if (view.canEdit) item(R.string.edit_trip, Icons.Rounded.Edit) { stage.nav.open(Page.EditTrip(trip.id)) }
            item(R.string.export_pdf, Icons.Rounded.PictureAsPdf) { scope.launch { ExportTrip.share(context, trip, view.content, pdf = true) } }
            item(R.string.export_text, Icons.Rounded.Share) { scope.launch { ExportTrip.share(context, trip, view.content, pdf = false) } }
            item(R.string.duplicate, Icons.Rounded.ContentCopy) {
                val copy = trip.privateCopy(copyName)
                stage.book.put(copy)
                stage.nav.open(Page.OfTrip(copy.id))
            }
            if (view.shared) item(R.string.history, Icons.Rounded.History) { stage.nav.open(Page.History(trip.id)) }
            if (view.shared) item(R.string.leave_or_stop, Icons.Rounded.GroupRemove) { stage.nav.open(Page.Together(trip.id)) }
            else item(R.string.delete_trip, Icons.Rounded.DeleteOutline) { deleting = true }
        }
    }
    if (deleting) Ask(t(R.string.delete_trip), t(R.string.delete_trip_text), t(R.string.delete), danger = true, dismiss = { deleting = false }) {
        deleting = false
        stage.nav.leave(trip.id)
        stage.book.delete(trip.id)
        stage.say(deleted, undo) { stage.book.undelete(trip.id) }
    }
}

@Composable private fun Parts(now: Part, phase: Phase, pick: (Part) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Part.entries.forEach { part ->
            val on = part == now
            val view = remember { BringIntoViewRequester() }
            var size by remember { mutableStateOf(IntSize.Zero) }
            // Its icon makes it wider, and a little of the next one should show.
            LaunchedEffect(on, size) { if (on) view.bringIntoView(Rect(-110f, 0f, size.width + 110f, size.height.toFloat())) }
            Surface({ pick(part) }, Modifier.bringIntoViewRequester(view).onSizeChanged { size = it }.semantics { selected = on; role = Role.Tab }, shape = CircleShape, color = if (on) scheme.onSurface else Color.Transparent, contentColor = if (on) scheme.surface else scheme.onSurfaceVariant) {
                Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                    if (on) Icon(icon(part), null, Modifier.size(18.dp))
                    Text(t(title(part, phase)), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

private class Asks(val hint: String, val prompts: List<String> = emptyList())

/** What Astra can do right here. Every line is about this trip as it is now, so none of them leads nowhere. */
@Composable private fun asks(view: TripView, part: Part, at: Int): Asks {
    val trip = view.trip
    val editing = view.canEdit
    val index = at.coerceIn(UNPLANNED, trip.days.lastIndex)
    val route = trip.stops.filter { it.date == trip.days.getOrNull(index)?.date.orEmpty() }
    val open = trip.days.indexOfFirst { day -> trip.stops.none { it.date == day.date } }
    val city = trip.basePlace()?.label()
    if (!editing) return Asks(t(R.string.trip_ask_viewer), listOfNotNull(city?.let { t(R.string.trip_say_about, it) }))
    return when (part) {
        Part.OVERVIEW -> when (view.phase) {
            Phase.BEFORE -> Asks(t(R.string.trip_ask_before), listOfNotNull(if (open >= 0) t(R.string.trip_say_fill, open + 1) else null, t(R.string.trip_say_missing), city?.let { t(R.string.trip_say_dinner, it) }))
            Phase.DURING -> Asks(t(R.string.trip_ask_today), listOfNotNull(t(R.string.trip_say_next), route.firstOrNull()?.let { t(R.string.trip_say_lunch, it.place.label()) }, t(R.string.trip_say_rain, index + 1)))
            Phase.AFTER -> Asks(t(R.string.trip_ask_after), listOf(t(R.string.trip_say_where_next)))
        }
        Part.PLAN, Part.MAP -> if (index == UNPLANNED) Asks(t(R.string.trip_ask_ideas), if (route.isEmpty()) emptyList() else listOf(t(R.string.trip_say_place_ideas)))
            else Asks(t(R.string.trip_ask_day, index + 1), if (route.isEmpty()) listOfNotNull(t(R.string.trip_say_fill, index + 1), t(R.string.trip_say_easy, index + 1))
                else listOfNotNull(if (route.size > 2) t(R.string.trip_say_lighter, index + 1) else t(R.string.trip_say_more, index + 1), t(R.string.trip_say_lunch, route[route.size / 2].place.label()), t(R.string.trip_say_rain, index + 1)))
        Part.BOOK -> Asks(t(R.string.trip_ask_book), listOf(t(R.string.trip_say_book_first)))
        Part.MONEY -> Asks(t(R.string.trip_ask_money), listOf(t(R.string.trip_say_cheaper)))
        Part.PREPARE -> Asks(t(R.string.trip_ask_pack), listOfNotNull(city?.let { t(R.string.trip_say_pack, it, monthName(Dates.parse(trip.startDate).monthValue)) }))
        Part.MEMORIES -> Asks(t(R.string.trip_ask_after), if (view.phase == Phase.AFTER) listOf(t(R.string.trip_say_where_next)) else emptyList())
    }
}

/** A separate private trip with the same plan. Votes, comments, bills, pictures and the journal belong to the original. */
internal fun Trip.privateCopy(name: String) = copy(id = UUID.randomUUID().toString(), name = name.take(120), polls = emptyList(), comments = emptyList(), costs = emptyList(), payments = emptyList(), kept = emptyMap(), photos = emptyList(),
    stops = stops.map { it.copy(id = UUID.randomUUID().toString(), votes = emptyMap(), stars = 0, reflection = "") }, travellers = travellers.map { it.copy(member = null) })
