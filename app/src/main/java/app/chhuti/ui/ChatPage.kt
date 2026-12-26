package app.chhuti.ui

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// How far somebody has read, per trip

private fun Context.readMarks() = getSharedPreferences("chat", Context.MODE_PRIVATE)
private fun mark(me: String, trip: String) = "$me/$trip"
/** Everything up to this number has been on screen. -1 before the chat was opened for the first time. */
internal fun Context.chatRead(me: String, trip: String): Long = readMarks().getLong(mark(me, trip), -1)
internal fun Context.chatRead(me: String, trip: String, seq: Long) { if (seq > chatRead(me, trip)) readMarks().edit { putLong(mark(me, trip), seq) } }

/** The same, once the chat has been asked. A trip that is shared anew under its old id counts its messages from 1 again. */
internal fun Context.chatRead(me: String, trip: String, chat: ChatState): Long {
    val read = chatRead(me, trip)
    if (!chat.loaded || read <= chat.last) return read
    readMarks().edit { putLong(mark(me, trip), 0) }
    return 0
}

/** For a trip that isn't shared any more. */
internal fun Context.chatForget(me: String, trip: String) = readMarks().edit { remove(mark(me, trip)) }

internal fun ChatState.unread(after: Long) = messages.count { it.seq > after && !it.mine && !it.deleted }

/** How many messages wait in a trip's chat, for the badge on its button. Asks once a minute while the screen is open. */
@Composable internal fun chatUnread(view: TripView): Int {
    val circle = circle()
    if (circle == null || !view.shared) return 0
    val context = LocalContext.current
    val chat = remember(circle, view.id) { circle.chat(view.id) }
    val state by chat.state.collectAsState()
    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(chat, life) {
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { try { chat.refresh() } catch (_: SignedOut) { return@repeatOnLifecycle } catch (_: ServiceError) { } catch (_: java.io.IOException) { }; delay(60_000) }
        }
    }
    return state.unread(context.chatRead(circle.me, view.id, state))
}

// The chat

/** One line of the conversation as it is drawn. The list runs from the newest to the oldest. */
private sealed interface ChatRow {
    val key: String
    /** Two messages sent at once around midnight can stand in the wrong order, and then a date comes twice. */
    class Day(val date: LocalDate, val before: String) : ChatRow { override val key get() = "day-$before" }
    data object New : ChatRow { override val key = "new" }
    /** [first] and [last] of a few lines by the same person in a row. */
    class Said(val message: ChatMessage, val first: Boolean, val last: Boolean) : ChatRow { override val key get() = message.id }
    class Going(val message: Outgoing) : ChatRow { override val key get() = message.id }
}

private fun rows(state: ChatState, read: Long, zone: ZoneId): List<ChatRow> = buildList {
    val list = state.messages
    fun day(m: ChatMessage) = (instant(m.at) ?: Instant.EPOCH).atZone(zone).toLocalDate()
    fun together(a: ChatMessage?, b: ChatMessage?) = a != null && b != null && a.author == b.author && day(a) == day(b) && java.time.Duration.between(instant(a.at) ?: Instant.EPOCH, instant(b.at) ?: Instant.EPOCH).toMinutes() < 10
    val new = list.firstOrNull { it.seq > read && !it.mine && !it.deleted }?.takeIf { read >= 0 && it != list.first() }
    list.forEachIndexed { i, m ->
        if (i == 0 && !state.older || i > 0 && day(m) != day(list[i - 1])) add(ChatRow.Day(day(m), m.id))
        if (m == new) add(ChatRow.New)
        add(ChatRow.Said(m, !together(list.getOrNull(i - 1), m) || m == new, !together(m, list.getOrNull(i + 1)) || list.getOrNull(i + 1) == new))
    }
    state.sending.forEach { add(ChatRow.Going(it)) }
}.asReversed()

