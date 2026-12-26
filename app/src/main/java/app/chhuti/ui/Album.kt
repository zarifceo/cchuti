package app.chhuti.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A photo on its way into the album. */
internal data class Adding(val snap: Snap, val caption: String, val day: String?, val trouble: Int? = null)

/** The shared photos of one trip as the screens see them. Uploads go on while another page is open. */
@Stable
internal class SharedAlbum(private val album: TripAlbum, private val scope: CoroutineScope) {
    /** Oldest first. */
    var photos by mutableStateOf(listOf<AlbumPhoto>()); private set
    var adding by mutableStateOf(listOf<Adding>()); private set
    var loaded by mutableStateOf(false); private set
    var trouble by mutableStateOf<Int?>(null); private set
    private var sending = false
    private val asking = Mutex()

    suspend fun refresh() {
        try { photos = album.list().asReversed(); loaded = true; trouble = null } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = trouble(e) }
    }

    /** Where one photo is now. Asks for all of them together, so a page of photos is one request. */
    suspend fun address(photo: AlbumPhoto): String? = asking.withLock { album.urls(photos)[photo.path] }

    fun add(list: List<Adding>) { adding = adding + list; send() }
    fun retry() { adding = adding.map { it.copy(trouble = null) }; send() }
    fun drop(one: Adding) { adding = adding.filterNot { it.snap === one.snap } }

    private fun send() {
        if (sending) return
        sending = true
        scope.launch {
            try {
                while (true) {
                    val next = adding.firstOrNull { it.trouble == null } ?: break
                    try {
                        val photo = album.add(next.snap, next.caption, next.day)
                        photos = photos.filterNot { it.id == photo.id } + photo
                        adding = adding.filterNot { it.snap === next.snap }
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { adding = adding.map { if (it.snap === next.snap) it.copy(trouble = trouble(e)) else it } }
                }
            } finally { sending = false }
        }
    }

    suspend fun remove(photo: AlbumPhoto) { album.remove(photo); photos = photos.filterNot { it.id == photo.id } }
}

/**
 * The photos everyone on a shared trip adds, day by day. A plain column without room at its sides, to stand inside a list
 * that scrolls. [modifier] sets the sides.
 */
@Composable internal fun Album(view: TripView, modifier: Modifier = Modifier) {
    val stage = stage()
    val circle = circle()
    Column(modifier, Arrangement.spacedBy(10.dp)) {
        if (circle == null || !view.shared) {
            Section(t(R.string.people_album))
            if (stage.desk.cloud == null && LocalAccountDoor.current != null) AccountNote(R.string.people_album_no_account)
            else if (stage.desk.cloud == null) Hint(t(R.string.people_album_no_account))
            else Card(onClick = { stage.nav.open(Page.Together(view.id)) }, color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(30.dp)); Column(Modifier.weight(1f)) { Strong(t(R.string.people_album_together)); Text(t(R.string.people_album_together_text), style = MaterialTheme.typography.bodySmall) }; Icon(Icons.Rounded.ChevronRight, null) }
            }
        } else Shared(view, remember(circle, view.id) { circle.album(view.id) })
    }
}

