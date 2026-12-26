package app.chhuti.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.time.LocalDate

@Composable internal fun WhereTab() {
    val stage = stage()
    val settings = stage.home.settings
    val today = LocalDate.now()
    var wish by remember { mutableStateOf(settings.wish?.takeIf { Dates.parse(it.from) >= today }) }
    var editing by rememberSaveable { mutableStateOf(wish == null) }
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    var comparing by rememberSaveable { mutableStateOf(false) }
    var showNo by rememberSaveable { mutableStateOf(false) }
    var showUnknown by rememberSaveable { mutableStateOf(false) }
    val rates by stage.home.rates.table.collectAsState()
    val current = wish
    if (editing || current == null) {
        WishForm(current ?: Wish(Dates.format(today.plusDays(45)), Dates.format(today.plusDays(50))), current != null) { settings.wish = it; wish = it; picked = emptyList(); editing = false }
        return
    }
    fun change(next: Wish) { settings.wish = next; wish = next }
    val results = remember(current, rates, stage.content) { suggest(current, stage.atlas, stage.content::country, stage.content.prices?.levels.orEmpty(), today, rates?.taka.orEmpty(), stage.content.advice?.countries.orEmpty()) }
    val groups = results.groupBy { it.answer }
    fun LazyListScope.cards(list: List<Suggestion>) = items(list, key = { it.country.id }) { item ->
        SuggestionCard(item, current, item.country.id in picked, picked.size < 3, { id -> picked = if (id in picked) picked - id else picked + id }) { fare -> change(current.copy(fares = if (fare == null) current.fares - item.country.id else current.fares + (item.country.id to fare))) }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = if (picked.isEmpty()) 28.dp else 100.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Text(t(R.string.tab_where), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge) }
            item {
                Card(onClick = { editing = true }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Strong(dates(current.from, current.to))
                            Hint((listOf(many(R.plurals.people, current.people)) + listOfNotNull(current.budget.takeIf { it > 0 }?.let { taka(it) }) + current.themes.map { t(themeName(it)) }).joinToString(" · "))
                        }
                        Icon(Icons.Rounded.Tune, t(R.string.change), tint = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
            if (current.otherPassports > 0) item { Banner(t(R.string.where_other_passports, current.otherPassports), tone = Tone.WARN) }
            groups[Answer.YES]?.let { list -> item { Section(many(R.plurals.where_yes, list.size)) }; cards(list) }
            groups[Answer.CHECK]?.let { list -> item { Section(t(R.string.where_check)); Hint(t(R.string.where_check_text)) }; cards(list) }
            groups[Answer.NO]?.let { list ->
                item { Section(many(R.plurals.where_no, list.size), action = t(if (showNo) R.string.show_less else R.string.show_all)) { showNo = !showNo } }
                if (showNo) items(list, key = { "no" + it.country.id }) { item ->
                    Line(flag(item.country.iso) + "  " + item.country.label(), detail = item.visa?.takeIf { it.fit !in setOf(Fit.CAN_GO, Fit.TIGHT, Fit.NEEDS_RATE) }?.let { t(fitName(it.fit)) + ". " + verdictText(it) } ?: t(R.string.fares_exceed)) { stage.nav.open(Page.OfCountry(item.country.id)) }
                }
            }
            groups[Answer.UNKNOWN]?.let { list ->
                item { Section(many(R.plurals.where_unknown, list.size), action = t(if (showUnknown) R.string.show_less else R.string.show_all)) { showUnknown = !showUnknown }; if (showUnknown) Hint(t(R.string.no_rules_text)) }
                if (showUnknown) items(list, key = { "un" + it.country.id }) { item -> Line(flag(item.country.iso) + "  " + item.country.label(), detail = item.guide.line()) { stage.nav.open(Page.OfCountry(item.country.id)) } }
            }
            item { Hint(t(R.string.where_method)) }
        }
        if (picked.isNotEmpty()) Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(picked.mapNotNull { id -> stage.atlas.country(id) }.map { it.label() }.joinToString(", "), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2)
                TextButton({ picked = emptyList() }) { Text(t(R.string.clear)) }
                Button({ comparing = true }, enabled = picked.size > 1, shape = MaterialTheme.shapes.medium) { Text(t(R.string.compare)) }
            }
        }
    }
    if (comparing) CompareSheet(results.filter { it.country.id in picked }, current) { comparing = false }
}

