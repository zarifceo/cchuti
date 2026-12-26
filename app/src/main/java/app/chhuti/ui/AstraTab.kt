package app.chhuti.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Astra's own page: who she is for this person today, and what she can do with what they have. */
@Composable internal fun AstraTab() {
    val stage = stage()
    val desk = stage.astra
    val nav = stage.nav
    val today = LocalDate.now()
    val shelf by stage.book.view.collectAsState()
    val trips = (shelf as? Shelf.Open)?.state?.trips.orEmpty()
    val now = Dates.format(today)
    val next = remember(trips, now) { trips.filter { it.endDate >= now }.minByOrNull { it.startDate } }
    val last = remember(trips, now) { trips.filter { it.endDate < now }.maxByOrNull { it.endDate } }
    val draft by desk.draft.collectAsState(null)
    val left by desk.left.collectAsState(null)
    var about by rememberSaveable { mutableStateOf(false) }
    val abroad = remember(next, last, stage) { listOfNotNull(next, last).firstNotNullOfOrNull { trip -> stage.atlas.country(trip.mainCountry(stage.atlas))?.takeIf { it.id != HOME_COUNTRY } } }
    val name = stage.home.settings.name.trim().substringBefore(' ')

    val guest = LocalAccountDoor.current != null
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalRoom.current)) {
        item("head") {
            Box {
                Sky(height = 400.dp)
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 24.dp).padding(top = 26.dp, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Halo(136)
                    Spacer(Modifier.height(4.dp))
                    val (title, line) = greeting(next, last, today, name)
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                    Text(line, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
        }
        item("plan") { Invitation(Modifier.padding(horizontal = 20.dp)) { nav.open(Page.Dream()) } }
        draft?.let { open -> item("draft") { DraftCard(open, Modifier.padding(horizontal = 20.dp).padding(top = 14.dp)) } }
        if (next != null) item("check") { CheckCardFor(next, Modifier.padding(horizontal = 20.dp).padding(top = 14.dp)) }
        item("tools") {
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 26.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Section(t(R.string.astra_tools))
                val scheme = MaterialTheme.colorScheme
                val tiles = listOfNotNull<@Composable (Modifier) -> Unit>(
                    { m -> Way(Icons.Rounded.DocumentScanner, t(R.string.astra_way_import), t(R.string.astra_way_import_text), scheme.secondaryContainer, scheme.onSecondaryContainer, m) { nav.open(Page.Import(next?.id)) } },
                    { m -> Way(Icons.Rounded.Translate, t(R.string.astra_way_read), t(R.string.astra_way_read_text), scheme.primaryContainer, scheme.onPrimaryContainer, m) { nav.open(Page.Reader(abroad?.id)) } },
                    { m -> Way(Icons.AutoMirrored.Rounded.ReceiptLong, t(R.string.astra_way_receipt), t(R.string.astra_way_receipt_text), scheme.tertiaryContainer, scheme.onTertiaryContainer, m) { nav.open(Page.Import((next ?: last)?.id, receipt = true)) } },
                    { m -> Way(Icons.Rounded.RecordVoiceOver, if (abroad != null) t(R.string.astra_way_phrases, abroad.label()) else t(R.string.astra_way_phrases_any), t(R.string.astra_way_phrases_text), scheme.surfaceContainerHigh, scheme.onSurface, m) { nav.open(Page.Phrases(abroad?.id.orEmpty())) } },
                )
                val wide = LocalConfiguration.current.fontScale < 1.5f
                if (wide) tiles.chunked(2).forEach { row -> Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) { row.forEach { it(Modifier.weight(1f).fillMaxHeight()) } } }
                else tiles.forEach { it(Modifier.fillMaxWidth()) }
            }
        }
        if (last != null) item("story") {
            Column(Modifier.padding(horizontal = 20.dp).padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Section(t(R.string.astra_story_section))
                PhotoCard(last.name, Modifier.fillMaxWidth().heightIn(min = 180.dp), t(R.string.astra_story_line), MaterialTheme.shapes.large, true, picture = { Cover(last, stage.atlas, it) }) { nav.open(Page.Recap(last.id)) }
            }
        }
        if (guest) item("account") { AccountOffer(Modifier.padding(horizontal = 20.dp).padding(top = 22.dp)) }
        item("left") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // Without an account there is nobody to ask, so no promise about how often.
                if (stage.desk.astra != null) Hint(left?.let { t(R.string.astra_left, it.actions, it.plans, it.scans, resetClock()) } ?: t(R.string.astra_left_unknown, resetClock()), align = TextAlign.Center)
                TextButton({ about = true }, Modifier.heightIn(min = 48.dp)) { Text(t(R.string.astra_what_sent)) }
            }
        }
    }
    if (about) Sheet(t(R.string.astra_ask_title), { about = false }) { Agreement() }
}

/** The orb in a soft light of its own. */
@Composable internal fun Halo(size: Int, thinking: Boolean = false) = Box(contentAlignment = Alignment.Center) {
    val glow = if (LocalDark.current) 0.26f else 0.34f
    Box(Modifier.size((size * 1.5f).dp).background(Brush.radialGradient(0.35f to Color(0xFFFFB648).copy(alpha = glow), 0.7f to Color(0xFF2EC4B0).copy(alpha = glow * 0.4f), 1f to Color.Transparent), CircleShape))
    Orb(size.dp, thinking = thinking)
}

