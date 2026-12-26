package app.chhuti.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import java.util.Locale

// The guided planner. One question at a time, then places that suit, then a plan to look at and change before it becomes a trip.

private const val FEEL = "feel"; private const val WHO = "who"; private const val WHEN = "when"; private const val FROM = "from"
private const val MONEY = "money"; private const val STYLE = "style"; private const val WORDS = "words"
private const val WHERE = "where"; private const val WAY = "way"; private const val BUILD = "build"; private const val REVIEW = "review"

/** The Friday a trip in this month would start on when nothing more is known. Null once the month has no such day left. */
internal fun startIn(month: YearMonth, today: LocalDate): LocalDate? {
    val from = maxOf(month.atDay(8), today.plusDays(3)).with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))
    return from.takeIf { YearMonth.from(it) == month }
}

/** Words people typed or tapped before can already answer the question about the feeling. */
internal fun themesIn(words: String, names: Map<String, List<String>>): List<String> = plain(words).let { text -> names.filterValues { all -> all.any { plain(it).isNotEmpty() && plain(it) in text } }.keys.take(4) }

internal fun newDraft(start: Page.Dream, atlas: Atlas, known: Wish?, last: Trip?, today: LocalDate, names: Map<String, List<String>> = emptyMap()): Draft {
    val from = Dates.parseOrNull(start.from)?.takeIf { it >= today }
    val to = Dates.parseOrNull(start.to)?.takeIf { from != null && it >= from }
    val length = if (from != null && to != null) Dates.tripDays(start.from, start.to).coerceAtMost(30) else atlas.guideFor(start.place)?.days?.coerceIn(2, 14) ?: 5
    val first = from ?: startIn(YearMonth.from(today.plusDays(40)), today) ?: today.plusDays(40)
    val found = themesIn(start.words, names)
    return Draft(
        asks = listOfNotNull(FEEL.takeIf { found.isEmpty() }, WHO, WHEN.takeIf { from == null || to == null }, FROM.takeIf { start.place == null }, MONEY, STYLE, WORDS, WHERE.takeIf { start.place == null }),
        step = if (found.isEmpty()) FEEL else WHO,
        adults = last?.travellers?.count { it.kind != "Child" }?.coerceIn(1, 30) ?: known?.adults ?: 2, children = last?.travellers?.count { it.kind == "Child" }?.coerceAtMost(10) ?: known?.children ?: 0,
        others = last?.travellers?.count { it.passport != "BD" } ?: known?.otherPassports ?: 0,
        from = Dates.format(first), to = Dates.format(first.plusDays(length - 1L)), length = length, airport = known?.airport ?: "DAC", themes = found, words = start.words, place = start.place)
}

/** A draft that waited too long can't begin in the past. The answers and the plan stay, on days that are still to come. */
internal fun Draft.inTime(today: LocalDate): Draft {
    if (from.isEmpty() || Dates.parse(from) >= today) return this
    val first = startIn(YearMonth.from(today.plusDays(40)), today) ?: today.plusDays(40)
    val last = first.plusDays(days - 1L)
    val moved = copy(from = Dates.format(first), to = Dates.format(last), length = days, trip = trip?.movedTo(Dates.format(first), Dates.format(last)))
    return if (trip != null) moved.copy(planned = if (planned == planKey) moved.planKey else planned) else moved.copy(asks = if (WHEN in asks) asks else listOf(WHEN) + asks, step = WHEN)
}

/** Ready-made journeys through this city that fit into the days. */
private fun Draft.journeys(atlas: Atlas): List<GuideRoute> = atlas.guideFor(place)?.let { guide -> atlas.routes.filter { guide.id in it.guides && it.guides.size > 1 && it.guides.size * 2 <= days + 1 } }.orEmpty()

