package app.chhuti.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val wide = Modifier.padding(horizontal = 20.dp)

@Composable internal fun PersonPage(id: String) {
    val stage = stage()
    val circle = circle()
    if (circle == null) { Page(t(R.string.base_community), stage.nav::back) { AccountNote(R.string.people_no_account_text) }; return }
    val scope = rememberCoroutineScope()
    val person = circle.people[id]
    val feed = circle.feed(FeedQuery(author = id))
    var trouble by remember { mutableStateOf<Int?>(null) }
    var gone by remember { mutableStateOf(false) }
    var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(circle, id, round) {
        trouble = null
        try { circle.keep(circle.community.profile(id)); feed.refresh() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (e is ServiceError && e.code == "profile_not_found") { gone = true; circle.startOver(id) } else trouble = trouble(e) }
    }
    if (person == null) {
        Page("", stage.nav::back) {
            if (gone) Empty(Icons.Rounded.PersonOff, t(R.string.people_person_gone), t(R.string.people_person_gone_text), t(R.string.back), stage.nav::back)
            else trouble?.let { Banner(t(it), tone = Tone.WARN, action = t(R.string.try_again)) { round++ } } ?: run { Loading(Modifier.size(104.dp), CircleShape); Loading(Modifier.fillMaxWidth(0.6f).height(34.dp)); Loading(Modifier.fillMaxWidth().height(120.dp)) }
        }
        return
    }
    var side by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentPadding = PaddingValues(bottom = 48.dp)) {
        item(key = "top") {
            Box {
                Sky(height = 280.dp)
                Column(Modifier.statusBarsPadding(), Arrangement.spacedBy(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp)) { RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), onClick = stage.nav::back); Spacer(Modifier.weight(1f)); PersonMenu(circle, person) }
                    Row(wide, Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
                        Box(Modifier.lift(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape).padding(4.dp).clearAndSetSemantics {}) { Face(person.name, person.avatar, 100.dp) }
                        Column(Modifier.weight(1f)) {
                            Text(person.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                            Hint("@" + person.handle)
                            if (person.home.isNotBlank()) Hint(t(R.string.people_from, person.home))
                        }
                    }
                    if (person.bio.isNotBlank()) Text(person.bio, wide, style = MaterialTheme.typography.bodyLarge)
                    person.travelling?.let { now -> stage.atlas.country(now.country)?.let { land -> Tag(flag(land.iso) + " " + t(R.string.people_in_until, land.label(), shortDate(now.until)), wide, back = MaterialTheme.colorScheme.secondaryContainer, front = MaterialTheme.colorScheme.onSecondaryContainer) } }
                    Row(wide.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        Count(person.posts, t(R.string.people_posts), Modifier.weight(1f), null)
                        Count(person.followers, t(R.string.people_followers), Modifier.weight(1f)) { side = "followers" }
                        Count(person.following, t(R.string.people_following), Modifier.weight(1f)) { side = "following" }
                    }
                    if (person.mine) Row(wide, Arrangement.spacedBy(10.dp)) { SoftButton(t(R.string.people_edit), Modifier.weight(1f), icon = Icons.Rounded.Edit) { stage.nav.open(Page.EditPerson) } }
                    else FollowButton(circle, person.id, person.followed, wide.fillMaxWidth())
                    trouble?.let { Banner(t(it), wide, Tone.WARN, action = t(R.string.try_again)) { round++ } }
                }
            }
        }
        val lands = person.countries.mapNotNull { stage.atlas.country(it) }
        if (lands.isNotEmpty()) item(key = "stamps") {
            Column(Modifier.padding(top = 24.dp)) {
                Section(many(R.plurals.people_countries, lands.size), wide)
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { items(lands.size, key = { lands[it].id }) { Stamp(lands[it], it) } }
            }
        }
        item(key = "posts") { Section(t(R.string.people_shared), wide.padding(top = 18.dp)) }
        val posts = feed.posts
        if (feed.loaded && posts.isEmpty()) item(key = "none") { if (person.mine) Empty(Icons.Rounded.PhotoCamera, t(R.string.people_mine_none), t(R.string.people_first_text), t(R.string.people_share_moment)) { stage.nav.open(Page.Compose("moment")) } else Hint(t(R.string.people_theirs_none, person.name), wide) }
        // Two columns whose cards differ in height from row to row, so that the page doesn't look like a table.
        items(posts.chunked(2), key = { row -> row.joinToString("") { it.id } }) { row ->
            val turn = posts.indexOf(row.first()) / 2 % 2
            Row(wide.padding(top = 12.dp), Arrangement.spacedBy(12.dp)) {
                row.forEachIndexed { i, post -> Small(post, Modifier.weight(if (row.size == 1) 1f else if ((i + turn) % 2 == 0) 1.25f else 1f)) }
            }
        }
        feed.trouble?.let { word -> item(key = "trouble") { Banner(t(word), wide.padding(top = 12.dp), Tone.WARN, action = t(R.string.try_again)) { scope.launch { if (feed.atEnd) feed.loadMore() else feed.refresh() } } } }
        if (feed.more && feed.trouble == null) item(key = "more") { TextButton({ scope.launch { feed.loadMore() } }, wide) { Text(t(R.string.people_older)) } }
    }
    side?.let { which -> PeopleSheet(circle, person, which) { side = null } }
}

