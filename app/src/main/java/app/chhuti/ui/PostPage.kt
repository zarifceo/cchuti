package app.chhuti.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

private val wide = Modifier.padding(horizontal = 20.dp)
private val checking = setOf("review", "waiting")

/** The comments under one post, newest first. */
@Stable
private class Talked(private val circle: Circle, private val post: String) {
    var list by mutableStateOf(listOf<PostComment>())
    var next by mutableStateOf<String?>(null)
    var trouble by mutableStateOf<Int?>(null)
    var loaded by mutableStateOf(false)
    suspend fun load(more: Boolean = false) {
        try {
            val page = circle.community.comments(post, if (more) next else null)
            list = ((if (more) list else emptyList()) + page.comments).distinctBy { it.id }
            next = page.next
            loaded = true
            trouble = null
        } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = trouble(e) }
    }
}

@Composable internal fun PostPage(id: String) {
    val stage = stage()
    val circle = circle()
    if (circle == null) { Page(t(R.string.base_community), stage.nav::back) { AccountNote(R.string.people_no_account_text) }; return }
    val scope = rememberCoroutineScope()
    val post = circle.posts[id]
    var trouble by remember { mutableStateOf<Int?>(null) }
    var gone by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    val talked = remember(circle, id) { Talked(circle, id) }
    LaunchedEffect(circle, id, round) {
        trouble = null
        try { circle.keep(listOf(circle.community.post(id))); talked.load() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (e is ServiceError && e.code == "post_not_found") { gone = true; circle.drop(id) } else trouble = trouble(e) }
    }
    if (post == null) {
        Page("", stage.nav::back) {
            if (gone) Empty(Icons.Rounded.SearchOff, t(R.string.people_gone), t(R.string.people_gone_text), t(R.string.back), stage.nav::back)
            else trouble?.let { Banner(t(it), tone = Tone.WARN, action = t(R.string.try_again)) { round++ } } ?: run {
                Loading(Modifier.fillMaxWidth().height(320.dp), MaterialTheme.shapes.large); Loading(Modifier.fillMaxWidth(0.7f).height(34.dp)); Loading(Modifier.fillMaxWidth().height(110.dp))
            }
        }
        return
    }

    var using by rememberSaveable { mutableStateOf(false) }
    var looking by rememberSaveable { mutableStateOf<Int?>(null) }
    var mapping by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val trip = post.trip
    // Where the comments begin, for the button that leads there.
    val talkAt = { list.layoutInfo.totalItemsCount - 1 - talked.list.size - (if (talked.next != null) 1 else 0) }
    Scaffold(Modifier.imePadding(), contentWindowInsets = WindowInsets(0), bottomBar = {
        if (post.kind == "trip" && trip != null) Surface(color = MaterialTheme.colorScheme.surface) {
            Column { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant); BigButton(t(R.string.people_use), Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), icon = Icons.Rounded.AddRoad) { using = true } }
        }
    }) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(inside), list, contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "head") { Head(circle, post, { looking = it }) }
            item(key = "words") {
                Column(wide.padding(top = 18.dp), Arrangement.spacedBy(14.dp)) {
                    if (post.kind == "tip") post.place()?.let { Tag(it) }
                    if (post.kind != "trip" && post.title.isNotBlank()) Text(post.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) { Author(post, Modifier.weight(1f)); if (!post.mine) FollowButton(circle, post.author.id, post.author.followed) }
                    if (post.status != "live") Banner(t(if (post.status in checking) R.string.people_checking_text else if (post.status == "blocked") R.string.people_blocked_text else R.string.people_hidden_text) + if (post.reason.isNotBlank()) "\n" + post.reason else "", tone = if (post.status in checking) Tone.INFO else Tone.WARN, title = t(statusWord(post.status)))
                    if (post.body.isNotBlank()) Text(post.body, style = MaterialTheme.typography.bodyLarge)
                    trouble?.let { Banner(t(it), tone = Tone.WARN, action = t(R.string.try_again)) { round++ } }
                }
            }
            if (post.photos.size > 1 && post.kind != "moment") item(key = "photos") {
                LazyRow(Modifier.padding(top = 18.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(post.photos.size - 1) { n -> val i = n + 1; SentPhoto(post.photos[i], t(R.string.people_photo_number, i + 1, post.photos.size), Modifier.size(if (n % 3 == 0) 190.dp else 132.dp, 170.dp).clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) { looking = i }, 600) }
                }
            }
            if (post.kind == "trip" && trip == null && trouble == null) item(key = "plan-wait") { Loading(wide.padding(top = 24.dp).fillMaxWidth().height(200.dp)) }
            if (trip != null) plan(trip) { mapping = true }
            item(key = "acts") { Acts(circle, post, Modifier.padding(horizontal = 8.dp).padding(top = 14.dp)) { scope.launch { list.animateScrollToItem(talkAt().coerceAtLeast(0)) } } }
            talk(circle, post, talked, scope)
        }
    }
    looking?.let { at -> PhotoViewer(post.photos.size, at, { looking = null }, { i, m -> SentPhoto(post.photos[i], t(R.string.people_photo_number, i + 1, post.photos.size), m, 1600, whole = true) }) }
    if (using && trip != null) UseSheet(post, trip) { using = false }
    if (mapping && trip != null) Dialog({ mapping = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        var picked by rememberSaveable { mutableStateOf<String?>(null) }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            LocalMapCanvas.current(remember(trip) { trip.picture() }, picked, 0, MapEvents({ picked = it }, {}), Modifier.fillMaxSize())
            RoundButton(Icons.Rounded.Close, t(R.string.close), Modifier.statusBarsPadding().padding(16.dp)) { mapping = false }
            Column(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(8.dp)) {
                picked?.toIntOrNull()?.let { trip.stops.getOrNull(it) }?.let { stop -> Card { Strong(stop.place.label()); if (stop.day > 0) Hint(t(R.string.day_number, stop.day)) } }
                MapCredit()
            }
        }
    }
}

