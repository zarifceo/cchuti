package app.chhuti

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.IOException
import java.util.UUID

/** One line of a trip's chat. A deleted one has no text and keeps its place. */
@Serializable
data class ChatMessage(val id: String, val seq: Long, val author: String, val name: String, val body: String = "", val replyTo: String? = null, val mine: Boolean = false, val deleted: Boolean = false, val at: String = "")

/** [last] is the number of the latest change, to ask after next time. */
@Serializable
internal data class ChatPage(val messages: List<ChatMessage>, val more: Boolean = false, val last: Long)

/** A message on its way. After [failed] it waits for [TripChat.retry]. */
internal data class Outgoing(val id: String, val body: String, val replyTo: String? = null, val failed: Boolean = false)

/** [last] is the number of the latest change this phone knows. [older] says that there are earlier messages to load. [ended] is true once this person is no longer on the trip. */
internal data class ChatState(
    val messages: List<ChatMessage> = emptyList(), val sending: List<Outgoing> = emptyList(), val older: Boolean = false,
    val loaded: Boolean = false, val offline: Boolean = false, val ended: Boolean = false, val last: Long = 0,
)

internal fun List<ChatMessage>.with(news: List<ChatMessage>): List<ChatMessage> = if (news.isEmpty()) this else (associateBy { it.id } + news.associateBy { it.id }).values.sortedBy { it.seq }

/** The chat of one shared trip, in memory while its screen is open. */
internal class TripChat(private val cloud: Cloud, private val trip: String) {
    private val now = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = now
    private val turn = Mutex()
    private var last: Long? = null

    private suspend fun page(body: JsonObjectBuilder.() -> Unit = {}): ChatPage =
        cloud.signed { rpc("chhuti_messages_since", it) { put("trip", trip); body() } }.let { understood { tripJson.decodeFromJsonElement(ChatPage.serializer(), it) } }

    /** Fetches what is new, or the latest messages the first time. */
    suspend fun refresh() = turn.withLock {
        while (true) {
            val after = last
            val page = page { if (after != null) put("after", after) }
            // Numbers only go back when the trip was shared anew under its old id. Then this is another chat.
            if (after != null && page.last < after) { last = null; now.update { it.copy(messages = emptyList(), older = false) }; continue }
            last = page.last
            now.update { state ->
                // A change to a message that isn't loaded yet comes with loadOlder. Shown now, it would hide those in between.
                val from = state.messages.firstOrNull()?.seq?.takeIf { after != null && state.older } ?: 0
                state.copy(messages = (if (state.ended) emptyList() else state.messages).with(page.messages.filter { it.seq >= from }), sending = state.sending.filterNot { mine -> page.messages.any { it.id == mine.id } },
                    older = if (after == null) page.more else state.older, loaded = true, offline = false, ended = false, last = page.last)
            }
            if (after == null || !page.more) break
        }
    }

    suspend fun loadOlder() = turn.withLock {
        val first = now.value.messages.firstOrNull() ?: return@withLock
        val page = page { put("before", first.seq) }
        now.update { it.copy(messages = it.messages.with(page.messages), older = page.more) }
    }

    /** Keeps the chat up to date until its coroutine is cancelled. Asks less often while nothing gets through or nobody writes, up to every 20 seconds. */
    suspend fun watch(every: Long = 4000) {
        var wait = every
        var quiet = 0
        while (true) {
            val before = now.value.last
            wait = try { refresh(); quiet = if (now.value.last == before) quiet + 1 else 0; every * (1 + quiet / 15).coerceAtMost(5) }
                catch (e: SignedOut) { throw e }
                catch (_: IOException) { now.update { it.copy(offline = true) }; (wait * 2).coerceAtMost(60_000) }
                catch (e: ServiceError) {
                    if (e.code == "trip_not_found") {
                        // Whoever is invited again starts with a fresh look.
                        turn.withLock { last = null; now.update { it.copy(ended = true) } }
                        return
                    }
                    (wait * 2).coerceAtMost(60_000)
                }
            delay(wait)
        }
    }

    /** Shows the message at once. Throws when the server refuses it, for example "daily_limit". Offline it waits for [retry]. */
    suspend fun send(body: String, replyTo: String? = null) {
        val words = body.trim()
        if (words.isEmpty()) return
        val message = Outgoing(UUID.randomUUID().toString(), words, replyTo)
        now.update { it.copy(sending = it.sending + message) }
        deliver(message)
    }