@Composable internal fun DreamPage(start: Page.Dream) {
    val stage = stage()
    val desk = stage.astra
    val nav = stage.nav
    val atlas = stage.atlas
    val today = remember { LocalDate.now() }
    val held by desk.draft.collectAsState(desk.draftNow)
    var begun by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var again by rememberSaveable { mutableStateOf(false) }
    /** They would rather not tell Astra. Everything still works from the guides. */
    var alone by rememberSaveable { mutableStateOf(false) }
    val gate = rememberGate { alone = true }
    val names = themes.associateWith { listOf(t(themeName(it)), it) }
    fun fresh(from: Page.Dream) = desk.startDraft(newDraft(from, atlas, stage.home.settings.wish, stage.book.state?.trips?.maxByOrNull { it.updatedAt }, today, names))
    LaunchedEffect(Unit) {
        if (begun) return@LaunchedEffect
        desk.opened()
        desk.draft { it.inTime(today) }
        val old = desk.draftNow
        if (old == null || start != Page.Dream() && old.trip == null && desk.planning.state.value != Work.Busy) fresh(start) else if (start != Page.Dream()) choosing = true
        begun = true
    }
    // Once the trip is made its draft is gone, but this page still has to slide away.
    var shown by remember { mutableStateOf<Draft?>(null) }
    held?.let { shown = it }
    val draft = shown?.takeIf { begun }
    if (draft == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { Orb(72.dp) }; return }

    val results by produceState<List<Suggestion>?>(null, draft.wish, stage.content) {
        value = null
        val wish = draft.wish
        if (draft.place == null || WHERE in draft.asks) value = withContext(Dispatchers.Default) { suggest(wish, atlas, stage.content::country, stage.content.prices?.levels.orEmpty(), today, stage.home.rates.table.value?.taka.orEmpty(), stage.content.advice?.countries.orEmpty()) }
    }
    val asks = draft.asks
    val at = asks.indexOf(draft.step)
    val busy = desk.planning.state.collectAsState().value == Work.Busy

    fun go(step: String) = desk.draft { it.copy(step = step) }
    fun afterPlace(now: Draft) = if (now.step != WAY && now.journeys(atlas).isNotEmpty()) WAY else if (now.trip != null && now.planned == now.planKey) REVIEW else BUILD
    fun next() {
        desk.draft { now -> asks.indexOf(now.step).let { i -> now.copy(step = if (i in 0 until asks.lastIndex) asks[i + 1] else afterPlace(now)) } }
        // Other answers need another plan, whatever became of the one before.
        if (desk.draftNow?.step == BUILD) desk.planning.clear()
    }
    fun back() {
        when {
            draft.step == BUILD && busy || at == 0 -> nav.back()
            at > 0 -> go(asks[at - 1])
            draft.step == WAY -> go(asks.last())
            else -> go(if (draft.journeys(atlas).isNotEmpty()) WAY else asks.last())
        }
    }
    BackHandler(onBack = ::back)

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(draft.step, Modifier.fillMaxSize(), { (fadeIn(tween(260)) + slideInHorizontally(tween(300)) { it / 12 }) togetherWith fadeOut(tween(120)) using null }, label = "question") { step ->
            when (step) {
                REVIEW -> ReviewStep(draft, ::back, { again = true }) { trip -> stage.book.put(trip); desk.startDraft(null); nav.replace(Page.OfTrip(trip.id)) }
                BUILD -> BuildStep(draft, alone, gate, ::back)
                WHERE -> Question(draft, step, t(R.string.astra_q_where), ::back, { again = true }, null) { whereStep(draft, results, alone, gate, this) { guide -> desk.draft { it.copy(place = guide.place, route = null) }; next() } }
                WAY -> Question(draft, step, t(R.string.astra_q_way, draft.place?.label().orEmpty()), ::back, { again = true }, null) { item { WayStep(draft, atlas) { route -> desk.draft { it.copy(route = route) }; next() } } }
                else -> {
                    val fit = results?.count { it.answer == Answer.YES }
                    Question(draft, step, title(step), ::back, { again = true }, {
                        if (step == WHEN || fit != null && draft.place == null && step != WORDS) Hint(listOfNotNull(dates(draft.from, draft.to).takeIf { step == WHEN }, fit?.takeIf { draft.place == null }?.let { many(R.plurals.astra_fit, it) }).joinToString(" · "), Modifier.fillMaxWidth().padding(bottom = 8.dp), align = TextAlign.Center, live = true)
                        BigButton(t(if (step == WORDS) (if (draft.place == null) R.string.astra_find_places else R.string.astra_make_plan) else R.string.astra_next), onClick = ::next)
                    }) { item { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        when (step) { FEEL -> FeelStep(draft); WHO -> WhoStep(draft); WHEN -> WhenStep(draft, today); FROM -> FromStep(draft); MONEY -> MoneyStep(draft); STYLE -> StyleStep(draft); WORDS -> WordsStep(draft) }
                    } } }
                }
            }
        }
    }
    if (choosing) Ask(t(R.string.astra_waiting_title), t(R.string.astra_waiting_text, held?.trip?.name ?: held?.place?.label().orEmpty()), t(R.string.astra_waiting_new), no = t(R.string.astra_waiting_old), dismiss = { choosing = false }) { choosing = false; fresh(start) }
    if (again) Ask(t(R.string.astra_again_title), t(R.string.astra_again_text), t(R.string.astra_again_yes), dismiss = { again = false }) { again = false; alone = false; fresh(Page.Dream()) }
}

@Composable private fun title(step: String) = t(when (step) { FEEL -> R.string.astra_q_feel; WHO -> R.string.astra_q_who; WHEN -> R.string.astra_q_when; FROM -> R.string.astra_q_from; MONEY -> R.string.astra_q_money; STYLE -> R.string.astra_q_style; else -> R.string.astra_q_words })

/** The frame every question has: how far along, the question in big words, and one way on. */
@Composable private fun Question(draft: Draft, step: String, title: String, back: () -> Unit, again: () -> Unit, foot: (@Composable ColumnScope.() -> Unit)?, body: LazyListScope.() -> Unit) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f)) {
            Sky(height = 300.dp)
            Column(Modifier.statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(back, Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back)) }
                    Dots(draft.asks.size, draft.asks.indexOf(step).let { if (it < 0) draft.asks.size - 1 else it }, Modifier.weight(1f))
                    IconButton(again, Modifier.size(48.dp)) { Icon(Icons.Rounded.RestartAlt, t(R.string.astra_again_yes)) }
                }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    item(key = "title") {
                        Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Orb(42.dp, Modifier.padding(top = 5.dp))
                            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                        }
                    }
                    body()
                }
            }
        }
        if (foot != null) Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), content = foot)
    }
}

@Composable private fun Dots(count: Int, at: Int, modifier: Modifier) {
    val said = t(R.string.astra_draft_step, at + 1, count)
    Row(modifier.clearAndSetSemantics { contentDescription = said }, Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        repeat(count) { i ->
            val wide by androidx.compose.animation.core.animateDpAsState(if (i == at) 26.dp else 8.dp, label = "dot")
            Box(Modifier.size(wide, 8.dp).background(if (i <= at) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f), CircleShape))
        }
    }
}

