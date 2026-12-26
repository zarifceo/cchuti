package app.chhuti.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.launch

private const val MOST_PHOTOS = 8

/** Writes a post: a whole trip, a moment with photos, or a tip. */
@Composable internal fun ComposePage(page: Page.Compose) {
    val stage = stage()
    val circle = circle()
    if (circle == null) { Page(t(R.string.people_share_title), stage.nav::back) { AccountNote(R.string.people_no_account_text) }; return }
    val task = rememberTask()
    LaunchedEffect(circle) { if (!circle.known) task.run { circle.loadMe() } }
    var chosen by rememberSaveable { mutableStateOf(page.trip) }
    val shelf by stage.book.view.collectAsState()
    val trips = (shelf as? Shelf.Open)?.state?.trips.orEmpty()
    val trip = trips.find { it.id == chosen }
    when {
        !circle.known -> Page(t(R.string.people_share_title), stage.nav::back) { task.trouble?.let { Banner(t(it), tone = Tone.WARN, action = t(R.string.try_again)) { task.run { circle.loadMe() } } } ?: Loading(Modifier.fillMaxWidth().height(220.dp)) }
        circle.mine == null -> Page(t(R.string.people_share_title), stage.nav::back) { Empty(Icons.Rounded.PersonAddAlt1, t(R.string.people_profile_first), t(R.string.people_profile_first_text), t(R.string.people_make_profile)) { stage.nav.open(Page.EditPerson) } }
        page.kind == "trip" && trip == null -> Page(t(R.string.people_which_trip), stage.nav::back) {
            Hint(t(R.string.people_which_trip_text))
            val ready = trips.filter { it.stops.isNotEmpty() }.sortedByDescending { it.endDate }
            if (ready.isEmpty()) Empty(Icons.Rounded.Luggage, t(R.string.people_no_trips), t(R.string.people_no_trips_text), t(R.string.plan_a_trip)) { stage.nav.open(Page.NewTrip()) }
            ready.forEach { one -> PhotoCard(one.name, Modifier.fillMaxWidth().height(160.dp), many(R.plurals.days, one.days.size) + " · " + many(R.plurals.stops, one.stops.size), MaterialTheme.shapes.large, picture = { Cover(one, stage.atlas, it) }) { chosen = one.id } }
        }
        else -> Draft(circle, page.kind, trip?.takeIf { page.kind == "trip" })
    }
}