@Composable private fun MapCredit() {
    val context = androidx.compose.ui.platform.LocalContext.current
    Text(t(R.string.map_credit), Modifier.clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.86f)).clickable(role = Role.Button) { context.openPage("https://www.openstreetmap.org/copyright") }.padding(horizontal = 8.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall)
}

/** The top of a post: its picture where it has one, and what can be done with it. */
@Composable private fun Head(circle: Circle, post: Post, look: (Int) -> Unit) {
    val stage = stage()
    val onPhoto = post.kind == "trip" || post.kind == "moment" && post.photos.isNotEmpty()
    Box {
        when {
            post.kind == "trip" -> TripPicture(post.title, post.route(), post.days ?: 1, post.stops, if (post.photos.isEmpty()) Modifier else Modifier.clickable(onClickLabel = t(R.string.people_photos), role = Role.Button) { look(0) }, 430.dp, { PostCover(post, it) }) {}
            onPhoto -> Collage(post.photos, onPhoto = look)
            else -> Spacer(Modifier.statusBarsPadding().height(66.dp))
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp)) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), onClick = stage.nav::back)
            Spacer(Modifier.weight(1f))
            PostMenu(circle, post)
        }
    }
}

@Composable private fun PostMenu(circle: Circle, post: Post) {
    val stage = stage()
    var open by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var reporting by rememberSaveable { mutableStateOf(false) }
    var blocking by rememberSaveable { mutableStateOf(false) }
    val task = rememberTask()
    val removed = t(R.string.people_deleted)
    Box {
        RoundButton(Icons.Rounded.MoreVert, t(R.string.people_more)) { open = true }
        DropdownMenu(open, { open = false }) {
            if (post.mine) DropdownMenuItem({ Text(t(R.string.people_delete)) }, { open = false; deleting = true }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) })
            else {
                DropdownMenuItem({ Text(t(R.string.people_report)) }, { open = false; reporting = true }, leadingIcon = { Icon(Icons.Rounded.Flag, null) })
                DropdownMenuItem({ Text(t(R.string.people_block, post.author.name)) }, { open = false; blocking = true }, leadingIcon = { Icon(Icons.Rounded.Block, null) })
            }
        }
    }
    if (deleting) Ask(t(R.string.people_delete), t(R.string.people_delete_ask) + (task.trouble?.let { "\n\n" + t(it) } ?: ""), t(R.string.delete), danger = true, enabled = !task.busy, dismiss = { deleting = false }) {
        task.run { circle.community.deletePost(post.id); stage.nav.back(); circle.drop(post.id); circle.mine?.let { circle.keep(it.copy(posts = (it.posts - 1).coerceAtLeast(0))) }; stage.say(removed) }
    }
    if (reporting) ReportSheet(circle, "post", post.id, post.author, { reporting = false }) { stage.nav.back() }
    if (blocking) BlockAsk(circle, post.author.id, post.author.name, { blocking = false }) { stage.nav.back() }
}

// The plan

private fun PublishedTrip.picture() = Picture(stops.mapIndexed { i, stop -> Pin("$i", stop.place, if (stop.day > 0) "${stop.day}" else "") },
    cities().zipWithNext().map { (a, b) -> Way(listOf(a.lat to a.lon, b.lat to b.lon), false) }, destination ?: stops.firstOrNull()?.place)