/** A choice with words, a sign and a ring while it is chosen. */
@Composable private fun Pick(title: String, on: Boolean, modifier: Modifier = Modifier, line: String? = null, icon: ImageVector? = null, picture: (@Composable (Modifier) -> Unit)? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Row(modifier.fillMaxWidth().lift(shape).clip(shape).background(if (on) scheme.secondaryContainer else scheme.surfaceContainerLowest).then(if (on) Modifier.border(2.dp, scheme.secondary, shape) else Modifier)
        .selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 76.dp).padding(14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (picture != null) picture(Modifier.size(64.dp).clip(MaterialTheme.shapes.small)) else if (icon != null) Icon(icon, null, Modifier.size(28.dp), tint = scheme.secondary)
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium, color = if (on) scheme.onSecondaryContainer else scheme.onSurface); if (line != null) Hint(line, color = if (on) scheme.onSecondaryContainer else scheme.onSurfaceVariant) }
        if (on) Icon(Icons.Rounded.CheckCircle, null, tint = scheme.secondary)
    }
}

// The questions

private val faces = mapOf("beach" to "krabi", "mountains" to "pokhara", "nature" to "sylhet", "city" to "singapore", "culture" to "agra", "food" to "osaka", "faith" to "istanbul", "family" to "kuala-lumpur",
    "shopping" to "dubai", "adventure" to "kathmandu", "wildlife" to "siem-reap", "romance" to "venice")

