package app.chhuti.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.time.LocalDate

/** A wide picture with a title on it, and the back button over it. */
@Composable internal fun Hero(title: String, line: String, back: () -> Unit, cover: @Composable (Modifier) -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Box(Modifier.fillMaxWidth().heightIn(min = 330.dp).clip(RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp))) {
        cover(Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(shade))
        Row(Modifier.statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), onClick = back)
            Spacer(Modifier.weight(1f))
            actions()
        }
        Column(Modifier.align(Alignment.BottomStart).statusBarsPadding().caption(76.dp).padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            Text(title, Modifier.semantics { heading() }, color = Color.White, style = MaterialTheme.typography.displaySmall)
            Text(line, color = Color.White, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable internal fun GuidePage(id: String) {
    val stage = stage()
    val guide = stage.atlas.guide(id)
    if (guide == null) { LaunchedEffect(Unit) { stage.nav.back() }; return }
    val country = stage.atlas.country(guide.country)
    val shelf by stage.book.view.collectAsState()
    val saved = (shelf as? Shelf.Open)?.state?.saved.orEmpty()
    var adding by rememberSaveable { mutableStateOf<Place?>(null) }
    // Something that decides whether to go at all comes first, everything else before the entry rules.
    fun LazyListScope.note() {
        val note = guide.note ?: return
        item { Banner(if (bengali()) guide.noteBn ?: note else note, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), if (guide.state == null) Tone.WARN else Tone.ERROR, t(guide.state?.let(::stateName) ?: R.string.before_you_go)) }
    }
    Scaffold(bottomBar = { BottomAction(t(R.string.plan_here), Icons.Rounded.Luggage) { stage.nav.open(Page.NewTrip(guide.place)) } }) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(bottom = inside.calculateBottomPadding()), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Hero(guide.label(), guide.line(), stage.nav::back, { Cover(guide, it) }) {
                    val kept = saved.any { it.sameAs(guide.place) }
                    RoundButton(if (kept) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, t(if (kept) R.string.remove_saved else R.string.save_named, guide.label())) { stage.book.toggleSaved(guide.place) }
                }
            }
            item {
                FlowRow(Modifier.padding(20.dp, 16.dp, 20.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (country != null) Tag(flag(country.iso) + "  " + country.label())
                    Tag(many(R.plurals.days, guide.days), icon = Icons.Rounded.Schedule)
                    guide.themes.take(3).forEach { Tag(t(themeName(it)), icon = themeIcon(it)) }
                }
            }
            if (guide.state != null) note()
            item { Block(t(R.string.when_to_go)) { Text(if (bengali()) guide.seasonBn else guide.season); stage.content.climate[guide.id]?.let { ClimateChart(it, guide.bestMonths) } } }
            item { Section(t(R.string.places), Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp)) }
            items(guide.places, key = { it.id }) { point ->
                val place = guide.stop(point)
                val kept = saved.any { it.sameAs(place) }
                Row(Modifier.padding(horizontal = 20.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(kindIcon(point.kind), null, Modifier.padding(top = 2.dp).size(24.dp), tint = MaterialTheme.colorScheme.secondary)
                    Column(Modifier.weight(1f)) {
                        Text(point.label(), style = MaterialTheme.typography.titleSmall)
                        Text(if (bengali()) point.tipBn else point.tip, style = MaterialTheme.typography.bodySmall)
                        Hint(t(R.string.about_time, duration(point.minutes)))
                    }
                    IconButton({ stage.book.toggleSaved(place) }) { Icon(if (kept) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, t(if (kept) R.string.remove_saved else R.string.save_named, point.label())) }
                    IconButton({ adding = place }) { Icon(Icons.Rounded.Add, t(R.string.add_named, point.label())) }
                }
            }
            item {
                Block(t(R.string.food)) {
                    Text(if (bengali()) guide.foodBn else guide.food)
                    (if (bengali()) guide.halalBn else guide.halal)?.let { Text(it, fontWeight = FontWeight.Medium) }
                }
            }
            if (guide.state == null) note()
            if (country != null) {
                item { EntryCard(country, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
                item { Block(t(R.string.good_to_know)) { FactList(country) } }
            }
            stage.content.credits[guide.id]?.let { credit -> item { PhotoCredit(credit, Modifier.padding(horizontal = 20.dp)) } }
        }
    }
    adding?.let { AddToTrip(it) { adding = null } }
}

@Composable internal fun BottomAction(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant); BigButton(text, Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), enabled, icon = icon, onClick = onClick) }
    }
}

