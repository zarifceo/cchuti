package app.chhuti.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant

/** One request at a time from a screen, with the words for what went wrong. */
@Stable
internal class Errand(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false); private set
    var problem by mutableStateOf<Int?>(null)
    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        scope.launch { try { action() } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = problem(e) } finally { busy = false } }
    }
}
@Composable internal fun rememberErrand(): Errand { val scope = rememberCoroutineScope(); return remember { Errand(scope) } }

/** Moves a shared trip out of the group's hands into a private copy, and opens or deletes that copy. */
private fun Stage.leaveGroup(trip: String, keep: Boolean) {
    val copy = newId()
    book.edit { it.keepOwnCopy(trip, copy) }
    nav.leave(trip)
    if (keep) nav.open(Page.OfTrip(copy)) else book.delete(copy)
}

// On the overview

/** Anything about sharing that needs the traveller's attention. */
@Composable internal fun ShareNotices(view: TripView) {
    val stage = stage()
    val link = view.link ?: return
    val state = stage.desk.syncing.collectAsState().value[view.id]
    if (link.ended.isNotEmpty()) {
        Banner(t(R.string.share_ended_text), tone = Tone.WARN, title = t(R.string.share_ended), action = t(R.string.keep_my_copy), second = t(R.string.delete), onSecond = { stage.leaveGroup(view.id, keep = false) }) { stage.leaveGroup(view.id, keep = true) }
        return
    }
    if (link.clashes.isNotEmpty()) Banner(t(R.string.clash_text), tone = Tone.WARN, title = many(R.plurals.clashes, link.clashes.size), action = t(R.string.look)) { stage.nav.open(Page.Together(view.id)) }
    when (state) {
        SyncState.Offline -> if (view.unsent) Banner(t(R.string.waiting_to_send))
        SyncState.SignInAgain, SyncState.NeedsUpdate, is SyncState.Refused -> Banner(syncText(view, state), tone = Tone.ERROR)
        else -> Unit
    }
}

private val TripView.unsent get() = link != null && (link.revision == 0 || link.sent != null || trip.updatedAt > link.syncedAt)

@Composable private fun syncText(view: TripView, state: SyncState?): String = when (state) {
    SyncState.Working -> t(R.string.sync_working)
    SyncState.Offline -> t(if (view.unsent) R.string.waiting_to_send else R.string.sync_offline)
    SyncState.SignInAgain -> t(R.string.error_signed_out)
    SyncState.NeedsUpdate -> t(R.string.sync_update)
    is SyncState.Refused -> t(R.string.sync_refused) + " " + t(problem(ServiceError(state.code.removePrefix("HTTP ").toIntOrNull() ?: 400, state.code)))
    SyncState.Done, null -> if (view.link?.revision == 0) t(R.string.waiting_to_send) else t(R.string.sync_done, view.link?.syncedAt?.takeIf { it > 0 }?.let { moment(Instant.ofEpochMilli(it)) } ?: "–")
}