@Composable private fun FeelStep(draft: Draft) {
    val stage = stage()
    val offered = remember(stage.atlas) { stage.atlas.guides.flatMap(Guide::themes).toSet() }
    val here = draft.place?.let { stage.atlas.guideFor(it)?.themes }
    val shown = themes.filter { it in (here ?: offered) }.ifEmpty { themes }
    val columns = if (LocalConfiguration.current.fontScale > 1.5f) 1 else 2
    // No picture twice, or two feelings look the same.
    val pictures = remember(stage.atlas, shown) { buildMap<String, Guide> { shown.forEach { theme -> put(theme, listOfNotNull(stage.atlas.guide(faces[theme])).plus(stage.atlas.guides.filter { theme in it.themes }).let { all -> all.firstOrNull { it !in values } ?: all.first() }) } } }
    Hint(t(R.string.astra_feel_help))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        shown.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { theme ->
                    val on = theme in draft.themes
                    val shape = MaterialTheme.shapes.medium
                    Box(Modifier.weight(1f).height(if (columns == 1) 130.dp else 118.dp).lift(shape).clip(shape).then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.secondary, shape) else Modifier)
                        .toggleable(on, role = Role.Checkbox) { stage.astra.draft { it.copy(themes = if (theme in it.themes) it.themes - theme else (it.themes + theme).takeLast(4)) } }) {
                        val guide = pictures.getValue(theme)
                        Cover(guide, Modifier.matchParentSize())
                        Box(Modifier.matchParentSize().background(shade))
                        Text(t(themeName(theme)), Modifier.align(Alignment.BottomStart).caption(fade = 36.dp).padding(12.dp), color = Color.White, style = MaterialTheme.typography.titleMedium)
                        if (on) Icon(Icons.Rounded.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(9.dp).background(Color.White, CircleShape).size(26.dp), tint = Color(0xFF07635D))
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable private fun WhoStep(draft: Draft) {
    val desk = stage().astra
    Card(padding = 18.dp, gap = 6.dp) {
        Counter(t(R.string.adults), draft.adults, 1..30) { n -> desk.draft { it.copy(adults = n) } }
        Counter(t(R.string.children), draft.children, 0..10, t(R.string.children_help)) { n -> desk.draft { it.copy(children = n) } }
    }
    Card(padding = 18.dp, gap = 6.dp) {
        Switched(t(R.string.astra_elders), draft.elders, t(R.string.astra_elders_text)) { on -> desk.draft { it.copy(elders = on) } }
        Switched(t(R.string.astra_passports), draft.others > 0, t(R.string.astra_passports_text)) { on -> desk.draft { it.copy(others = if (on) 1 else 0) } }
        if (draft.others > 0) Counter(t(R.string.other_passport_count), draft.others.coerceAtMost(draft.people), 1..draft.people) { n -> desk.draft { it.copy(others = n) } }
    }
}

@Composable private fun WhenStep(draft: Draft, today: LocalDate) {
    val stage = stage()
    val desk = stage.astra
    val locale = locale()
    var how by rememberSaveable { mutableStateOf("month") }
    var picking by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val guide = stage.atlas.guideFor(draft.place)
    fun set(from: LocalDate, days: Int) = desk.draft { it.copy(from = Dates.format(from), to = Dates.format(from.plusDays(days - 1L)), length = days) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(t(R.string.astra_by_month), on = how == "month") { how = "month" }
        Pill(t(R.string.astra_by_weekend), on = how == "weekend") { how = "weekend" }
        Pill(t(R.string.astra_by_dates), on = how == "dates") { how = "dates"; picking = true }
    }
    val from = Dates.parse(draft.from)
    when (how) {
        "month" -> {
            val months = remember(today) { (0L..12L).map { YearMonth.from(today).plusMonths(it) }.mapNotNull { month -> startIn(month, today)?.let { month to it } }.take(12) }
            val columns = if (LocalConfiguration.current.fontScale > 1.5f) 2 else 3
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                months.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (month, first) ->
                            val on = YearMonth.from(from) == month
                            val good = guide != null && month.monthValue in guide.bestMonths
                            Column(Modifier.weight(1f).lift(MaterialTheme.shapes.small, 8.dp).clip(MaterialTheme.shapes.small).background(if (on) scheme.onSurface else scheme.surfaceContainerLowest).selectable(on, role = Role.RadioButton) { set(first, draft.length) }
                                .heightIn(min = 64.dp).padding(horizontal = 4.dp, vertical = 9.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                                Text(monthName(month.monthValue, short = locale.language != "bn"), color = if (on) scheme.surface else scheme.onSurface, style = MaterialTheme.typography.titleSmall)
                                Text(if (good) t(R.string.astra_good_month) else num(month.year), color = if (on) scheme.surface else if (good) scheme.secondary else scheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Text(t(R.string.astra_how_long), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { (listOf(2, 3, 4, 5, 7, 10, 14) + draft.length).distinct().sorted().forEach { days -> Pill(many(R.plurals.days, days), on = draft.length == days) { set(from, days) } } }
        }
        "weekend" -> {
            val weekends = remember(today) { generateSequence(today.plusDays(2).with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))) { it.plusDays(7) }.take(8).toList() }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { weekends.forEach { friday -> Pick(dates(Dates.format(friday), Dates.format(friday.plusDays(1))), draft.from == Dates.format(friday) && draft.length == 2, line = countdownTo(friday, today), icon = Icons.Rounded.Weekend) { set(friday, 2) } } }
        }
        else -> PickField(t(R.string.dates), dates(draft.from, draft.to) + " · " + many(R.plurals.days, draft.days)) { picking = true }
    }
    if (how != "dates") Surface(shape = MaterialTheme.shapes.medium, color = scheme.secondaryContainer, contentColor = scheme.onSecondaryContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(dates(draft.from, draft.to), style = MaterialTheme.typography.titleMedium)
            val month = mainMonth(from, Dates.parse(draft.to))
            val usual = guide?.let { stage.content.climate[it.id] }
            Text(if (usual != null) t(R.string.astra_usual, guide.label(), usual.high[month - 1], many(R.plurals.rainy_days, usual.rain[month - 1])) else t(R.string.astra_dates_later), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (picking) RangePicker(from, Dates.parse(draft.to), { picking = false }, today) { first, last -> set(first, Dates.tripDays(Dates.format(first), Dates.format(last)).coerceAtMost(30)) }
}

@Composable private fun countdownTo(day: LocalDate, today: LocalDate) = java.time.temporal.ChronoUnit.DAYS.between(today, day).toInt().let { many(R.plurals.in_days, it) }

@Composable private fun FromStep(draft: Draft) {
    val desk = stage().astra
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((code, city, guide) in listOf(Triple("DAC", R.string.city_dhaka, "dhaka"), Triple("CGP", R.string.city_chattogram, "chattogram"), Triple("ZYL", R.string.city_sylhet, "sylhet")))
            Pick(t(city), draft.airport == code, line = code, picture = { m -> stage().atlas.guide(guide)?.let { Cover(it, m) } ?: KindTile("city", guide, m) }) { desk.draft { it.copy(airport = code) } }
    }
    Hint(t(R.string.astra_from_text))
}

private val amounts = listOf(0L, 15_000, 25_000, 40_000, 60_000, 80_000, 100_000, 130_000, 160_000, 200_000, 250_000, 300_000, 400_000, 500_000, 700_000, 1_000_000)

@Composable private fun MoneyStep(draft: Draft) {
    val desk = stage().astra
    val scheme = MaterialTheme.colorScheme
    var at by remember { mutableFloatStateOf(amounts.indexOfLast { it <= draft.budget }.coerceAtLeast(0).toFloat()) }
    val amount = amounts[at.toInt().coerceIn(amounts.indices)]
    val each = amount / draft.people.coerceAtLeast(1) / draft.days.coerceAtLeast(1)
    Card(padding = 22.dp, gap = 10.dp) {
        Text(if (amount == 0L) t(R.string.astra_open_budget) else taka(amount), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.displayMedium)
        Text(if (amount == 0L) t(R.string.astra_open_budget_text) else t(R.string.astra_each_day, taka(each)), color = scheme.onSurfaceVariant)
        val said = if (amount == 0L) t(R.string.astra_open_budget) else taka(amount)
        val label = t(R.string.budget_total)
        Slider(at, { at = kotlin.math.round(it); desk.draft { d -> d.copy(budget = amounts[at.toInt()]) } }, Modifier.semantics { stateDescription = said; contentDescription = label }, valueRange = 0f..amounts.lastIndex.toFloat(), steps = amounts.size - 2,
            colors = SliderDefaults.colors(scheme.secondary, scheme.secondary, Color.Transparent, scheme.surfaceContainerHighest, Color.Transparent))
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Hint(t(R.string.astra_open_budget)); Hint(taka(amounts.last())) }
    }
    if (amount > 0) {
        val (icon, title, text) = when {
            each >= 8000 -> Triple(Icons.Rounded.Spa, R.string.astra_buys_much, R.string.astra_buys_much_text)
            each >= 4000 -> Triple(Icons.Rounded.Hotel, R.string.astra_buys_good, R.string.astra_buys_good_text)
            each >= 2000 -> Triple(Icons.Rounded.RamenDining, R.string.astra_buys_simple, R.string.astra_buys_simple_text)
            else -> Triple(Icons.Rounded.Backpack, R.string.astra_buys_little, R.string.astra_buys_little_text)
        }
        Row(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(52.dp).background(scheme.tertiaryContainer, MaterialTheme.shapes.small), Alignment.Center) { Icon(icon, null, tint = scheme.onTertiaryContainer) }
            Column(Modifier.weight(1f)) { Text(t(title), style = MaterialTheme.typography.titleMedium); Text(t(text), color = scheme.onSurfaceVariant) }
        }
        val prices = stage().content.prices
        val local = stage().atlas.countryOf(draft.place)?.let { country -> prices?.levels?.get(country.iso)?.let { country to it.level } }
        if (local != null && local.second > 0) Hint(t(R.string.astra_worth_there, local.first.label(), taka((each / local.second).toLong())))
    }
    Hint(t(R.string.astra_before_fares))
}

@Composable private fun StyleStep(draft: Draft) {
    val desk = stage().astra
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((pace, name, text) in listOf(Triple("easy", R.string.astra_pace_easy, R.string.astra_pace_easy_text), Triple("balanced", R.string.astra_pace_balanced, R.string.astra_pace_balanced_text), Triple("full", R.string.astra_pace_full, R.string.astra_pace_full_text)))
            Pick(t(name), draft.pace == pace, line = t(text), icon = when (pace) { "easy" -> Icons.Rounded.SelfImprovement; "full" -> Icons.Rounded.Bolt; else -> Icons.Rounded.Balance }) { desk.draft { it.copy(pace = pace) } }
    }
    Text(t(R.string.astra_eat), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((food, name) in listOf("halal" to R.string.astra_food_halal, "fish" to R.string.astra_food_fish, "vegetarian" to R.string.astra_food_vegetarian, "any" to R.string.astra_food_any)) Pill(t(name), on = draft.food == food) { desk.draft { it.copy(food = food) } }
    }
    Text(t(R.string.astra_avoid), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((what, name) in listOf("walks" to R.string.astra_no_walks, "mornings" to R.string.astra_no_mornings, "crowds" to R.string.astra_no_crowds, "drives" to R.string.astra_no_drives, "heat" to R.string.astra_no_heat))
            Pill(t(name), on = what in draft.avoid) { desk.draft { it.copy(avoid = if (what in it.avoid) it.avoid - what else it.avoid + what) } }
    }
}

@Composable private fun WordsStep(draft: Draft) {
    val desk = stage().astra
    var words by rememberSaveable { mutableStateOf(draft.words) }
    fun put(text: String) { words = text.take(400); desk.draft { it.copy(words = words) } }
    fun add(text: String) = put(listOf(words.trim(), text).filter { it.isNotEmpty() }.joinToString(". "))
    Text(t(R.string.astra_words_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Input(t(R.string.astra_words_label), words, lines = 4, limit = 400) { put(it) }
    val listen = rememberListener { add(it) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(t(R.string.astra_say_bengali), icon = Icons.Rounded.Mic) { listen(true) }
        Pill(t(R.string.astra_say_english), icon = Icons.Rounded.Mic) { listen(false) }
    }
    Text(t(R.string.astra_words_ideas), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(R.string.astra_idea_first, R.string.astra_idea_snow, R.string.astra_idea_anniversary, R.string.astra_idea_rest, R.string.astra_idea_photos).map { t(it) }.filter { it !in words }.forEach { idea -> Pill(idea) { add(idea) } }
    }
}

// Where to

private fun whereStep(draft: Draft, results: List<Suggestion>?, alone: Boolean, gate: Gate, list: LazyListScope, choose: (Guide) -> Unit) = with(list) {
    item(key = "answers") {
        val stage = stage()
        val desk = stage.astra
        val bengali = bengali()
        val work by desk.matching.state.collectAsState()
        val current = draft.match?.takeIf { draft.matched == draft.wishKey }
        val possible = results.orEmpty().filter { it.answer == Answer.YES || it.answer == Answer.CHECK }
        LaunchedEffect(results, alone) { if (results != null && current == null && !alone && work !is Work.Busy && possible.isNotEmpty()) gate.pass { desk.match(possible, bengali) } }
        val waiting = results == null || current == null && !alone && (work == Work.Busy || work == Work.Idle) && possible.isNotEmpty()
        if (waiting) Thinking(listOfNotNull(t(R.string.astra_checked_countries, stage.atlas.countries.size), results?.let { many(R.plurals.astra_fit, possible.size) }, t(R.string.astra_picking)), Modifier.padding(top = 30.dp))
        else Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            var more by rememberSaveable { mutableStateOf(false) }
            work.problem?.takeIf { current == null }?.let { problem -> Trouble(problem, retry = { desk.match(possible, bengali) }); Text(t(R.string.astra_own_picks), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            val picks = current?.picks.orEmpty().mapNotNull { pick -> possible.find { it.country.id == pick.id }?.let { it to pick } }.ifEmpty { possible.take(3).map { it to null } }
            if (current != null && current.intro.isNotBlank()) Text(current.intro, style = MaterialTheme.typography.bodyLarge)
            if (picks.isEmpty()) {
                Card { Strong(t(R.string.astra_none_title)); Text(t(R.string.astra_none_text), color = MaterialTheme.colorScheme.onSurfaceVariant); SoftButton(t(R.string.astra_change_dates)) { desk.draft { it.copy(step = if (WHEN in it.asks) WHEN else MONEY) } } }
            }
            picks.forEach { (option, pick) -> Candidate(option, pick, draft.wish) { choose(option.guide) } }
            val rest = possible.filter { option -> picks.none { it.first === option } }
            if (rest.isNotEmpty() && !more) SoftButton(t(R.string.astra_others), Modifier.fillMaxWidth()) { more = true }
            if (more) rest.forEach { option -> Pick(option.guide.label(), false, line = flag(option.country.iso) + " " + option.country.label() + " · " + entryLine(option).first, picture = { Cover(option.guide, it) }) { choose(option.guide) } }
            Hint(t(R.string.astra_rules_note))
        }
    }
}

@Composable private fun entryLine(item: Suggestion): Pair<String, Tone> {
    val visa = item.visa ?: return (if (item.answer == Answer.YES) t(R.string.home_country) else t(R.string.no_rules_yet)) to if (item.answer == Answer.YES) Tone.GOOD else Tone.WARN
    if (visa.fit == Fit.NOT_CHECKED) return t(R.string.fit_not_checked) to Tone.WARN
    val easy = visa.fit in setOf(Fit.CAN_GO, Fit.NEEDS_RATE) && visa.country.visa.kind in setOf("visa_free", "on_arrival", "eta", "evisa")
    return t(visaName(visa.country.visa.kind)) + (if (visa.fit == Fit.LIMITED) ". " + t(R.string.fit_limited) else "") + (visa.applyBy?.let { ". " + applyText(visa, it) } ?: "") to if (easy) Tone.GOOD else Tone.WARN
}

@Composable private fun Fact(icon: ImageVector, text: String, tint: Color = MaterialTheme.colorScheme.secondary) = Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
    Icon(icon, null, Modifier.padding(top = 1.dp).size(20.dp), tint = tint)
    Text(text, Modifier.weight(1f))
}

/** One country as an answer: its face, what Astra says, and what our own files say. The two are never mixed. */
@Composable private fun Candidate(item: Suggestion, pick: AstraPick?, wish: Wish, choose: () -> Unit) {
    val stage = stage()
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    val month = mainMonth(Dates.parse(wish.from), Dates.parse(wish.to))
    Column(Modifier.fillMaxWidth().lift(shape, 18.dp).clip(shape).background(scheme.surfaceContainerLowest)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 250.dp).clickable(role = Role.Button) { stage.nav.open(Page.OfGuide(item.guide.id)) }) {
            Cover(item.guide, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(shade))
            Column(Modifier.align(Alignment.BottomStart).caption(48.dp).padding(18.dp)) {
                Text(flag(item.country.iso) + "  " + item.country.label(), color = Color.White, style = MaterialTheme.typography.labelLarge)
                Text(item.guide.label(), color = Color.White, style = MaterialTheme.typography.displaySmall)
                Text(pick?.headline?.ifBlank { null } ?: item.guide.line(), color = Color.White)
            }
        }
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (pick != null && pick.why.isNotBlank()) Text(pick.why, style = MaterialTheme.typography.bodyLarge)
            entryLine(item).let { (text, tone) -> Fact(Icons.Rounded.Badge, text, if (tone == Tone.GOOD) scheme.secondary else scheme.tertiary) }
            val usual = stage.content.climate[item.guide.id]
            Fact(Icons.Rounded.WbSunny, t(when (item.season) { Season.GOOD -> R.string.season_good; Season.MIXED -> R.string.season_mixed; Season.POOR -> R.string.season_poor }, monthName(month)) + usual?.let { " " + t(R.string.usual_weather, it.high[month - 1], many(R.plurals.rainy_days, it.rain[month - 1])) }.orEmpty(), if (item.season == Season.POOR) scheme.tertiary else scheme.secondary)
            item.daily?.let { Fact(Icons.Rounded.Payments, t(R.string.daily_before_fare, taka(it)), if (it < 1500) scheme.tertiary else scheme.secondary) }
            item.advice?.let { Fact(Icons.Rounded.ReportProblem, adviceText(it), scheme.error) }
            if (pick != null && pick.watch.isNotBlank()) Fact(Icons.Rounded.Lightbulb, pick.watch, scheme.tertiary)
            BigButton(t(R.string.astra_choose, item.guide.label()), onClick = choose)
        }
    }
}