@Composable private fun WishForm(start: Wish, known: Boolean, done: (Wish) -> Unit) {
    var from by rememberSaveable { mutableStateOf(start.from) }
    var to by rememberSaveable { mutableStateOf(start.to) }
    var adults by rememberSaveable { mutableIntStateOf(start.adults) }
    var children by rememberSaveable { mutableIntStateOf(start.children) }
    var others by rememberSaveable { mutableIntStateOf(start.otherPassports) }
    var budget by rememberSaveable { mutableStateOf(start.budget.takeIf { it > 0 }?.toString().orEmpty()) }
    var wanted by rememberSaveable { mutableStateOf(start.themes) }
    var airport by rememberSaveable { mutableStateOf(start.airport) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val offered = stage().atlas.guides.flatMap(Guide::themes).toSet()
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding().imePadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text(t(R.string.where_card_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge); Hint(t(R.string.where_intro)) }
        item { PickField(t(R.string.dates), dates(from, to) + " · " + many(R.plurals.days, Dates.tripDays(from, to))) { picking = true } }
        item {
            Card {
                Counter(t(R.string.adults), adults, 1..30) { adults = it; others = others.coerceAtMost(adults + children) }
                Counter(t(R.string.children), children, 0..10, t(R.string.children_help)) { children = it; others = others.coerceAtMost(adults + children) }
                Counter(t(R.string.other_passport_count), others, 0..(adults + children), t(R.string.other_passport_help)) { others = it }
            }
        }
        item {
            Input(t(R.string.budget_total), budget, typing = Typing.NUMBER, prefix = "৳", limit = 12, help = budget.toLongOrNull()?.let { taka(it) + " · " + t(R.string.per_person, taka(it / (adults + children))) } ?: t(R.string.where_budget_help)) { budget = it.asciiDigits().filter(Char::isDigit) }
        }
        item {
            Section(t(R.string.interests))
            WrapChips(themes.filter { it in offered }, wanted, icon = ::themeIcon, label = { t(themeName(it)) }) { wanted = if (it in wanted) wanted - it else (wanted + it).takeLast(4) }
            Hint(t(R.string.interests_help))
        }
        item {
            Section(t(R.string.leaving_from))
            WrapChips(homeAirports.keys.toList(), listOf(airport), single = true, label = { t(airportName(it)) }) { airport = it }
        }
        item { BigButton(t(if (known) R.string.update_places else R.string.show_places), icon = Icons.Rounded.TravelExplore) { done(start.copy(from = from, to = to, adults = adults, children = children, otherPassports = others, budget = budget.toLongOrNull() ?: 0, themes = wanted, airport = airport)) } }
    }
    if (picking) RangePicker(Dates.parse(from), Dates.parse(to), { picking = false }) { first, last -> from = Dates.format(maxOf(first, LocalDate.now())); to = Dates.format(maxOf(minOf(last, first.plusDays(89)), LocalDate.now())) }
}

private fun airportName(code: String) = when (code) { "CGP" -> R.string.city_chattogram; "ZYL" -> R.string.city_sylhet; else -> R.string.city_dhaka }

