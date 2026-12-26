package app.chhuti.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.time.LocalDate

/** The questions, one at a time. */
private enum class Asked(@StringRes val title: Int) { WHEN(R.string.disc_step_when), WHO(R.string.disc_step_who), MONEY(R.string.disc_step_money), MOOD(R.string.disc_step_mood) }

@Composable internal fun WherePage() {
    val stage = stage()
    val settings = stage.home.settings
    val today = LocalDate.now()
    var wish by remember { mutableStateOf(settings.wish?.takeIf { Dates.parse(it.from) >= today }) }
    var step by rememberSaveable { mutableStateOf(if (wish == null) Asked.WHEN else null) }
    var picked by rememberSaveable { mutableStateOf(listOf<String>()) }
    var comparing by rememberSaveable { mutableStateOf(false) }
    var showNo by rememberSaveable { mutableStateOf(false) }
    var showUnknown by rememberSaveable { mutableStateOf(false) }
    val rates by stage.home.rates.table.collectAsState()
    val current = wish
    val asking = step
    if (asking != null || current == null) {
        WishForm(current ?: Wish(Dates.format(today.plusDays(45)), Dates.format(today.plusDays(50))), current != null, asking ?: Asked.WHEN, { if (current == null) stage.nav.back() else step = null }) { settings.wish = it; wish = it; picked = emptyList(); step = null }
        return
    }
    fun change(next: Wish) { settings.wish = next; wish = next }
    val results = remember(current, rates, stage.content) { suggest(current, stage.atlas, stage.content::country, stage.content.prices?.levels.orEmpty(), today, rates?.taka.orEmpty(), stage.content.advice?.countries.orEmpty()) }
    val groups = results.groupBy { it.answer }
    fun LazyListScope.cards(list: List<Suggestion>) = items(list, key = { it.country.id }) { item ->
        SuggestionCard(item, current, item === results.first() && item.answer == Answer.YES, item.country.id in picked, picked.size < 3, { id -> picked = if (id in picked) picked - id else picked + id }) { fare -> change(current.copy(fares = if (fare == null) current.fares - item.country.id else current.fares + (item.country.id to fare))) }
    }
    Scaffold(bottomBar = {
        if (picked.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.background) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(picked.mapNotNull { id -> stage.atlas.country(id) }.map { it.label() }.joinToString(", "), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    TextButton({ picked = emptyList() }) { Text(t(R.string.clear)) }
                    Button({ comparing = true }, Modifier.heightIn(min = 48.dp), enabled = picked.size > 1, shape = MaterialTheme.shapes.medium) { Text(t(R.string.compare)) }
                }
            }
        }
    }) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(bottom = inside.calculateBottomPadding()), contentPadding = PaddingValues(bottom = 28.dp)) {
            item(key = "top") {
                Box {
                    Sky(Modifier.matchParentSize())
                    Column(Modifier.statusBarsPadding().padding(top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), Modifier.padding(start = 14.dp), onClick = stage.nav::back)
                        Title(groups[Answer.YES]?.let { many(R.plurals.where_yes, it.size) } ?: t(R.string.disc_where), Modifier.padding(horizontal = 20.dp), t(R.string.disc_where_change))
                        FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pill(dates(current.from, current.to), icon = Icons.Rounded.CalendarMonth) { step = Asked.WHEN }
                            Pill(many(R.plurals.people, current.people), icon = Icons.Rounded.Group) { step = Asked.WHO }
                            Pill(if (current.budget > 0) taka(current.budget) else t(R.string.disc_any_budget), icon = Icons.Rounded.Payments) { step = Asked.MONEY }
                            Pill(if (current.themes.isEmpty()) t(R.string.disc_any_mood) else current.themes.map { t(themeName(it)) }.joinToString(", "), icon = Icons.Rounded.Favorite) { step = Asked.MOOD }
                        }
                    }
                }
            }
            if (current.otherPassports > 0) item { Banner(t(R.string.where_other_passports, current.otherPassports), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), Tone.WARN) }
            groups[Answer.YES]?.let { cards(it) }
            groups[Answer.CHECK]?.let { list -> item { Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp)) { Section(t(R.string.where_check)); Hint(t(R.string.where_check_text)) } }; cards(list) }
            groups[Answer.NO]?.let { list ->
                item { Section(many(R.plurals.where_no, list.size), Modifier.padding(start = 20.dp, end = 10.dp, top = 18.dp), t(if (showNo) R.string.show_less else R.string.show_all)) { showNo = !showNo } }
                if (showNo) items(list, key = { "no" + it.country.id }) { item ->
                    Refused(item, item.visa?.takeIf { it.fit !in setOf(Fit.CAN_GO, Fit.TIGHT, Fit.NEEDS_RATE) }?.let { t(fitName(it.fit)) + ". " + verdictText(it) } ?: t(R.string.fares_exceed))
                }
            }
            groups[Answer.UNKNOWN]?.let { list ->
                item { Column(Modifier.padding(start = 20.dp, end = 10.dp, top = 18.dp)) { Section(many(R.plurals.where_unknown, list.size), action = t(if (showUnknown) R.string.show_less else R.string.show_all)) { showUnknown = !showUnknown }; if (showUnknown) Hint(t(R.string.no_rules_text)) } }
                if (showUnknown) items(list, key = { "un" + it.country.id }) { item -> Refused(item, item.guide.line()) }
            }
            item { Hint(t(R.string.where_method), Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) }
            item { PhotoCredits(Modifier.padding(horizontal = 20.dp)) { bn -> results.flatMap { listOf(it.guide.shown(stage.content, bn), it.country.shown(stage.content, bn)) } } }
        }
    }
    if (comparing) CompareSheet(results.filter { it.country.id in picked }, current) { comparing = false }
}

