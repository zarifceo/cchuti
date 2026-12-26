package app.chhuti.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

// What the community, chat and album screens share: loaded posts and people, words for what went wrong, and photos people sent.

/** Tests put a store of their own here. In the app it belongs to the server the person is signed in to. */
internal val LocalPhotoStore = staticCompositionLocalOf<PhotoStore?> { null }

/**
 * Everything loaded so far, for as long as the app runs and the same person is signed in. A like on a post's own page also
 * shows in the feed, and coming back to the feed doesn't start it again. Nothing of it is written to the phone.
 */
@Stable
internal class Circle(val cloud: Cloud, val photos: PhotoStore, val me: String) {
    val community = Community(cloud, photos)
    /** For what should finish although its screen has closed: a like, a message, a photo on its way. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val posts = mutableStateMapOf<String, Post>()
    val people = mutableStateMapOf<String, Profile>()
    /** This person's own profile. Null and [known] means that they haven't made one. */
    val mine get() = people[me]
    var known by mutableStateOf(false); private set
    private val feeds = mutableMapOf<FeedQuery, Feed>()
    private val chats = mutableMapOf<String, TripChat>()
    private val albums = mutableMapOf<String, SharedAlbum>()
    /** Photos chosen for a post that isn't sent yet, by the draft's id. */
    val chosen = mutableStateMapOf<String, List<Snap>>()
    private val oneByOne = Mutex()

    fun feed(query: FeedQuery) = feeds.getOrPut(query) { Feed(this, query) }
    fun chat(trip: String) = chats.getOrPut(trip) { TripChat(cloud, trip) }
    fun album(trip: String) = albums.getOrPut(trip) { SharedAlbum(TripAlbum(cloud, photos, trip), scope) }

    /** After sharing has stopped. The same trip can be shared anew, with an empty chat and album. */
    fun forget(trip: String) { chats.remove(trip); albums.remove(trip) }

    /** Lists come without the plan of a trip. One that was fetched before stays. */
    fun keep(list: List<Post>) = list.forEach { posts[it.id] = if (it.trip == null) it.copy(trip = posts[it.id]?.trip) else it }
    fun keep(profile: Profile) { people[profile.id] = profile; if (profile.id == me) known = true }
    fun drop(post: String) { posts.remove(post); feeds.values.forEach { it.drop(post) } }
    /** After a block or a new follow the lists are different ones. */
    fun startOver(without: String? = null) {
        if (without != null) { people.remove(without); posts.values.filter { it.author.id == without }.forEach { drop(it.id) } }
        feeds.values.forEach { it.stale = true }
    }

    fun outdate(tab: FeedTab) = feeds.values.filter { it.query.tab == tab }.forEach { it.stale = true }

    suspend fun loadMe(): Profile? { val found = community.myProfile(); if (found == null) people.remove(me) else people[me] = found; known = true; return found }

    private fun change(id: String, edit: (Post) -> Post) { posts[id]?.let { posts[id] = edit(it) } }

    fun like(post: Post, failed: (Int) -> Unit) = mark(post, !post.liked, { p, on, n -> p.copy(liked = on, likes = n) }, { it.liked }, { it.likes }, community::like, failed)
    fun save(post: Post, failed: (Int) -> Unit) = mark(post, !post.saved, { p, on, n -> p.copy(saved = on, saves = n) }, { it.saved }, { it.saves }, { id, on -> community.save(id, on).also { outdate(FeedTab.SAVED) } }, failed)

    /** Shows at once and takes it back when the server says no. */
    private fun mark(post: Post, on: Boolean, set: (Post, Boolean, Int) -> Post, isOn: (Post) -> Boolean, count: (Post) -> Int, send: suspend (String, Boolean) -> Int, failed: (Int) -> Unit) {
        change(post.id) { set(it, on, (count(it) + if (on) 1 else -1).coerceAtLeast(0)) }
        scope.launch {
            oneByOne.withLock {
                try { val total = send(post.id, on); change(post.id) { if (isOn(it) == on) set(it, on, total) else it } }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { change(post.id) { if (isOn(it) == on) set(it, !on, (count(it) + if (on) -1 else 1).coerceAtLeast(0)) else it }; failed(trouble(e)) }
            }
        }
    }
}

@Volatile private var latest: Circle? = null