@Composable internal fun PeopleCard(view: TripView) {
    val stage = stage()
    val link = view.link
    if (link == null) {
        Card(onClick = { stage.nav.open(Page.Together(view.id)) }, color = MaterialTheme.colorScheme.primaryContainer) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Rounded.GroupAdd, null)
                Column(Modifier.weight(1f)) { Strong(t(R.string.plan_together)); Text(t(R.string.plan_together_text), style = MaterialTheme.typography.bodySmall) }
                Icon(Icons.Rounded.ChevronRight, null)
            }
        }
        return
    }
    if (link.ended.isNotEmpty()) return
    val state = stage.desk.syncing.collectAsState().value[view.id]
    Card(onClick = { stage.nav.open(Page.Together(view.id)) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (link.members.isEmpty()) Icon(Icons.Rounded.Group, null) else Faces(link.members.map { it.name })
            Column(Modifier.weight(1f)) {
                Text(link.members.joinToString { it.name }.ifBlank { t(R.string.shared_trip) }, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                Hint(if (view.canEdit) syncText(view, state) else t(R.string.viewer_note))
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// Votes

@Composable internal fun Polls(view: TripView) {
    var asking by rememberSaveable { mutableStateOf(false) }
    if (view.trip.polls.isEmpty() && !view.canEdit) return
    Section(t(R.string.votes), action = if (view.canEdit) t(R.string.ask_group) else null) { asking = true }
    if (view.trip.polls.isEmpty()) Hint(t(R.string.votes_text))
    view.trip.polls.sortedBy { it.closed }.forEach { PollCard(view, it) }
    if (asking) PollSheet(view) { asking = false }
}

@Composable private fun PollCard(view: TripView, poll: Poll) {
    val me = view.me
    var menu by remember { mutableStateOf(false) }
    val gone = t(R.string.vote_removed)
    val votes = poll.votes.filterValues { choice -> poll.options.any { it.id == choice } }
    val most = poll.options.maxOfOrNull { option -> votes.values.count { it == option.id } } ?: 0
    fun change(edit: (Poll) -> Poll) = view.edit { trip -> trip.copy(polls = trip.polls.map { if (it.id == poll.id) edit(it) else it }) }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Strong(poll.question, lines = Int.MAX_VALUE); Hint(if (poll.closed) t(R.string.vote_closed) else many(R.plurals.voted, votes.size)) }
            if (view.canEdit) Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, t(R.string.more_for, poll.question)) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(t(if (poll.closed) R.string.vote_reopen else R.string.vote_close)) }, { menu = false; change { it.copy(closed = !it.closed) } })
                    DropdownMenuItem({ Text(t(R.string.vote_remove)) }, { menu = false; view.edit(gone) { trip -> trip.copy(polls = trip.polls.filterNot { it.id == poll.id }) } })
                }
            }
        }
        poll.options.forEach { option ->
            val names = votes.filterValues { it == option.id }.keys.map { view.nameOf(it) ?: t(R.string.former_member) }
            val mine = me != null && votes[me] == option.id
            val leads = poll.closed && names.isNotEmpty() && names.size == most
            val can = view.canEdit && !poll.closed && me != null
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).then(if (can) Modifier.clickable(role = Role.RadioButton) { change { it.copy(votes = if (mine) it.votes - me!! else it.votes + (me!! to option.id)) } } else Modifier)
                .semantics(mergeDescendants = true) { selected = mine }.padding(vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(if (mine) Icons.Rounded.CheckCircle else if (leads) Icons.Rounded.EmojiEvents else Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(22.dp), tint = if (mine || leads) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline)
                    Text(option.text, Modifier.weight(1f), fontWeight = if (leads) FontWeight.SemiBold else null)
                    Text(num(names.size), style = MaterialTheme.typography.titleSmall)
                }
                Meter(if (votes.isEmpty()) 0f else names.size.toFloat() / votes.size, height = 6.dp)
                if (names.isNotEmpty()) Hint(names.joinToString())
            }
        }
    }
}

@Composable private fun PollSheet(view: TripView, close: () -> Unit) = Sheet(t(R.string.ask_group), close) {
    var question by rememberSaveable { mutableStateOf("") }
    var options by rememberSaveable { mutableStateOf(arrayListOf("", "")) }
    val filled = options.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    Input(t(R.string.question), question, limit = 200, help = t(R.string.question_help)) { question = it }
    options.forEachIndexed { i, text -> Input(t(R.string.answer_number, i + 1), text, limit = 120) { value -> options = ArrayList(options.toMutableList().apply { this[i] = value }) } }
    if (options.size < 8) TextButton({ options = ArrayList(options + "") }) { Text(t(R.string.another_answer)) }
    BigButton(t(R.string.start_vote), enabled = question.isNotBlank() && filled.size > 1) {
        view.edit { it.copy(polls = it.polls + Poll(newId(), question.trim(), filled.map { text -> PollOption(newId(), text) })) }
        close()
    }
    Spacer(Modifier.height(60.dp))
}

