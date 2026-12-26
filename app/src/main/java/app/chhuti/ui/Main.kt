package app.chhuti.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import java.io.File

/** Decides what the person may see: the first screens, one connection after an upgrade, or their planner. */
@Composable internal fun App(home: Home, opened: MutableState<Opened?>) {
    val backend by home.backend.collectAsState()
    val bengali = bengali()
    val content by produceState<Content?>(null, bengali) { value = home.content(bengali).await() }
    val server = backend
    val ready = content
    if (server == null) {
        var unlocked by remember { mutableStateOf(false) }
        if (!unlocked) DeviceGate(home) { unlocked = true }
        else if (ready == null) Splash()
        else Planner(home, remember { home.deviceDesk() }, ready, opened) { unlocked = false }
        return
    }
    when (val sign = server.keeper.status.collectAsState().value) {
        SignIn.Checking -> Splash()
        SignIn.Out -> if (!home.settings.guest.collectAsState().value) SignInFlow(home, server) else if (ready == null) Splash() else key("guest") {
            CompositionLocalProvider(LocalAccountDoor provides { invite -> if (invite != null) opened.value = Opened(invite = invite); home.settings.guest(false) }) { Planner(home, remember { home.deviceDesk() }, ready, opened) }
        }
        SignIn.NeedsConnection -> ConnectOnce(server)
        is SignIn.In -> { LaunchedEffect(sign) { home.settings.guest(false) }; if (ready == null) Splash() else key(sign.who.user) { Planner(home, remember { home.desk(server, sign.who) }, ready, opened) } }
    }
}

/** What somebody tapped outside the app: an invitation link, a reminder about a trip, or words and [files] another app shared. */
internal data class Opened(val invite: String? = null, val trip: String? = null, val text: String? = null, val files: List<String> = emptyList())

@Composable internal fun Planner(home: Home, desk: Desk, content: Content, opened: MutableState<Opened?> = remember { mutableStateOf(null) }, lock: (() -> Unit)? = null) {
    val shelf by desk.book.view.collectAsState()
    when (val now = shelf) {
        Shelf.Opening -> Splash()
        is Shelf.Damaged -> Unreadable(desk, now.files)
        is Shelf.Open -> Screens(home, desk, content, now, opened, lock)
    }
}

@Composable private fun Screens(home: Home, desk: Desk, content: Content, shelf: Shelf.Open, opened: MutableState<Opened?>, lock: (() -> Unit)?) {
    val nav = rememberNav()
    val bar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val undo = t(R.string.undo)
    val stage = remember(home, desk, content, undo) { Stage(home, desk, content, nav, bar, scope, undo) }
    val holder = rememberSaveableStateHolder()

    LaunchedEffect(opened.value) {
        val request = opened.value ?: return@LaunchedEffect
        nav.home(Tab.HOME)
        if (request.invite != null) nav.open(Page.Joining(request.invite))
        else if (request.trip != null && desk.book.trip(request.trip) != null) nav.open(Page.OfTrip(request.trip))
        else if (request.text != null || request.files.isNotEmpty()) nav.open(Page.Import(text = request.text.orEmpty(), files = request.files))
        opened.value = null
    }
    KeepInStep(desk, (nav.top.page as? Page.InTrip)?.trip)
    LaunchedEffect(home) { try { home.rates.refresh() } catch (_: java.io.IOException) { } }

    CompositionLocalProvider(LocalStage provides stage) {
        BackHandler(nav.deep) { nav.back() }
        BackHandler(!nav.deep && nav.tab != Tab.HOME) { nav.home(Tab.HOME) }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            AnimatedContent(nav.top, Modifier.fillMaxSize(), {
                val forward = targetState.id > initialState.id
                (fadeIn(tween(220)) + slideInHorizontally(tween(260)) { if (forward) it / 9 else -it / 9 }) togetherWith fadeOut(tween(120)) using null
            }, contentKey = { it.id }, label = "page") { entry ->
                Box {
                    holder.SaveableStateProvider(entry.id) { Show(entry.page, lock) }
                    // A page on its way out takes no more taps, so a double tap on "Save" can't also close the page below.
                    if (entry.id != nav.top.id) Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } })
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = if (nav.deep) 76.dp else 100.dp)) {
                if (shelf.unsaved) Banner(t(R.string.unsaved_text), Modifier.padding(horizontal = 14.dp), Tone.ERROR, t(R.string.unsaved_title), t(R.string.try_again), onAction = desk.book::retry)
                SnackbarHost(bar)
            }
        }
        if (shelf.recovered) Ask(t(R.string.recovered_title), t(R.string.recovered_text), t(R.string.done), no = t(R.string.close), dismiss = desk.book::dismissRecovery) { desk.book.dismissRecovery() }
    }
    // The states of closed screens would otherwise pile up.
    var known by rememberSaveable { mutableStateOf(listOf<Int>()) }
    LaunchedEffect(nav.ids) { (known - nav.ids.toSet()).forEach(holder::removeState); known = nav.ids }
}

/** Fetches other people's changes while the app is open, and sends this phone's soon after they are made. */
@OptIn(FlowPreview::class)
@Composable private fun KeepInStep(desk: Desk, trip: String?) {
    if (desk.sync == null) return
    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(desk) {
        life.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { desk.refreshAll(); delay(120_000) } }
    }
    LaunchedEffect(desk, trip) {
        if (trip != null) life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { delay(15_000); if (desk.book.link(trip)?.ended == "") desk.refresh(trip) }
        }
    }
    LaunchedEffect(desk) {
        desk.book.view.map { shelf ->
            val state = (shelf as? Shelf.Open)?.state
            state?.links.orEmpty().filter { (id, link) -> link.ended.isEmpty() && (state?.trips?.find { it.id == id }?.updatedAt ?: 0) > link.syncedAt }.keys to state?.trips?.maxOfOrNull { it.updatedAt }
        }.distinctUntilChanged().debounce(1500).collect { (changed, _) -> changed.forEach { desk.refresh(it) } }
    }
}

