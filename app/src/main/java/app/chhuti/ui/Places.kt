package app.chhuti.ui

import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import java.time.LocalDate

/** One picture in a [PhotoHeader]. */
internal class Face(val key: String, val name: String, val picture: @Composable (Modifier) -> Unit)

/** Pictures to swipe through at the head of a page. The page's own ground rises over their foot like a sheet. */
@Composable internal fun PhotoHeader(title: String, line: String, faces: List<Face>, back: () -> Unit, height: Dp = 440.dp, tags: (@Composable () -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val pager = rememberPagerState { faces.size }
    val screen = LocalConfiguration.current.screenHeightDp.dp
    Box(Modifier.fillMaxWidth().heightIn(min = minOf(height, screen * 0.62f))) {
        HorizontalPager(pager, Modifier.matchParentSize(), key = { faces[it].key }) { i ->
            val said = t(R.string.disc_photo_of, i + 1, faces.size, faces[i].name)
            faces[i].picture(Modifier.fillMaxSize().then(if (faces.size > 1) Modifier.semantics { contentDescription = said } else Modifier))
        }
        Box(Modifier.matchParentSize().background(shade))
        Row(Modifier.statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), onClick = back)
            Spacer(Modifier.weight(1f))
            actions()
        }
        Column(Modifier.align(Alignment.BottomStart).statusBarsPadding().caption(76.dp).padding(start = 20.dp, end = 20.dp, bottom = 44.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (faces.size > 1) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Dots(pager.currentPage, faces.size)
                if (pager.currentPage > 0) Text(faces[pager.currentPage].name, Modifier.weight(1f).clearAndSetSemantics {}, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(title, Modifier.semantics { heading() }, color = Color.White, style = MaterialTheme.typography.displaySmall)
            if (line.isNotBlank()) Text(line, color = Color.White, style = MaterialTheme.typography.bodyLarge)
            if (tags != null) Box(Modifier.padding(top = 6.dp)) { tags() }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(26.dp).background(MaterialTheme.colorScheme.background, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)))
    }
}

/** A city's cover, then its places that have a photo of their own. */
@Composable internal fun facesOf(guide: Guide): List<Face> {
    val gallery = stage().content.gallery
    val bengali = bengali()
    return remember(guide, gallery, bengali) {
        listOf(Face(guide.id, if (bengali) guide.nameBn else guide.name) { Cover(guide, it) }) +
            guide.places.mapNotNull { point -> gallery.place("${guide.id}/${point.id}")?.let { shot -> Face(point.id, if (bengali) point.nameBn else point.name) { Photo(shot, null, it) { KindTile(point.kind, point.name) } } } }.take(7)
    }
}

/** "Nov–Mar". Months that follow each other over New Year stay together. */
internal fun monthRuns(months: List<Int>): List<Pair<Int, Int>> {
    val set = months.filter { it in 1..12 }.toSet()
    if (set.size == 12) return listOf(1 to 12)
    fun before(m: Int) = if (m == 1) 12 else m - 1
    fun after(m: Int) = if (m == 12) 1 else m + 1
    return set.filter { before(it) !in set }.sorted().map { first -> var last = first; while (after(last) in set) last = after(last); first to last }
}
@Composable internal fun bestTime(months: List<Int>): String = monthRuns(months).let { runs ->
    if (runs == listOf(1 to 12)) t(R.string.disc_all_year)
    else runs.map { (from, to) -> if (from == to) monthName(from, true) else monthName(from, true) + "–" + monthName(to, true) }.joinToString(", ")
}

/** A question in small words and its answer in larger ones. */
@Composable internal fun Fact(icon: ImageVector, label: String, value: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Row(modifier.clip(MaterialTheme.shapes.small).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).heightIn(min = 48.dp).padding(4.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(38.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
        Column(Modifier.weight(1f)) { Hint(label); Text(value, style = MaterialTheme.typography.titleSmall) }
    }
}

/** Facts two by two, or below each other when the text is large. */
@Composable internal fun Facts(vararg facts: @Composable (Modifier) -> Unit) = Card(padding = 10.dp, gap = 6.dp) {
    val across = LocalConfiguration.current.run { if (screenWidthDp / fontScale < 300) 1 else 2 }
    facts.toList().chunked(across).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { it(Modifier.weight(1f)) }; repeat(across - row.size) { Spacer(Modifier.weight(1f)) } } }
}