    suspend fun retry(id: String) {
        val message = now.value.sending.find { it.id == id && it.failed } ?: return
        now.update { state -> state.copy(sending = state.sending.map { if (it.id == id) it.copy(failed = false) else it }) }
        deliver(message)
    }

    fun drop(id: String) = now.update { state -> state.copy(sending = state.sending.filterNot { it.id == id && it.failed }) }

    private suspend fun deliver(message: Outgoing) {
        var sent: ChatMessage? = null
        try {
            sent = cloud.signed { rpc("chhuti_send", it) { put("trip", trip); put("id", message.id); put("body", message.body); put("reply_to", message.replyTo) } }
                .let { understood { tripJson.decodeFromJsonElement(ChatMessage.serializer(), it) } }
        } catch (e: SignedOut) { throw e } catch (_: IOException) { now.update { it.copy(offline = true) } }
        finally {
            val done = sent
            now.update { state ->
                if (done != null) state.copy(messages = state.messages.with(listOf(done)), sending = state.sending.filterNot { it.id == done.id }, last = maxOf(state.last, done.seq))
                else state.copy(sending = state.sending.map { if (it.id == message.id) it.copy(failed = true) else it })
            }
        }
    }

    suspend fun unsend(id: String) {
        cloud.signed { rpc("chhuti_unsend", it) { put("id", id) } }
        now.update { state -> state.copy(messages = state.messages.map { if (it.id == id) it.copy(body = "", deleted = true) else it }) }
    }
}

@Serializable
data class AlbumPhoto(val id: String, val path: String, val author: String, val name: String, val caption: String = "", val day: String? = null, val width: Int? = null, val height: Int? = null, val mine: Boolean = false, val at: String = "")

/** The private photos of one shared trip. */
internal class TripAlbum(private val cloud: Cloud, private val photos: PhotoStore, private val trip: String, private val clock: () -> Long = System::currentTimeMillis) {
    private val signed = mutableMapOf<String, Pair<String, Long>>()

    /** Newest first, a hundred at most. */
    suspend fun list(): List<AlbumPhoto> = cloud.signed { rpc("chhuti_album_list", it) { put("trip", trip) } }.let { understood { tripJson.decodeFromJsonElement(it) } }

    /** Can be repeated with the same [shot] after a broken connection. */
    suspend fun add(shot: Snap, caption: String = "", day: String? = null): AlbumPhoto {
        val path = "$trip/${shot.id}.jpg"
        cloud.signed { photos.put(it, ALBUM, path, shot.jpeg) }
        return try {
            cloud.signed { rpc("chhuti_album_add", it) { put("trip", trip); put("id", shot.id); put("caption", caption); put("day", day); put("width", shot.width); put("height", shot.height) } }
                .let { understood { tripJson.decodeFromJsonElement(it) } }
        } catch (e: ServiceError) {
            if (e.final) removeFile(path)
            throw e
        }
    }

    /** One's own photo, or anyone's for the owner of the trip. */
    suspend fun remove(photo: AlbumPhoto) {
        cloud.signed { rpc("chhuti_album_remove", it) { put("id", photo.id) } }
        removeFile(photo.path)
    }

    private suspend fun removeFile(path: String) {
        synchronized(signed) { signed.remove(path) }
        try { cloud.signed { photos.remove(it, ALBUM, listOf(path)) } } catch (_: IOException) { } catch (_: ServiceError) { }
    }

    /** Addresses to show the photos from, by path. They work for a quarter of an hour and are renewed five minutes before that. */
    suspend fun urls(list: List<AlbumPhoto>): Map<String, String> {
        val fresh = clock() + 300_000
        val missing = synchronized(signed) { list.map { it.path }.filter { (signed[it]?.second ?: 0) < fresh } }
        if (missing.isNotEmpty()) {
            val until = clock() + LINK * 1000L
            val new = cloud.signed { photos.sign(it, ALBUM, missing, LINK) }
            synchronized(signed) { new.forEach { (path, url) -> signed[path] = url to until } }
        }
        return synchronized(signed) { list.mapNotNull { photo -> signed[photo.path]?.let { photo.path to it.first } }.toMap() }
    }

    private companion object {
        const val ALBUM = "album"
        /** How long a link to a photo works, in seconds. Somebody who was removed can keep using one until then. */
        const val LINK = 900
    }
}