private fun LazyListScope.plan(trip: PublishedTrip, map: () -> Unit) {
    item(key = "map") {
        val said = t(R.string.people_map)
        Column(Modifier.padding(top = 26.dp), Arrangement.spacedBy(10.dp)) {
            Section(t(R.string.people_plan), wide)
            Box(wide.fillMaxWidth().height(190.dp).lift(MaterialTheme.shapes.large).clip(MaterialTheme.shapes.large)) {
                LocalMapCanvas.current(remember(trip) { trip.picture() }, null, 0, remember { MapEvents({}, {}) }, Modifier.fillMaxSize())
                // The page scrolls over the small map. A tap opens one that can be moved.
                Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClick = map).semantics { contentDescription = said })
                Box(Modifier.align(Alignment.BottomStart).padding(10.dp)) { MapCredit() }
                Box(Modifier.align(Alignment.TopEnd).padding(12.dp).size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape), Alignment.Center) { Icon(Icons.Rounded.OpenInFull, null, Modifier.size(19.dp)) }
            }
        }
    }
    val byDay = trip.stops.groupBy { it.day }
    for (day in (1..trip.days).filter { n -> byDay[n] != null || trip.plan.any { it.day == n } }) item(key = "day$day") { PublicDay(day, trip.plan.find { it.day == day }, byDay[day].orEmpty()) }
    byDay[0]?.let { loose -> item(key = "loose") { PublicDay(0, null, loose) } }
}

@Composable private fun PublicDay(day: Int, plan: PublishedDay?, stops: List<PublishedStop>) {
    val stage = stage()
    Column(Modifier.padding(top = 26.dp), Arrangement.spacedBy(10.dp)) {
        Row(wide, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).background(if (day == 0) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer, CircleShape), Alignment.Center) {
                if (day == 0) Icon(Icons.Rounded.Bookmark, null, tint = MaterialTheme.colorScheme.onTertiaryContainer) else Text(num(day), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f)) {
                Text(if (day == 0) t(R.string.people_loose) else plan?.title?.ifBlank { null } ?: t(R.string.day_number, day), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                val city = plan?.city?.label()
                if (plan != null && (plan.title.isNotBlank() || city != null)) Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    if (plan.transport.isNotBlank()) Icon(transportIcon(plan.transport), t(transportName(plan.transport)), Modifier.size(17.dp), tint = MaterialTheme.colorScheme.secondary)
                    Hint(listOfNotNull(t(R.string.day_number, day).takeIf { plan.title.isNotBlank() }, city).joinToString(" · "))
                }
            }
        }
        if (stops.isEmpty()) Hint(t(R.string.day_empty), wide.padding(start = 60.dp))
        else LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(stops.size) { i ->
                val stop = stops[i]
                // The first stop of a day leads, so that days don't all look the same length.
                PhotoCard(stop.place.label(), Modifier.width(if (i == 0) 216.dp else 158.dp).height(188.dp), Dates.minutes(stop.time)?.let { clock(it) } ?: duration(stop.minutes), picture = { PlacePhoto(stop.place, it) }) { stage.nav.open(Page.OfPlace(stop.place)) }
            }
        }
    }
}