@Composable private fun QuickFacts(guide: Guide, modifier: Modifier) {
    val stage = stage()
    val rules = stage.content.country(guide.country)
    val (forecast) = rememberForecast(guide.place)
    val today = LocalDate.now()
    val now = forecast?.let { it.days.find { day -> day.date == Dates.format(LocalDate.now(it.zone)) } }
    val usual = stage.content.climate[guide.id]
    Box(modifier) {
        Facts(
            { Fact(Icons.Rounded.Schedule, t(R.string.disc_fact_days), many(R.plurals.days, guide.days), it) },
            { Fact(Icons.Rounded.EventAvailable, t(R.string.disc_fact_best), bestTime(guide.bestMonths), it) },
            { m -> if (guide.country == HOME_COUNTRY) Fact(Icons.Rounded.Home, t(R.string.disc_fact_visa), t(R.string.home_country), m)
                else Fact(Icons.Rounded.Badge, t(R.string.disc_fact_visa), if (rules == null) t(R.string.disc_not_checked) else t(visaName(rules.visa.kind)) + if (rules.visa.status == "open") "" else " · " + t(R.string.disc_visa_limited), m) { stage.nav.open(Page.OfCountry(guide.country)) } },
            { m -> if (now != null) Fact(skyIcon(now.code), t(R.string.disc_fact_today), num(now.high) + "° · " + t(skyName(now.code)), m)
                else if (usual != null) Fact(Icons.Rounded.WbSunny, t(R.string.disc_fact_usual, monthName(today.monthValue)), num(usual.high[today.monthValue - 1]) + "° · " + many(R.plurals.rainy_days, usual.rain[today.monthValue - 1]), m) },
        )
    }
}

/** Astra first, by hand next to it. */
@Composable internal fun PlanBar(byHand: () -> Unit, astra: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val inRow = LocalConfiguration.current.run { screenWidthDp / fontScale >= 270 }
            FlowRow(Modifier.navigationBarsPadding().fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), maxItemsInEachRow = if (inRow) 2 else 1, itemVerticalAlignment = Alignment.CenterVertically) {
                Surface(astra, (if (inRow) Modifier.weight(1f) else Modifier.fillMaxWidth()).auroraEdge(CircleShape, 2.dp), shape = CircleShape, color = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.heightIn(min = 54.dp).padding(start = 9.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Orb(36.dp)
                        Text(t(R.string.disc_with_astra), style = MaterialTheme.typography.titleSmall)
                    }
                }
                TextButton(byHand, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 12.dp)) { Text(t(R.string.disc_by_hand)) }
            }
        }
    }
}