/** A country that is no answer now, with the reason. */
@Composable private fun Refused(item: Suggestion, why: String) {
    val nav = stage().nav
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { nav.open(Page.OfCountry(item.country.id)) }.padding(horizontal = 20.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        CountryCover(item.country, Modifier.size(64.dp).clip(MaterialTheme.shapes.small))
        Column(Modifier.weight(1f)) { Text((flag(item.country.iso) + " " + item.country.label()).trim(), style = MaterialTheme.typography.titleSmall); Hint(why) }
    }
}

@Composable private fun WishForm(start: Wish, known: Boolean, first: Asked, back: () -> Unit, done: (Wish) -> Unit) {
    var step by rememberSaveable { mutableStateOf(first) }
    var from by rememberSaveable { mutableStateOf(start.from) }
    var to by rememberSaveable { mutableStateOf(start.to) }
    var adults by rememberSaveable { mutableIntStateOf(start.adults) }
    var children by rememberSaveable { mutableIntStateOf(start.children) }
    var others by rememberSaveable { mutableIntStateOf(start.otherPassports) }
    var budget by rememberSaveable { mutableStateOf(start.budget.takeIf { it > 0 }?.toString().orEmpty()) }
    var wanted by rememberSaveable { mutableStateOf(start.themes) }
    var airport by rememberSaveable { mutableStateOf(start.airport) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val stage = stage()
    val faces = remember(stage.content) { moodFaces(stage.content, Dates.parse(start.from).monthValue) }
    val across = if (columns() == 1) 1 else 3
    fun finish() = done(start.copy(from = from, to = to, adults = adults, children = children, otherPassports = others, budget = budget.toLongOrNull() ?: 0, themes = wanted, airport = airport,
        // A fare was seen for other days or from another airport, so it says nothing about these.
        fares = if (from == start.from && to == start.to && airport == start.airport) start.fares else emptyMap()))
    fun retreat() { if (known || step == Asked.WHEN) back() else step = Asked.entries[step.ordinal - 1] }
    BackHandler { retreat() }
    val last = step == Asked.entries.last()
    Scaffold(Modifier.imePadding(), bottomBar = {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (known) BigButton(t(R.string.update_places), icon = Icons.Rounded.TravelExplore) { finish() }
                else {
                    if (last) BigButton(t(R.string.show_places), icon = Icons.Rounded.TravelExplore) { finish() } else BigButton(t(R.string.disc_next)) { step = Asked.entries[step.ordinal + 1] }
                    // What is filled in already is a fair guess, so nobody has to answer everything.
                    if (!last) TextButton({ finish() }) { Text(t(R.string.show_places)) }
                }
            }
        }
    }) { inside ->
        Box(Modifier.padding(bottom = inside.calculateBottomPadding())) {
            Sky()
            // Each question starts at its top.
            key(step) {
                LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back)) { retreat() }
                            if (!known) Progress((step.ordinal + 1f) / Asked.entries.size, Modifier.weight(1f), back = MaterialTheme.colorScheme.surfaceContainerLowest)
                        }
                    }
                    item {
                        Title(t(step.title), Modifier.padding(top = 10.dp), when (step) { Asked.WHEN -> t(R.string.disc_step_when_text); Asked.WHO -> t(R.string.disc_step_who_text); Asked.MONEY -> t(R.string.where_budget_help); Asked.MOOD -> t(R.string.interests_help) })
                    }
                    when (step) {
                        Asked.WHEN -> {
                            item { PickField(t(R.string.dates), dates(from, to) + " · " + many(R.plurals.days, Dates.tripDays(from, to))) { picking = true } }
                            item {
                                // A weekend, a holiday or a longer leave, from the first day already chosen.
                                val days = Dates.tripDays(from, to)
                                WrapChips(listOf(3, 5, 7, 10, 14), listOf(days), single = true, label = { many(R.plurals.days, it) }) { to = Dates.format(Dates.parse(from).plusDays(it - 1L)) }
                            }
                            item { Section(t(R.string.leaving_from)); WrapChips(homeAirports.keys.toList(), listOf(airport), single = true, icon = { Icons.Rounded.FlightTakeoff }, label = { t(airportName(it)) }) { airport = it } }
                            item {
                                val month = mainMonth(Dates.parse(from), Dates.parse(to))
                                val good = remember(month, stage.content) { stage.atlas.guides.filter { month in it.bestMonths && it.state == null }.sortedWith(compareBy({ it.country != HOME_COUNTRY && stage.content.country(it.country)?.visa?.status != "open" }, { !stage.content.hasPhoto(it) })).distinctBy { it.country }.take(8) }
                                if (good.isNotEmpty()) {
                                    Section(t(R.string.good_in, monthName(month)))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 6.dp)) { items(good, key = { it.id }) { GuideCard(it, Modifier.width(wide(140.dp)), 168.dp) } }
                                }
                            }
                        }
                        Asked.WHO -> item {
                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(Triple(R.string.disc_who_me, 1, 0), Triple(R.string.disc_who_two, 2, 0), Triple(R.string.disc_who_family, 2, 2), Triple(R.string.disc_who_friends, 5, 0)).forEach { (name, big, small) ->
                                    Pill(t(name), on = adults == big && children == small) { adults = big; children = small; others = others.coerceAtMost(big + small) }
                                }
                            }
                            Card(padding = 18.dp, gap = 14.dp) {
                                Counter(t(R.string.adults), adults, 1..30) { adults = it; others = others.coerceAtMost(adults + children) }
                                Counter(t(R.string.children), children, 0..10, t(R.string.children_help)) { children = it; others = others.coerceAtMost(adults + children) }
                                Counter(t(R.string.other_passport_count), others, 0..(adults + children), t(R.string.other_passport_help)) { others = it }
                            }
                        }
                        Asked.MONEY -> {
                            item { Input(t(R.string.budget_total), budget, typing = Typing.NUMBER, prefix = "৳", limit = 12, help = budget.toLongOrNull()?.let { taka(it) + " · " + t(R.string.per_person, taka(it / (adults + children))) }) { budget = it.asciiDigits().filter(Char::isDigit) } }
                            item {
                                // Round sums for one person, for the whole group.
                                WrapChips(listOf(30_000L, 60_000L, 100_000L, 200_000L).map { it * (adults + children) }, listOfNotNull(budget.toLongOrNull()), single = true, label = { taka(it) }) { budget = it.toString() }
                                budget.toLongOrNull()?.takeIf { it > 0 }?.let { sum ->
                                    Card(Modifier.padding(vertical = 10.dp), padding = 20.dp) { Stat(taka(sum / (adults + children) / Dates.tripDays(from, to)), t(R.string.disc_each_day, many(R.plurals.days, Dates.tripDays(from, to))), color = MaterialTheme.colorScheme.secondary) }
                                }
                                if (budget.isNotEmpty()) TextButton({ budget = "" }) { Text(t(R.string.disc_any_budget)) }
                            }
                        }
                        Asked.MOOD -> items(faces.chunked(across)) { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { (theme, guide) ->
                                    val on = theme in wanted
                                    PhotoCard(t(themeName(theme)), Modifier.weight(1f).height(tall(124.dp)).then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium) else Modifier).semantics { selected = on }, picture = { Cover(guide, it) }, top = {
                                        if (on) Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) { Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary) }
                                    }) { wanted = if (on) wanted - theme else (wanted + theme).takeLast(4) }
                                }
                                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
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
    return t(visaName(visa.country.visa.kind)) + "." + (if (visa.fit == Fit.LIMITED) " " + t(R.string.fit_limited) + "." else "") + by to tone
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

