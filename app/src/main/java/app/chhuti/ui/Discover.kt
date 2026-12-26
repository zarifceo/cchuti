package app.chhuti.ui

import android.animation.ValueAnimator
import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.random.Random

/** Parts of the world as people here talk about them. A country nobody sorted yet is still shown, with those far away. */
internal enum class Region(@StringRes val label: Int, private val isos: String) {
    SOUTH_ASIA(R.string.disc_region_south, "BD IN NP BT LK MV PK"),
    SOUTHEAST_ASIA(R.string.disc_region_southeast, "TH MY SG ID VN PH KH LA"),
    EAST_ASIA(R.string.disc_region_east, "JP KR CN TW"),
    MIDDLE_EAST(R.string.disc_region_middle, "SA AE QA OM TR AZ GE"),
    EUROPE(R.string.disc_region_europe, "FR DE GR IT NL ES CH GB"),
    FAR(R.string.disc_region_far, "EG MA US CA AU");

    companion object {
        fun known(iso: String) = entries.find { iso in it.isos.split(' ') }
        fun of(country: DestinationFile) = known(country.iso) ?: FAR
    }
}

/** Countries a Bangladeshi passport enters without arranging a visa first, by reviewed rules that are open and recent. */
internal fun easyEntry(content: Content, today: LocalDate): List<Pair<DestinationFile, CountryFile>> = content.atlas.countries.mapNotNull { country ->
    val rules = content.country(country.id) ?: return@mapNotNull null
    (country to rules).takeIf { rules.visa.kind in setOf("visa_free", "on_arrival") && rules.visa.status == "open" && !VisaEngine.isOld(rules.checkedOn, today) }
}

/** The city that stands for each mood. Every one appears once, and one with a real photo goes first. */
internal fun moodFaces(content: Content, month: Int): List<Pair<String, Guide>> {
    val used = mutableSetOf<String>()
    return themes.mapNotNull { theme ->
        content.atlas.guides.filter { theme in it.themes && it.state == null && it.id !in used }
            .minWithOrNull(compareBy({ !content.hasPhoto(it) }, { it.themes.indexOf(theme) }, { month !in it.bestMonths }, { it.id }))?.let { used += it.id; theme to it }
    }
}
internal fun Content.hasPhoto(guide: Guide) = guide.id in credits || gallery.guide(guide.id) != null

/** How many cards fit next to each other with the text at its present size. */
@Composable internal fun columns(): Int = LocalConfiguration.current.run { val room = screenWidthDp / fontScale; if (room < 240) 1 else if (room >= 600) 3 else 2 }

/** A card grows with the text on it. */
@Composable internal fun tall(height: Dp): Dp = height * LocalConfiguration.current.fontScale.coerceIn(1f, 1.7f)

/** Cards side by side in a list that scrolls. */
internal fun <T> LazyListScope.grid(list: List<T>, columns: Int, key: (T) -> Any, card: @Composable (T, Modifier) -> Unit) =
    items(list.chunked(columns), key = { row -> key(row.first()) }) { row ->
        Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { card(it, Modifier.weight(1f)) }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }

@Composable internal fun DiscoverTab() {
    val stage = stage()
    val atlas = stage.atlas
    var theme by rememberSaveable { mutableStateOf<String?>(null) }
    var region by rememberSaveable { mutableStateOf(Region.SOUTH_ASIA) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    // Somebody who looks today travels in some weeks.
    val month = today.plusDays(21).monthValue
    val chosen = theme
    if (chosen != null) { MoodList(chosen, month, { theme = it }) { theme = null }; return }

    val shelf by stage.book.view.collectAsState()
    val saved = (shelf as? Shelf.Open)?.state?.saved.orEmpty().size
    val day = today.toEpochDay()
    val season = remember(atlas, month) { atlas.guides.filter { month in it.bestMonths && it.country != HOME_COUNTRY && it.state == null }.shuffled(Random(day)).sortedWith(compareBy({ stage.content.country(it.country)?.visa?.status != "open" }, { !stage.content.hasPhoto(it) })).distinctBy { it.country }.take(6) }
    val moods = remember(stage.content, month) { moodFaces(stage.content, month) }
    val easy = remember(stage.content) { easyEntry(stage.content, today) }
    val home = remember(atlas, month) { atlas.country(HOME_COUNTRY)?.guides.orEmpty().sortedWith(compareBy({ it.state != null }, { month !in it.bestMonths })) }
    val regions = remember(atlas) { atlas.countries.groupBy(Region::of) }
    val dishes = remember(stage.content) { atlas.countries.shuffled(Random(day)).mapNotNull { country -> stage.content.gallery.food(country.id).randomOrNull(Random(day))?.let { country to it } }.sortedBy { it.second.photo == null }.take(12) }
    val columns = columns()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalRoom.current)) {
        item(key = "top") {
            Box {
                Sky(Modifier.matchParentSize())
                Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Title(t(R.string.explore_title), line = t(R.string.disc_line))
                    SearchBox(t(R.string.search_hint)) { searching = true }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(if (saved == 0) t(R.string.tab_saved) else t(R.string.disc_saved_count, saved), icon = Icons.Rounded.Bookmark) { stage.nav.open(Page.Saved) }
                        Pill(t(R.string.disc_world), icon = Icons.Rounded.Public) { stage.nav.open(Page.World) }
                    }
                }
            }
        }
        item(key = "where") { WhereCard(remember(moods) { moods.map { it.second }.take(3) }, Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) }
        if (season.isNotEmpty()) item(key = "season") { Season(season, month) }
        item(key = "moods") {
            Rail(t(R.string.disc_moods), Modifier.padding(top = 18.dp)) {
                items(moods, key = { it.first }) { (name, guide) -> PhotoCard(t(themeName(name)), Modifier.width(wide(132.dp)).height(168.dp), picture = { Cover(guide, it) }) { theme = name } }
            }
        }
        if (easy.isNotEmpty()) item(key = "easy") {
            Column(Modifier.padding(top = 18.dp)) {
                Section(t(R.string.disc_easy), Modifier.padding(horizontal = 20.dp))
                Hint(t(R.string.disc_easy_text), Modifier.padding(horizontal = 20.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(easy, key = { it.first.id }) { (country, rules) ->
                        CountryTile(country, Modifier.width(232.dp), 168.dp, rules.visa.stayDays?.let { many(R.plurals.disc_stay_up_to, it) })
                    }
                }
            }
        }
        item(key = "astra") {
            AstraBar(t(R.string.disc_astra), Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) { stage.nav.open(Page.Dream()) }
        }
        if (atlas.routes.isNotEmpty()) item(key = "routes") {
            Rail(t(R.string.ready_trips), Modifier.padding(top = 6.dp), gap = 14.dp) { items(atlas.routes, key = { it.id }) { RouteCard(it) } }
        }
        if (home.isNotEmpty()) item(key = "home") {
            Rail(t(R.string.in_bangladesh), Modifier.padding(top = 18.dp)) { items(home, key = { it.id }) { GuideCard(it, Modifier.width(172.dp)) } }
        }
        if (dishes.isNotEmpty()) item(key = "dishes") {
            Rail(t(R.string.disc_dishes), Modifier.padding(top = 18.dp)) { items(dishes, key = { it.first.id }) { (country, dish) -> DishCard(dish, country) } }
        }
        item(key = "countries") {
            Column(Modifier.padding(top = 18.dp, bottom = 6.dp)) {
                Section(t(R.string.countries), Modifier.padding(horizontal = 20.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(Region.entries.filter { it in regions }, key = { it.name }) { Pill(t(it.label), on = it == region) { region = it } }
                }
            }
        }
        grid(regions[region].orEmpty(), columns, { it.id }) { country, modifier -> CountryTile(country, modifier) }
        item(key = "credits") { PhotoCredits(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { bn -> atlas.countries.map { it.shown(stage.content, bn) } + atlas.guides.map { it.shown(stage.content, bn) } + dishes.map { it.second.shown(bn) } } }
    }
    if (searching) PlaceSearch(t(R.string.search_hint), null, { searching = false }, onCountry = { searching = false; stage.nav.open(Page.OfCountry(it)) }) { place -> searching = false; stage.openPlace(place) }
}

/** A city opens its guide, anything else its own page. */
internal fun Stage.openPlace(place: Place, trip: String? = null) {
    val guide = place.guide?.let(atlas::guide) ?: atlas.guideFor(place)
    nav.open(if (guide != null && (place.guide == guide.id || place.sameAs(guide.place))) Page.OfGuide(guide.id) else Page.OfPlace(place, trip))
}

@Composable private fun WhereCard(faces: List<Guide>, modifier: Modifier) {
    val nav = stage().nav
    val shape = MaterialTheme.shapes.large
    val roomy = columns() > 1
    Box(modifier.fillMaxWidth().lift(shape).clip(shape).background(Brush.linearGradient(if (LocalDark.current) listOf(Color(0xFF303335), Color(0xFF1F2123)) else listOf(Color(0xFF0A5B6E), Color(0xFF07736B), Color(0xFF0A5F4F)))).clickable(role = Role.Button) { nav.open(Page.Where) }) {
        Canvas(Modifier.matchParentSize()) {
            val at = Offset(size.width * 0.86f, size.height * 0.18f)
            for (i in 1..4) drawCircle(Color.White.copy(alpha = 0.10f - i * 0.015f), size.height * (0.28f + i * 0.24f), at, style = Stroke(1.5.dp.toPx()))
            // With large text the words need the whole width, and white on yellow can't be read.
            if (roomy) drawCircle(Color(0xFFFFB648).copy(alpha = 0.9f), size.height * 0.2f, at)
        }
        Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t(R.string.disc_where), color = Color.White, style = MaterialTheme.typography.headlineMedium)
                Text(t(R.string.disc_where_text), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.padding(top = 8.dp).background(Color.White, CircleShape).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(t(R.string.disc_where_go), color = Color(0xFF07524C), style = MaterialTheme.typography.labelLarge)
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp), tint = Color(0xFF07524C))
                }
            }
            if (roomy && faces.isNotEmpty()) Prints(faces.size, Modifier.size(136.dp)) { i, m -> Cover(faces[i], m) }
        }
    }
}