@Composable internal fun GuidePage(id: String) {
    val stage = stage()
    val guide = stage.atlas.guide(id)
    if (guide == null) { LaunchedEffect(Unit) { stage.nav.back() }; return }
    val country = stage.atlas.country(guide.country)
    var adding by rememberSaveable { mutableStateOf<Place?>(null) }
    val bengali = bengali()
    val dishes = stage.content.gallery.food(guide.country)
    // Something that decides whether to go at all comes first, everything else before the entry rules.
    fun LazyListScope.note() {
        val note = guide.note ?: return
        item { Banner(if (bengali()) guide.noteBn ?: note else note, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), if (guide.state == null) Tone.WARN else Tone.ERROR, t(guide.state?.let(::stateName) ?: R.string.before_you_go)) }
    }
    Scaffold(bottomBar = { PlanBar({ stage.nav.open(Page.NewTrip(guide.place)) }) { stage.nav.open(Page.Dream(guide.place)) } }) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(bottom = inside.calculateBottomPadding()), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                PhotoHeader(guide.label(), listOfNotNull(country?.let { (flag(it.iso) + " " + it.label()).trim() }, guide.line()).joinToString("\n"), facesOf(guide), stage.nav::back) { SaveRound(guide.place, guide.label()) }
            }
            if (guide.state != null) note()
            item { QuickFacts(guide, Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) }
            item {
                FlowRow(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    guide.themes.forEach { Tag(t(themeName(it)), icon = themeIcon(it)) }
                }
            }
            item {
                Rail(t(R.string.disc_dont_miss), Modifier.padding(top = 8.dp)) {
                    items(guide.places.take(4), key = { it.id }) { point ->
                        val place = guide.stop(point)
                        PhotoCard(point.label(), Modifier.width(228.dp).height(tall(290.dp)), t(kindName(point.kind)) + " · " + duration(point.minutes), picture = { PlacePhoto(place, it) }, top = {
                            Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { SaveRound(place, point.label()); RoundButton(Icons.Rounded.Add, t(R.string.add_named, point.label())) { adding = place } }
                        }) { stage.nav.open(Page.OfPlace(place)) }
                    }
                }
            }
            if (guide.places.size > 4) item { Section(t(R.string.disc_more_places), Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp)) }
            items(guide.places.drop(4), key = { it.id }) { point -> PlaceRow(guide.stop(point), point, Modifier.padding(horizontal = 20.dp)) { adding = guide.stop(point) } }
            item {
                Block(t(R.string.food)) {
                    Text((if (bengali) guide.foodBn else guide.food).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyLarge)
                    (if (bengali) guide.halalBn else guide.halal)?.let { Aside(Icons.Rounded.RamenDining, t(R.string.disc_halal), it) }
                }
            }
            if (dishes.isNotEmpty()) item { LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(dishes, key = { it.id }) { DishCard(it) } } }
            item { Block(t(R.string.when_to_go)) { Text(if (bengali) guide.seasonBn else guide.season, style = MaterialTheme.typography.bodyLarge); stage.content.climate[guide.id]?.let { ClimateChart(it, guide.bestMonths) } } }
            if (guide.state == null) note()
            if (country != null) {
                item { EntryCard(country, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
                item { Block(t(R.string.good_to_know)) { FactList(country) } }
            }
            item { PhotoCredits(Modifier.padding(horizontal = 20.dp)) { bn -> listOf(guide.shown(stage.content, bn)) + guide.places.map { guide.shown(it, stage.content, bn) } + dishes.map { it.shown(bn) } } }
        }
    }
    adding?.let { AddToTrip(it) { adding = null } }
}

@Composable private fun PlaceRow(place: Place, point: GuidePlace, modifier: Modifier, add: () -> Unit) {
    val stage = stage()
    val kept = isSaved(place)
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { stage.nav.open(Page.OfPlace(place)) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PlacePhoto(place, Modifier.size(68.dp).clip(MaterialTheme.shapes.small), 330)
            Column(Modifier.weight(1f)) {
                Text(point.label(), style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Hint(t(kindName(point.kind)) + " · " + duration(point.minutes))
            }
        }
        val buttons = @Composable {
            IconButton({ stage.book.toggleSaved(place) }) { Icon(if (kept) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, t(if (kept) R.string.remove_saved else R.string.save_named, point.label()), tint = if (kept) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
            IconButton(add) { Icon(Icons.Rounded.AddCircle, t(R.string.add_named, point.label()), tint = MaterialTheme.colorScheme.primary) }
        }
        if (LocalConfiguration.current.fontScale > 1.4f) Column { buttons() } else buttons()
    }
}

/** A remark worth stopping at, next to the running text. */
@Composable internal fun Aside(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.medium).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Column(Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.titleSmall)
            Text(text, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@StringRes internal fun kindName(kind: String) = when (kind) {
    "beach" -> R.string.disc_kind_beach; "island" -> R.string.disc_kind_island; "viewpoint" -> R.string.disc_kind_viewpoint; "park" -> R.string.disc_kind_park; "nature" -> R.string.disc_kind_nature
    "mosque" -> R.string.disc_kind_mosque; "temple" -> R.string.disc_kind_temple; "church" -> R.string.disc_kind_church; "museum" -> R.string.disc_kind_museum; "palace" -> R.string.disc_kind_palace
    "fort" -> R.string.disc_kind_fort; "ruins" -> R.string.disc_kind_ruins; "market" -> R.string.disc_kind_market; "mall" -> R.string.disc_kind_mall; "street" -> R.string.disc_kind_street
    "square" -> R.string.disc_kind_square; "themepark" -> R.string.disc_kind_themepark; "zoo" -> R.string.disc_kind_zoo; "lake" -> R.string.disc_kind_lake; "waterfall" -> R.string.disc_kind_waterfall
    "cafe" -> R.string.disc_kind_cafe; "activity" -> R.string.disc_kind_activity; "tower" -> R.string.disc_kind_tower; "bridge" -> R.string.disc_kind_bridge; "landmark" -> R.string.disc_kind_landmark; else -> R.string.disc_kind_place
}

@Composable internal fun BottomAction(text: String, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Column { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant); BigButton(text, Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), enabled, icon = icon, onClick = onClick) }
    }
}