/** Makes somebody's plan a private trip on one's own dates. */
@Composable private fun UseSheet(post: Post, plan: PublishedTrip, close: () -> Unit) = Sheet(t(R.string.people_use), close) {
    val stage = stage()
    val me = stage.home.settings.name.ifBlank { t(R.string.me) }
    val today = LocalDate.now()
    var start by rememberSaveable { mutableStateOf(Dates.format(today.plusDays(30))) }
    var name by rememberSaveable { mutableStateOf(post.title) }
    var dating by rememberSaveable { mutableStateOf(false) }
    val from = Dates.parse(start)
    val end = Dates.format(from.plusDays(plan.days - 1L))
    val made = t(R.string.people_used)
    Text(t(R.string.people_use_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
    PickField(t(R.string.people_start), dates(start, end) + " · " + many(R.plurals.days, plan.days)) { dating = true }
    plan.cities().mapNotNull { stage.atlas.guideFor(it) }.distinct().forEach { guide -> guide.shutDuring(start, end)?.let { Banner(t(R.string.shut_during, guide.label(), longDate(it.from), longDate(it.to)), tone = Tone.WARN) } }
    Input(t(R.string.trip_name), name, limit = 120) { name = it }
    BigButton(t(R.string.people_use_make), enabled = name.isNotBlank(), icon = Icons.Rounded.Luggage) {
        val trip = plan.toTrip(from, name.trim(), listOf(Traveller(UUID.randomUUID().toString(), me, "Adult")), plan.destination?.country ?: post.country)
        stage.book.put(trip)
        close()
        stage.nav.replace(Page.OfTrip(trip.id))
        stage.say(made)
    }
    Hint(t(R.string.people_use_check))
    if (dating) DayPicker(from, { dating = false }, today) { start = Dates.format(it) }
}

// Comments

private fun LazyListScope.talk(circle: Circle, post: Post, talked: Talked, scope: kotlinx.coroutines.CoroutineScope) {
    item(key = "talk") {
        Column(wide.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
            Section(t(R.string.comments))
            if (post.status == "live") Say(circle, post, talked)
            talked.trouble?.let { Banner(t(it), tone = Tone.WARN, action = t(R.string.try_again)) { scope.launch { talked.load() } } }
            if (talked.loaded && talked.list.isEmpty() && post.status == "live") Hint(t(R.string.people_no_comments))
        }
    }
    items(talked.list, key = { it.id }) { comment -> Said(circle, post, comment, talked, Modifier.animateItem()) }
    if (talked.next != null) item(key = "older") { TextButton({ scope.launch { talked.load(more = true) } }, wide) { Text(t(R.string.people_older)) } }
}

@Composable private fun Say(circle: Circle, post: Post, talked: Talked) {
    val stage = stage()
    val bengali = bengali()
    val task = rememberTask()
    var text by rememberSaveable { mutableStateOf("") }
    if (circle.known && circle.mine == null) {
        Card(onClick = { stage.nav.open(Page.EditPerson) }, color = MaterialTheme.colorScheme.secondaryContainer) { Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(Icons.Rounded.PersonAddAlt1, null); Text(t(R.string.people_comment_profile), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); Icon(Icons.Rounded.ChevronRight, null) } }
        return
    }
    // The same words keep their id, so trying again after a lost answer doesn't say them twice.
    val id = rememberSaveable(text) { newId() }
    fun send() {
        val words = text
        if (words.isBlank()) return
        task.run {
            val said = circle.community.comment(post.id, words.trim(), id)
            talked.list = listOf(said) + talked.list.filterNot { it.id == said.id }
            // Whatever was typed while this one was on its way stays.
            if (text == words) text = ""
            circle.scope.launch { try { if (said.status == "review" && circle.community.review("comment", said.id, bengali) != null) { talked.load(); circle.keep(listOf(circle.community.post(post.id))) } } catch (e: CancellationException) { throw e } catch (_: Exception) { } }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Input(t(R.string.write_comment), text, Modifier.weight(1f), lines = if (text.length > 50) 2 else 1, limit = 1000, done = ::send) { text = it }
        RoundButton(Icons.AutoMirrored.Rounded.Send, t(R.string.send_comment), Modifier.size(48.dp), enabled = text.isNotBlank() && !task.busy, back = MaterialTheme.colorScheme.secondary, front = MaterialTheme.colorScheme.onSecondary, onClick = ::send)
    }
    task.trouble?.let { Banner(t(it), tone = Tone.ERROR) }
}

@Composable private fun Said(circle: Circle, post: Post, comment: PostComment, talked: Talked, modifier: Modifier) {
    val stage = stage()
    var menu by remember { mutableStateOf(false) }
    var reporting by rememberSaveable { mutableStateOf(false) }
    var blocking by rememberSaveable { mutableStateOf(false) }
    val task = rememberTask()
    Row(modifier.then(wide).padding(top = 14.dp), Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button) { stage.nav.open(Page.OfPerson(comment.author.id)) }.semantics { contentDescription = comment.author.name }) { Box(Modifier.clearAndSetSemantics {}) { Face(comment.author.name, comment.author.avatar, 40.dp) } }
        Column(Modifier.weight(1f)) {
            Hint(comment.author.name + " · " + ago(comment.at))
            Text(comment.body)
            if (comment.status != "live") Hint(t(statusWord(comment.status)) + if (comment.reason.isNotBlank()) ". " + comment.reason else "", color = MaterialTheme.colorScheme.tertiary)
            task.trouble?.let { Hint(t(it), color = MaterialTheme.colorScheme.error, live = true) }
        }
        Box {
            IconButton({ menu = true }) { Icon(Icons.Rounded.MoreHoriz, t(R.string.more_for, comment.author.name), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            DropdownMenu(menu, { menu = false }) {
                if (comment.mine || post.mine) DropdownMenuItem({ Text(t(R.string.people_delete_comment)) }, { menu = false; task.run { circle.community.deleteComment(comment.id); talked.list = talked.list.filterNot { it.id == comment.id }; circle.keep(listOf(circle.community.post(post.id))) } })
                if (!comment.mine) {
                    DropdownMenuItem({ Text(t(R.string.people_report)) }, { menu = false; reporting = true })
                    DropdownMenuItem({ Text(t(R.string.people_block, comment.author.name)) }, { menu = false; blocking = true })
                }
            }
        }
    }
    if (reporting) ReportSheet(circle, "comment", comment.id, comment.author, { reporting = false }) { talked.list = talked.list.filterNot { it.author.id == comment.author.id } }
    if (blocking) BlockAsk(circle, comment.author.id, comment.author.name, { blocking = false }) { talked.list = talked.list.filterNot { it.author.id == comment.author.id } }
}

// Keeping the place decent

private val reasons = listOf("spam" to R.string.people_r_spam, "rude" to R.string.people_r_rude, "unsafe" to R.string.people_r_unsafe, "private" to R.string.people_r_private, "false" to R.string.people_r_false, "other" to R.string.people_r_other)

@Composable internal fun ReportSheet(circle: Circle, kind: String, id: String, who: Person, close: () -> Unit, blocked: () -> Unit = {}) = Sheet(t(R.string.people_report), close) {
    val task = rememberTask()
    var reason by rememberSaveable { mutableStateOf<String?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf(false) }
    var blocking by rememberSaveable { mutableStateOf(false) }
    if (sent) {
        Banner(t(if (kind == "person") R.string.people_report_person else R.string.people_report_done), tone = Tone.GOOD, title = t(R.string.people_report_thanks))
        SoftButton(t(R.string.people_block, who.name), Modifier.fillMaxWidth(), icon = Icons.Rounded.Block) { blocking = true }
    } else {
        Text(t(R.string.people_report_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
        WrapChips(reasons.map { it.first }, listOfNotNull(reason), single = true, label = { word -> t(reasons.first { it.first == word }.second) }) { reason = it }
        Input(t(R.string.people_report_note), note, lines = 2, limit = 500) { note = it }
        task.trouble?.let { Banner(t(it), tone = Tone.ERROR) }
        BigButton(t(R.string.people_report_send), enabled = reason != null, busy = task.busy) { task.run { circle.community.report(kind, id, reason!!, note.trim()); sent = true } }
    }
    if (blocking) BlockAsk(circle, who.id, who.name, { blocking = false }) { close(); blocked() }
}

@Composable internal fun BlockAsk(circle: Circle, id: String, name: String, dismiss: () -> Unit, done: () -> Unit) {
    val stage = stage()
    val task = rememberTask()
    val said = t(R.string.people_blocked_said, name)
    Ask(t(R.string.people_block, name), t(R.string.people_block_ask) + (task.trouble?.let { "\n\n" + t(it) } ?: ""), t(R.string.people_block_yes), danger = true, enabled = !task.busy, dismiss = dismiss) {
        task.run { circle.community.block(id, true); dismiss(); done(); circle.startOver(id); stage.say(said) }
    }
}

@Composable internal fun FollowButton(circle: Circle, id: String, followed: Boolean, modifier: Modifier = Modifier) {
    val stage = stage()
    val task = rememberTask()
    val context = androidx.compose.ui.platform.LocalContext.current
    task.trouble?.let { word -> LaunchedEffect(word) { stage.say(context.getString(word)); task.trouble = null } }
    fun tap() {
        if (circle.known && circle.mine == null) { stage.nav.open(Page.EditPerson); return }
        task.run {
            val now = circle.community.follow(id, !followed)
            circle.posts.values.filter { it.author.id == id }.forEach { circle.keep(listOf(it.copy(author = it.author.copy(followed = now)))) }
            circle.people[id]?.let { circle.keep(it.copy(followed = now, followers = (it.followers + if (now) 1 else -1).coerceAtLeast(0))) }
            circle.mine?.let { circle.keep(it.copy(following = (it.following + if (now) 1 else -1).coerceAtLeast(0))) }
            circle.outdate(FeedTab.FOLLOWING)
        }
    }
    if (followed) SoftButton(t(R.string.people_followed), modifier, busy = task.busy, icon = Icons.Rounded.Check, onClick = ::tap)
    else Button(::tap, modifier.heightIn(min = 48.dp), !task.busy, MaterialTheme.shapes.medium, ButtonDefaults.buttonColors(MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.onSecondary), contentPadding = PaddingValues(horizontal = 18.dp)) { Text(t(R.string.people_follow)) }
}