@Composable private fun Block(title: String, body: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Section(title); body() }

@Composable internal fun PhotoCredit(credit: Credit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Hint(t(R.string.photo_by, credit.artist, credit.license), modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { context.openPage(credit.source) }.heightIn(min = 44.dp).padding(vertical = 8.dp))
}

/** The short version of a country's entry rules, wherever a place in it is shown. */
@Composable internal fun EntryCard(country: DestinationFile, modifier: Modifier = Modifier, trip: String? = null) {
    val stage = stage()
    val rules = stage.content.country(country.id)
    if (country.id == "bangladesh") return
    Card(modifier, { stage.nav.open(Page.OfCountry(country.id, trip)) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Badge, null, tint = MaterialTheme.colorScheme.secondary)
            Column(Modifier.weight(1f)) {
                Hint(t(R.string.for_bd_passports))
                Strong(rules?.visa?.headline ?: t(R.string.no_rules_yet))
                if (rules != null) Hint(t(R.string.checked_on, longDate(rules.checkedOn)))
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun stateName(state: String) = if (state == "closed") R.string.closed_now else R.string.advised_against

@Composable internal fun adviceText(advice: TravelAdvice): String = t(when {
    "avoid_all_travel_to_whole_country" in advice.levels -> R.string.advice_all
    "avoid_all_but_essential_travel_to_whole_country" in advice.levels -> R.string.advice_essential
    "avoid_all_travel_to_parts" in advice.levels -> R.string.advice_parts_all
    "avoid_all_but_essential_travel_to_parts" in advice.levels -> R.string.advice_parts_essential
    else -> R.string.advice_none
})

/** The official warning level for a country with its date, and the way to the current one. */
@Composable internal fun AdviceCard(country: String, modifier: Modifier = Modifier) {
    val file = stage().content.advice ?: return
    val advice = file.countries[country] ?: return
    Card(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(if (advice.levels.isEmpty()) Icons.Rounded.HealthAndSafety else Icons.Rounded.WarningAmber, null, tint = if (advice.levels.isEmpty()) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Hint(t(R.string.advice_title))
                Text(adviceText(advice))
                Hint(t(R.string.advice_about, longDate(file.checkedOn)))
            }
        }
        WebLink(t(R.string.advice_open), advice.url)
    }
}

@Composable internal fun FactList(country: DestinationFile) {
    val facts = country.facts
    Rows(Modifier,
        { Line(t(R.string.fact_money), detail = facts.currency, icon = Icons.Rounded.Payments) },
        { Line(t(R.string.fact_plugs), detail = t(R.string.fact_plugs_value, facts.plugs, num(facts.volts)), icon = Icons.Rounded.ElectricalServices) },
        { Line(t(R.string.fact_calling), detail = num(facts.callingCode), icon = Icons.Rounded.Call) },
        { Line(t(R.string.fact_driving), detail = t(if (facts.drivesOn == "left") R.string.fact_left else R.string.fact_right), icon = Icons.Rounded.DirectionsCar) },
    )
    Section(t(R.string.emergency))
    Emergency(facts)
}

/**
 * Twelve months in two small charts with the same months below: how warm it gets, and how many days it rains.
 * Touching a month says its numbers. A screen reader hears each month in full.
 */
@Composable internal fun ClimateChart(weather: MonthlyWeather, best: List<Int>, start: Int = LocalDate.now().plusDays(21).monthValue) {
    var month by rememberSaveable { mutableIntStateOf(start) }
    val scheme = MaterialTheme.colorScheme
    val high = weather.high.max()
    val low = weather.low.min()
    val span = (high - low).coerceAtLeast(1).toFloat()
    val wettest = weather.rain.max().coerceAtLeast(12).toFloat()
    @Composable fun said(m: Int) = t(R.string.month_weather, monthName(m), weather.high[m - 1], weather.low[m - 1], many(R.plurals.rainy_days, weather.rain[m - 1]))
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(said(month), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
            IconButton({ month = if (month == 1) 12 else month - 1 }) { Icon(Icons.Rounded.ChevronLeft, t(R.string.earlier_month)) }
            IconButton({ month = if (month == 12) 1 else month + 1 }) { Icon(Icons.Rounded.ChevronRight, t(R.string.later_month)) }
        }
        val screen = LocalConfiguration.current
        val tight = screen.screenWidthDp / screen.fontScale < 350
        Row(Modifier.fillMaxWidth()) {
            for (m in 1..12) {
                val on = m == month
                val words = said(m)
                Column(Modifier.weight(1f).clip(MaterialTheme.shapes.extraSmall).background(if (on) scheme.surfaceContainerHigh else Color.Transparent)
                    .clickable(role = Role.Button) { month = m }.clearAndSetSemantics { contentDescription = words; selected = on }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.height(74.dp).padding(top = 6.dp)) {
                        val top = (high - weather.high[m - 1]) / span * 58
                        val tall = ((weather.high[m - 1] - weather.low[m - 1]) / span * 58).coerceAtLeast(6f)
                        Box(Modifier.padding(top = top.dp).width(8.dp).height(tall.dp).background(if (on) scheme.primary else scheme.primary.copy(alpha = 0.45f), RoundedCornerShape(4.dp)))
                    }
                    HorizontalDivider(color = scheme.outlineVariant)
                    Box(Modifier.height(48.dp), Alignment.BottomCenter) {
                        Box(Modifier.width(10.dp).height((weather.rain[m - 1] / wettest * 42).coerceAtLeast(2f).dp).background(if (on) scheme.secondary else scheme.secondary.copy(alpha = 0.45f), RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                    }
                    HorizontalDivider(color = scheme.outline)
                    Text(if (tight) num(m) else monthName(m, short = true).take(3), Modifier.padding(vertical = 5.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
                        color = if (m in best) scheme.onSurface else scheme.onSurfaceVariant, fontWeight = if (m in best) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        Hint(t(R.string.climate_key))
    }
}

@Composable internal fun RoutePage(id: String) {
    val stage = stage()
    val route = stage.atlas.route(id)
    if (route == null) { LaunchedEffect(Unit) { stage.nav.back() }; return }
    val guides = route.guides.mapNotNull(stage.atlas::guide)
    Scaffold(bottomBar = { BottomAction(t(R.string.plan_route), Icons.Rounded.Luggage) { stage.nav.open(Page.NewTrip(guides.first().place, route.id)) } }) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(bottom = inside.calculateBottomPadding()), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Hero(route.label(), route.line(), stage.nav::back, { RouteCover(route, it) }) }
            item {
                FlowRow(Modifier.padding(20.dp, 16.dp, 20.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tag(many(R.plurals.days_or_more, route.days), icon = Icons.Rounded.Schedule)
                    Tag(t(transportName(route.mode)), icon = transportIcon(route.mode))
                }
            }
            items(guides, key = { it.id }) { guide ->
                Card(Modifier.padding(horizontal = 20.dp, vertical = 7.dp), { stage.nav.open(Page.OfGuide(guide.id)) }, padding = 10.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Cover(guide, Modifier.size(84.dp).clip(MaterialTheme.shapes.small))
                        Column(Modifier.weight(1f)) {
                            Strong(guide.label())
                            Hint(guide.line())
                            Hint(guide.places.take(3).map { it.label() }.joinToString(" · "))
                        }
                    }
                }
            }
            stage.atlas.country(guides.firstOrNull()?.country)?.let { country -> item { EntryCard(country, Modifier.padding(20.dp, 8.dp)) } }
        }
    }
}

// Entry rules

@Composable internal fun CountryPage(id: String, tripId: String?) {
    val stage = stage()
    val context = LocalContext.current
    val country = stage.atlas.country(id)
    val rules = stage.content.country(id)
    val view = tripId?.let { tripView(it) }
    val name = country?.label() ?: rules?.label() ?: return
    Page(country?.let { flag(it.iso) + "  " + name } ?: name, stage.nav::back, bottom = {
        if (view == null) BigButton(t(R.string.plan_country, name), icon = Icons.Rounded.Luggage) { stage.nav.open(Page.NewTrip(country?.guides?.firstOrNull()?.place ?: Place(rules?.hub ?: name, name, 0.0, 0.0, id))) }
        else if (view.canEdit && view.rules?.id != id) BigButton(t(R.string.choose_for_trip)) {
            val chosen = t0(context, R.string.destination_changed)
            view.edit(chosen) { it.chooseDestination(id, stage.atlas) }
            // This page isn't one of the trip's own, so it goes first.
            stage.nav.back()
            stage.nav.leave(view.id)
            stage.nav.open(Page.OfTrip(view.id))
        }
    }) {
        if (rules == null) {
            if (id == "bangladesh") Banner(t(R.string.home_country), tone = Tone.GOOD) else Banner(t(R.string.no_rules_text), tone = Tone.WARN, title = t(R.string.no_rules_yet))
        } else {
            if (view != null) Verdict(view, rules)
            if (rules.visa.status != "open" && rules.visa.statusNote.isNotBlank()) Banner(rules.visa.statusNote, tone = if (rules.visa.status == "suspended") Tone.ERROR else Tone.WARN)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Tag(t(visaName(rules.visa.kind)), icon = Icons.Rounded.Badge, back = MaterialTheme.colorScheme.secondaryContainer, front = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(rules.visa.headline, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                Text(rules.visa.summary)
                Hint(t(R.string.rules_for, rules.passport))
            }
            RulesOld(rules)
            AdviceCard(id)
            Rule(t(R.string.stay_length), rules.visa.stayDays?.let { many(R.plurals.days, it) } ?: t(R.string.not_published), rules.visa.stayNote, rules.visa.stayConfirmed)
            Fees(rules, view)
            if (VisaEngine.needsApplication(rules)) {
                val time = rules.visa.processing
                Rule(t(R.string.processing), if (time.workingDaysMax <= 0) t(R.string.not_published) else if (time.workingDaysMin == time.workingDaysMax || time.workingDaysMin <= 0) many(R.plurals.working_days, time.workingDaysMax)
                    else t(R.string.working_days_range, time.workingDaysMin, time.workingDaysMax), time.note, time.confirmed)
                Rule(t(R.string.when_to_apply), null, rules.visa.applyLeadNote, true)
            }
            Card {
                Strong(t(R.string.how_to_apply))
                Text(rules.visa.applyHow)
                WebLink(t(R.string.official_page), rules.visa.applyUrl)
            }
            if (rules.arrival.isNotEmpty()) {
                Section(t(R.string.arrival_forms))
                rules.arrival.forEach { form ->
                    Card {
                        Strong(form.name)
                        form.openDays?.let { Hint(many(R.plurals.opens_before, it)) }
                        if (form.note.isNotBlank()) Text(form.note, style = MaterialTheme.typography.bodySmall)
                        if (!form.confirmed) Unsure()
                        WebLink(t(R.string.open_form), form.url)
                    }
                }
            }
            Section(t(R.string.documents))
            Card { rules.documents.forEach { document -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Text("•"); Column { Text(document.text); if (!document.confirmed) Unsure() } } } }
            if (rules.unconfirmed.isNotEmpty()) Card(color = MaterialTheme.colorScheme.tertiaryContainer) {
                Strong(t(R.string.could_not_confirm))
                rules.unconfirmed.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
            Section(t(R.string.sources_checked, longDate(rules.checkedOn)))
            rules.sources.forEach { source -> WebLink(source.title + " (" + shortDate(source.checkedOn) + ")", source.url) }
            Hint(t(R.string.rules_disclaimer))
        }
        if (rules == null) AdviceCard(id)
        if (country != null) {
            Section(t(R.string.guides))
            country.guides.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { pair.forEach { GuideCard(it, Modifier.weight(1f)) }; if (pair.size == 1) Spacer(Modifier.weight(1f)) }
            }
            country.routes.filter { it in stage.atlas.routes }.forEach { RouteCard(it, Modifier.fillMaxWidth()) }
            Section(t(R.string.good_to_know))
            FactList(country)
        }
    }
}

private fun t0(context: android.content.Context, id: Int) = context.getString(id)

@Composable private fun Unsure() = Hint(t(R.string.not_confirmed), color = MaterialTheme.colorScheme.tertiary)

@Composable private fun Rule(title: String, value: String?, note: String, confirmed: Boolean) = Card {
    Hint(title)
    if (value != null) Strong(value)
    if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall)
    if (!confirmed) Unsure()
}

@Composable internal fun RulesOld(rules: CountryFile) {
    if (VisaEngine.isOld(rules.checkedOn, LocalDate.now())) Banner(t(R.string.rules_old, longDate(rules.checkedOn)), tone = Tone.WARN)
}

@Composable private fun Fees(rules: CountryFile, view: TripView?) {
    val fee = rules.visa.fee
    Card {
        Hint(t(R.string.cost))
        val cost = view?.trip?.visaCost(rules, view.visits)
        if (cost?.taka != null && cost.charges.isNotEmpty()) Strong(t(R.string.for_group, taka(cost.taka)))
        FeeLine(fee.label, fee.amount, fee.currency, fee.confirmed)
        fee.childAmount?.let { Hint(t(R.string.for_child, if (it == 0.0) t(R.string.free) else num(plainAmount(it)) + " " + fee.currency)) }
        fee.approxBdtPerPerson?.let { Hint(t(R.string.about_each, taka(it.toLong()))) }
        fee.laterFeeBdt?.let { Hint(t(R.string.later_fee, taka(it.toLong()))) }
        if (fee.note.isNotBlank()) Text(fee.note, style = MaterialTheme.typography.bodySmall)
        rules.visa.extraFees.forEach { extra ->
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            FeeLine(extra.label, extra.amount, extra.currency, extra.confirmed, extra.perNight)
            if (extra.note.isNotBlank()) Text(extra.note, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (view != null && view.canEdit) {
        if (fee.laterFeeBdt != null) Switched(t(R.string.first_visit), view.trip.nepalFirstVisitThisYear) { on -> view.edit { it.copy(nepalFirstVisitThisYear = on) } }
        view.trip.visaCost(rules, view.visits)?.let { cost ->
            (listOf(fee.currency) + rules.visa.extraFees.map { it.currency }).filter { it != "BDT" && (it in cost.missingRates || it in view.trip.rates) }.distinct().forEach { code -> RateField(view, code) }
        }
    }
}

@Composable private fun FeeLine(label: String, amount: Double?, currency: String, confirmed: Boolean, perNight: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(1f))
        if (amount != null) Text(if (amount == 0.0) t(R.string.free) else (num(plainAmount(amount)) + " " + currency).let { if (perNight) t(R.string.per_night, it) else it }, style = MaterialTheme.typography.titleSmall)
    }
    if (amount == null) Hint(t(R.string.fee_unpublished), color = MaterialTheme.colorScheme.tertiary) else if (!confirmed) Unsure()
}

internal fun plainAmount(amount: Double): String = amount.toBigDecimal().stripTrailingZeros().toPlainString()

/** The rate this trip counts a currency at. */
@Composable internal fun RateField(view: TripView, code: String) {
    var text by rememberSaveable(code) { mutableStateOf(view.trip.rates[code].orEmpty()) }
    fun set(value: String) { text = value; if (value.isBlank() || Money.parse(value)?.signum() == 1) view.edit { trip -> trip.copy(rates = if (value.isBlank()) trip.rates - code else trip.rates + (code to value.asciiDigits().trim())) } }
    Input(t(R.string.rate_of, code), text, typing = Typing.NUMBER, limit = 14, error = if (text.isNotBlank() && Money.parse(text)?.signum() != 1) t(R.string.rate_wrong) else null) { set(it) }
    RateSource(code) { set(it) }
}

/** How this country's rules meet the trip's dates and money. */
@Composable internal fun Verdict(view: TripView, rules: CountryFile, modifier: Modifier = Modifier) {
    val result = remember(view, rules) { view.assess(rules) }
    Banner(verdictText(result), modifier, fitTone(result.fit), t(fitName(result.fit)))
}

/** What a total of visa fees leaves open. */
@Composable internal fun feeDoubt(cost: VisaCost): String? = when { cost.unknown -> t(R.string.fees_unpublished); !cost.confirmed -> t(R.string.fees_unconfirmed); else -> null }

/** Published processing times are often the shortest ones, so while there is still time this asks for a week more. */
@Composable internal fun applyText(result: Assessment, by: LocalDate): String =
    t(when { Issue.DEADLINE_PASSED in result.issues -> R.string.apply_by_passed; Issue.DEADLINE_CLOSE in result.issues -> R.string.apply_by; else -> R.string.apply_by_better }, longDate(Dates.format(by)))

@Composable internal fun verdictText(result: Assessment): String = if (result.fit == Fit.NOT_CHECKED) t(R.string.rules_other_passports) else buildList {
    val visa = result.country.visa
    result.applyBy?.let { add(applyText(result, it)) }
    if (Issue.NOT_OPEN_YET in result.issues) result.applyFrom?.let { add(t(R.string.apply_from, longDate(Dates.format(it)))) }
    if (result.applyBy == null && VisaEngine.needsApplication(result.country)) add(t(R.string.no_deadline_known))
    if (!VisaEngine.needsApplication(result.country)) add(t(if (visa.kind == "visa_free") R.string.no_application else R.string.at_border))
    if (Issue.STAY_TOO_LONG in result.issues) add(t(R.string.stay_exceeds, result.tripDays, visa.stayDays ?: 0))
    result.cost.taka?.let { if (it > 0) add(t(R.string.fees_total, taka(it))) }
    feeDoubt(result.cost)?.let { add(it) }
    if (result.unreviewed.isNotEmpty()) add(t(R.string.other_passports, result.unreviewed.joinToString { it.name }))
    result.passportUntil?.let { add(t(R.string.passport_until, longDate(Dates.format(it)))) }
}.joinToString(" ")