@Composable internal fun Block(title: String, body: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Section(title); body() }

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
    Facts(
        { Fact(Icons.Rounded.Payments, t(R.string.fact_money), facts.currency, it) },
        { Fact(Icons.Rounded.Call, t(R.string.fact_calling), num(facts.callingCode), it) },
        { Fact(Icons.Rounded.ElectricalServices, t(R.string.fact_plugs), t(R.string.fact_plugs_value, facts.plugs, num(facts.volts)), it) },
        { Fact(Icons.Rounded.DirectionsCar, t(R.string.fact_driving), t(if (facts.drivesOn == "left") R.string.disc_left else R.string.disc_right), it) },
    )
    if (facts.drivesOn != "left") Hint(t(R.string.fact_right))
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
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            for (m in 1..12) {
                val on = m == month
                val good = m in best
                val words = said(m)
                // The best months stand on one green band. The chosen one is drawn in full colour.
                val shape = RoundedCornerShape(if (m - 1 in best && m > 1) 0.dp else 14.dp, if (m + 1 in best && m < 12) 0.dp else 14.dp, if (m + 1 in best && m < 12) 0.dp else 14.dp, if (m - 1 in best && m > 1) 0.dp else 14.dp)
                Column(Modifier.weight(1f).clip(shape).background(if (good) scheme.secondaryContainer else Color.Transparent)
                    .clickable(role = Role.Button) { month = m }.clearAndSetSemantics { contentDescription = words; selected = on }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.height(92.dp).padding(top = 10.dp)) {
                        val top = (high - weather.high[m - 1]) / span * 70
                        val tall = ((weather.high[m - 1] - weather.low[m - 1]) / span * 70).coerceAtLeast(10f)
                        Box(Modifier.padding(top = top.dp).width(10.dp).height(tall.dp).alpha(if (on) 1f else 0.42f).background(Brush.verticalGradient(listOf(scheme.primary, scheme.tertiary)), CircleShape))
                    }
                    Box(Modifier.height(40.dp), Alignment.BottomCenter) {
                        Box(Modifier.width(10.dp).height((weather.rain[m - 1] / wettest * 36).coerceAtLeast(3f).dp).alpha(if (on) 1f else 0.42f).background(scheme.secondary, RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)))
                    }
                    Text(if (tight) num(m) else monthName(m, short = true).take(3), Modifier.padding(top = 6.dp, bottom = 3.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
                        color = if (good) scheme.onSecondaryContainer else scheme.onSurfaceVariant, fontWeight = if (on || good) FontWeight.Bold else FontWeight.Normal)
                    Box(Modifier.padding(bottom = 8.dp).size(5.dp).background(if (on) scheme.primary else Color.Transparent, CircleShape))
                }
            }
        }
        Hint(t(R.string.disc_climate_key))
    }
}