@Composable private fun Show(page: Page, lock: (() -> Unit)?) {
    val nav = stage().nav
    when (page) {
        Page.Tabs -> Tabs()
        Page.Where -> WherePage()
        Page.Saved -> SavedPage()
        Page.Profile -> ProfilePage(lock)
        is Page.Dream -> DreamPage(page)
        is Page.OfPlace -> PlacePage(page.place, page.trip)
        is Page.Booking -> BookingPage(page)
        is Page.Import -> ImportPage(page)
        is Page.Reader -> ReaderPage(page.country)
        is Page.Phrases -> PhrasesPage(page.country)
        is Page.OfPost -> PostPage(page.id)
        is Page.OfPerson -> PersonPage(page.id)
        is Page.Compose -> ComposePage(page)
        Page.EditPerson -> EditPersonPage()
        Page.World -> WorldPage()
        is Page.OfGuide -> GuidePage(page.id)
        is Page.OfRoute -> RoutePage(page.id)
        is Page.OfCountry -> CountryPage(page.id, page.trip)
        is Page.NewTrip -> TripForm(null, page)
        is Page.Joining -> JoinPage(page.code)
        Page.Backups -> BackupsPage()
        Page.Sources -> SourcesPage()
        Page.Privacy -> PrivacyPage(nav::back)
        is Page.InTrip -> {
            val view = tripView(page.trip)
            if (view == null) { LaunchedEffect(Unit) { nav.leave(page.trip) }; return }
            when (page) {
                is Page.OfTrip -> TripPage(view, page.part)
                is Page.EditTrip -> TripForm(view.trip, Page.NewTrip())
                is Page.OfStop -> StopPage(view, page.stop)
                is Page.OfBill -> BillPage(view, page.bill)
                is Page.Together -> TogetherPage(view)
                is Page.History -> HistoryPage(view)
                is Page.Compare -> ComparePage(view)
                is Page.Guide -> AstraOnTrip(view, page.ask)
                is Page.Chat -> ChatPage(view)
                is Page.Recap -> RecapPage(view)
            }
        }
    }
}

@Composable private fun Tabs() {
    val nav = stage().nav
    val holder = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize()) {
        val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        CompositionLocalProvider(LocalRoom provides foot + 112.dp) {
            AnimatedContent(nav.tab, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(90)) using null }, label = "tab") { tab ->
                holder.SaveableStateProvider(tab) {
                    when (tab) {
                        Tab.HOME -> HomeTab()
                        Tab.DISCOVER -> DiscoverTab()
                        Tab.ASTRA -> AstraTab()
                        Tab.BOOK -> BookTab()
                        Tab.COMMUNITY -> CommunityTab()
                    }
                }
            }
        }
        FloatingBar(Tab.entries.map { BarItem(icon(it, false), icon(it, true), t(name(it))) }, nav.tab.ordinal, Modifier.align(Alignment.BottomCenter)) { nav.home(Tab.entries[it]) }
    }
}

private fun name(tab: Tab) = when (tab) {
    Tab.HOME -> R.string.base_home; Tab.DISCOVER -> R.string.base_discover; Tab.ASTRA -> R.string.base_astra; Tab.BOOK -> R.string.base_book; Tab.COMMUNITY -> R.string.base_community
}
private fun icon(tab: Tab, on: Boolean) = when (tab) {
    Tab.HOME -> if (on) Icons.Rounded.Luggage else Icons.Outlined.Luggage
    Tab.DISCOVER -> if (on) Icons.Rounded.Explore else Icons.Outlined.Explore
    Tab.ASTRA -> Icons.Rounded.AutoAwesome
    Tab.BOOK -> if (on) Icons.Rounded.ConfirmationNumber else Icons.Outlined.ConfirmationNumber
    Tab.COMMUNITY -> if (on) Icons.Rounded.Groups else Icons.Outlined.Groups
}

/** Nothing on disk could be read. Nothing is deleted either: the person decides. */
@Composable private fun Unreadable(desk: Desk, files: List<File>) {
    val context = LocalContext.current
    var asking by rememberSaveable { mutableStateOf(false) }
    val title = t(R.string.unreadable_send)
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        Empty(Icons.Rounded.FolderOff, t(R.string.unreadable_title), t(R.string.unreadable_text))
        BigButton(title, icon = Icons.Rounded.Share) {
            val folder = File(context.cacheDir, "exports").apply { mkdirs() }
            val copies = files.mapNotNull { file -> runCatching { file.copyTo(File(folder, "chhuti-" + file.name.takeLast(12).replace(Regex("[^a-z.]"), "") + ".txt"), overwrite = true) }.getOrNull() }
            val uris = ArrayList(copies.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) })
            context.start(Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/plain").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), title))
        }
        SoftButton(t(R.string.unreadable_fresh), Modifier.fillMaxWidth()) { asking = true }
    }
    if (asking) Ask(t(R.string.unreadable_fresh), t(R.string.unreadable_fresh_text), t(R.string.unreadable_fresh), dismiss = { asking = false }) { asking = false; desk.book.startFresh() }
}