@Composable private fun ColumnScope.Shared(view: TripView, album: SharedAlbum) {
    val stage = stage()
    val context = LocalContext.current
    val words = LocalResources.current
    val scope = rememberCoroutineScope()
    var looking by rememberSaveable { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<List<Snap>>(emptyList()) }
    var reading by remember { mutableIntStateOf(0) }
    var all by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(album) { album.refresh() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        reading = uris.size
        scope.launch {
            val list = mutableListOf<Snap>()
            var lost = false
            uris.forEach { uri -> try { list += shot(context.contentResolver, uri) } catch (_: UnreadablePhoto) { lost = true }; reading-- }
            picked = list
            if (lost) stage.say(words.getString(R.string.people_e_unreadable))
        }
    }
    val photos = album.photos
    fun add() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    Section(t(R.string.people_album), action = if (photos.isNotEmpty()) t(R.string.people_album_add) else null) { add() }
    album.trouble?.let { Banner(t(it), tone = Tone.WARN, action = t(R.string.try_again)) { scope.launch { album.refresh() } } }
    if (reading > 0) LinearProgressIndicator(Modifier.fillMaxWidth())
    val failed = album.adding.filter { it.trouble != null }
    if (album.adding.size > failed.size) Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp); Hint(many(R.plurals.people_album_sending, album.adding.size - failed.size), live = true) }
    if (failed.isNotEmpty()) Banner(t(failed.first().trouble!!), tone = Tone.ERROR, title = many(R.plurals.people_album_waiting, failed.size), action = t(R.string.try_again), second = t(R.string.people_album_forget), onSecond = { failed.forEach(album::drop) }) { album.retry() }
    when {
        !album.loaded && album.trouble == null -> Loading(Modifier.fillMaxWidth().height(190.dp), MaterialTheme.shapes.large)
        album.loaded && photos.isEmpty() && album.adding.isEmpty() -> Card(padding = 20.dp, gap = 10.dp) {
            Text(t(R.string.people_album_empty), style = MaterialTheme.typography.titleMedium)
            Text(t(R.string.people_album_empty_text), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            SoftButton(t(R.string.people_album_add), icon = Icons.Rounded.AddPhotoAlternate) { add() }
        }
    }
    // A hundred photos at once would make the page around them slow.
    val shown = if (all) photos else photos.takeLast(18)
    val byDay = shown.groupBy { photo -> photo.day?.takeIf { day -> view.trip.days.any { it.date == day } } }
    (view.trip.days.map { it.date } + null).forEach { day -> byDay[day]?.let { list ->
        val number = view.trip.days.indexOfFirst { it.date == day }
        Hint(if (day == null) t(R.string.people_album_loose) else t(R.string.day_number, number + 1) + " · " + shortDate(day), Modifier.padding(top = 4.dp))
        Grid(list, album) { looking = it.id }
    } }
    if (!all && photos.size > shown.size) SoftButton(many(R.plurals.people_album_more, photos.size - shown.size), Modifier.fillMaxWidth()) { all = true }
    if (picked.isNotEmpty()) AddSheet(view, picked, { picked = emptyList() }) { caption, day -> album.add(picked.map { Adding(it, caption, day) }); picked = emptyList() }
    looking?.let { id ->
        // Everything is listed here in the order of the page.
        val order = (view.trip.days.map { it.date } + null).flatMap { byDay[it].orEmpty() }
        val at = order.indexOfFirst { it.id == id }
        if (at < 0) looking = null else PhotoViewer(order.size, at, { looking = null }, { i, m -> order.getOrNull(i)?.let { AlbumPicture(it, album, m, 1600, whole = true) } }) { i ->
            order.getOrNull(i)?.let { photo -> Caption(view, photo, album) { looking = null } }
        }
    }
}

/** Rows of three. One or two left over come first and get wider, so that every edge is straight. */
@Composable private fun Grid(list: List<AlbumPhoto>, album: SharedAlbum, open: (AlbumPhoto) -> Unit) {
    val head = list.size % 3
    Column(Modifier.clip(MaterialTheme.shapes.medium), Arrangement.spacedBy(3.dp)) {
        (listOf(list.take(head)).filter { it.isNotEmpty() } + list.drop(head).chunked(3)).forEach { row ->
            Row(Modifier.fillMaxWidth().aspectRatio(if (row.size == 1) 1.7f else row.size.toFloat()), Arrangement.spacedBy(3.dp)) {
                row.forEach { photo -> AlbumPicture(photo, album, Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button) { open(photo) }, if (row.size == 1) 900 else 420) }
            }
        }
    }
}

@Composable private fun AlbumPicture(photo: AlbumPhoto, album: SharedAlbum, modifier: Modifier, side: Int, whole: Boolean = false) =
    SentPhoto(photo.path, ALBUM_FOLDER, photo.caption.ifBlank { t(R.string.people_album_by, photo.name) }, modifier, side, whole) { album.address(photo) }