@Composable private fun Draft(circle: Circle, kind: String, trip: Trip?) {
    val stage = stage()
    val context = LocalContext.current
    val words = androidx.compose.ui.platform.LocalResources.current
    val bengali = bengali()
    val scope = rememberCoroutineScope()
    val task = rememberTask()
    var id by rememberSaveable { mutableStateOf(newId()) }
    /** What the last try contained. When that is changed afterwards, the next try is a new post. */
    var tried by rememberSaveable { mutableStateOf<String?>(null) }
    var sent by rememberSaveable { mutableStateOf<String?>(null) }
    val base = trip?.basePlace()
    val first = trip?.let { t(R.string.people_trip_title, many(R.plurals.days, it.days.size), base?.label() ?: it.name) }.orEmpty()
    var title by rememberSaveable { mutableStateOf(first) }
    var body by rememberSaveable { mutableStateOf("") }
    var country by rememberSaveable { mutableStateOf(trip?.mainCountry(stage.atlas)) }
    /** What this person decided about a stop. The others follow what they sound like, also one that arrives while this page is open. */
    var picked by rememberSaveable { mutableStateOf(HashMap<String, Boolean>()) }
    val out = remember(trip, picked) { trip?.run { personalStops().let { own -> stops.map { it.id }.filterNot { picked[it] ?: (it !in own) } } }.orEmpty().toSet() }
    val titles = rememberSaveable(saver = androidx.compose.runtime.saveable.mapSaver({ it.toMap() }, { map -> mutableStateMapOf<String, String>().apply { map.forEach { (k, v) -> put(k, v as String) } } })) { mutableStateMapOf<String, String>() }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var reading by remember { mutableIntStateOf(0) }
    val photos = circle.chosen[id].orEmpty()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MOST_PHOTOS)) { uris ->
        val room = (MOST_PHOTOS - circle.chosen[id].orEmpty().size).coerceAtLeast(0)
        val list = uris.take(room)
        if (uris.size > room) stage.say(words.getString(R.string.people_e_photos))
        reading += list.size
        scope.launch { list.forEach { uri -> try { val snap = shot(context.contentResolver, uri); circle.chosen[id] = circle.chosen[id].orEmpty() + snap } catch (e: UnreadablePhoto) { task.trouble = trouble(e) } finally { reading-- } } }
    }
    // Exactly what will be sent: the same function makes the preview and the post.
    val edited = trip?.copy(days = trip.days.map { day -> titles[day.date]?.let { day.copy(title = it) } ?: day })
    val shown = remember(edited, out) { edited?.published(out) }
    val ready = when (kind) { "trip" -> title.trim().length >= 3 && shown?.stops?.isNotEmpty() == true; "tip" -> title.trim().length >= 3 && body.isNotBlank(); else -> body.isNotBlank() || photos.isNotEmpty() }
    val touched = body.isNotBlank() || photos.isNotEmpty() || title != first || tried != null
    val print = listOf(title.trim(), body.trim(), country, photos.map { it.id }, shown).toString()

    fun discard() {
        circle.chosen.remove(id)
        // A try without an answer may have arrived all the same. Whoever gives up doesn't want it public.
        if (tried != null) circle.scope.launch { task.stop(); try { circle.community.deletePost(id); circle.startOver() } catch (_: ServiceError) { } catch (_: java.io.IOException) { } }
        stage.nav.back()
    }
    fun leave() { if (touched && sent == null) leaving = true else discard() }
    BackHandler { leave() }
    sent?.let { post -> Outcome(circle, post) { circle.chosen.remove(id); stage.nav.replace(it) }; return }

    fun send() = task.run {
        if (tried != null && tried != print) {
            // The earlier try may have arrived although its answer didn't. Then that version goes, and this one takes its place.
            try { circle.community.deletePost(id) } catch (e: ServiceError) { if (e.code != "post_not_found") throw e }
            val next = newId()
            circle.chosen[next] = circle.chosen.remove(id).orEmpty().map { Snap(it.jpeg, it.width, it.height) }
            id = next
        }
        tried = listOf(title.trim(), body.trim(), country, circle.chosen[id].orEmpty().map { it.id }, shown).toString()
        val guide = if (trip != null) stage.atlas.guideFor(base)?.id else null
        val post = circle.community.publish(PostDraft(kind, title.trim(), body.trim(), country, guide, shown, circle.chosen[id].orEmpty(), id))
        circle.keep(listOf(post))
        circle.startOver()
        sent = post.id
        // Asked for in the background, so leaving this page doesn't stop it. The next look at the post has the answer.
        if (post.status == "review") circle.scope.launch {
            val answer = circle.community.review("post", post.id, bengali)
            circle.posts[post.id]?.takeIf { it.status == "review" }?.let { circle.keep(listOf(it.copy(status = answer ?: "waiting"))) }
            if (answer != null) try { circle.keep(listOf(circle.community.post(post.id))) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
        }
    }

    Page(t(when (kind) { "trip" -> R.string.people_new_trip; "tip" -> R.string.people_new_tip; else -> R.string.people_new_moment }), ::leave, gap = 18.dp, bottom = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            task.trouble?.let { Banner(t(it), tone = Tone.ERROR) }
            BigButton(t(R.string.people_publish), enabled = ready && reading == 0, busy = task.busy, icon = Icons.Rounded.Public, onClick = ::send)
        }
    }) {
        if (kind != "tip") Photos(photos, reading, { snap -> circle.chosen[id] = photos - snap }, { snap -> circle.chosen[id] = listOf(snap) + (photos - snap) }) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        Input(t(if (kind == "moment") R.string.people_title_free else R.string.people_title), title, limit = 120, help = if (kind == "tip") t(R.string.people_title_tip) else null) { title = it }
        Input(t(if (kind == "tip") R.string.people_tip_body else R.string.people_story), body, lines = if (kind == "trip") 3 else 5, limit = 4000, help = t(if (kind == "trip") R.string.people_story_trip else if (kind == "tip") R.string.people_story_tip else R.string.people_story_moment)) { body = it }
        val named = remember(trip, title, body) { trip?.travellers.orEmpty().flatMap { it.name.split(' ') }.filter { it.length >= 3 && it != "Traveller" && it != "ভ্রমণকারী" }.distinct().filter { Regex("(?<![\\p{L}\\p{M}])${Regex.escape(it)}(?![\\p{L}])", RegexOption.IGNORE_CASE).containsMatchIn("$title $body") } }
        if (named.isNotEmpty()) Banner(t(R.string.people_names_used, named.joinToString()), tone = Tone.WARN)
        val land = country?.let { stage.atlas.country(it) }
        PickField(t(R.string.people_country), land?.let { flag(it.iso) + " " + it.label() } ?: t(R.string.people_choose_country), icon = Icons.Rounded.Public, onClear = if (country != null) ({ country = null }) else null) { choosing = true }
        if (trip != null && shown != null) {
            WhatShows(trip, shown, out, titles) { stop -> picked = HashMap(picked + (stop to (stop in out))) }
            StaysPrivate(trip)
        }
        Hint(t(R.string.people_publish_text))
    }
    if (choosing) CountrySheet(t(R.string.people_country), { choosing = false }) { country = it; choosing = false }
    if (leaving) Ask(t(R.string.discard_title), t(R.string.discard_text), t(R.string.discard), danger = true, no = t(R.string.keep_editing), dismiss = { leaving = false }) { leaving = false; discard() }
}