@Composable internal fun RoutePage(id: String) {
    val stage = stage()
    val route = stage.atlas.route(id)
    if (route == null) { LaunchedEffect(Unit) { stage.nav.back() }; return }
    val guides = route.guides.mapNotNull(stage.atlas::guide)
    Scaffold(bottomBar = { BottomAction(t(R.string.plan_route), Icons.Rounded.Luggage) { stage.nav.open(Page.NewTrip(guides.first().place, route.id)) } }) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(bottom = inside.calculateBottomPadding()), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                val own = stage.content.credits.containsKey(route.id)
                PhotoHeader(route.label(), route.line(), (if (own) listOf(Face(route.id, route.label()) { RouteCover(route, it) }) else emptyList()) + guides.map { guide -> Face(guide.id, guide.label()) { Cover(guide, it) } }, stage.nav::back)
            }
            item {
                Card(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tag(many(R.plurals.days_or_more, route.days), icon = Icons.Rounded.Schedule)
                        Tag(t(transportName(route.mode)), icon = transportIcon(route.mode))
                    }
                    RouteLine(guides.map { it.label() }, Modifier.padding(top = 6.dp))
                }
            }
            itemsIndexed(guides, key = { _, guide -> guide.id }) { i, guide ->
                PhotoCard(num(i + 1) + ". " + guide.label(), Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).height(tall(218.dp)), guide.line() + "\n" + guide.places.take(3).map { it.label() }.joinToString(" · "), big = true, picture = { Cover(guide, it) }) { stage.nav.open(Page.OfGuide(guide.id)) }
            }
            stage.atlas.country(guides.firstOrNull()?.country)?.let { country -> item { EntryCard(country, Modifier.padding(20.dp, 8.dp)) } }
            item { PhotoCredits(Modifier.padding(horizontal = 20.dp)) { bn -> listOf(Shown(if (bn) route.nameBn else route.name, route.id)) + guides.map { it.shown(stage.content, bn) } } }
        }
    }
}

// Entry rules

@Composable internal fun CountryPage(id: String, tripId: String?) {
    val stage = stage()
    val changed = t(R.string.destination_changed)
    val country = stage.atlas.country(id)
    val rules = stage.content.country(id)
    val view = tripId?.let { tripView(it) }
    val name = country?.label() ?: rules?.label()
    if (name == null) { LaunchedEffect(Unit) { stage.nav.back() }; return }
    val dishes = stage.content.gallery.food(id)
    val words = t(R.string.disc_trip_to, name)
    val columns = columns()
    val bottom: (@Composable () -> Unit)? = when {
        view == null -> { { PlanBar({ stage.nav.open(Page.NewTrip(country?.guides?.firstOrNull()?.place ?: Place(rules?.hub ?: name, name, 0.0, 0.0, id))) }) { stage.nav.open(Page.Dream(words = words)) } } }
        view.canEdit && view.rules?.id != id -> { { BottomAction(t(R.string.choose_for_trip)) {
            view.edit(changed) { it.chooseDestination(id, stage.atlas) }
            // This page isn't one of the trip's own, so it goes first.
            stage.nav.back()
            stage.nav.leave(view.id)
            stage.nav.open(Page.OfTrip(view.id))
        } } }
        else -> null
    }
    Scaffold(bottomBar = { bottom?.invoke() }) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(bottom = inside.calculateBottomPadding()), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "head") {
                val faces = if (country == null) listOf(Face(id, name) { Cover(null, id, listOf("city"), it) })
                    else listOfNotNull(stage.content.gallery.country(id)?.let { Face("country", name) { m -> CountryCover(country, m) } }) + country.guides.map { guide -> Face(guide.id, guide.label()) { Cover(guide, it) } }.take(7)
                PhotoHeader((country?.let { flag(it.iso) }.orEmpty() + " " + name).trim(), "", faces, stage.nav::back, 380.dp, { VisaTag(id, full = true) })
            }
            item(key = "rules") { EntryRules(id, rules, view, Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
            item(key = "doors") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    WayIn(Icons.Rounded.DocumentScanner, t(R.string.disc_reader), t(R.string.disc_reader_text), true) { stage.nav.open(Page.Reader(id)) }
                    if (id != HOME_COUNTRY) WayIn(Icons.Rounded.RecordVoiceOver, t(R.string.disc_phrases), t(R.string.disc_phrases_text)) { stage.nav.open(Page.Phrases(id)) }
                }
            }
            if (country != null) {
                item(key = "cities") { Section(t(R.string.disc_cities), Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp)) }
                if (country.guides.size == 1) item(key = "city") { GuideCard(country.guides.single(), Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), 240.dp, true) }
                else grid(country.guides, columns, { it.id }) { guide, modifier -> GuideCard(guide, modifier, inCountry = true) }
                items(country.routes.filter { it in stage.atlas.routes }, key = { "route" + it.id }) { RouteCard(it, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) }
                if (dishes.isNotEmpty()) item(key = "food") { Rail(t(R.string.disc_dishes), Modifier.padding(top = 14.dp)) { items(dishes, key = { it.id }) { DishCard(it) } } }
                item(key = "facts") { Block(t(R.string.good_to_know)) { FactList(country) } }
                item(key = "credits") { PhotoCredits(Modifier.padding(horizontal = 20.dp)) { bn -> listOf(country.shown(stage.content, bn)) + country.guides.map { it.shown(stage.content, bn) } + dishes.map { it.shown(bn) } } }
            }
        }
    }
}

