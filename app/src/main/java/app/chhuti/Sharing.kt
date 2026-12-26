package app.chhuti

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.time.DateTimeException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The shared copy as the server has it. [doc] is null when only the revision was asked for. */
internal class Remote(val revision: Int, val updatedBy: String?, val members: List<Member>, val doc: JsonObject?)
internal class Joined(val tripId: String, val role: String)
internal class Revision(val number: Int, val author: String?, val savedAt: String, val changes: JsonArray)
internal class Invite(val id: String, val role: String, val usesLeft: Int, val expiresAt: String)

/** The server's side of shared trips. Every call runs as the signed-in account and can throw [ServiceError] or [IOException]. */
internal interface SharedTrips {
    val me: String
    suspend fun share(trip: String, doc: JsonObject, name: String): Int
    /** Null when this account can't see the trip, whether it was removed or the trip is gone. */
    suspend fun remote(trip: String, withDoc: Boolean): Remote?
    suspend fun push(trip: String, expected: Int, doc: JsonObject, changes: JsonArray): Int
    /** Trip ids and this account's role in each. */
    suspend fun mine(): Map<String, String>
}

/**
 * Keeps one phone's copy of its shared trips in step with the server.
 *
 * Local edits are never blocked and never discarded. Each sync takes the newest shared version, replays this phone's
 * edits on top, and uploads the result only if nobody else uploaded in between. Otherwise it starts over.
 */
internal class TripSync(private val book: TripBook, private val cloud: SharedTrips, private val clock: () -> Long = System::currentTimeMillis) {
    enum class Outcome { DONE, NOT_SHARED, ENDED, NEEDS_UPDATE }
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** Works offline too: the trip is marked as shared and the upload happens with the next sync that gets through. */
    suspend fun share(tripId: String, name: String): Outcome {
        val trip = book.trip(tripId) ?: return Outcome.NOT_SHARED
        if (book.link(tripId) == null) book.link(tripId) { it ?: ShareLink(sent = trip.sharedDoc(), role = "owner", name = name) }
        return sync(tripId)
    }

    suspend fun sync(tripId: String): Outcome = locks.getOrPut(tripId) { Mutex() }.withLock {
        var lost = 0
        repeat(ROUNDS) {
            var link = book.link(tripId) ?: return Outcome.NOT_SHARED
            if (link.ended.isNotEmpty()) return Outcome.ENDED
            if (link.revision == 0) link = firstUpload(tripId, link)

            val head = cloud.remote(tripId, withDoc = false)
            val role = head?.members?.find { it.id == cloud.me }?.role
            if (role == null) {
                book.link(tripId) { it?.copy(ended = "removed", sent = null) }
                return Outcome.ENDED
            }
            val remote = if (head.revision == link.revision && link.base != null) Remote(link.revision, head.updatedBy, head.members, link.base)
                else cloud.remote(tripId, withDoc = true) ?: return@repeat
            val raw = remote.doc ?: return@repeat
            val theirs = try { Merge.canonical(raw) } catch (_: IllegalArgumentException) { return Outcome.NEEDS_UPDATE } catch (_: DateTimeException) { return Outcome.NEEDS_UPDATE }
            // The answer to my last upload got lost but the upload itself arrived. That is not somebody else's edit.
            val arrived = link.sent != null && remote.updatedBy == cloud.me && raw.same(link.sent)
            val base = if (arrived) theirs else Merge.canonical(link.base ?: raw)

            var upload: JsonObject? = null
            book.edit { state ->
                // Merge into the trip as it is now. The traveller may have kept typing during the download.
                // This block can run twice when another edit lands at the same moment, so it decides everything anew.
                upload = null
                val trip = state.trips.find { it.id == tripId } ?: return@edit state
                val current = state.links[tripId] ?: return@edit state
                val mine = trip.repaired().sharedDoc()
                val result = Merge.merge(base, mine, theirs, clock())
                val changed = !result.doc.same(theirs)
                val next = current.copy(revision = remote.revision, base = raw, role = role, members = remote.members, syncedAt = clock(), sent = null)
                if (changed && role == "viewer") {
                    // This account can no longer edit. Its unsent work moves to a private copy instead of vanishing.
                    val kept = trip.copy(id = UUID.randomUUID().toString(), name = trip.name + " (my version)", updatedAt = clock())
                    return@edit state.copy(trips = state.trips.map { if (it.id == tripId) it.withShared(theirs) else it } + kept, links = state.links + (tripId to next))
                }
                upload = result.doc.takeIf { changed }
                state.copy(
                    trips = state.trips.map { if (it.id != tripId || result.doc.same(mine)) it else it.withShared(result.doc).copy(updatedAt = clock()) },
                    links = state.links + (tripId to next.copy(sent = upload, clashes = (current.clashes + result.clashes).takeLast(50))),
                )
            }
            val doc = upload ?: return Outcome.DONE
            // On disk before the request, so that a crash or a lost answer can be recognised next time.
            book.flush()
            try {
                val revision = cloud.push(tripId, remote.revision, doc, describe(theirs, doc))
                book.link(tripId) { it?.copy(revision = revision, base = doc, sent = null, syncedAt = clock()) }
                val now = book.trip(tripId)?.sharedDoc() ?: return Outcome.DONE
                if (Merge.carry(now, doc).same(doc)) return Outcome.DONE
            } catch (e: ServiceError) {
                // Someone else was faster, or the owner just changed my role. Both are settled by looking again.
                if (e.code != "stale" && e.code != "not_allowed" || ++lost == ROUNDS - 1) throw e
            }
        }
        Outcome.DONE
    }