@Composable private fun Caption(view: TripView, photo: AlbumPhoto, album: SharedAlbum, gone: () -> Unit) {
    val task = rememberTask()
    var asking by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Avatar(photo.name, 38.dp)
        Column(Modifier.weight(1f)) {
            if (photo.caption.isNotBlank()) Text(photo.caption, color = Color.White, style = MaterialTheme.typography.titleMedium)
            Text(listOfNotNull(photo.name, photo.day?.let { shortDate(it) }).joinToString(" · "), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
            task.trouble?.let { Text(t(it), color = Color.White, style = MaterialTheme.typography.bodySmall) }
        }
        if (photo.mine || view.link?.role == "owner") IconButton({ asking = true }, enabled = !task.busy) { Icon(Icons.Rounded.DeleteOutline, t(R.string.people_album_delete), tint = Color.White) }
    }
    if (asking) Ask(t(R.string.people_album_delete), t(R.string.people_album_delete_ask), t(R.string.delete), danger = true, dismiss = { asking = false }) { asking = false; task.run { album.remove(photo); gone() } }
}

@Composable private fun AddSheet(view: TripView, snaps: List<Snap>, close: () -> Unit, add: (String, String?) -> Unit) = Sheet(t(R.string.people_album_add), close) {
    var caption by rememberSaveable { mutableStateOf("") }
    val days = view.trip.days.map { it.date }
    var day by rememberSaveable { mutableStateOf(Dates.format(view.today).takeIf { it in days }) }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { snaps.forEachIndexed { i, snap -> SnapPhoto(snap, t(R.string.people_photo_number, i + 1, snaps.size), Modifier.size(if (snaps.size == 1) 240.dp else 130.dp, 160.dp).clip(MaterialTheme.shapes.medium), 500) } }
    Input(t(R.string.people_album_caption), caption, limit = 200) { caption = it }
    Hint(t(R.string.people_album_day))
    Chips(listOf<String?>(null) + days, day, label = { if (it == null) t(R.string.people_album_no_day) else t(R.string.day_number, days.indexOf(it) + 1) }) { day = it }
    Hint(t(R.string.people_album_private))
    BigButton(many(R.plurals.people_album_send, snaps.size), icon = Icons.Rounded.CloudUpload) { add(caption.trim(), day) }
}

/** Photos over the whole screen, one after the other. Two fingers or a double tap look closer. */
@Composable internal fun PhotoViewer(count: Int, start: Int, close: () -> Unit, picture: @Composable (Int, Modifier) -> Unit, foot: @Composable (Int) -> Unit = {}) =
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val pages = rememberPagerState(start.coerceIn(0, (count - 1).coerceAtLeast(0))) { count }
        var near by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pages, Modifier.fillMaxSize(), userScrollEnabled = !near) { i -> Zoomed(i == pages.currentPage, { near = it }) { picture(i, Modifier.fillMaxSize()) } }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                RoundButton(Icons.Rounded.Close, t(R.string.close), back = Color.White.copy(alpha = 0.18f), front = Color.White, onClick = close)
                if (count > 1) Text(t(R.string.people_photo_number, pages.currentPage + 1, count), Modifier.padding(end = 8.dp), color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) { foot(pages.currentPage) }
        }
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun Zoomed(current: Boolean, near: (Boolean) -> Unit, picture: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun set(to: Float, by: Offset) {
        scale = to.coerceIn(1f, 5f)
        val room = Offset(size.width * (scale - 1) / 2, size.height * (scale - 1) / 2)
        shift = Offset((shift.x + by.x).coerceIn(-room.x, room.x), (shift.y + by.y).coerceIn(-room.y, room.y))
        near(scale > 1f)
    }
    LaunchedEffect(current) { if (!current) { scale = 1f; shift = Offset.Zero } }
    val state = rememberTransformableState { zoom, pan, _ -> set(scale * zoom, pan) }
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { size = it }.transformable(state, { scale > 1f }).pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (scale > 1f) { shift = Offset.Zero; set(1f, Offset.Zero) } else set(2.5f, Offset.Zero) }) }
        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = shift.x; translationY = shift.y }) { picture() }
}