@Composable internal fun ChatPage(view: TripView) {
    val stage = stage()
    val circle = circle()
    if (circle == null || !view.shared) {
        Page(t(R.string.people_chat), stage.nav::back) {
            if (stage.desk.cloud == null && LocalAccountDoor.current != null) AccountNote(R.string.people_chat_no_account)
            else if (stage.desk.cloud == null) Empty(Icons.Rounded.Forum, t(R.string.people_chat_none), t(R.string.people_chat_no_account))
            else Empty(Icons.Rounded.Forum, t(R.string.people_chat_none), t(R.string.people_chat_share_first), t(R.string.plan_together)) { stage.nav.open(Page.Together(view.id)) }
        }
        return
    }
    val context = LocalContext.current
    val chat = remember(circle, view.id) { circle.chat(view.id) }
    val state by chat.state.collectAsState()
    val life = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    // The line between read and new stays where it was when the chat was opened.
    val read = rememberSaveable { context.chatRead(circle.me, view.id) }
    var text by rememberSaveable { mutableStateOf("") }
    var answering by rememberSaveable { mutableStateOf<String?>(null) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var trouble by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(chat, life) { life.repeatOnLifecycle(Lifecycle.State.STARTED) {
        // The first look says what went wrong. After that the chat keeps asking quietly.
        try { if (!state.loaded) try { chat.refresh(); trouble = null } catch (e: ServiceError) { if (e.code != "trip_not_found") trouble = trouble(e) } catch (_: java.io.IOException) { }; chat.watch() } catch (e: SignedOut) { trouble = trouble(e) }
    } }
    // Back online: what waited goes out by itself.
    LaunchedEffect(state.offline) { if (!state.offline && state.loaded) state.sending.filter { it.failed }.forEach { waiting -> circle.scope.launch { try { chat.retry(waiting.id) } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = trouble(e) } } } }
    val newest = state.messages.lastOrNull()
    LaunchedEffect(newest?.seq, list.firstVisibleItemIndex < 2) { if (newest != null && list.firstVisibleItemIndex < 2) { context.chatRead(circle.me, view.id, state); context.chatRead(circle.me, view.id, newest.seq) } }
    val rows = remember(state, read) { rows(state, read, ZoneId.systemDefault()) }
    // Whoever reads the end sees new lines come in. Whoever has scrolled up stays where they are.
    var top by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(rows.firstOrNull()?.key) { val now = rows.firstOrNull(); if (top != null && (list.firstVisibleItemIndex < 3 || now is ChatRow.Going)) list.animateScrollToItem(0); top = now?.key }
    LaunchedEffect(chat, state.offline) { snapshotFlow { chat.state.value.older && (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 4 && list.layoutInfo.totalItemsCount > 0 }.collect { near -> if (near) try { chat.loadOlder() } catch (_: ServiceError) { } catch (_: java.io.IOException) { } } }

    fun say(action: suspend () -> Unit) { circle.scope.launch { try { action() } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = trouble(e) } } }
    fun send() { val words = text.trim(); if (words.isEmpty()) return; val to = answering; trouble = null; text = ""; answering = null; say { chat.send(words, to) } }

    PageFrame(view.trip.name, stage.nav::back, actions = {
        val label = t(R.string.plan_together)
        Box(Modifier.clip(CircleShape).clickable(role = Role.Button) { stage.nav.open(Page.Together(view.id)) }.padding(horizontal = 12.dp, vertical = 5.dp).semantics { contentDescription = label }) { Box(Modifier.clearAndSetSemantics {}) { Faces(view.link?.members.orEmpty().map { it.name }, 30.dp) } }
    }, bottom = if (state.ended) null else ({
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            answering?.let { id -> state.messages.find { it.id == id } }?.let { to ->
                Row(Modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Rounded.Reply, null, tint = MaterialTheme.colorScheme.secondary)
                    Column(Modifier.weight(1f)) { Text(if (to.mine) t(R.string.you) else to.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary); Hint(to.body.take(120).replace('\n', ' ')) }
                    IconButton({ answering = null }) { Icon(Icons.Rounded.Close, t(R.string.people_reply_not)) }
                }
            }
            Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.Bottom) {
                TextField(text, { text = it.take(2000) }, Modifier.weight(1f), placeholder = { Text(t(R.string.people_chat_write)) }, maxLines = 6, shape = RoundedCornerShape(26.dp), textStyle = MaterialTheme.typography.bodyLarge,
                    colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, cursorColor = MaterialTheme.colorScheme.secondary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                RoundButton(Icons.AutoMirrored.Rounded.Send, t(R.string.people_chat_send), Modifier.padding(bottom = 4.dp).size(48.dp), MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.onSecondary, text.isNotBlank(), ::send)
            }
        }
    })) { inside ->
        Column(Modifier.fillMaxSize().padding(inside)) {
            Column(Modifier.padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
                if (state.ended) Banner(t(R.string.people_chat_ended), tone = Tone.WARN)
                if (state.offline && state.loaded) Banner(t(R.string.people_chat_no_net))
                trouble?.let { Banner(t(it), tone = Tone.ERROR, action = t(R.string.close)) { trouble = null } }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !state.loaded && state.offline -> Empty(Icons.Rounded.CloudOff, t(R.string.people_chat_offline), t(R.string.people_chat_offline_text))
                !state.loaded && !state.ended && trouble == null -> Column(Modifier.fillMaxSize().padding(20.dp), Arrangement.spacedBy(12.dp, Alignment.Bottom)) { Loading(Modifier.size(210.dp, 52.dp)); Loading(Modifier.size(150.dp, 44.dp)); Loading(Modifier.align(Alignment.End).size(190.dp, 60.dp)) }
                rows.isEmpty() && state.loaded -> Column(Modifier.align(Alignment.Center).padding(24.dp)) { Empty(Icons.Rounded.WavingHand, t(R.string.people_chat_first), t(R.string.people_chat_first_text)) }
            }
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp), reverseLayout = true) {
                itemsIndexed(rows, key = { _, row -> row.key }) { _, row ->
                    when (row) {
                        is ChatRow.Day -> Divide(dayName(row.date))
                        ChatRow.New -> Divide(t(R.string.people_chat_new), strong = true)
                        is ChatRow.Going -> Going(row.message, { say { trouble = null; chat.retry(row.message.id) } }) { chat.drop(row.message.id) }
                        is ChatRow.Said -> Bubble(row, view, row.message.replyTo?.let { id -> state.messages.find { it.id == id } }) { picked = row.message.id }
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(14.dp)) {
                androidx.compose.animation.AnimatedVisibility(remember { derivedStateOf { list.firstVisibleItemIndex > 6 } }.value) { RoundButton(Icons.Rounded.KeyboardArrowDown, t(R.string.people_chat_down), Modifier.lift(CircleShape, 8.dp)) { scope.launch { list.animateScrollToItem(0) } } }
            }
        }
        }
    }
    picked?.let { id -> state.messages.find { it.id == id } }?.let { message ->
        val id = message.id
        val clip = LocalClipboardManager.current
        Sheet(if (message.mine) t(R.string.you) else message.name, { picked = null }) {
            Text(message.body, maxLines = 4, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Line(t(R.string.people_reply), icon = Icons.AutoMirrored.Rounded.Reply, end = {}) { answering = id; picked = null }
            Line(t(R.string.people_copy), icon = Icons.Rounded.ContentCopy, end = {}) { clip.setText(AnnotatedString(message.body)); picked = null }
            if (message.mine) Line(t(R.string.people_unsend), detail = t(R.string.people_unsend_text), icon = Icons.Rounded.DeleteOutline, tint = MaterialTheme.colorScheme.error, end = {}) { picked = null; say { chat.unsend(id) } }
        }
    }
}