@Composable private fun WayStep(draft: Draft, atlas: Atlas, choose: (String?) -> Unit) {
    val guide = atlas.guideFor(draft.place) ?: return
    val shape = MaterialTheme.shapes.large
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PhotoCard(t(R.string.only_here, guide.label()), Modifier.fillMaxWidth().heightIn(min = 170.dp), t(R.string.astra_stay_line), shape, true, picture = { Cover(guide, it) }) { choose(null) }
        draft.journeys(atlas).forEach { route ->
            PhotoCard(route.label(), Modifier.fillMaxWidth().heightIn(min = 170.dp), route.guides.mapNotNull(atlas::guide).map { it.label() }.joinToString(" → "), shape, true, picture = { RouteCover(route, it) }) { choose(route.id) }
        }
    }
}

// The plan is made

@Composable private fun BuildStep(draft: Draft, alone: Boolean, gate: Gate, back: () -> Unit) {
    val stage = stage()
    val desk = stage.astra
    val atlas = stage.atlas
    val bengali = bengali()
    val work by desk.planning.state.collectAsState()
    val places by desk.choosing.collectAsState()
    val here = draft.place?.label().orEmpty()
    val name = atlas.route(draft.route)?.label() ?: t(R.string.trip_name_for, here)
    val me = stage.home.settings.name.ifBlank { t(R.string.me) }
    val traveller = t(R.string.traveller)
    val locale = locale()
    fun blank() = draft.blankTrip(atlas, name, me, { "$traveller $it".digits(locale) })
    fun build() = desk.plan(blank(), stage.content, bengali, stage.home::sightsNear) { stage.home.forecastFor(it, draft.from) }
    fun ready() { desk.planning.clear(); desk.draft { it.copy(trip = it.readyTrip(blank(), atlas), byAstra = false, intro = "", tips = emptyList(), locked = emptySet(), step = REVIEW, planned = it.planKey) } }
    LaunchedEffect(alone) { if (alone) ready() else if (work == Work.Idle) gate.pass(::build) }

    Box(Modifier.fillMaxSize()) {
        Sky(height = 460.dp)
        IconButton(back, Modifier.statusBarsPadding().padding(12.dp).size(48.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back)) }
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(top = 56.dp).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            val problem = work.problem
            Halo(if (problem == null) 150 else 90, thinking = problem == null)
            if (problem != null) {
                val guided = atlas.guideFor(draft.place) != null
                Trouble(problem, retry = ::build, other = t(if (guided) R.string.astra_use_ready else R.string.astra_use_empty), onOther = ::ready)
                if (guided) Hint(t(R.string.astra_ready_text), align = TextAlign.Center)
            } else {
                Text(t(R.string.astra_building, here), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
                Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Step(if (places.isEmpty()) t(R.string.astra_step_places) else many(R.plurals.astra_step_found, places.size), places.isNotEmpty())
                    if (places.isNotEmpty()) Step(many(R.plurals.astra_step_days, draft.days), false)
                    if (places.isNotEmpty()) Step(t(R.string.astra_step_check), null)
                }
                Falling(places)
                Hint(t(R.string.astra_build_wait), align = TextAlign.Center)
            }
        }
    }
}