/** True when nothing should move by itself: animations are off, or a screen reader is reading. */
@Composable private fun still(): Boolean {
    val context = LocalContext.current
    return remember { !ValueAnimator.areAnimatorsEnabled() || (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled == true }
}

/** Places at their best soon, one large picture at a time. They change by themselves until somebody takes over. */
@Composable private fun Season(guides: List<Guide>, month: Int) {
    val stage = stage()
    val pager = rememberPagerState { guides.size }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    var taken by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(dragged) { if (dragged) taken = true }
    if (!taken && !still()) LaunchedEffect(pager) { while (true) { delay(6500); pager.animateScrollToPage((pager.currentPage + 1) % guides.size) } }
    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Section(t(R.string.good_in, monthName(month)), Modifier.padding(horizontal = 20.dp))
        HorizontalPager(pager, contentPadding = PaddingValues(start = 20.dp, end = 36.dp), pageSpacing = 12.dp, key = { guides[it].id }) { i ->
            val guide = guides[i]
            val country = stage.atlas.country(guide.country)
            PhotoCard(guide.label(), Modifier.fillMaxWidth().height(tall(400.dp)), listOfNotNull(country?.let { (flag(it.iso) + " " + it.label()).trim() }, guide.line()).joinToString("\n"), MaterialTheme.shapes.large, true, { Cover(guide, it) }, {
                FlowRow(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    stage.content.climate[guide.id]?.let { PhotoTag(t(R.string.disc_by_day, it.high[month - 1]), Icons.Rounded.WbSunny) }
                    VisaTag(guide.country, full = true)
                }
            }) { stage.nav.open(Page.OfGuide(guide.id)) }
        }
        Dots(pager.currentPage, guides.size, Modifier.align(Alignment.CenterHorizontally), MaterialTheme.colorScheme.onSurface)
    }
}