    private suspend fun firstUpload(tripId: String, link: ShareLink): ShareLink {
        val doc = link.sent ?: requireNotNull(book.trip(tripId)).sharedDoc()
        if (link.sent == null) book.link(tripId) { it?.copy(sent = doc) }
        book.flush()
        try { cloud.share(tripId, doc, link.name) }
        catch (e: ServiceError) {
            if (e.code in setOf("trip_limit", "trip_taken", "trip_invalid")) book.link(tripId) { null }
            throw e
        }
        // The server now holds exactly this document, or a newer one if an earlier attempt had arrived unnoticed.
        val next = link.copy(revision = 1, base = doc, sent = null)
        book.link(tripId) { next }
        return next
    }

    /** Brings trips shared with this account onto a phone that doesn't have them yet. Returns the ones it added. */
    suspend fun discover(): List<String> {
        val skip = book.opened().let { state -> state.trips.map { it.id } + state.hidden }.toSet()
        val added = mutableListOf<String>()
        var failure: IOException? = null
        // One trip that can't be read shouldn't hide the ones after it.
        for (id in cloud.mine().keys - skip) try { if (adopt(id)) added += id } catch (e: IOException) { failure = failure ?: e }
        if (added.isEmpty()) failure?.let { throw it }
        return added
    }

    /** Downloads a shared trip this phone doesn't have yet, for example right after joining it. */
    suspend fun adopt(tripId: String): Boolean {
        if (book.trip(tripId) != null && book.link(tripId)?.ended?.isEmpty() == true) return sync(tripId) == Outcome.DONE
        val remote = cloud.remote(tripId, withDoc = true) ?: return false
        val me = remote.members.find { it.id == cloud.me } ?: return false
        val doc = remote.doc ?: return false
        val trip = try { arrived(tripId, doc, clock()) } catch (_: IllegalArgumentException) { return false } catch (_: DateTimeException) { return false }
        val link = ShareLink(remote.revision, remote.doc, role = me.role, members = remote.members, syncedAt = clock(), name = me.name)
        book.edit { state ->
            val old = state.trips.find { it.id == tripId }
            val last = state.links[tripId]
            when {
                old == null -> state.copy(trips = state.trips + trip, links = state.links + (tripId to link), hidden = state.hidden - tripId)
                last != null && last.ended.isEmpty() -> state
                // Invited again after the sharing had ended. The copy from before steps aside, unless nothing was changed in it since.
                last?.base != null && untouched(old, last.base) -> state.copy(trips = state.trips.map { if (it.id == tripId) old.withShared(doc).copy(updatedAt = clock()) else it }, links = state.links + (tripId to link))
                else -> state.keepOwnCopy(tripId).let { it.copy(trips = it.trips + trip, links = it.links + (tripId to link), hidden = it.hidden - tripId) }
            }
        }
        return true
    }

    private fun untouched(trip: Trip, base: JsonObject) =
        try { Merge.canonical(base).let { Merge.carry(trip.repaired().sharedDoc(), it).same(it) } } catch (_: IllegalArgumentException) { false } catch (_: DateTimeException) { false }

    private companion object { const val ROUNDS = 7 }
}

/** Puts this phone's version of a clash back into the trip, as an ordinary new edit. */
internal fun Trip.applying(clash: Clash): Trip {
    fun put(target: JsonObject, path: List<String>): JsonObject {
        if (path.isEmpty()) return JsonObject(target + clash.mine)
        val list = target[path[0]] as? JsonArray ?: return target
        val key = if (path[0] == "days") "date" else "id"
        return JsonObject(target + (path[0] to JsonArray(list.map { item ->
            if (item is JsonObject && item.text(key) == path.getOrNull(1)) put(item, path.drop(2)) else item
        })))
    }
    return withShared(put(sharedDoc(), clash.path))
}

/** An ended share becomes an ordinary private trip under a new id, because the old one still belongs to the group. */
internal fun AppState.keepOwnCopy(tripId: String, id: String = UUID.randomUUID().toString()): AppState {
    if (trips.none { it.id == tripId }) return this
    return copy(trips = trips.map { if (it.id == tripId) it.copy(id = id) else it }, links = links - tripId)
}