/** [done] is null for what comes later. */
@Composable private fun Step(text: String, done: Boolean?) = Row(Modifier.semantics { if (done == false) liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(24.dp), Alignment.Center) {
        when (done) { true -> Icon(Icons.Rounded.CheckCircle, null, tint = scheme.secondary); false -> CircularProgressIndicator(Modifier.size(20.dp), scheme.secondary, 2.5.dp); null -> Box(Modifier.size(10.dp).background(scheme.outlineVariant, CircleShape)) }
    }
    Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, color = if (done == null) scheme.onSurfaceVariant else scheme.onSurface)
}

/** The places she is choosing from, one after the other. */
@Composable private fun Falling(places: List<Place>) {
    var count by remember(places) { mutableIntStateOf(0) }
    LaunchedEffect(places) { while (count < minOf(places.size, 8)) { delay(260); count++ } }
    FlowRow(Modifier.heightIn(min = 152.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp), maxItemsInEachRow = 4) {
        places.take(8).forEachIndexed { i, place -> androidx.compose.animation.AnimatedVisibility(i < count, enter = fadeIn(tween(420)) + scaleIn(tween(420), 0.7f)) { PlacePhoto(place, Modifier.size(70.dp).clip(MaterialTheme.shapes.small), 330) } }
    }
}