/** One reason for or against a place. The icon says which, and never the colour alone. */
@Composable private fun Reason(text: String, tone: Tone) {
    val scheme = MaterialTheme.colorScheme
    val (icon: ImageVector, tint: Color) = when (tone) { Tone.GOOD -> Icons.Rounded.CheckCircle to scheme.secondary; Tone.WARN -> Icons.Rounded.ErrorOutline to scheme.tertiary; Tone.ERROR -> Icons.Rounded.Cancel to scheme.error; Tone.INFO -> Icons.Rounded.Info to scheme.onSurfaceVariant }
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Icon(icon, null, Modifier.padding(top = 1.dp).size(18.dp), tint = tint)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable private fun visaLine(item: Suggestion): Pair<String, Tone> {
    if (item.visa?.fit == Fit.NOT_CHECKED) return t(R.string.fit_not_checked) to Tone.WARN
    val visa = item.visa ?: return (if (item.answer == Answer.YES) t(R.string.home_country) else t(R.string.no_rules_yet)) to (if (item.answer == Answer.YES) Tone.GOOD else Tone.WARN)
    val by = visa.applyBy?.let { " " + applyText(visa, it) }.orEmpty()
    val tone = when { visa.fit == Fit.TIGHT || visa.fit == Fit.LIMITED || visa.country.visa.kind !in setOf("visa_free", "on_arrival", "eta", "evisa") -> Tone.WARN; visa.fit == Fit.CAN_GO || visa.fit == Fit.NEEDS_RATE -> Tone.GOOD; visa.fit == Fit.NOT_CHECKED -> Tone.WARN; else -> Tone.ERROR }
    return t(visaName(visa.country.visa.kind)) + "." + by to tone
}

@Composable private fun seasonLine(item: Suggestion, wish: Wish): Pair<String, Tone> {
    val month = mainMonth(Dates.parse(wish.from), Dates.parse(wish.to))
    val weather = stage().content.climate[item.guide.id]?.let { " " + t(R.string.usual_weather, it.high[month - 1], many(R.plurals.rainy_days, it.rain[month - 1])) }.orEmpty()
    return t(when (item.season) { Season.GOOD -> R.string.season_good; Season.MIXED -> R.string.season_mixed; Season.POOR -> R.string.season_poor }, monthName(month)) + weather to
        when (item.season) { Season.GOOD -> Tone.GOOD; Season.MIXED -> Tone.INFO; Season.POOR -> Tone.WARN }
}

@Composable private fun moneyLine(item: Suggestion): Pair<String, Tone>? {
    val daily = item.daily ?: return null
    val text = t(if (item.fare == null) R.string.daily_before_fare else R.string.daily_after_fare, taka(daily)) + item.worth?.takeIf { item.prices != 1.0 }?.let { " " + t(R.string.feels_like, taka(it)) }.orEmpty() +
        item.visa?.cost?.let { feeDoubt(it) }?.let { " $it" }.orEmpty()
    return text to when { daily <= 0 -> Tone.ERROR; (item.worth ?: daily) >= 3000 -> Tone.GOOD; (item.worth ?: daily) >= 1500 -> Tone.INFO; else -> Tone.WARN }
}

@Composable private fun SuggestionCard(item: Suggestion, wish: Wish, on: Boolean, more: Boolean, toggle: (String) -> Unit, setFare: (Long?) -> Unit) {
    val stage = stage()
    val context = LocalContext.current
    var pricing by rememberSaveable { mutableStateOf(false) }
    Card(padding = 0.dp, gap = 0.dp) {
        Box(Modifier.fillMaxWidth().heightIn(min = 150.dp).clickable(role = Role.Button) { stage.nav.open(Page.OfGuide(item.guide.id)) }) {
            Cover(item.guide, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(shade))
            Column(Modifier.align(Alignment.BottomStart).caption().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                Text(item.guide.label(), color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Text(flag(item.country.iso) + "  " + item.country.label(), color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            visaLine(item).let { (text, tone) -> Reason(text, tone) }
            item.advice?.let { Reason(adviceText(it), Tone.ERROR) }
            seasonLine(item, wish).let { (text, tone) -> Reason(text, tone) }
            moneyLine(item)?.let { (text, tone) -> Reason(text, tone) }
            if (wish.themes.isNotEmpty()) Reason(if (item.themes.isEmpty()) t(R.string.no_match) else t(R.string.matches, item.themes.map { t(themeName(it)) }.joinToString(", ")), if (item.themes.size == wish.themes.size) Tone.GOOD else if (item.themes.isEmpty()) Tone.WARN else Tone.INFO)
            if (item.far) Reason(t(R.string.far_away, distance(item.km)), Tone.WARN)
            if (item.also.isNotEmpty()) Hint(t(R.string.also_there, item.also.map { it.label() }.joinToString(", ")))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button({ stage.nav.open(Page.NewTrip(item.guide.place, null, wish.from, wish.to, wish.adults, wish.children, wish.budget, wish.otherPassports)) }, Modifier.heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium) { Text(t(R.string.plan_this)) }
                if (item.visa != null) SoftButton(t(R.string.entry_rules)) { stage.nav.open(Page.OfCountry(item.country.id)) }
                if (item.country.id != HOME_COUNTRY) SoftButton(if (item.fare == null) t(R.string.fares) else t(R.string.fare_each, taka(item.fare)), icon = Icons.Rounded.Flight) { pricing = true }
                Chip(t(R.string.compare), on, enabled = on || more) { toggle(item.country.id) }
            }
        }
    }
    if (pricing) Sheet(t(R.string.fares), { pricing = false }) {
        var text by rememberSaveable { mutableStateOf(item.fare?.toString().orEmpty()) }
        Text(t(R.string.fares_text))
        BigButton(t(R.string.open_flights), icon = Icons.Rounded.Flight) { context.openPage(flightsUrl(wish.airport, item.guide.airport ?: item.guide.name, wish.from, wish.to, wish.people)) }
        Input(t(R.string.fare_person), text, typing = Typing.NUMBER, prefix = "৳", limit = 9, help = text.toLongOrNull()?.let { t(R.string.for_group, taka(it * wish.people)) }) { text = it.asciiDigits().filter(Char::isDigit) }
        SoftButton(t(R.string.done), Modifier.fillMaxWidth()) { setFare(text.toLongOrNull()?.takeIf { it > 0 }); pricing = false }
    }
}

@Composable private fun feeText(cost: VisaCost): String = when {
    cost.charges.isEmpty() -> "–"
    cost.unknown -> t(R.string.not_published)
    else -> (cost.taka?.let { if (it == 0L) t(R.string.free) else taka(it) } ?: cost.charges.filter { it.taka == null }.map { num(plainAmount(it.each ?: 0.0)) + " " + it.currency }.joinToString()) + if (cost.confirmed) "" else " (" + t(R.string.not_confirmed) + ")"
}

/** Two or three places side by side, one question per row. */
@Composable private fun CompareSheet(items: List<Suggestion>, wish: Wish, close: () -> Unit) = Sheet(t(R.string.compare), close) {
    val stage = stage()
    val context = LocalContext.current
    val names = items.map { it.guide.label() + ", " + it.country.label() }
    val month = mainMonth(Dates.parse(wish.from), Dates.parse(wish.to))
    val rows = buildList {
        add(t(R.string.for_bd_passports) to items.map { visaLine(it).first })
        add(t(R.string.visa_fees) to items.map { item -> if (item.visa == null) (if (item.country.id == HOME_COUNTRY) t(R.string.free) else "–") else feeText(item.visa.cost) })
        add(monthName(month) to items.map { item -> stage.content.climate[item.guide.id]?.let { "${num(it.low[month - 1])}–${num(it.high[month - 1])}° · " + many(R.plurals.rainy_days, it.rain[month - 1]) } ?: seasonLine(item, wish).first })
        if (items.any { it.fare != null }) add(t(R.string.fare_person) to items.map { it.fare?.let { fare -> taka(fare) } ?: "–" })
        if (items.any { it.daily != null }) add(t(R.string.left_daily) to items.map { it.daily?.let { left -> taka(left) } ?: "–" })
        if (items.any { it.prices != null }) add(t(R.string.price_level) to items.map { it.prices?.let { level -> t(R.string.times_home, num("%.1f".format(java.util.Locale.ROOT, level))) } ?: "–" })
        add(t(R.string.interests) to items.map { it.guide.themes.take(4).map { theme -> t(themeName(theme)) }.joinToString(", ") })
        add(t(R.string.days_needed) to items.map { many(R.plurals.days, it.guide.days) })
        add(t(R.string.from_home) to items.map { distance(it.km) })
    }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items.forEach { item -> Column(Modifier.width(158.dp)) { Cover(item.guide, Modifier.fillMaxWidth().height(84.dp)); Strong(item.guide.label(), Modifier.padding(top = 6.dp)); Hint(item.country.label()) } } }
            rows.forEach { (title, values) ->
                Column(Modifier.semantics(mergeDescendants = true) {}) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Hint(title, Modifier.padding(top = 8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { values.forEach { Text(it, Modifier.width(158.dp), style = MaterialTheme.typography.labelLarge) } }
                }
            }
        }
    }
    val title = t(R.string.where_card_title) + " " + dates(wish.from, wish.to)
    SoftButton(t(R.string.send_comparison), Modifier.fillMaxWidth(), icon = Icons.Rounded.Share) {
        context.shareText(title + "\n\n" + items.indices.joinToString("\n\n") { i -> names[i] + "\n" + rows.joinToString("\n") { (name, values) -> "$name: ${values[i]}" } }, title)
    }
    Hint(t(R.string.rules_disclaimer))
}