// Comments

/** What the group says about a stop, a bill, or with an empty [about] the whole trip. */
@Composable internal fun Talk(view: TripView, about: String) {
    val all = view.trip.comments.filter { it.about == about }.sortedBy { it.at }
    var older by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    val gone = t(R.string.comment_removed)
    if (all.isEmpty() && !view.canEdit) return
    Section(t(R.string.comments), action = if (all.size > 4) t(if (older) R.string.show_less else R.string.show_all) else null) { older = !older }
    all.takeLast(if (older) all.size else 4).forEach { comment ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val name = view.nameOf(comment.by) ?: comment.name
            Avatar(name)
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Hint(name + " · " + moment(Instant.ofEpochMilli(comment.at)))
                Text(comment.text)
            }
            if (comment.by == view.me && view.canEdit) IconButton({ view.edit(gone) { trip -> trip.copy(comments = trip.comments.filterNot { it.id == comment.id }) } }) { Icon(Icons.Rounded.Close, t(R.string.remove_comment), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    val me = view.me
    if (!view.canEdit || me == null) return
    fun send() {
        if (text.isBlank()) return
        val comment = Comment(newId(), me, view.nameOf(me) ?: view.link?.name.orEmpty(), text.trim(), System.currentTimeMillis(), about)
        view.edit { it.copy(comments = it.comments + comment) }
        text = ""
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Input(t(R.string.write_comment), text, Modifier.weight(1f), lines = if (text.length > 60) 2 else 1, limit = 1000, done = ::send) { text = it }
        RoundButton(Icons.AutoMirrored.Rounded.Send, t(R.string.send_comment), enabled = text.isNotBlank(), back = MaterialTheme.colorScheme.secondary, front = MaterialTheme.colorScheme.onSecondary, onClick = ::send)
    }
}

// Everything about the group

@Composable internal fun TogetherPage(view: TripView) {
    val stage = stage()
    val link = view.link
    Page(t(R.string.plan_together), stage.nav::back) {
        if (stage.desk.cloud == null) { AccountNote(R.string.needs_account); return@Page }
        if (link == null) StartSharing(view) else if (link.ended.isNotEmpty()) ShareNotices(view) else Group(view, link, stage.desk.cloud!!)
    }
}

@Composable private fun StartSharing(view: TripView) {
    val stage = stage()
    val errand = rememberErrand()
    var name by rememberSaveable { mutableStateOf(stage.home.settings.name) }
    Empty(Icons.Rounded.GroupAdd, t(R.string.share_title), t(R.string.share_text))
    Input(t(R.string.your_name_here), name, typing = Typing.NAME, limit = 60) { name = it }
    errand.problem?.let { Banner(t(it), tone = Tone.ERROR) }
    BigButton(t(R.string.share_start), enabled = name.isNotBlank(), busy = errand.busy, icon = Icons.Rounded.Group) {
        stage.home.settings.name = name.trim()
        errand.run {
            try { stage.desk.sync!!.share(view.id, name.trim()) } catch (e: ServiceError) {
                if (e.code != "trip_taken") throw e
                // This id still belongs to a group this account once left. The plan goes on under a new one.
                val copy = view.trip.copy(id = newId())
                stage.book.edit { state -> state.copy(trips = state.trips.map { if (it.id == view.id) copy else it }) }
                stage.nav.leave(view.id)
                stage.nav.open(Page.OfTrip(copy.id))
                stage.nav.open(Page.Together(copy.id))
                stage.desk.sync!!.share(copy.id, name.trim())
            }
            stage.desk.refresh(view.id)
        }
    }
    Hint(t(R.string.share_private))
}

@Composable private fun Group(view: TripView, link: ShareLink, cloud: Cloud) {
    val stage = stage()
    val errand = rememberErrand()
    val state = stage.desk.syncing.collectAsState().value[view.id]
    val owner = link.role == "owner"
    val circle = circle()
    val context = LocalContext.current
    var managing by rememberSaveable { mutableStateOf<String?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var stopping by rememberSaveable { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(when (state) { SyncState.Offline -> Icons.Rounded.CloudOff; SyncState.Working -> Icons.Rounded.CloudSync; is SyncState.Refused, SyncState.SignInAgain, SyncState.NeedsUpdate -> Icons.Rounded.CloudOff; else -> Icons.Rounded.CloudDone }, null, tint = MaterialTheme.colorScheme.secondary)
        Text(syncText(view, state), Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
        TextButton({ errand.run { stage.desk.refresh(view.id) } }, enabled = !errand.busy) { Text(t(R.string.sync_now)) }
    }
    if (!view.canEdit) Banner(t(R.string.viewer_note))
    link.clashes.forEach { ClashCard(view, it) }
    if (owner) Inviting(view, cloud)
    errand.problem?.let { Banner(t(it), tone = Tone.ERROR) }

    // Who is in it is only known once the server has answered.
    if (link.members.isNotEmpty()) Section(t(R.string.members))
    if (link.members.isNotEmpty()) Card(padding = 4.dp, gap = 0.dp) {
        link.members.forEach { member ->
            val me = member.id == view.me
            val person = view.trip.travellers.find { it.member == member.id }
            Line(member.name + if (me) " (" + t(R.string.you) + ")" else "", Modifier.padding(horizontal = 12.dp), listOfNotNull(t(roleName(member.role)), person?.name?.takeIf { it != member.name }).joinToString(" · "), Icons.Rounded.Person,
                onClick = if (me || owner) ({ managing = member.id }) else null)
        }
    }
    if (view.canEdit) WhoAmI(view, link)
    Line(t(R.string.history), detail = t(R.string.history_text), icon = Icons.Rounded.History) { stage.nav.open(Page.History(view.id)) }
    if (owner) Line(t(R.string.stop_sharing), detail = t(R.string.stop_sharing_text), icon = Icons.Rounded.GroupRemove, tint = MaterialTheme.colorScheme.error) { stopping = true }
    else Line(t(R.string.leave_trip), detail = t(R.string.leave_trip_text), icon = Icons.Rounded.GroupRemove, tint = MaterialTheme.colorScheme.error) { leaving = true }

    managing?.let { id -> link.members.find { it.id == id }?.let { MemberSheet(view, it, cloud) { managing = null } } }
    if (stopping) Ask(t(R.string.stop_sharing), t(R.string.stop_sharing_ask), t(R.string.stop_sharing), danger = true, dismiss = { stopping = false }) {
        stopping = false
        errand.run { stage.home.backend.value?.community?.stopSharing(view.id) ?: cloud.signed { stopSharing(it, view.id) }; stage.book.link(view.id) { null }; circle?.forget(view.id); context.chatForget(cloud.me, view.id) }
    }
    if (leaving) {
        var keep by rememberSaveable { mutableStateOf(true) }
        Ask(t(R.string.leave_trip), t(R.string.leave_trip_ask), t(R.string.leave_trip), danger = true, dismiss = { leaving = false }, extra = { Switched(t(R.string.keep_my_copy), keep) { keep = it } }) {
            leaving = false
            errand.run { cloud.signed { removeMember(it, view.id, cloud.me) }; stage.leaveGroup(view.id, keep) }
        }
    }
}

/** "ABCDE-FGHJK" is easier to read out than ten letters in a row. */
internal fun spelled(code: String) = if (code.length == 10) code.take(5) + "-" + code.drop(5) else code

@Composable private fun Inviting(view: TripView, cloud: Cloud) {
    val context = LocalContext.current
    val errand = rememberErrand()
    var role by rememberSaveable { mutableStateOf("editor") }
    var days by rememberSaveable { mutableIntStateOf(7) }
    var code by rememberSaveable { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<List<Invite>?>(null) }
    var showing by rememberSaveable { mutableStateOf(false) }
    Section(t(R.string.invite))
    val made = code
    if (made == null) {
        WrapChips(listOf("editor", "viewer"), listOf(role), single = true, label = { t(if (it == "editor") R.string.invite_editor else R.string.invite_viewer) }) { role = it }
        Hint(t(R.string.invite_days))
        WrapChips(listOf(1, 7, 30), listOf(days), single = true, label = { many(R.plurals.days, it) }) { days = it }
        Hint(t(R.string.invite_history))
        BigButton(t(R.string.invite_make), busy = errand.busy, enabled = view.link?.revision != 0, icon = Icons.Rounded.PersonAdd) { errand.run { code = cloud.signed { createInvite(it, view.id, role, days) }; open = null } }
        if (view.link?.revision == 0) Hint(t(R.string.waiting_to_send))
    } else Card(color = MaterialTheme.colorScheme.secondaryContainer) {
        Hint(t(R.string.invite_code), color = MaterialTheme.colorScheme.onSecondaryContainer)
        val letters = spelled(made)
        SelectionContainer { Text(letters, Modifier.semantics { contentDescription = letters.toList().joinToString(" ") }, fontFamily = FontFamily.Monospace, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp) }
        Hint(t(R.string.invite_once), color = MaterialTheme.colorScheme.onSecondaryContainer)
        val message = t(R.string.invite_message, view.trip.name, letters, "chhuti://join/$made")
        val title = t(R.string.invite)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton(t(R.string.send_list), Modifier.weight(1f), icon = Icons.Rounded.Share) { context.shareText(message, title) }
            TextButton({ code = null }, Modifier.height(54.dp)) { Text(t(R.string.done)) }
        }
    }
    errand.problem?.let { Banner(t(it), tone = Tone.ERROR) }
    TextButton({ showing = !showing }) { Text(t(if (showing) R.string.show_less else R.string.open_invites)) }
    if (showing) {
        LaunchedEffect(open == null) { if (open == null) errand.run { open = cloud.signed { invites(it, view.id) } } }
        open?.let { list ->
            if (list.isEmpty()) Hint(t(R.string.no_invites))
            list.forEach { invite ->
                Line(t(roleName(invite.role)), detail = t(R.string.invite_until, moment(invite.expiresAt), invite.usesLeft), icon = Icons.Rounded.MailOutline, end = {
                    TextButton({ errand.run { cloud.signed { revokeInvite(it, invite.id) }; open = list - invite } }) { Text(t(R.string.invite_cancel)) }
                })
            }
        }
    }
}

/** Which of the trip's travellers uses this phone, so that bills and votes know whose they are. */
@Composable private fun WhoAmI(view: TripView, link: ShareLink) {
    val me = view.me ?: return
    val trip = view.trip
    val mine = trip.travellers.find { it.member == me }
    val free = trip.travellers.filter { it.member == null || it.member == me }
    Section(t(R.string.which_traveller))
    WrapChips(free, listOfNotNull(mine), single = true, label = { it.name }) { person ->
        view.edit { old -> old.copy(travellers = old.travellers.map { when { it.id == person.id -> it.copy(member = if (it.member == me) null else me); it.member == me -> it.copy(member = null); else -> it } }) }
    }
    if (mine == null) {
        Hint(t(R.string.which_traveller_text))
        val name = link.name.ifBlank { view.nameOf(me).orEmpty() }
        if (trip.travellers.size < 40 && trip.travellers.none { it.name.equals(name, true) }) TextButton({ view.edit { old -> if (old.travellers.any { it.member == me }) old else old.copy(travellers = old.travellers + Traveller(newId(), name, "Adult", member = me)) } }) { Text(t(R.string.add_me, name)) }
    }
}

@Composable private fun MemberSheet(view: TripView, member: Member, cloud: Cloud, close: () -> Unit) = Sheet(member.name, close) {
    val stage = stage()
    val errand = rememberErrand()
    var name by rememberSaveable { mutableStateOf(member.name) }
    var handing by rememberSaveable { mutableStateOf(false) }
    if (member.id == view.me) {
        Input(t(R.string.your_name_here), name, typing = Typing.NAME, limit = 60) { name = it }
        BigButton(t(R.string.save_changes), enabled = name.isNotBlank(), busy = errand.busy) {
            errand.run { cloud.signed { rename(it, view.id, name.trim()) }; stage.book.link(view.id) { it?.copy(name = name.trim()) }; stage.desk.refresh(view.id); close() }
        }
    } else {
        for ((role, text) in listOf("editor" to R.string.invite_editor, "viewer" to R.string.invite_viewer))
            Line(t(roleName(role)), detail = t(text), icon = if (role == "editor") Icons.Rounded.Edit else Icons.Rounded.Visibility, end = { if (member.role == role) Icon(Icons.Rounded.Check, null) }, selected = member.role == role) {
                errand.run { cloud.signed { setRole(it, view.id, member.id, role) }; stage.desk.refresh(view.id); close() }
            }
        Line(t(R.string.make_owner), detail = t(R.string.make_owner_text), icon = Icons.Rounded.Key) { handing = true }
        Line(t(R.string.remove_member), detail = t(R.string.remove_member_text), icon = Icons.Rounded.PersonRemove, tint = MaterialTheme.colorScheme.error) {
            errand.run { cloud.signed { removeMember(it, view.id, member.id) }; stage.desk.refresh(view.id); close() }
        }
        if (errand.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    errand.problem?.let { Banner(t(it), tone = Tone.ERROR) }
    if (handing) Ask(t(R.string.make_owner), t(R.string.make_owner_ask, member.name), t(R.string.make_owner), dismiss = { handing = false }) {
        handing = false
        errand.run { cloud.signed { setRole(it, view.id, member.id, "owner") }; stage.desk.refresh(view.id); close() }
    }
}

// When two people changed the same thing

@Composable private fun ClashCard(view: TripView, clash: Clash) {
    val stage = stage()
    fun forget() = stage.book.link(view.id) { link -> link?.copy(clashes = link.clashes - clash) }
    val used = t(R.string.clash_used)
    fun use() { view.edit(used) { it.applying(clash) }; forget() }
    // Going back to shorter dates takes plans off their days, as it does in the trip's own form.
    var asking by rememberSaveable { mutableStateOf(false) }
    val (from, to) = listOf("startDate" to view.trip.startDate, "endDate" to view.trip.endDate).map { (field, now) -> clash.mine.text(field)?.takeIf { clash.path.size < 2 && Dates.parseOrNull(it) != null } ?: now }
    val dropped = if (from <= to) view.trip.outside(from, to) else 0
    if (asking) Ask(t(R.string.shorten_title), t(R.string.shorten_text), t(R.string.clash_use_mine), dismiss = { asking = false }) { asking = false; use() }
    Card(color = MaterialTheme.colorScheme.tertiaryContainer) {
        Strong(clashTitle(view.trip, clash))
        if (clash.theirs.isEmpty()) Text(t(R.string.clash_day_gone))
        clash.mine.keys.filter { it in shownFields || clash.mine.size == 1 }.forEach { field ->
            Text(t(R.string.clash_mine, fieldName(field), fieldText(view.trip, field, clash.mine)), style = MaterialTheme.typography.bodySmall)
            if (clash.theirs.isNotEmpty()) Text(t(R.string.clash_theirs, fieldName(field), fieldText(view.trip, field, clash.theirs)), style = MaterialTheme.typography.bodySmall)
        }
        Row {
            if (view.canEdit && (clash.theirs.isNotEmpty() || clash.path.size > 1 && view.trip.days.any { it.date == clash.path[1] })) TextButton({ if (dropped > 0) asking = true else use() }) { Text(t(R.string.clash_use_mine)) }
            TextButton({ forget() }) { Text(t(if (clash.theirs.isEmpty()) R.string.done else R.string.clash_keep)) }
        }
    }
}

private val shownFields = setOf("name", "startDate", "endDate", "destination", "budgetBdt", "memo", "label", "original", "currency", "amountBdt", "category", "payerId", "title", "notes", "city", "date", "time", "minutes", "details", "address", "question", "kind", "passport", "member", "who", "done", "place", "by", "split", "closed")

@Composable private fun clashTitle(trip: Trip, clash: Clash): String {
    val id = clash.path.getOrNull(1) ?: return trip.name
    return when (clash.path[0]) {
        "stops" -> trip.stops.find { it.id == id }?.place?.label(); "costs" -> trip.costs.find { it.id == id }?.label; "bookings" -> trip.bookings.find { it.id == id }?.name
        "travellers" -> trip.travellers.find { it.id == id }?.name; "polls" -> trip.polls.find { it.id == id }?.question; "checklist" -> trip.checklist.find { it.id == id }?.name
        "days" -> Dates.parseOrNull(id)?.let { shortDate(id) }; else -> null
    } ?: trip.name
}

@Composable private fun fieldName(field: String): String = t(when (field) {
    "name", "label", "question", "title", "place" -> R.string.place_name; "startDate", "endDate", "date" -> R.string.date; "destination", "city", "countryId" -> R.string.destination
    "budgetBdt" -> R.string.field_budget; "memo", "notes", "details" -> R.string.notes_short; "original", "amountBdt" -> R.string.amount; "currency" -> R.string.currency; "payerId" -> R.string.who_paid
    "time" -> R.string.time; "minutes" -> R.string.time_there; "address" -> R.string.address; "split" -> R.string.split_between; "rates" -> R.string.field_rates; else -> R.string.details
})

@Composable private fun fieldText(trip: Trip, field: String, values: JsonObject): String {
    val value = values[field]
    val text = when (value) { is JsonPrimitive -> value.contentOrNull; is JsonObject -> value.text("name"); else -> null }.orEmpty()
    return when {
        text.isEmpty() -> t(R.string.empty_value)
        field == "startDate" || field == "endDate" || field == "date" -> Dates.parseOrNull(text)?.let { longDate(text) } ?: text
        field == "time" -> Dates.minutes(text)?.let { clock(it) } ?: text
        field == "minutes" -> text.toIntOrNull()?.let { duration(it) } ?: text
        field == "budgetBdt" || field == "amountBdt" -> text.toLongOrNull()?.let { taka(it) } ?: text
        field == "payerId" || field == "who" -> trip.travellers.find { it.id == text }?.name ?: text
        field == "split" -> t(when (text) { "shares" -> R.string.split_shares; "exact" -> R.string.split_exact; else -> R.string.split_equal })
        else -> text.take(200)
    }
}

// Who changed what

@Composable internal fun HistoryPage(view: TripView) {
    val stage = stage()
    val cloud = stage.desk.cloud
    val errand = rememberErrand()
    var list by remember { mutableStateOf<List<Revision>?>(null) }
    var going by remember { mutableStateOf<Revision?>(null) }
    val said = t(R.string.history_restored)
    LaunchedEffect(Unit) { if (cloud != null) errand.run { list = cloud.signed { history(it, view.id) } } }
    Page(t(R.string.history), stage.nav::back) {
        Hint(t(R.string.history_page_text))
        errand.problem?.let { Banner(t(it), tone = Tone.ERROR, action = t(R.string.try_again)) { errand.run { list = cloud!!.signed { history(it, view.id) } } } }
        if (errand.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        list?.forEachIndexed { i, revision ->
            Card(gap = 4.dp) {
                val name = view.nameOf(revision.author) ?: t(R.string.former_member)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Avatar(name)
                    Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleSmall); Hint(moment(revision.savedAt)) }
                    if (i > 0 && view.canEdit) TextButton({ going = revision }) { Text(t(R.string.go_back_here)) }
                }
                val changes = revision.changes.objects()
                if (changes.isEmpty()) Text(t(if (revision.number == 1) R.string.history_first else R.string.history_other), style = MaterialTheme.typography.bodySmall)
                changes.take(8).forEach { Text("• " + changeText(it), style = MaterialTheme.typography.bodySmall) }
                if (changes.size > 8) Hint(t(R.string.and_more, changes.size - 8))
            }
        }
    }
    going?.let { revision ->
        Ask(t(R.string.go_back_here), t(R.string.go_back_ask, moment(revision.savedAt)), t(R.string.go_back_here), dismiss = { going = null }) {
            going = null
            errand.run {
                val doc = cloud!!.signed { historyDoc(it, view.id, revision.number) }
                view.edit(said) { it.withShared(doc) }
                stage.nav.back()
            }
        }
    }
}

@Composable private fun changeText(change: JsonObject): String {
    val kind = change.text("kind").orEmpty()
    if (kind == "trip") {
        val fields = (change["fields"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        return t(R.string.did_edit, fields.map { if (it == "name") t(R.string.trip_name) else fieldName(it) }.distinct().joinToString().ifBlank { t(R.string.details) })
    }
    val date = change.text("date")?.takeIf { Dates.parseOrNull(it) != null }?.let { shortDate(it) }
    val name = change.text("name") ?: (if (kind == "days") date else null) ?: t(when (kind) {
        "payments" -> R.string.kind_payment; "comments" -> R.string.kind_comment; "ideas" -> R.string.kind_ideas; "costs" -> R.string.bill; "bookings" -> R.string.booking; "days" -> R.string.day; else -> R.string.details
    })
    val said = t(when (change.text("do")) { "add" -> R.string.did_add; "remove" -> R.string.did_remove; else -> R.string.did_edit }, name)
    return if (date != null && name != date) "$said ($date)" else said
}

// Joining

@Composable internal fun JoinPage(start: String) {
    val stage = stage()
    val cloud = stage.desk.cloud
    val errand = rememberErrand()
    var code by rememberSaveable { mutableStateOf(spelled(start.uppercase())) }
    var name by rememberSaveable { mutableStateOf(stage.home.settings.name) }
    val clean = code.filter { it.isLetterOrDigit() }
    Page(t(R.string.join_title), stage.nav::back, bottom = if (cloud == null) null else ({
        BigButton(t(R.string.join), enabled = clean.length == 10 && name.isNotBlank(), busy = errand.busy, icon = Icons.Rounded.GroupAdd) {
            stage.home.settings.name = name.trim()
            errand.run {
                val joined = cloud.signed { join(it, clean, name.trim()) }
                if (!stage.desk.sync!!.adopt(joined.tripId)) throw java.io.IOException("The trip did not arrive")
                stage.nav.replace(Page.OfTrip(joined.tripId))
            }
        }
    })) {
        if (cloud == null) { AccountNote(R.string.needs_account, clean.ifEmpty { null }); return@Page }
        Empty(Icons.Rounded.GroupAdd, t(R.string.join_head), t(R.string.join_text))
        Input(t(R.string.invite_code), code, limit = 16, typing = Typing.INVITE) { code = it.uppercase() }
        Input(t(R.string.your_name_here), name, typing = Typing.NAME, limit = 60) { name = it }
        errand.problem?.let { Banner(t(it), tone = Tone.ERROR) }
    }
}