/** Null on a phone that isn't connected to an account. */
@Composable internal fun circle(): Circle? {
    val stage = stage()
    val cloud = stage.desk.cloud ?: return null
    val who = stage.desk.who?.user ?: return null
    val photos = LocalPhotoStore.current ?: stage.home.backend.collectAsState().value?.photos ?: return null
    return remember(cloud, who, photos) { latest?.takeIf { it.cloud === cloud && it.me == who && it.photos === photos } ?: Circle(cloud, photos, who).also { latest?.scope?.cancel(); latest = it } }
}

/** One list of posts, page after page. */
@Stable
internal class Feed(private val circle: Circle, val query: FeedQuery) {
    private var ids by mutableStateOf(listOf<String>())
    private var next by mutableStateOf<String?>(null)
    var loaded by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var trouble by mutableStateOf<Int?>(null); private set
    /** Whether [trouble] is about the next page, so that the words stand at the end of the list. */
    var atEnd by mutableStateOf(false); private set
    var stale = true
    val posts get() = ids.mapNotNull(circle.posts::get)
    val more get() = next != null

    suspend fun refresh() = load(null)
    suspend fun loadMore() { next?.let { load(it) } }
    fun drop(id: String) { ids = ids - id }
    fun first(id: String) { if (loaded) ids = listOf(id) + (ids - id) }

    private suspend fun load(cursor: String?) {
        if (busy) return
        busy = true
        try {
            val page = circle.community.feed(query, cursor)
            circle.keep(page.posts)
            ids = ((if (cursor == null) emptyList() else ids) + page.posts.map { it.id }).distinct()
            next = page.next
            loaded = true
            stale = false
            trouble = null
        } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = trouble(e); atEnd = cursor != null } finally { busy = false }
    }
}

/** The words for what the community's server refused. Everything else is worded as everywhere in the app. */
@StringRes internal fun trouble(e: Throwable): Int = when (e) {
    is UnreadablePhoto -> R.string.people_e_unreadable
    is ServiceError -> when (e.code) {
        "profile_needed" -> R.string.people_e_profile
        "handle_taken" -> R.string.people_e_handle_taken
        "handle_invalid" -> R.string.people_handle_rule
        "name_needed" -> R.string.people_e_name
        "name_taken" -> R.string.people_e_name_taken
        "title_needed" -> R.string.people_e_title
        "text_needed" -> R.string.people_e_text
        "text_too_long" -> R.string.people_e_long
        "too_many_photos" -> R.string.people_e_photos
        "photo_too_big", "photo_refused", "photo_missing", "photo_invalid", "photo_taken" -> R.string.people_e_photo
        "trip_invalid" -> R.string.people_e_trip
        "post_not_live" -> R.string.people_e_not_live
        "album_full" -> R.string.people_e_album_full
        "daily_limit" -> R.string.people_e_limit
        "travelling_invalid" -> R.string.people_e_travelling
        "post_not_found", "profile_not_found", "comment_not_found", "message_not_found", "photo_not_found" -> R.string.error_gone
        else -> problem(e)
    }
    else -> problem(e)
}

/** One request at a time, in the words of this area. */
@Stable
internal class Task(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false); private set
    var trouble by mutableStateOf<Int?>(null)
    private var job: Job? = null
    /** Returns when nothing is on its way any more. What was sent before may still have arrived. */
    suspend fun stop() { job?.cancelAndJoin() }
    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        trouble = null
        job = scope.launch { try { action() } catch (e: CancellationException) { throw e } catch (e: Exception) { trouble = trouble(e) } finally { busy = false } }
    }
}
@Composable internal fun rememberTask(): Task { val scope = rememberCoroutineScope(); return remember { Task(scope) } }

internal fun instant(iso: String): Instant? = runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrNull()

/** "3 h ago". From a week on the date says more. */
@Composable internal fun ago(iso: String): String {
    val then = remember(iso) { instant(iso) } ?: return ""
    val minutes = remember(iso) { Duration.between(then, Instant.now()).toMinutes() }
    return when {
        minutes < 2 -> t(R.string.people_now)
        minutes < 60 -> many(R.plurals.people_minutes, minutes.toInt())
        minutes < 60 * 24 -> many(R.plurals.people_hours, (minutes / 60).toInt())
        minutes < 60 * 24 * 7 -> many(R.plurals.people_days, (minutes / 60 / 24).toInt())
        else -> longDate(Dates.format(then.atZone(java.time.ZoneId.systemDefault()).toLocalDate()))
    }
}