/** The chosen photos in a row. The first one is the cover, and a tap on another makes it the first. */
@Composable private fun Photos(list: List<Snap>, reading: Int, remove: (Snap) -> Unit, lead: (Snap) -> Unit, add: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    if (list.isEmpty() && reading == 0) {
        Surface(add, Modifier.fillMaxWidth().heightIn(min = 170.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
            Column(Modifier.padding(18.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(38.dp))
                Text(t(R.string.people_add_photos), style = MaterialTheme.typography.titleMedium)
                Text(t(R.string.people_photos_text), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(list, key = { _, snap -> snap.id }) { i, snap ->
                Box(Modifier.animateItem().size(if (i == 0) 230.dp else 140.dp, 210.dp).clip(shape)) {
                    SnapPhoto(snap, t(R.string.people_photo_number, i + 1, list.size), Modifier.fillMaxSize().then(if (i == 0) Modifier else Modifier.clickable(onClickLabel = t(R.string.people_make_cover), role = Role.Button) { lead(snap) }))
                    if (i == 0) Tag(t(R.string.people_cover), Modifier.align(Alignment.BottomStart).padding(10.dp), back = MaterialTheme.colorScheme.surfaceContainerLowest)
                    RoundButton(Icons.Rounded.Close, t(R.string.people_photo_remove, i + 1), Modifier.align(Alignment.TopEnd).padding(6.dp)) { remove(snap) }
                }
            }
            items(reading) { Loading(Modifier.size(140.dp, 210.dp), shape) }
            if (list.size + reading < MOST_PHOTOS) item(key = "add") {
                val label = t(R.string.people_add_photos)
                Box(Modifier.size(84.dp, 210.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(role = Role.Button, onClick = add), Alignment.Center) { Icon(Icons.Rounded.AddPhotoAlternate, label, tint = MaterialTheme.colorScheme.secondary) }
            }
        }
        Hint(t(R.string.people_photos_text))
    }
}

/** Every day and stop that becomes public, with the words that go with it. */
@Composable private fun WhatShows(trip: Trip, shown: PublishedTrip, out: Set<String>, titles: MutableMap<String, String>, toggle: (String) -> Unit) {
    val personal = remember(trip) { trip.personalStops() }
    var open by rememberSaveable { mutableStateOf(trip.days.size <= 4) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Section(t(R.string.people_shows))
        Hint(t(R.string.people_shows_text, many(R.plurals.days, shown.days), many(R.plurals.stops, shown.stops.size)))
    }
    val days = trip.days.withIndex().toList()
    (if (open) days else days.take(2)).forEach { (i, day) ->
        val stops = trip.stops.filter { it.date == day.date }
        Column(Modifier.padding(top = 6.dp), Arrangement.spacedBy(2.dp)) {
            val title = titles[day.date] ?: day.title
            val kept = shown.plan.find { it.day == i + 1 }
            Input(t(R.string.day_number, i + 1), title, limit = 80, help = listOfNotNull(kept?.city?.label(), kept?.transport?.takeIf { it.isNotBlank() }?.let { t(transportName(it)) }).joinToString(" · ").ifEmpty { null },
                error = if (title.isNotBlank() && kept?.title.isNullOrBlank()) t(R.string.people_title_hidden) else null) { titles[day.date] = it }
            stops.forEach { StopTick(it, it.id !in out, it.id in personal, toggle) }
        }
    }
    val loose = trip.stops.filter { stop -> trip.days.none { it.date == stop.date } }
    if (open && loose.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { Strong(t(R.string.people_loose)); loose.forEach { StopTick(it, it.id !in out, it.id in personal, toggle) } }
    if (!open) SoftButton(many(R.plurals.people_more_days, days.size - 2), Modifier.fillMaxWidth()) { open = true }
}

@Composable private fun StopTick(stop: Stop, on: Boolean, personal: Boolean, toggle: (String) -> Unit) =
    Ticked(stop.place.label(), on, listOfNotNull(Dates.minutes(stop.time)?.let { clock(it) }, duration(stop.minutes), if (personal) t(R.string.people_personal) else null).joinToString(" · "), end = { PlacePhoto(stop.place, Modifier.size(46.dp).clip(MaterialTheme.shapes.extraSmall)) }) { toggle(stop.id) }

/** What this trip holds that nobody else will see. */
@Composable private fun StaysPrivate(trip: Trip) = Card(color = MaterialTheme.colorScheme.secondaryContainer) {
    Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(Icons.Rounded.Lock, null); Text(t(R.string.people_private), style = MaterialTheme.typography.titleMedium) }
    val kept = listOfNotNull(t(R.string.people_p_dates), many(R.plurals.people_p_names, trip.travellers.size),
        (trip.bookings.size).takeIf { it > 0 }?.let { many(R.plurals.people_p_bookings, it) },
        t(R.string.people_p_money), t(R.string.people_p_notes))
    kept.forEach { Row(Modifier, Arrangement.spacedBy(10.dp)) { Icon(Icons.Rounded.Check, null, Modifier.size(19.dp)); Text(it, style = MaterialTheme.typography.bodySmall) } }
}

/** After sending: Astra has a look, and the person learns what came of it. */
@Composable private fun Outcome(circle: Circle, id: String, leave: (Page) -> Unit) {
    val stage = stage()
    val post = circle.posts[id]
    // After a restart nothing is known about it until the server has been asked.
    LaunchedEffect(circle, id) { if (circle.posts[id] == null) try { circle.keep(listOf(circle.community.post(id))) } catch (_: ServiceError) { } catch (_: java.io.IOException) { } }
    val status = post?.status ?: "review"
    val again = rememberCoroutineScope()
    val bengali = bengali()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        AnimatedContent(status, transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.9f)) togetherWith fadeOut() }, label = "review") { now ->
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                when (now) {
                    "review" -> Thinking(listOf(t(R.string.people_looking), t(R.string.people_looking_more)))
                    "live" -> Badge(Icons.Rounded.Check, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.onSecondary)
                    "waiting" -> Badge(Icons.Rounded.HourglassTop, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    else -> Badge(Icons.Rounded.VisibilityOff, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                }
                val (head, text) = when (now) { "review" -> null to R.string.people_looking_text; "live" -> R.string.people_live to R.string.people_live_text; "waiting" -> R.string.people_waiting to R.string.people_waiting_text; else -> R.string.people_blocked to R.string.people_blocked_text }
                if (head != null) Text(t(head), Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text(t(text), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                if (now == "blocked" && post?.reason?.isNotBlank() == true) Banner(post.reason, tone = Tone.WARN)
            }
        }
        if (status != "review") BigButton(t(R.string.people_see_post)) { leave(Page.OfPost(id)) }
        if (status == "waiting") SoftButton(t(R.string.people_look_again), Modifier.fillMaxWidth()) {
            circle.keep(listOf(post!!.copy(status = "review")))
            again.launch { val answer = circle.community.review("post", id, bengali); circle.posts[id]?.let { circle.keep(listOf(it.copy(status = answer ?: "waiting"))) }; if (answer != null) try { circle.keep(listOf(circle.community.post(id))) } catch (_: SignedOut) { } catch (_: ServiceError) { } catch (_: java.io.IOException) { } }
        }
        TextButton({ stage.nav.back() }) { Text(t(if (status == "review") R.string.people_no_wait else R.string.done)) }
    }
}

@Composable private fun Badge(icon: androidx.compose.ui.graphics.vector.ImageVector, back: Color, front: Color) = Box(Modifier.size(104.dp).background(back, CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(52.dp), tint = front) }
