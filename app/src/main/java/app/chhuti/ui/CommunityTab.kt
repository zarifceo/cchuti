package app.chhuti.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.*

private val wide = Modifier.padding(horizontal = 20.dp)

/** What real people share. Between it, and while there is nothing yet, stand Chhuti's own journeys, always labelled as such. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun CommunityTab() {
    val stage = stage()
    val circle = circle()
    if (circle == null) { NoCommunity(); return }
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(FeedTab.LATEST) }
    var country by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val feed = circle.feed(FeedQuery(tab, country))
    val list = rememberLazyListState()
    var pulled by remember { mutableStateOf(false) }
    var round by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(circle) { if (!circle.known) try { circle.loadMe() } catch (_: SignedOut) { } catch (_: ServiceError) { } catch (_: java.io.IOException) { } }
    LaunchedEffect(feed, feed.stale) { if (feed.stale) feed.refresh() }
    // The next page is on its way before the last card is reached.
    LaunchedEffect(feed) { snapshotFlow { feed.more && feed.trouble == null && (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > list.layoutInfo.totalItemsCount - 5 }.collect { if (it) feed.loadMore() } }

    val journeys = journeys(country)
    val posts = feed.posts
    PullToRefreshBox(pulled, { pulled = true; round++; scope.launch { try { feed.refresh() } finally { pulled = false } } }, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = LocalRoom.current)) {
            item(key = "top") {
                Box {
                    Sky(height = 300.dp)
                    Column(Modifier.statusBarsPadding().padding(top = 14.dp), Arrangement.spacedBy(16.dp)) {
                        Column(wide) {
                            Title(t(R.string.base_community)) {
                                RoundButton(Icons.Rounded.Search, t(R.string.people_search)) { searching = true }
                                MyFace(circle)
                            }
                            Text(t(R.string.people_line), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Composer(circle, wide) { sharing = true }
                        TravellingNow(circle, country, round)
                    }
                }
            }
            item(key = "filters") {
                Row(Modifier.padding(top = 14.dp, bottom = 6.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
                    val name = country?.let { stage.atlas.country(it) }
                    Pill(if (name == null) t(R.string.people_everywhere) else flag(name.iso) + " " + name.label(), icon = if (name == null) Icons.Rounded.Public else null, on = country != null) { choosing = true }
                    for ((one, word) in listOf(FeedTab.LATEST to R.string.people_latest, FeedTab.FOLLOWING to R.string.people_following, FeedTab.POPULAR to R.string.people_popular, FeedTab.SAVED to R.string.people_saved))
                        Pill(t(word), on = tab == one) { tab = one }
                }
            }
            feed.trouble?.takeIf { !feed.atEnd }?.let { word -> item(key = "trouble") { Banner(t(word), wide.padding(top = 10.dp), Tone.WARN, action = t(R.string.try_again)) { scope.launch { feed.refresh() } } } }
            when {
                !feed.loaded && feed.trouble == null -> items(3, key = { "wait$it" }) { Loading(wide.padding(top = 18.dp).fillMaxWidth().height(if (it == 1) 180.dp else 360.dp), MaterialTheme.shapes.large) }
                feed.loaded && posts.isEmpty() -> item(key = "none") { Quiet(tab, country, { sharing = true }) { tab = FeedTab.POPULAR } }
            }
            var next = 0
            posts.forEachIndexed { i, post ->
                item(key = post.id, contentType = post.kind) { PostCard(circle, post, Modifier.animateItem().then(wide).padding(top = 22.dp)) }
                if (i % 5 == 3 && i < posts.lastIndex && next < journeys.size && tab != FeedTab.SAVED && tab != FeedTab.FOLLOWING) journeys[next++].let { item(key = "by-${it.id}") { JourneyCard(it, wide.padding(top = 22.dp)) } }
            }
            if (feed.busy && feed.loaded && !pulled && posts.isNotEmpty()) item(key = "more") { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp) } }
            feed.trouble?.takeIf { feed.atEnd }?.let { word -> item(key = "trouble-end") { Banner(t(word), wide.padding(top = 22.dp), Tone.WARN, action = t(R.string.try_again)) { scope.launch { feed.loadMore() } } } }
            // While there is little to read, our own journeys carry the page.
            if ((feed.loaded || feed.trouble != null) && !feed.more && posts.size < 8 && tab != FeedTab.SAVED) official(journeys.drop(next).take(8))
        }
    }
    if (choosing) CountrySheet(t(R.string.people_where), { choosing = false }, everywhere = true) { country = it; choosing = false }
    if (sharing) ShareSheet { sharing = false }
    if (searching) SearchSheet(circle) { searching = false }
}

/** A phone without an account still gets something to look at, and the truth about why there are no people. */
@Composable private fun NoCommunity() {
    val journeys = journeys(null)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalRoom.current)) {
        item {
            Box {
                Sky(height = 300.dp)
                Column(Modifier.statusBarsPadding().padding(20.dp, 14.dp), Arrangement.spacedBy(18.dp)) {
                    Title(t(R.string.base_community), line = t(R.string.people_line))
                    if (LocalAccountDoor.current != null) AccountOffer() else Card(padding = 20.dp) {
                        Icon(Icons.Rounded.Groups, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.secondary)
                        Text(t(R.string.people_no_account), style = MaterialTheme.typography.titleLarge)
                        Text(t(R.string.people_no_account_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        official(journeys.take(12))
    }
}

private fun LazyListScope.official(list: List<Journey>) {
    if (list.isEmpty()) return
    item(key = "by") { Section(t(R.string.people_from_us), wide.padding(top = 26.dp)); Hint(t(R.string.people_from_us_text), wide) }
    items(list, key = { "by-${it.id}" }) { JourneyCard(it, wide.padding(top = 16.dp)) }
}

// The top

@Composable private fun MyFace(circle: Circle) {
    val stage = stage()
    val me = circle.mine
    val label = t(if (me == null) R.string.people_make_profile else R.string.people_my_profile)
    Box(Modifier.size(46.dp).lift(CircleShape, 6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest).clickable(role = Role.Button) { stage.nav.open(if (me == null) Page.EditPerson else Page.OfPerson(me.id)) }.semantics { contentDescription = label }, Alignment.Center) {
        if (me == null) Icon(Icons.Rounded.PersonAddAlt1, null, tint = MaterialTheme.colorScheme.secondary) else Box(Modifier.clearAndSetSemantics {}) { Face(me.name, me.avatar, 42.dp) }
    }
}

@Composable private fun Composer(circle: Circle, modifier: Modifier, onClick: () -> Unit) =
    Surface(onClick, modifier.fillMaxWidth().lift(CircleShape), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.heightIn(min = 60.dp).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(t(R.string.people_share_hint), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) { Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onPrimary) }
        }
    }

/**
 * People who said that they are travelling now. The server answers for one country at a time, so without a filter this
 * asks about the countries of the person's own coming trips.
 */
@Composable private fun TravellingNow(circle: Circle, country: String?, round: Int) {
    val stage = stage()
    val shelf by stage.book.view.collectAsState()
    val today = remember { Dates.format(LocalDate.now()) }
    val mine = circle.mine?.travelling
    val near = remember(shelf, mine) { (listOfNotNull(mine?.country) + (shelf as? Shelf.Open)?.state?.trips.orEmpty().filter { it.endDate >= today }.sortedBy { it.startDate }.mapNotNull { it.mainCountry(stage.atlas) }).filter { it != "bangladesh" }.distinct().take(4) }
    val asked = if (country != null) listOf(country) else near
    var setting by rememberSaveable { mutableStateOf(false) }
    val people by produceState<List<Pair<Person, String>>?>(null, circle, asked, round) {
        value = try { asked.flatMap { land -> circle.community.travellersIn(land).map { it to land } }.distinctBy { it.first.id } } catch (_: SignedOut) { null } catch (_: ServiceError) { null } catch (_: java.io.IOException) { null }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(t(R.string.people_travelling), wide.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            item(key = "me") {
                val land = mine?.let { stage.atlas.country(it.country) }
                Bubble(if (land == null) t(R.string.people_travel_me) else t(R.string.people_you), circle.mine?.name ?: "+", circle.mine?.avatar, land?.iso, on = land != null) { if (circle.known && circle.mine == null) stage.nav.open(Page.EditPerson) else setting = true }
            }
            items(people.orEmpty(), key = { it.first.id }) { (person, land) -> Bubble(person.name.substringBefore(' '), person.name, person.avatar, stage.atlas.country(land)?.iso, on = true) { stage.nav.open(Page.OfPerson(person.id)) } }
            if (people.isNullOrEmpty()) item(key = "quiet") {
                val name = country?.let { stage.atlas.country(it)?.label() }
                Hint(if (name != null && people != null) t(R.string.people_travel_none, name) else t(R.string.people_travel_hint), Modifier.width(230.dp).padding(start = 8.dp, top = 18.dp))
            }
        }
    }
    if (setting) TravelSheet(circle, near.firstOrNull()) { setting = false }
}

@Composable private fun Bubble(label: String, name: String, avatar: String?, iso: String?, on: Boolean, onClick: () -> Unit) {
    val ring = if (on) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline
    val density = LocalDensity.current
    // Larger letters need more room. The flag keeps its size, or it would hide the face.
    Column(Modifier.width(86.dp * density.fontScale.coerceIn(1f, 1.5f)).clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(66.dp)) {
            Box(Modifier.matchParentSize().drawBehind { drawCircle(ring, size.minDimension / 2 - 1.5.dp.toPx(), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, pathEffect = if (on) null else PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())))) }.padding(6.dp).clearAndSetSemantics {}) {
                if (name == "+") Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape), Alignment.Center) { Icon(Icons.Rounded.FlightTakeoff, null, tint = MaterialTheme.colorScheme.secondary) } else Face(name, avatar, 54.dp)
            }
            if (iso != null) Text(flag(iso), Modifier.align(Alignment.BottomEnd).background(MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape).padding(horizontal = 4.dp, vertical = 1.dp), fontSize = with(density) { 14.dp.toSp() }, lineHeight = with(density) { 20.dp.toSp() })
        }
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** Switches "travelling now" on or off. Only a country and a last day leave the phone. */
@Composable private fun TravelSheet(circle: Circle, guess: String?, close: () -> Unit) = Sheet(t(R.string.people_travelling), close) {
    val stage = stage()
    val task = rememberTask()
    val now = circle.mine?.travelling
    val today = LocalDate.now()
    var country by rememberSaveable { mutableStateOf(now?.country ?: guess) }
    var until by rememberSaveable { mutableStateOf(now?.until ?: Dates.format(today.plusDays(7))) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var dating by rememberSaveable { mutableStateOf(false) }
    val land = country?.let { stage.atlas.country(it) }
    Text(t(R.string.people_travel_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
    PickField(t(R.string.people_country), land?.let { flag(it.iso) + " " + it.label() } ?: t(R.string.people_choose_country), icon = Icons.Rounded.Public) { choosing = true }
    PickField(t(R.string.people_until), longDate(until)) { dating = true }
    task.trouble?.let { Banner(t(it), tone = Tone.ERROR) }
    fun send(where: String?) = task.run {
        val shown = circle.community.travelling(where, if (where == null) null else Dates.parse(until))
        circle.mine?.let { circle.keep(it.copy(travelling = shown)) }
        close()
    }
    BigButton(t(R.string.people_travel_show), enabled = country != null, busy = task.busy, icon = Icons.Rounded.FlightTakeoff) { send(country) }
    if (now != null) SoftButton(t(R.string.people_travel_stop), Modifier.fillMaxWidth(), enabled = !task.busy) { send(null) }
    if (choosing) CountrySheet(t(R.string.people_country), { choosing = false }) { country = it; choosing = false }
    if (dating) DayPicker(Dates.parse(until), { dating = false }, today, today.plusDays(60)) { until = Dates.format(it) }
}

// Sheets

/** Countries from our own list. [everywhere] offers all of them at once, as null. */
@Composable internal fun CountrySheet(title: String, close: () -> Unit, everywhere: Boolean = false, pick: (String?) -> Unit) = Sheet(title, close) {
    var words by rememberSaveable { mutableStateOf("") }
    val all = stage().atlas.countries
    val named = all.map { it to it.label() }.sortedBy { it.second }
    val query = plain(words)
    Input(t(R.string.search_country), words, icon = Icons.Rounded.Search, limit = 60) { words = it }
    if (everywhere && query.isEmpty()) Line(t(R.string.people_everywhere), icon = Icons.Rounded.Public) { pick(null) }
    named.filter { (land, name) -> query.isEmpty() || query in plain(name) || query in plain(land.name) }.forEach { (land, name) -> Line(flag(land.iso) + "  " + name) { pick(land.id) } }
    Spacer(Modifier.height(120.dp))
}

/** What to share. */
@Composable private fun ShareSheet(close: () -> Unit) = Sheet(t(R.string.people_share_title), close) {
    val stage = stage()
    @Composable fun way(icon: ImageVector, title: Int, text: Int, back: Color, front: Color, kind: String) =
        Surface({ close(); stage.nav.open(Page.Compose(kind)) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = back, contentColor = front) {
            Row(Modifier.padding(18.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(34.dp))
                Column(Modifier.weight(1f)) { Text(t(title), style = MaterialTheme.typography.titleMedium); Text(t(text), style = MaterialTheme.typography.bodySmall) }
            }
        }
    val scheme = MaterialTheme.colorScheme
    way(Icons.Rounded.Route, R.string.people_a_trip, R.string.people_a_trip_text, scheme.primaryContainer, scheme.onPrimaryContainer, "trip")
    way(Icons.Rounded.PhotoLibrary, R.string.people_a_moment, R.string.people_a_moment_text, scheme.secondaryContainer, scheme.onSecondaryContainer, "moment")
    way(Icons.Rounded.TipsAndUpdates, R.string.people_a_tip, R.string.people_a_tip_text, scheme.tertiaryContainer, scheme.onTertiaryContainer, "tip")
}

@Composable private fun SearchSheet(circle: Circle, close: () -> Unit) = Sheet(t(R.string.people_search), close) {
    val stage = stage()
    var words by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<Found?>(null) }
    var trouble by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(words) {
        if (words.trim().length < 2) { found = null; return@LaunchedEffect }
        kotlinx.coroutines.delay(450)
        trouble = null
        try { found = circle.community.search(words.trim()).also { circle.keep(it.posts) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { trouble = trouble(e) }
    }
    Input(t(R.string.people_search_label), words, icon = Icons.Rounded.Search, limit = 100, help = t(R.string.people_search_help)) { words = it }
    trouble?.let { Banner(t(it), tone = Tone.WARN) }
    found?.let { result ->
        if (result.people.isEmpty() && result.posts.isEmpty()) Hint(t(R.string.people_search_none), live = true)
        result.people.forEach { PersonLine(it) { close(); stage.nav.open(Page.OfPerson(it.id)) } }
        result.posts.forEach { post -> Line(post.headline(), detail = t(kindWord(post.kind)) + " · " + post.author.name, icon = if (post.kind == "trip") Icons.Rounded.Route else if (post.kind == "tip") Icons.Rounded.TipsAndUpdates else Icons.Rounded.PhotoLibrary) { close(); stage.nav.open(Page.OfPost(post.id)) } }
    }
    Spacer(Modifier.height(260.dp))
}

@Composable internal fun PersonLine(person: Person, end: @Composable () -> Unit = {}, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box(Modifier.clearAndSetSemantics {}) { Face(person.name, person.avatar, 46.dp) }
        Column(Modifier.weight(1f)) { Text(person.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis); Hint("@" + person.handle) }
        end()
    }

internal fun kindWord(kind: String) = when (kind) { "trip" -> R.string.people_a_trip; "tip" -> R.string.people_a_tip; else -> R.string.people_a_moment }
internal fun Post.headline() = title.ifBlank { body.lineSequence().first().take(80) }.ifBlank { "@" + author.handle }

// When it is quiet

@Composable private fun Quiet(tab: FeedTab, country: String?, share: () -> Unit, popular: () -> Unit) {
    val place = country?.let { stage().atlas.country(it)?.label() }
    when (tab) {
        FeedTab.FOLLOWING -> Empty(Icons.Rounded.PersonSearch, t(R.string.people_none_following), t(R.string.people_none_following_text), t(R.string.people_popular_see), popular)
        FeedTab.SAVED -> Empty(Icons.Rounded.Bookmarks, t(R.string.people_none_saved), t(R.string.people_none_saved_text))
        else -> Card(wide.padding(top = 20.dp), padding = 22.dp, gap = 12.dp) {
            Prints(3, Modifier.align(Alignment.CenterHorizontally).size(196.dp, 168.dp)) { i, m -> KindTile(listOf("viewpoint", "beach", "market")[i], "$i", m) }
            Text(if (place == null) t(R.string.people_first) else t(R.string.people_first_in, place), Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(t(R.string.people_first_text), Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            BigButton(t(R.string.people_share), icon = Icons.Rounded.Add, onClick = share)
        }
    }
}

// Our own journeys

internal class Journey(val id: String, val route: GuideRoute?, val guide: Guide)

/** Ready-made routes, then guides where a country has no route. Another order every day. */
@Composable private fun journeys(country: String?): List<Journey> {
    val atlas = stage().atlas
    return remember(atlas, country) {
        val day = kotlin.random.Random(LocalDate.now().toEpochDay())
        val routes = atlas.routes.mapNotNull { route -> atlas.guide(route.guides.firstOrNull())?.let { Journey(route.id, route, it) } }.filter { country == null || it.guide.country == country }.shuffled(day)
        routes + if (country == null) emptyList() else atlas.guides.filter { it.country == country && it.state == null }.map { Journey(it.id, null, it) }
    }
}

@Composable private fun JourneyCard(journey: Journey, modifier: Modifier = Modifier) {
    val stage = stage()
    val route = journey.route
    val cities = route?.guides?.mapNotNull { stage.atlas.guide(it) }?.map { it.label() } ?: listOf(journey.guide.label())
    TripPicture(route?.label() ?: journey.guide.label(), cities.joinToString(" → ").takeIf { route != null } ?: journey.guide.line(), route?.days ?: journey.guide.days, null, modifier.lift(MaterialTheme.shapes.large).clip(MaterialTheme.shapes.large)
        .clickable(role = Role.Button) { stage.nav.open(if (route != null) Page.OfRoute(route.id) else Page.OfGuide(journey.guide.id)) }, 250.dp,
        { if (route != null) RouteCover(route, it) else Cover(journey.guide, it) }) {
        Tag(t(R.string.people_by_us), icon = Icons.Rounded.Verified, back = MaterialTheme.colorScheme.surfaceContainerLowest, front = MaterialTheme.colorScheme.secondary)
    }
}

// Cards

/** One look for each kind: a trip is a picture, a moment lies open on the page, a tip is all words. */
@Composable internal fun PostCard(circle: Circle, post: Post, modifier: Modifier = Modifier) {
    val stage = stage()
    fun open() = stage.nav.open(Page.OfPost(post.id))
    when (post.kind) {
        "trip" -> Column(modifier.fillMaxWidth().lift(MaterialTheme.shapes.large).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
            TripPicture(post.title, post.route(), post.days ?: 1, post.stops, Modifier.clickable(role = Role.Button, onClick = ::open), 384.dp, { PostCover(post, it) }) { Author(post, onPhoto = true) }
            Acts(circle, post, Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        }
        "tip" -> {
            val scheme = MaterialTheme.colorScheme
            val (back, front) = listOf(scheme.tertiaryContainer to scheme.onTertiaryContainer, scheme.secondaryContainer to scheme.onSecondaryContainer, scheme.primaryContainer to scheme.onPrimaryContainer)[Math.floorMod(post.id.hashCode(), 3)]
            Column(modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(back).clickable(role = Role.Button, onClick = ::open).padding(top = 18.dp)) {
                Column(Modifier.padding(horizontal = 22.dp), Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.TipsAndUpdates, null, Modifier.size(28.dp), tint = front)
                        Spacer(Modifier.weight(1f))
                        post.place()?.let { Text(it, color = front, style = MaterialTheme.typography.labelMedium) }
                    }
                    Text(post.title, color = front, style = MaterialTheme.typography.headlineMedium)
                    if (post.body.isNotBlank()) Text(post.body, color = front, style = MaterialTheme.typography.bodyLarge, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    Author(post, front = front)
                }
                Acts(circle, post, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), front)
            }
        }
        else -> Column(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Author(post)
            if (post.photos.isNotEmpty()) Collage(post.photos, Modifier.clip(MaterialTheme.shapes.large).clickable(onClickLabel = t(R.string.people_open), role = Role.Button, onClick = ::open))
            if (post.title.isNotBlank() || post.body.isNotBlank()) Column(Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = ::open), Arrangement.spacedBy(3.dp)) {
                if (post.title.isNotBlank()) Text(post.title, style = MaterialTheme.typography.titleLarge)
                if (post.body.isNotBlank()) Text(post.body, style = if (post.photos.isEmpty()) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            Acts(circle, post, Modifier.offset(x = (-12).dp))
        }
    }
}

/** Where the post is about, with its flag. */
@Composable internal fun Post.place(): String? {
    val atlas = stage().atlas
    val city = atlas.guide(guide)?.label()
    val land = atlas.country(country) ?: return city
    return flag(land.iso) + " " + (city ?: land.label())
}

/** The cities in order when the plan is known, otherwise the place it is about. */
@Composable internal fun Post.route(): String? {
    val names = trip?.cities()?.map { it.label() }.orEmpty()
    return if (names.size > 1) names.joinToString(" → ") else place()
}

internal fun PublishedTrip.cities(): List<Place> = buildList { (listOfNotNull(destination.takeIf { plan.none { day -> day.city != null } }) + plan.sortedBy { it.day }.mapNotNull { it.city }).forEach { if (lastOrNull()?.sameAs(it) != true) add(it) } }

/** The first photo, or our own cover of the place. */
@Composable internal fun PostCover(post: Post, modifier: Modifier) {
    val atlas = stage().atlas
    val guide = atlas.guide(post.guide) ?: atlas.guides.find { it.country == post.country }
    if (post.photos.isEmpty()) Cover(guide?.id, post.country ?: post.id, guide?.themes ?: listOf("city"), modifier)
    else SentPhoto(post.photos.first(), null, modifier) { Cover(guide?.id, post.country ?: post.id, guide?.themes ?: listOf("city"), Modifier.fillMaxSize()) }
}

/** A trip as one picture: what it is called, where it goes, and its days on a line. */
@Composable internal fun TripPicture(title: String, line: String?, days: Int, stops: Int?, modifier: Modifier, height: Dp, picture: @Composable (Modifier) -> Unit, top: @Composable RowScope.() -> Unit) {
    Box(modifier.fillMaxWidth().heightIn(min = height)) {
        picture(Modifier.matchParentSize())
        Row(Modifier.align(Alignment.TopStart).padding(14.dp), content = top)
        Column(Modifier.align(Alignment.BottomStart).padding(top = 76.dp).caption(48.dp).padding(start = 20.dp, end = 20.dp, bottom = 18.dp), Arrangement.spacedBy(5.dp)) {
            Text(title, color = Color.White, style = MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (line != null) Text(line, color = Color.White.copy(alpha = 0.94f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                DayLine(days, Modifier.weight(1f).height(26.dp))
                Text(listOfNotNull(many(R.plurals.days, days), stops?.takeIf { it > 0 }?.let { many(R.plurals.stops, it) }).joinToString(" · "), color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** A small winding path with a dot for each day. From nine days on the dots would run together. */
@Composable internal fun DayLine(days: Int, modifier: Modifier = Modifier, color: Color = Color.White) = Canvas(modifier) {
    val dots = days.coerceIn(2, 8)
    val r = 4.dp.toPx()
    fun at(part: Float) = Offset(r + (size.width - 2 * r) * part, size.height / 2 + sin(part * PI.toFloat() * (dots - 1)) * size.height * 0.28f)
    val path = Path().apply { for (i in 0..60) at(i / 60f).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
    drawPath(path, color.copy(alpha = 0.8f), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 5.dp.toPx()))))
    for (i in 0 until dots) if (days > 1 || i == 0) drawCircle(color, if (i == 0 || i == dots - 1) r else r * 0.72f, at(i / (dots - 1f)))
}

/** Up to four photos in a frame that fits their number. */
@Composable internal fun Collage(photos: List<String>, modifier: Modifier = Modifier, onPhoto: ((Int) -> Unit)? = null) {
    val gap = Arrangement.spacedBy(3.dp)
    @Composable fun one(i: Int, m: Modifier) = Box(m.then(if (onPhoto == null) Modifier else Modifier.clickable(role = Role.Button) { onPhoto(i) })) {
        SentPhoto(photos[i], t(R.string.people_photo_number, i + 1, photos.size), Modifier.fillMaxSize(), if (photos.size == 1) 1200 else 800)
        if (i == 3 && photos.size > 4) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), Alignment.Center) { Text("+" + num(photos.size - 4), color = Color.White, style = MaterialTheme.typography.headlineMedium) }
    }
    when (photos.size) {
        0 -> Unit
        1 -> one(0, modifier.fillMaxWidth().aspectRatio(0.92f))
        2 -> Row(modifier.fillMaxWidth().aspectRatio(1.15f), gap) { one(0, Modifier.weight(1.15f).fillMaxHeight()); one(1, Modifier.weight(1f).fillMaxHeight()) }
        3 -> Row(modifier.fillMaxWidth().aspectRatio(1.1f), gap) { one(0, Modifier.weight(1.7f).fillMaxHeight()); Column(Modifier.weight(1f), gap) { one(1, Modifier.weight(1f)); one(2, Modifier.weight(1f)) } }
        else -> Column(modifier.fillMaxWidth().aspectRatio(0.94f), gap) { one(0, Modifier.weight(1.7f).fillMaxWidth()); Row(Modifier.weight(1f), gap) { for (i in 1..3) one(i, Modifier.weight(1f).fillMaxHeight()) } }
    }
}

/** Who wrote it and when. Leads to the person. */
@Composable internal fun Author(post: Post, modifier: Modifier = Modifier, onPhoto: Boolean = false, front: Color = MaterialTheme.colorScheme.onSurface) {
    val stage = stage()
    val soft = if (front == MaterialTheme.colorScheme.onSurface) MaterialTheme.colorScheme.onSurfaceVariant else front
    val back = if (onPhoto) MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.94f) else Color.Transparent
    Row(modifier.clip(CircleShape).background(back).clickable(role = Role.Button) { stage.nav.open(Page.OfPerson(post.author.id)) }.heightIn(min = 48.dp).padding(start = if (onPhoto) 5.dp else 0.dp, end = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.clearAndSetSemantics {}) { Face(post.author.name, post.author.avatar, if (onPhoto) 38.dp else 42.dp) }
        Column(Modifier.weight(1f, fill = false)) {
            Text(post.author.name, color = front, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(ago(post.at).ifEmpty { null }, if (post.kind == "moment") post.place() else null).joinToString(" · "), color = soft, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (post.status != "live") Icon(statusIcon(post.status), t(statusWord(post.status)), Modifier.size(20.dp), tint = if (onPhoto) MaterialTheme.colorScheme.tertiary else front)
    }
}

/** "waiting" is a post in review that couldn't be looked at just now. */
internal fun statusWord(status: String) = when (status) { "review", "waiting" -> R.string.people_checking; "blocked" -> R.string.people_blocked; else -> R.string.people_hidden }
internal fun statusIcon(status: String) = if (status == "review" || status == "waiting") Icons.Rounded.HourglassTop else Icons.Rounded.VisibilityOff

/** Like, comments and save. */
@Composable internal fun Acts(circle: Circle, post: Post, modifier: Modifier = Modifier, front: Color = MaterialTheme.colorScheme.onSurfaceVariant, comments: () -> Unit = {}) {
    val stage = stage()
    val context = androidx.compose.ui.platform.LocalContext.current
    val sorry = { word: Int -> stage.say(context.getString(word)) }
    if (post.status != "live") { Hint(t(statusWord(post.status)), modifier.padding(14.dp), front); return }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Mark(post.liked, post.likes, t(R.string.people_like), Icons.Rounded.Favorite, Icons.Outlined.FavoriteBorder, MaterialTheme.colorScheme.primary, front) { circle.like(post, sorry) }
        val said = many(R.plurals.people_comments, post.comments)
        Row(Modifier.clip(CircleShape).clickable(role = Role.Button) { if (stage.nav.top.page == Page.OfPost(post.id)) comments() else stage.nav.open(Page.OfPost(post.id)) }.heightIn(min = 48.dp).padding(horizontal = 12.dp).semantics(mergeDescendants = true) { contentDescription = said }, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
            Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(23.dp), tint = front)
            if (post.comments > 0) Text(num(post.comments), Modifier.clearAndSetSemantics {}, color = front, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.weight(1f))
        Mark(post.saved, post.saves, t(R.string.people_save), Icons.Rounded.Bookmark, Icons.Outlined.BookmarkBorder, MaterialTheme.colorScheme.secondary, front) { circle.save(post, sorry) }
    }
}

/** A heart or a bookmark that answers a tap: it jumps, and a few sparks fly. */
@Composable private fun Mark(on: Boolean, count: Int, label: String, full: ImageVector, empty: ImageVector, color: Color, front: Color, onTap: () -> Unit) {
    val jump = remember { Animatable(1f) }
    val sparks = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val tint by animateColorAsState(if (on) color else front, label = "mark")
    Row(Modifier.clip(CircleShape).toggleable(on, role = Role.Checkbox) {
        if (it) scope.launch { launch { sparks.snapTo(0f); sparks.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) }; jump.animateTo(1.32f, tween(110)); jump.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
        onTap()
    }.heightIn(min = 48.dp).padding(horizontal = 12.dp).semantics(mergeDescendants = true) { contentDescription = label }, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        Icon(if (on) full else empty, null, Modifier.size(24.dp).drawBehind {
            val part = sparks.value
            if (part < 1f) for (i in 0 until 7) { val angle = i * 2 * PI.toFloat() / 7 - 0.4f; val far = size.minDimension * (0.45f + 0.5f * part); drawCircle(color.copy(alpha = 1 - part), 2.4.dp.toPx() * (1 - part * 0.5f), center + Offset(cos(angle), sin(angle)) * far) }
        }.scale(jump.value), tint = tint)
        AnimatedContent(count, transitionSpec = { (slideInVertically { if (targetState > initialState) it else -it } + fadeIn()) togetherWith (slideOutVertically { if (targetState > initialState) -it else it } + fadeOut()) }, label = "count") { if (it > 0) Text(num(it), color = tint, style = MaterialTheme.typography.labelLarge) }
    }
}