@Composable internal fun Dots(at: Int, count: Int, modifier: Modifier = Modifier, color: Color = Color.White) = Row(modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    repeat(count) { i -> Box(Modifier.height(6.dp).width(if (i == at) 18.dp else 6.dp).background(color.copy(alpha = if (i == at) 1f else 0.4f), CircleShape)) }
}

/** A label on a picture. It brings its own ground, so it can be read on any of them. */
@Composable internal fun PhotoTag(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, modifier: Modifier = Modifier) =
    Tag(text, modifier, icon, MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.94f), MaterialTheme.colorScheme.onSurface)

/** What a Bangladeshi passport needs for a country, in two words unless there is room to be [full]. Says so when nobody has checked, and when few get one. */
@Composable internal fun VisaTag(country: String, modifier: Modifier = Modifier, full: Boolean = false) {
    val rules = stage().content.country(country)
    val scheme = MaterialTheme.colorScheme
    when {
        country == HOME_COUNTRY -> Tag(t(R.string.disc_home), modifier, Icons.Rounded.Home, scheme.secondaryContainer, scheme.onSecondaryContainer)
        rules == null -> PhotoTag(t(R.string.disc_not_checked), modifier = modifier)
        rules.visa.status != "open" -> Tag(t(R.string.disc_visa_limited), modifier, Icons.Rounded.ErrorOutline, scheme.tertiaryContainer, scheme.onTertiaryContainer)
        rules.visa.kind in setOf("visa_free", "on_arrival") -> Tag(t(if (full) visaName(rules.visa.kind) else shortVisa(rules.visa.kind)), modifier, Icons.Rounded.Check, scheme.secondaryContainer, scheme.onSecondaryContainer)
        else -> PhotoTag(t(if (full) visaName(rules.visa.kind) else shortVisa(rules.visa.kind)), modifier = modifier)
    }
}
@StringRes private fun shortVisa(kind: String) = when (kind) { "visa_free" -> R.string.visa_free; "on_arrival" -> R.string.disc_visa_arrival; "eta" -> R.string.disc_visa_eta; "evisa" -> R.string.visa_evisa; else -> R.string.disc_visa_before }

/** A country's own photo, or the cover of a city in it. */
@Composable internal fun CountryCover(country: DestinationFile, modifier: Modifier = Modifier) {
    val content = stage().content
    val face = remember(country) { country.guides.sortedBy { !content.hasPhoto(it) }.firstOrNull { it.state == null } ?: country.guides.firstOrNull() }
    val instead = @Composable { if (face != null) Cover(face, Modifier.fillMaxSize()) else Cover(null, country.id, listOf("city"), Modifier.fillMaxSize()) }
    Photo(content.gallery.country(country.id), null, modifier, instead = instead)
}

@Composable internal fun CountryTile(country: DestinationFile, modifier: Modifier = Modifier, height: Dp = 148.dp, line: String? = null) {
    val nav = stage().nav
    PhotoCard((flag(country.iso) + " " + country.label()).trim(), modifier.height(tall(height)), line, picture = { CountryCover(country, it) }, top = { VisaTag(country.id, Modifier.padding(9.dp)) }) { nav.open(Page.OfCountry(country.id)) }
}