@Composable private fun greeting(next: Trip?, last: Trip?, today: LocalDate, name: String): Pair<String, String> {
    val atlas = stage().atlas
    fun Trip.days() = ChronoUnit.DAYS.between(today, Dates.parse(startDate)).toInt()
    val city = next?.let { (it.cityOn(Dates.format(today)) ?: it.basePlace())?.label() ?: it.name }.orEmpty()
    return when {
        next != null && next.days() <= 0 -> {
            val day = -next.days() + 1
            t(R.string.astra_hi_there, city) to t(R.string.astra_hi_there_line, day, next.days.size)
        }
        next != null -> {
            val open = next.days.count { day -> next.stops.none { it.date == day.date } }
            val toBook = remember(next, atlas) { next.toBook(atlas).count { it.open(Dates.format(today)) } }
            many(R.plurals.astra_hi_soon, next.days(), next.days(), city) to when { open > 0 -> many(R.plurals.astra_hi_open, open); toBook > 0 -> many(R.plurals.astra_hi_book, toBook); else -> t(R.string.astra_hi_ready) }
        }
        last != null && ChronoUnit.DAYS.between(Dates.parse(last.endDate), today) < 30 -> t(R.string.astra_hi_back, last.basePlace()?.label() ?: last.name) to t(R.string.astra_hi_back_line)
        else -> (if (name.isEmpty()) t(R.string.astra_hi) else t(R.string.astra_hi_name, name)) to t(R.string.astra_hi_line)
    }
}

/** The one big way in. */
@Composable private fun Invitation(modifier: Modifier, open: () -> Unit) {
    val shape = MaterialTheme.shapes.large
    Box(modifier.fillMaxWidth().lift(shape, 20.dp).clip(shape).clickable(role = Role.Button, onClick = open)) {
        val guide = stage().atlas.guide(listOf("krabi", "pokhara", "kyoto", "istanbul")[LocalDate.now().dayOfYear % 4])
        if (guide != null) Cover(guide, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(shade))
        Column(Modifier.align(Alignment.BottomStart).caption(48.dp).padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t(R.string.astra_plan_title), color = Color.White, style = MaterialTheme.typography.headlineLarge)
            Text(t(R.string.astra_plan_line), color = Color.White.copy(alpha = 0.95f))
            Row(Modifier.padding(top = 8.dp).background(Color.White, CircleShape).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t(R.string.astra_start), color = Color(0xFF0E222C), style = MaterialTheme.typography.titleSmall)
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(19.dp), tint = Color(0xFF0E222C))
            }
        }
    }
}

@Composable private fun DraftCard(draft: Draft, modifier: Modifier) {
    val stage = stage()
    val working = stage.astra.planning.state.collectAsState().value == Work.Busy
    val place = draft.trip?.basePlace() ?: draft.place
    val at = draft.asks.indexOf(draft.step).coerceAtLeast(0)
    Card(modifier.auroraEdge(), { stage.nav.open(Page.Dream()) }, padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(76.dp).clip(MaterialTheme.shapes.small), Alignment.Center) { if (place != null) PlacePhoto(place, Modifier.fillMaxSize()) else Orb(58.dp) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Strong(when { working -> t(R.string.astra_draft_working); draft.trip != null -> t(R.string.astra_draft_ready, place?.label() ?: draft.trip.name); else -> t(R.string.astra_draft_open) })
                Hint(when { draft.trip != null -> dates(draft.trip.startDate, draft.trip.endDate) + " · " + many(R.plurals.astra_places, draft.trip.stops.size); working -> t(R.string.astra_draft_working_text); else -> t(R.string.astra_draft_step, at + 1, draft.asks.size) })
                if (draft.trip == null && !working && draft.asks.isNotEmpty()) Progress((at + 1f) / draft.asks.size, Modifier.padding(top = 3.dp))
            }
            if (working) Orb(34.dp, thinking = true) else Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun CheckCardFor(trip: Trip, modifier: Modifier) {
    val stage = stage()
    val talk = remember(trip.id) { stage.astra.talk(trip.id) }
    val checked by talk.checked.collectAsState()
    val fresh = checked?.takeIf { it.stamp == trip.planStamp() }
    Card(modifier, { stage.nav.open(Page.Guide(trip.id, CHECK_TRIP)) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ScoreRing(fresh?.result?.score, 64.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Strong(t(R.string.astra_check_title, trip.basePlace()?.label() ?: trip.name))
                val left = fresh?.let { it.result.cards.size - it.fixed.size }
                Hint(when { left == null -> t(R.string.astra_check_line); left <= 0 -> t(R.string.astra_check_fine); else -> many(R.plurals.astra_check_open, left) })
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun Way(icon: ImageVector, title: String, text: String, back: Color, front: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick, modifier, shape = MaterialTheme.shapes.medium, color = back, contentColor = front) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, Modifier.size(30.dp))
            Spacer(Modifier.height(14.dp).weight(1f, fill = false))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}