/** A tool that helps in this country. In Astra's colours when it is her work. */
@Composable private fun WayIn(icon: ImageVector, title: String, text: String, astra: Boolean = false, onClick: () -> Unit) = Card(if (astra) Modifier.auroraEdge() else Modifier, onClick) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(46.dp).background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small), Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        Column(Modifier.weight(1f)) { Strong(title); Hint(text) }
        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The reviewed rules. What decides about going is always in view: the kind of visa, warnings, stay, cost and whether
 * something could not be confirmed. The details open with one tap, and is open from the start when somebody comes from their trip.
 */
@Composable private fun EntryRules(id: String, rules: CountryFile?, view: TripView?, modifier: Modifier) = Column(modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    if (rules == null) {
        if (id == HOME_COUNTRY) Banner(t(R.string.home_country), tone = Tone.GOOD) else Banner(t(R.string.no_rules_text), tone = Tone.WARN, title = t(R.string.no_rules_yet))
        AdviceCard(id)
        return@Column
    }
    var all by rememberSaveable { mutableStateOf(view != null) }
    if (view != null) Verdict(view, rules)
    if (rules.visa.status != "open" && rules.visa.statusNote.isNotBlank()) Banner(rules.visa.statusNote, tone = if (rules.visa.status == "suspended") Tone.ERROR else Tone.WARN)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(rules.visa.headline, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text(rules.visa.summary)
        Hint(t(R.string.rules_for, rules.passport) + "\n" + t(R.string.checked_on, longDate(rules.checkedOn)))
    }
    RulesOld(rules)
    val fee = rules.visa.fee
    val warned = stage().content.advice?.countries?.get(id)?.levels.orEmpty().isNotEmpty()
    if (warned) AdviceCard(id)
    if (!all) {
        @Composable fun sure(text: String, confirmed: Boolean) = if (confirmed) text else text + "\n" + t(R.string.not_confirmed)
        Facts(
            { Fact(Icons.Rounded.EventAvailable, t(R.string.stay_length), rules.visa.stayDays?.let { sure(many(R.plurals.days, it), rules.visa.stayConfirmed) } ?: t(R.string.not_published), it) },
            { Fact(Icons.Rounded.Payments, fee.label.ifBlank { t(R.string.cost) }, (fee.amount?.let { sure(if (it == 0.0) t(R.string.free) else num(plainAmount(it)) + " " + fee.currency, fee.confirmed) } ?: t(R.string.not_published)) + if (rules.visa.extraFees.isEmpty() && fee.laterFeeBdt == null) "" else "\n" + t(R.string.disc_more_fees), it) },
        )
        // What nobody could confirm is never only behind the button.
        if (rules.unconfirmed.isNotEmpty()) Banner(many(R.plurals.disc_open_points, rules.unconfirmed.size), tone = Tone.WARN)
    }
    SoftButton(t(if (all) R.string.disc_rules_less else R.string.disc_rules_all), Modifier.fillMaxWidth(), icon = if (all) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore) { all = !all }
    if (!all) return@Column
    if (!warned) AdviceCard(id)
    Rule(t(R.string.stay_length), rules.visa.stayDays?.let { many(R.plurals.days, it) } ?: t(R.string.not_published), rules.visa.stayNote, rules.visa.stayConfirmed)
    Fees(rules, view)
    if (rules.unconfirmed.isNotEmpty()) Card(color = MaterialTheme.colorScheme.tertiaryContainer) {
        Strong(t(R.string.could_not_confirm))
        rules.unconfirmed.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
    }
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
    Section(t(R.string.sources_checked, longDate(rules.checkedOn)))
    rules.sources.forEach { source -> WebLink(source.title + " (" + shortDate(source.checkedOn) + ")", source.url) }
    Hint(t(R.string.rules_disclaimer))
}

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