/** Every city that suits one mood, the best in season first. */
@Composable private fun MoodList(theme: String, month: Int, change: (String) -> Unit, close: () -> Unit) {
    val stage = stage()
    var now by rememberSaveable { mutableStateOf(false) }
    val offered = remember(stage.atlas) { stage.atlas.guides.flatMap(Guide::themes).toSet() }
    val found = remember(theme, now) { stage.atlas.guides.filter { theme in it.themes && (!now || month in it.bestMonths) }.sortedWith(compareBy({ it.state != null }, { month !in it.bestMonths }, { it.themes.indexOf(theme) })) }
    val columns = columns()
    BackHandler(onBack = close)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalRoom.current)) {
        item(key = "top") {
            Column(Modifier.statusBarsPadding().padding(top = 12.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), onClick = close)
                    Text(t(themeName(theme)), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Pill(t(R.string.good_in, monthName(month)), icon = Icons.Rounded.CalendarMonth, on = now) { now = !now } }
                    items(themes.filter { it in offered }, key = { it }) { Pill(t(themeName(it)), icon = themeIcon(it), on = it == theme) { change(it) } }
                }
            }
        }
        if (found.isEmpty()) item { Hint(t(R.string.disc_none_now, monthName(month)), Modifier.padding(20.dp), live = true) }
        grid(found, columns, { it.id }) { guide, modifier -> GuideCard(guide, modifier) }
        item { PhotoCredits(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { bn -> found.map { it.shown(stage.content, bn) } } }
    }
}

// Food

private enum class Halal(@StringRes val label: Int) { USUAL(R.string.disc_halal_usual), ASK(R.string.disc_halal_ask), NO(R.string.disc_halal_no) }
/** Anything that isn't clearly one or the other means asking. */
private fun halalOf(dish: Dish) = when (dish.halal.lowercase()) { "yes", "usual", "usually", "halal", "likely_ok" -> Halal.USUAL; "no", "avoid", "never", "pork" -> Halal.NO; else -> Halal.ASK }

@Composable private fun HalalTag(dish: Dish, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val halal = halalOf(dish)
    when (halal) {
        Halal.USUAL -> Tag(t(halal.label), modifier, Icons.Rounded.Check, scheme.secondaryContainer, scheme.onSecondaryContainer)
        Halal.ASK -> Tag(t(halal.label), modifier, back = scheme.tertiaryContainer, front = scheme.onTertiaryContainer)
        Halal.NO -> Tag(t(halal.label), modifier, Icons.Rounded.Block, scheme.errorContainer, scheme.onErrorContainer)
    }
}

@Composable private fun DishPhoto(dish: Dish, modifier: Modifier) = Photo(dish.photo, null, modifier, 500) {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFFF2C063), Color(0xFFB5541F)))), Alignment.Center) { Icon(Icons.Rounded.RamenDining, null, Modifier.size(48.dp), tint = Color.White) }
}

/** A dish as a picture. A tap says what it is. [country] is named where dishes of several countries stand together. */
@Composable internal fun DishCard(dish: Dish, country: DestinationFile? = null, modifier: Modifier = Modifier.width(158.dp)) {
    var open by rememberSaveable { mutableStateOf(false) }
    val name = if (bengali()) dish.nameBn else dish.name
    Column(modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) { open = true }) {
        DishPhoto(dish, Modifier.fillMaxWidth().height(140.dp).clip(MaterialTheme.shapes.medium))
        Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
            if (country != null) Hint((flag(country.iso) + " " + country.label()).trim())
            HalalTag(dish)
        }
    }
    if (open) Sheet(name, { open = false }) {
        DishPhoto(dish, Modifier.fillMaxWidth().height(230.dp).clip(MaterialTheme.shapes.medium))
        if (!dish.local.isNullOrBlank() && dish.local != name) Text(dish.local.orEmpty(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HalalTag(dish)
        Text(if (bengali()) dish.textBn else dish.text)
        Hint(t(R.string.disc_halal_note))
        if (country != null) { val nav = stage().nav; SoftButton(t(R.string.open_named, country.label()), Modifier.fillMaxWidth()) { open = false; nav.open(Page.OfCountry(country.id)) } }
    }
}