@Composable private fun Count(value: Int, label: String, modifier: Modifier, onClick: (() -> Unit)?) =
    Column(modifier.clip(MaterialTheme.shapes.small).then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)).semantics(mergeDescendants = true) {}.padding(vertical = 6.dp)) { Text(num(value), style = MaterialTheme.typography.headlineSmall); Hint(label) }

/** A passport stamp: dashed edge, a little askew. */
@Composable private fun Stamp(land: DestinationFile, i: Int) {
    val ink = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.tertiary)[i % 3]
    Column(Modifier.rotate(listOf(-3f, 2f, -1f, 3f)[i % 4]).drawBehind { drawRoundRect(ink, style = Stroke(1.8.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 3.dp.toPx()))), cornerRadius = CornerRadius(14.dp.toPx())) }.widthIn(min = 92.dp, max = 140.dp).padding(horizontal = 14.dp, vertical = 10.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(flag(land.iso), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.headlineMedium)
        Text(land.label(), color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun Small(post: Post, modifier: Modifier) {
    val stage = stage()
    fun open() = stage.nav.open(Page.OfPost(post.id))
    if (post.photos.isEmpty() && post.kind != "trip") Column(modifier.heightIn(min = 190.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.tertiaryContainer).clickable(role = Role.Button, onClick = ::open).padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Icon(if (post.status == "live") Icons.Rounded.TipsAndUpdates else statusIcon(post.status), if (post.status == "live") null else t(statusWord(post.status)), tint = MaterialTheme.colorScheme.onTertiaryContainer)
        Text(post.headline(), color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.titleMedium, maxLines = 5, overflow = TextOverflow.Ellipsis)
    } else PhotoCard(post.headline(), modifier.height(190.dp), if (post.kind == "trip") many(R.plurals.days, post.days ?: 1) else null, picture = { PostCover(post, it) },
        top = { if (post.status != "live") Tag(t(statusWord(post.status)), Modifier.padding(10.dp), statusIcon(post.status), MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer) }, onClick = ::open)
}

@Composable private fun PersonMenu(circle: Circle, person: Profile) {
    val stage = stage()
    var open by remember { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    Box {
        RoundButton(Icons.Rounded.MoreVert, t(R.string.people_more)) { open = true }
        DropdownMenu(open, { open = false }) {
            if (person.mine) DropdownMenuItem({ Text(t(R.string.people_blocked_list)) }, { open = false; sheet = "blocked" }, leadingIcon = { Icon(Icons.Rounded.Block, null) })
            else {
                DropdownMenuItem({ Text(t(R.string.people_report)) }, { open = false; sheet = "report" }, leadingIcon = { Icon(Icons.Rounded.Flag, null) })
                DropdownMenuItem({ Text(t(R.string.people_block, person.name)) }, { open = false; sheet = "block" }, leadingIcon = { Icon(Icons.Rounded.Block, null) })
            }
        }
    }
    when (sheet) {
        "report" -> ReportSheet(circle, "person", person.id, Person(person.id, person.handle, person.name, person.avatar), { sheet = null }) { stage.nav.back() }
        "block" -> BlockAsk(circle, person.id, person.name, { sheet = null }) { stage.nav.back() }
        "blocked" -> Sheet(t(R.string.people_blocked_list), { sheet = null }) {
            val task = rememberTask()
            var list by remember { mutableStateOf<List<Person>?>(null) }
            LaunchedEffect(Unit) { task.run { list = circle.community.blocked() } }
            Hint(t(R.string.people_blocked_hint))
            task.trouble?.let { Banner(t(it), tone = Tone.WARN) }
            list?.let { all ->
                if (all.isEmpty()) Text(t(R.string.people_blocked_none))
                all.forEach { one -> PersonLine(one, { TextButton({ task.run { circle.community.block(one.id, false); list = all - one; circle.startOver() } }) { Text(t(R.string.people_unblock)) } }) {} }
            } ?: if (task.busy) Loading(Modifier.fillMaxWidth().height(60.dp)) else Unit
        }
    }
}

@Composable private fun PeopleSheet(circle: Circle, person: Profile, side: String, close: () -> Unit) = Sheet(t(if (side == "followers") R.string.people_followers else R.string.people_following), close) {
    val stage = stage()
    val task = rememberTask()
    var list by remember { mutableStateOf<PeoplePage?>(null) }
    fun load(cursor: String?) = task.run {
        val page = if (side == "followers") circle.community.followers(person.id, cursor) else circle.community.following(person.id, cursor)
        list = PeoplePage(((if (cursor == null) emptyList() else list?.people.orEmpty()) + page.people).distinctBy { it.id }, page.next)
    }
    LaunchedEffect(Unit) { load(null) }
    task.trouble?.let { Banner(t(it), tone = Tone.WARN, action = t(R.string.try_again)) { load(null) } }
    list?.let { page ->
        if (page.people.isEmpty()) Hint(t(R.string.people_nobody_yet))
        page.people.forEach { PersonLine(it) { close(); stage.nav.open(Page.OfPerson(it.id)) } }
        page.next?.let { TextButton({ load(it) }) { Text(t(R.string.people_older)) } }
    } ?: if (task.busy) Loading(Modifier.fillMaxWidth().height(60.dp)) else Unit
}

// One's own profile

private val handleRule = Regex("[a-z0-9_]{3,20}")

/** Makes or changes the public profile. Nothing is public before this page has been saved. */
@Composable internal fun EditPersonPage() {
    val stage = stage()
    val circle = circle()
    if (circle == null) { Page(t(R.string.people_make_profile), stage.nav::back) { AccountNote(R.string.people_no_account_text) }; return }
    val load = rememberTask()
    LaunchedEffect(circle) { load.run { circle.loadMe() } }
    if (!circle.known) {
        Page(t(R.string.people_my_profile), stage.nav::back) { load.trouble?.let { word -> Banner(t(word), tone = Tone.WARN, action = t(R.string.try_again)) { load.run { circle.loadMe() } } } ?: Loading(Modifier.fillMaxWidth().height(220.dp)) }
        return
    }
    PersonForm(circle, remember { circle.mine })
}

@Composable private fun PersonForm(circle: Circle, old: Profile?) {
    val stage = stage()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val task = rememberTask()
    var name by rememberSaveable { mutableStateOf(old?.name ?: "") }
    var handle by rememberSaveable { mutableStateOf(old?.handle ?: "") }
    var typed by rememberSaveable { mutableStateOf(old != null) }
    var bio by rememberSaveable { mutableStateOf(old?.bio ?: "") }
    var home by rememberSaveable { mutableStateOf(old?.home ?: "") }
    var lands by rememberSaveable { mutableStateOf(ArrayList(old?.countries.orEmpty())) }
    var agreed by rememberSaveable { mutableStateOf(old != null) }
    var kept by rememberSaveable { mutableStateOf(old?.avatar) }
    var picture by remember { mutableStateOf<Snap?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    /** Null while nobody has asked yet. The server decides again when it is saved. */
    var free by remember { mutableStateOf<Boolean?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) scope.launch { try { picture = shot(context.contentResolver, uri, 640) } catch (e: UnreadablePhoto) { task.trouble = trouble(e) } } }
    LaunchedEffect(handle) {
        free = null
        if (!handle.matches(handleRule) || handle == old?.handle) return@LaunchedEffect
        delay(500)
        free = try { circle.community.profileOf(handle); false } catch (e: ServiceError) { if (e.code == "profile_not_found") true else null } catch (_: SignedOut) { null } catch (_: java.io.IOException) { null }
    }
    val valid = handle.matches(handleRule) && name.isNotBlank() && agreed && free != false
    val saved = t(R.string.people_profile_saved)
    // Trips that are over are only a suggestion. Nothing is filled in by itself.
    val been = remember { (stage.book.state?.trips.orEmpty()).filter { it.endDate < Dates.format(java.time.LocalDate.now()) }.mapNotNull { it.mainCountry(stage.atlas) }.distinct() }
    Page(t(if (old == null) R.string.people_make_profile else R.string.people_edit), stage.nav::back, gap = 16.dp, bottom = {
        BigButton(t(if (old == null) R.string.people_profile_make else R.string.save_changes), enabled = valid, busy = task.busy) {
            task.run { circle.keep(circle.community.saveProfile(handle, name.trim(), bio.trim(), home.trim(), lands, picture, kept)); circle.startOver(); stage.nav.back(); stage.say(saved) }
        }
    }) {
        Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val label = t(R.string.people_photo_pick)
            Box(Modifier.size(116.dp).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Button) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.semantics { contentDescription = label }) {
                Box(Modifier.matchParentSize().lift(CircleShape).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerLowest).clearAndSetSemantics {}, Alignment.Center) { picture?.let { SnapPhoto(it, null, Modifier.fillMaxSize(), 400) } ?: if (kept == null && name.isBlank()) Icon(Icons.Rounded.Person, null, Modifier.size(54.dp), tint = MaterialTheme.colorScheme.outline) else Face(name.ifBlank { "?" }, kept, 116.dp) }
                Box(Modifier.align(Alignment.BottomEnd).size(38.dp).background(MaterialTheme.colorScheme.secondary, CircleShape), Alignment.Center) { Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSecondary) }
            }
            if (picture != null || kept != null) TextButton({ picture = null; kept = null }) { Text(t(R.string.people_photo_none)) }
        }
        Input(t(R.string.people_name), name, typing = Typing.NAME, limit = 60, help = t(R.string.people_name_help)) { name = it; if (!typed) handle = suggested(it) }
        Input(t(R.string.people_handle), handle, typing = Typing.URL, limit = 20, prefix = "@", error = when { handle.isNotEmpty() && !handle.matches(handleRule) -> t(R.string.people_handle_rule); free == false -> t(R.string.people_e_handle_taken); else -> null },
            help = if (free == true) t(R.string.people_handle_free) else t(R.string.people_handle_help)) { typed = true; handle = it.lowercase().filter { c -> c in 'a'..'z' || c in '0'..'9' || c == '_' } }
        Input(t(R.string.people_bio), bio, lines = 3, limit = 300, help = t(R.string.people_bio_help)) { bio = it }
        Input(t(R.string.people_home), home, typing = Typing.NAME, limit = 60, help = t(R.string.people_home_help)) { home = it }
        Section(t(R.string.people_been))
        val all = lands + been.filter { it !in lands }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            all.mapNotNull { stage.atlas.country(it) }.forEach { land -> Chip(flag(land.iso) + " " + land.label(), land.id in lands) { lands = ArrayList(if (land.id in lands) lands - land.id else lands + land.id) } }
            Chip(t(R.string.people_add_country), false, Icons.Rounded.Add) { choosing = true }
        }
        Card(color = MaterialTheme.colorScheme.tertiaryContainer) {
            Row(Modifier, Arrangement.spacedBy(12.dp)) { Icon(Icons.Rounded.Public, null); Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(t(R.string.people_public), style = MaterialTheme.typography.titleSmall); Text(t(R.string.people_public_text), style = MaterialTheme.typography.bodySmall) } }
            if (old == null) Ticked(t(R.string.people_agree), agreed) { agreed = it }
        }
        task.trouble?.let { Banner(t(it), tone = Tone.ERROR) }
    }
    if (choosing) CountrySheet(t(R.string.people_been), { choosing = false }) { id -> choosing = false; if (id != null && id !in lands) lands = ArrayList(lands + id) }
}

/** "Nila Rahman" becomes "nila_rahman". A Bengali name has no letters a handle can use, so that person chooses freely. */
internal fun suggested(name: String) = plain(name).filter { it in 'a'..'z' || it in '0'..'9' || it == ' ' }.trim().replace(Regex(" +"), "_").take(20)