@Composable private fun dayName(date: LocalDate): String = when (LocalDate.now().toEpochDay() - date.toEpochDay()) { 0L -> t(R.string.people_today); 1L -> t(R.string.people_yesterday); else -> shortDate(Dates.format(date)) }

@Composable private fun Divide(text: String, strong: Boolean = false) = Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), Alignment.Center) {
    if (strong) { HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)); Tag(text, back = MaterialTheme.colorScheme.primary, front = MaterialTheme.colorScheme.onPrimary) } else Tag(text)
}

private val plainEmoji = Regex("[^\\p{L}\\p{N}\\p{P}\\s]{1,12}")

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun Bubble(row: ChatRow.Said, view: TripView, answered: ChatMessage?, hold: () -> Unit) {
    val message = row.message
    val scheme = MaterialTheme.colorScheme
    val mine = message.mine
    val name = view.nameOf(message.author) ?: message.name
    val time = remember(message.at) { instant(message.at)?.atZone(ZoneId.systemDefault()) }?.let { clock(it.hour * 60 + it.minute) }.orEmpty()
    Row(Modifier.fillMaxWidth().padding(top = if (row.first) 10.dp else 3.dp), if (mine) Arrangement.End else Arrangement.Start, Alignment.Bottom) {
        if (!mine) { Box(Modifier.width(42.dp).clearAndSetSemantics {}) { if (row.last) Avatar(name, 32.dp) } }
        Column(Modifier.widthIn(max = 300.dp).weight(1f, fill = false).padding(start = if (mine) 44.dp else 0.dp, end = if (mine) 0.dp else 30.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (row.first && !mine) Text(name, Modifier.padding(start = 12.dp, bottom = 3.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            val shape = RoundedCornerShape(20.dp, 20.dp, if (mine && row.last) 6.dp else 20.dp, if (!mine && row.last) 6.dp else 20.dp)
            val label = t(R.string.people_chat_more)
            when {
                message.deleted -> Text(t(R.string.people_chat_deleted), Modifier.border(1.dp, scheme.outlineVariant, shape).padding(horizontal = 14.dp, vertical = 9.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                // Nothing but a face or a heart speaks for itself.
                message.replyTo == null && message.body.matches(plainEmoji) -> Text(message.body, Modifier.clip(shape).combinedClickable(onLongClickLabel = label, onLongClick = hold) {}.padding(horizontal = 6.dp), style = MaterialTheme.typography.displayMedium)
                else -> Column(Modifier.then(if (mine) Modifier else Modifier.lift(shape, 3.dp)).clip(shape).background(if (mine) scheme.secondary else scheme.surfaceContainerLowest).combinedClickable(onLongClickLabel = label, onLongClick = hold) {}.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    val front = if (mine) scheme.onSecondary else scheme.onSurface
                    if (message.replyTo != null) Row(Modifier.padding(bottom = 7.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(9.dp)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(if (mine) front else scheme.secondary, CircleShape))
                        Column {
                            Text(when { answered == null -> t(R.string.people_chat_earlier); answered.mine -> t(R.string.you); else -> view.nameOf(answered.author) ?: answered.name }, color = if (mine) front else scheme.secondary, style = MaterialTheme.typography.labelMedium)
                            if (answered != null) Text(if (answered.deleted) t(R.string.people_chat_deleted) else answered.body.replace('\n', ' '), color = front, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Text(remember(message.body) { linked(message.body) }, color = front, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (row.last) Text(time, Modifier.padding(horizontal = 12.dp, vertical = 3.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private val link = Regex("https://[^\\s<>\"]+[^\\s<>\".,;:!?)]")
/** Web addresses open in the browser. */
private fun linked(text: String): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (found in link.findAll(text)) {
        append(text, at, found.range.first)
        withLink(LinkAnnotation.Url(found.value, TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)))) { append(found.value) }
        at = found.range.last + 1
    }
    append(text, at, text.length)
}

/** One's own message before the server has it. */
@Composable private fun Going(message: Outgoing, retry: () -> Unit, drop: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, start = 44.dp), horizontalAlignment = Alignment.End) {
        Text(message.body, Modifier.alpha(if (message.failed) 1f else 0.62f).clip(RoundedCornerShape(20.dp)).background(if (message.failed) scheme.errorContainer else scheme.secondary).padding(horizontal = 14.dp, vertical = 10.dp), color = if (message.failed) scheme.onErrorContainer else scheme.onSecondary, style = MaterialTheme.typography.bodyLarge)
        if (message.failed) Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(retry, contentPadding = PaddingValues(horizontal = 8.dp)) { Icon(Icons.Rounded.Refresh, null, Modifier.size(17.dp)); Spacer(Modifier.width(5.dp)); Text(t(R.string.people_chat_retry), textAlign = TextAlign.End) }
            IconButton(drop) { Icon(Icons.Rounded.Close, t(R.string.people_chat_drop), Modifier.size(20.dp), tint = scheme.onSurfaceVariant) }
        } else Text(t(R.string.people_chat_sending), Modifier.padding(horizontal = 12.dp, vertical = 3.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
    }
}
