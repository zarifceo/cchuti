package app.chhuti

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import kotlin.coroutines.CoroutineContext

/** What the screens see while trips open, once they are open, or when no copy on disk can be read. */
internal sealed interface Shelf {
    data object Opening : Shelf
    class Damaged(val files: List<File>) : Shelf
    data class Open(val state: AppState, val recovered: Boolean = false, val unsaved: Boolean = false) : Shelf
}

/**
 * The one owner of an account's trips while the app runs. Edits show at once and are written in order in the
 * background. Screens, sync and reminders all go through the same instance, so none of them can overwrite another.
 */
internal class TripBook(
    private val store: TripStore,
    private val upgrade: suspend (AppState) -> AppState = { it },
    private val context: CoroutineContext = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + context)
    private val shelf = MutableStateFlow<Shelf>(Shelf.Opening)
    val view: StateFlow<Shelf> = shelf

    /** One reader or writer of the files at a time. Guards [written] too. */
    private val disk = Mutex()
    private var written: AppState? = null

    init {
        scope.launch {
            open()
            // Several quick edits may be written once. Only the newest state matters.
            shelf.map { (it as? Shelf.Open)?.state }.distinctUntilChanged { a, b -> a === b }.collect { write() }
        }
    }

    private suspend fun open() = disk.withLock {
        shelf.value = try {
            val opened = store.open()
            val state = upgrade(opened.state)
            written = state
            Shelf.Open(state, opened.recovered)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { Shelf.Damaged(store.unreadable()) }
    }

    private suspend fun write(): Boolean = disk.withLock {
        val state = state ?: return@withLock true
        if (state === written) return@withLock true
        val saved = runCatching { store.save(state) }.isSuccess
        if (saved) written = state
        shelf.update { if (it is Shelf.Open) it.copy(unsaved = !saved) else it }
        saved
    }

    val state: AppState? get() = (shelf.value as? Shelf.Open)?.state
    fun trip(id: String): Trip? = state?.trips?.find { it.id == id }
    fun link(id: String): ShareLink? = state?.links?.get(id)

    /** Applies a change to the newest state. Does nothing before the trips have opened. */
    fun edit(change: (AppState) -> AppState) = shelf.update { if (it is Shelf.Open) it.copy(state = change(it.state)) else it }

    fun editTrip(id: String, change: (Trip) -> Trip) = edit { state ->
        state.copy(trips = state.trips.map { if (it.id == id) change(it).repaired().copy(updatedAt = System.currentTimeMillis()) else it })
    }

    fun put(trip: Trip) = edit { state ->
        state.copy(trips = state.trips.filterNot { it.id == trip.id } + trip.repaired().copy(updatedAt = System.currentTimeMillis()))
    }

    fun link(id: String, change: (ShareLink?) -> ShareLink?) = edit { state ->
        val next = change(state.links[id])
        state.copy(links = if (next == null) state.links - id else state.links + (id to next))
    }

    /** Deleted trips stay recoverable for thirty days. */
    fun delete(id: String) = edit { state ->
        val trip = state.trips.find { it.id == id }
        state.copy(trips = state.trips.filterNot { it.id == id }, links = state.links - id,
            deleted = if (trip == null) state.deleted else state.deleted + DeletedTrip(trip, System.currentTimeMillis()))
    }

    fun undelete(id: String) = edit { state ->
        val found = state.deleted.find { it.trip.id == id } ?: return@edit state
        // A shared trip can have been downloaded again since.
        val trip = if (state.trips.none { it.id == id }) found.trip else found.trip.copy(id = UUID.randomUUID().toString())
        state.copy(trips = state.trips + trip.repaired(), deleted = state.deleted - found)
    }

    fun retry() { scope.launch { write() } }
    fun dismissRecovery() = shelf.update { if (it is Shelf.Open) it.copy(recovered = false) else it }

    /** Puts the unreadable files aside and starts with an empty shelf. */
    fun startFresh() {
        scope.launch {
            disk.withLock { shelf.value = Shelf.Opening; store.setAside() }
            open()
        }
    }

    suspend fun opened(): AppState = shelf.filterIsInstance<Shelf.Open>().first().state

    /** Returns once everything edited so far is on disk, or false when that failed. */
    suspend fun flush(): Boolean = withContext(context) { write() }

    /** Deletes every copy on this phone and stops accepting edits. */
    suspend fun erase(): Boolean = withContext(context) {
        disk.withLock { shelf.value = Shelf.Opening; store.erase() }
    }

    fun close() = scope.cancel()
}

/** Re-applies the way things were before one change, without touching anything edited since. */
internal fun Trip.undo(before: Trip, after: Trip): Trip {
    val result = Merge.merge(Merge.canonical(after.sharedDoc()), before.sharedDoc(), Merge.canonical(sharedDoc()))
    val journal = (before.stops + stops).associateBy { it.id }
    val restored = withShared(result.doc)
    return restored.copy(
        checkedDocuments = if (before.checkedDocuments != after.checkedDocuments && checkedDocuments == after.checkedDocuments) before.checkedDocuments else checkedDocuments,
        photos = if (before.photos != after.photos && photos == after.photos) before.photos else photos,
        stops = restored.stops.map { stop -> journal[stop.id]?.let { stop.copy(stars = it.stars, reflection = it.reflection) } ?: stop },
    )
}

/**
 * Brings what a form changed into the trip as it is by now. While the form was open another phone may have changed other
 * things, and those stay. Where both changed the same thing, the form wins because it was saved last.
 */
internal fun Trip.saving(opened: Trip, edited: Trip): Trip {
    if (this == opened) return edited
    val result = Merge.merge(Merge.canonical(opened.sharedDoc()), Merge.canonical(sharedDoc()), Merge.canonical(edited.sharedDoc()))
    return withShared(result.doc).copy(checkedDocuments = if (edited.checkedDocuments != opened.checkedDocuments) edited.checkedDocuments else checkedDocuments)
}