// Photos people sent

/** Smaller than the original where the space is small, so a long feed doesn't fill the memory. */
private object Sent {
    val held = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 10).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val caches = mutableMapOf<String, PictureCache>()
    private fun cache(context: Context, folder: String) = synchronized(caches) { caches.getOrPut(folder) { PictureCache(File(context.cacheDir, folder)) } }

    suspend fun get(context: Context, folder: String, key: String, side: Int, url: suspend () -> String?): ImageBitmap? {
        val bytes = cache(context, folder).bytes(key) { photoBytes(url() ?: throw IOException("No address")) }
        return decoded(bytes, side)?.also { held.put("$key@$side", it) }
    }
}

internal suspend fun decoded(bytes: ByteArray, side: Int): ImageBitmap? = withContext(Dispatchers.Default) {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    var step = 1
    while (maxOf(size.outWidth, size.outHeight) / (step * 2) >= side) step *= 2
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = step })?.asImageBitmap()
}

/** Photos of a private album stay in a folder of their own, by their path, because their addresses change every hour. */
internal const val ALBUM_FOLDER = "album"

/** A photo from the community, by its [path]. */
@Composable internal fun SentPhoto(path: String, label: String?, modifier: Modifier = Modifier, side: Int = 1000, whole: Boolean = false, instead: @Composable () -> Unit = { Unseen() }) {
    val url = circle()?.community?.photo(path) ?: path
    SentPhoto(url, "pictures", label, modifier, side, whole, instead) { url }
}

@Composable internal fun SentPhoto(key: String, folder: String, label: String?, modifier: Modifier, side: Int, whole: Boolean = false, instead: @Composable () -> Unit = { Unseen() }, url: suspend () -> String?) {
    val context = LocalContext.current
    val start = remember(key, side) { Sent.held.get("$key@$side") }
    var lost by remember(key) { mutableStateOf(false) }
    val picture by produceState(start, key, side) {
        if (value == null) value = try { Sent.get(context, folder, key, side, url) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        lost = value == null
    }
    Shown(picture, label, modifier, start != null, whole) { if (lost) instead() }
}

/** A photo that is still only on this phone. */
@Composable internal fun SnapPhoto(snap: Snap, label: String?, modifier: Modifier = Modifier, side: Int = 700) {
    val picture by produceState<ImageBitmap?>(null, snap) { value = decoded(snap.jpeg, side) }
    Shown(picture, label, modifier, false, false) {}
}

@Composable private fun Shown(picture: ImageBitmap?, label: String?, modifier: Modifier, atOnce: Boolean, whole: Boolean, instead: @Composable () -> Unit) {
    val shown by animateFloatAsState(if (picture != null) 1f else 0f, tween(if (atOnce) 0 else 320), label = "photo")
    Box(modifier.clipToBounds().then(if (whole) Modifier else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh))) {
        if (picture == null) instead()
        else Image(picture, label, Modifier.fillMaxSize().graphicsLayer { alpha = shown }, contentScale = if (whole) ContentScale.Fit else ContentScale.Crop)
    }
}

@Composable private fun Unseen() = Box(Modifier.fillMaxSize(), Alignment.Center) { Icon(Icons.Rounded.CloudOff, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }

/** Somebody's picture, or their initials. */
@Composable internal fun Face(name: String, avatar: String?, size: Dp, modifier: Modifier = Modifier) = Box(modifier.size(size).clip(CircleShape)) {
    if (avatar == null) Avatar(name, size) else SentPhoto(avatar, null, Modifier.matchParentSize(), if (size > 60.dp) 500 else 200) { Avatar(name, size) }
}

/** For signing out and deleting the account: removes album photos and the reading marks of chats from this phone. */
internal fun forgetPeople(context: Context) {
    latest?.scope?.cancel()
    latest = null
    Sent.held.evictAll()
    File(context.cacheDir, ALBUM_FOLDER).deleteRecursively()
    context.getSharedPreferences("chat", Context.MODE_PRIVATE).edit().clear().apply()
}