// The plan is looked at

@Composable private fun ReviewStep(draft: Draft, back: () -> Unit, again: () -> Unit, create: (Trip) -> Unit) {
    val trip = draft.trip ?: return
    val stage = stage()
    val desk = stage.astra
    val atlas = stage.atlas
    val bengali = bengali()
    val content = stage.content
    val undo = t(R.string.undo)
    val gate = rememberGate()
    val places = remember(trip.days, bengali) { trip.candidates(atlas, bengali) }
    val talk = remember(trip.id) { desk.talk(trip.id) }
    val turns by talk.turns.collectAsState()
    val asking by talk.asking.state.collectAsState()
    val seen = remember { mutableSetOf<String>() }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    /** Every change here can be taken back, so nothing asks first. */
    fun put(next: Trip?, said: String) { if (next == null) return; desk.draft { it.copy(trip = next.repaired()) }; stage.say(said, undo) { desk.draft { now -> if (now.trip?.id == trip.id) now.copy(trip = trip) else now } } }
    val said = mapOf("lighter" to t(R.string.astra_did_lighter), "swap" to t(R.string.astra_did_swap), "none" to t(R.string.astra_no_swap), "gone" to t(R.string.astra_did_remove), "kept" to t(R.string.astra_did_keep), "taken" to t(R.string.astra_accepted))
    val empty = trip.stops.isEmpty()

    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 28.dp)) {
            item(key = "cover") {
                Box(Modifier.fillMaxWidth().heightIn(min = 360.dp)) {
                    Cover(trip, atlas, Modifier.matchParentSize())
                    Box(Modifier.matchParentSize().background(shade))
                    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(14.dp), Arrangement.SpaceBetween) {
                        RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), onClick = back)
                        RoundButton(Icons.Rounded.RestartAlt, t(R.string.astra_again_yes), onClick = again)
                    }
                    Column(Modifier.align(Alignment.BottomStart).caption(48.dp).padding(22.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(trip.name, Modifier.semantics { heading() }, color = Color.White, style = MaterialTheme.typography.displayMedium)
                        Text(dates(trip.startDate, trip.endDate) + " · " + many(R.plurals.people, trip.travellers.size), color = Color.White, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            item(key = "intro") {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 20.dp), Arrangement.spacedBy(14.dp)) {
                    if (draft.byAstra) Orb(40.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (draft.byAstra && draft.intro.isNotBlank()) draft.intro else t(if (empty) R.string.astra_empty_intro else R.string.astra_ready_intro), style = MaterialTheme.typography.bodyLarge)
                        Hint(t(R.string.astra_not_yet))
                    }
                }
            }
            trip.days.forEachIndexed { index, day ->
                val stops = trip.stops.filter { it.date == day.date }
                item(key = "day${day.date}") {
                    Column(Modifier.padding(horizontal = 20.dp).padding(top = 22.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(t(R.string.astra_day, index + 1) + " · " + shortDate(day.date), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        val city = trip.cityOn(day.date)
                        Text(day.title.ifBlank { city?.label() ?: t(R.string.astra_free_day) }, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                        if (day.notes.isNotBlank()) Text(day.notes, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (stops.isEmpty()) Hint(t(R.string.astra_day_open))
                        if (stops.size > 1) Pill(t(R.string.astra_lighter), Modifier.padding(top = 6.dp), Icons.Rounded.SelfImprovement) { put(trip.lighter(day.date, draft.locked), said.getValue("lighter")) }
                    }
                }
                items(stops, key = { it.id }) { stop ->
                    StoryStop(stop, stop.id == stops.first().id, stop.id in draft.locked, open == stop.id, Modifier.animateItem().padding(horizontal = 20.dp, vertical = 6.dp), { open = if (open == stop.id) null else stop.id },
                        lock = { desk.draft { it.copy(locked = if (stop.id in it.locked) it.locked - stop.id else it.locked + stop.id) }; open = null },
                        swap = { stop.place.guide?.let(seen::add); trip.swapped(stop.id, places, atlas, seen).let { if (it == null) stage.say(said.getValue("none")) else put(it, said.getValue("swap")) } },
                        remove = { open = null; put(trip.copy(stops = trip.stops.filterNot { it.id == stop.id }), said.getValue("gone")) })
                }
            }
            if (draft.tips.isNotEmpty()) item(key = "tips") {
                Column(Modifier.padding(horizontal = 20.dp).padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Section(t(R.string.astra_tips))
                    draft.tips.forEach { Fact(Icons.Rounded.Lightbulb, it, MaterialTheme.colorScheme.tertiary) }
                }
            }
            if (!empty && desk.possible) item(key = "ask") {
                Column(Modifier.padding(horizontal = 20.dp).padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Section(t(R.string.astra_else))
                    turns.lastOrNull { it.open || it.ops.isEmpty() }?.takeIf { asking != Work.Busy && !it.refused }?.let { turn ->
                        ProposalCard(trip, remember(turn, draft.locked) { turn.sparing(draft.locked) }, true, { talk.settle(turn.settled(refused = true)) }) { ops ->
                            val change = trip.apply(ops.sparing(draft.locked), turn.places)
                            put(change.after, said.getValue("taken")); talk.settle(turn.settled(before = trip, after = change.after))
                        }
                    }
                    val ask = { text: String -> gate.pass { desk.ask(trip, text, content, bengali, "plan") { stage.home.forecastFor(it, trip.startDate) } } }
                    if (asking == Work.Busy) Thinking(listOf(t(R.string.astra_reading_plan), t(R.string.astra_looking)))
                    asking.problem?.let { Trouble(it, retry = { ask(talk.asked.value) }) }
                    AskField(t(R.string.astra_change_hint), enabled = asking != Work.Busy) { ask(it) }
                }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) { BigButton(t(R.string.astra_create), icon = Icons.Rounded.Luggage) { create(trip) } }
        }
    }
}

/** A stop as a picture and a sentence. The first of a day is large. What can be done with it opens with a tap. */
@Composable private fun StoryStop(stop: Stop, large: Boolean, locked: Boolean, open: Boolean, modifier: Modifier, toggle: () -> Unit, lock: () -> Unit, swap: () -> Unit, remove: () -> Unit) {
    val name = stop.place.label()
    val line = listOfNotNull(Dates.minutes(stop.time)?.let { clock(it) }, duration(stop.minutes)).joinToString(" · ")
    val tip = stage().atlas.pointFor(stop.place)?.let { if (bengali()) it.tipBn else it.tip }
    val why = stop.why.ifBlank { tip.orEmpty() }
    val shape = MaterialTheme.shapes.medium
    val hint = t(R.string.astra_change_stop, name)
    Column(modifier.fillMaxWidth().lift(shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLowest).clickable(onClickLabel = hint, role = Role.Button, onClick = toggle).animateContentSize()) {
        if (large) Box(Modifier.fillMaxWidth().height(190.dp)) {
            PlacePhoto(stop.place, Modifier.fillMaxSize(), 960)
            if (locked) Icon(Icons.Rounded.Lock, t(R.string.astra_kept_stop), Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color.White, CircleShape).padding(7.dp).size(18.dp), tint = Color(0xFF0E222C))
        }
        Row(Modifier.padding(if (large) 16.dp else 12.dp), Arrangement.spacedBy(14.dp)) {
            if (!large) PlacePhoto(stop.place, Modifier.size(92.dp).clip(MaterialTheme.shapes.small), 330)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(line, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelMedium)
                Text(name, style = MaterialTheme.typography.titleMedium)
                if (why.isNotBlank()) Text(why, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = if (open) 12 else 3, overflow = TextOverflow.Ellipsis)
            }
            Icon(if (locked && !large) Icons.Rounded.Lock else Icons.Rounded.MoreHoriz, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) FlowRow(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            Pill(t(if (locked) R.string.astra_unkeep else R.string.astra_keep), icon = if (locked) Icons.Rounded.LockOpen else Icons.Rounded.Lock, onClick = lock)
            if (!locked) { Pill(t(R.string.astra_swap), icon = Icons.Rounded.SwapHoriz, onClick = swap); Pill(t(R.string.remove), icon = Icons.Rounded.Close, onClick = remove) }
        }
    }
}