@Composable private fun SuggestionCard(item: Suggestion, wish: Wish, best: Boolean, on: Boolean, more: Boolean, toggle: (String) -> Unit, setFare: (Long?) -> Unit) {
    val stage = stage()
    val context = LocalContext.current
    var pricing by rememberSaveable { mutableStateOf(false) }
    var all by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Card(Modifier.padding(horizontal = 20.dp, vertical = 10.dp).animateContentSize(), padding = 0.dp, gap = 0.dp) {
        Box(Modifier.fillMaxWidth().heightIn(min = if (best) 270.dp else 184.dp).clickable(role = Role.Button) { stage.nav.open(Page.OfGuide(item.guide.id)) }) {
            Cover(item.guide, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(shade))
            if (best) Tag(t(R.string.disc_best_fit), Modifier.padding(14.dp), Icons.Rounded.Star, scheme.tertiaryContainer, scheme.onTertiaryContainer)
            Column(Modifier.align(Alignment.BottomStart).caption(if (best) 60.dp else 32.dp).padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
                Text(item.guide.label(), color = Color.White, style = if (best) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium)
                Text((flag(item.country.iso) + " " + item.country.label()).trim(), color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            visaLine(item).let { (text, tone) -> Reason(text, tone) }
            item.advice?.let { Reason(adviceText(it), Tone.ERROR) }
            seasonLine(item, wish).let { (text, tone) -> Reason(text, tone) }
            moneyLine(item)?.let { (text, tone) -> Reason(text, tone) }
            if (item.far) Reason(t(R.string.far_away, distance(item.km)), Tone.WARN)
            if (all) {
                if (wish.themes.isNotEmpty()) Reason(if (item.themes.isEmpty()) t(R.string.no_match) else t(R.string.matches, item.themes.map { t(themeName(it)) }.joinToString(", ")), if (item.themes.size == wish.themes.size) Tone.GOOD else if (item.themes.isEmpty()) Tone.WARN else Tone.INFO)
                if (item.also.isNotEmpty()) Hint(t(R.string.also_there, item.also.map { it.label() }.joinToString(", ")))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    if (item.visa != null) SoftButton(t(R.string.entry_rules)) { stage.nav.open(Page.OfCountry(item.country.id)) }
                    if (item.country.id != HOME_COUNTRY) SoftButton(if (item.fare == null) t(R.string.fares) else t(R.string.fare_each, taka(item.fare)), icon = Icons.Rounded.Flight) { pricing = true }
                    Chip(t(R.string.compare), on, enabled = on || more) { toggle(item.country.id) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button({ stage.nav.open(Page.NewTrip(item.guide.place, null, wish.from, wish.to, wish.adults, wish.children, wish.budget, wish.otherPassports)) }, Modifier.heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium) { Text(t(R.string.plan_this)) }
                Spacer(Modifier.weight(1f))
                TextButton({ all = !all }) { Text(t(if (all) R.string.show_less else R.string.disc_more_about)); Icon(if (all) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) }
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
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items.forEach { item -> Column(Modifier.width(158.dp)) { Cover(item.guide, Modifier.fillMaxWidth().height(104.dp).clip(MaterialTheme.shapes.small)); Strong(item.guide.label(), Modifier.padding(top = 6.dp)); Hint(item.country.label()) } } }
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
