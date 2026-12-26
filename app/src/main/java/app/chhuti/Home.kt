package app.chhuti

import app.chhuti.ui.dropPapers
import app.chhuti.ui.forgetPeople
import android.app.Application
import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.io.IOException
import java.util.UUID

/** What the person chose for the app itself. Kept on this phone only. */
internal class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /** "en", "bn", or empty to follow the phone. */
    var language: String
        get() = prefs.getString("language", "").orEmpty()
        set(value) = prefs.edit { putString("language", value) }
    private val themeChoice = MutableStateFlow(prefs.getString("theme", "").orEmpty())
    /** "light", "dark", or empty to follow the phone. */
    val theme: StateFlow<String> = themeChoice
    fun theme(value: String) { prefs.edit { putString("theme", value) }; themeChoice.value = value }
    private val blackChoice = MutableStateFlow(prefs.getBoolean("black", false))
    /** Whether the dark look uses true black instead of grey. */
    val black: StateFlow<Boolean> = blackChoice
    fun black(on: Boolean) { prefs.edit { putBoolean("black", on) }; blackChoice.value = on }
    var reminders: Boolean
        get() = prefs.getBoolean("reminders", false)
        set(value) = prefs.edit { putBoolean("reminders", value) }
    /** Which reminders were already shown. */
    var told: Set<String>
        get() = prefs.getString("told", "").orEmpty().split('\n').filter { it.isNotEmpty() }.toSet()
        set(value) = prefs.edit { putString("told", value.joinToString("\n")) }
    /** The last question asked in "Where can our group go?". */
    var wish: Wish?
        get() = prefs.getString("wish", null)?.let { runCatching { tripJson.decodeFromString<Wish>(it) }.getOrNull() }
        set(value) = prefs.edit { putString("wish", value?.let { tripJson.encodeToString(it) }) }
    /** Who has read what Astra is told, and wants that. Somebody else on this phone is asked again. */
    var astraAgreed: String
        get() = prefs.getString("astraFor", "").orEmpty()
        set(value) = prefs.edit { putString("astraFor", value) }
    private val guestChoice = MutableStateFlow(prefs.getBoolean("guest", false))
    /** Whether somebody chose to use the app without an account for now. */
    val guest: StateFlow<Boolean> = guestChoice
    fun guest(on: Boolean) { prefs.edit { putBoolean("guest", on) }; guestChoice.value = on }
    /** Whether the trips without an account were started by such a guest. Older ones only open after the phone's own lock. */
    var guestTrips: Boolean
        get() = prefs.getBoolean("guestTrips", false)
        set(value) = prefs.edit { putBoolean("guestTrips", value) }
    /** What this person is called in shared trips. */
    var name: String
        get() = prefs.getString("name", "").orEmpty()
        set(value) = prefs.edit { putString("name", value) }
}

internal class Backend(val project: Project, val api: Supabase, val keeper: SessionKeeper) {
    val cloud = Cloud(api, keeper)
    val photos: PhotoStore = SupabasePhotos(project.url, project.key)
    val community = Community(cloud, photos)
}

/** How the last attempt to bring a shared trip up to date went. */
internal sealed interface SyncState {
    data object Working : SyncState
    data object Done : SyncState
    data object Offline : SyncState
    data object SignInAgain : SyncState
    data object NeedsUpdate : SyncState
    data class Refused(val code: String) : SyncState
}

/** One person's open planner. [who] is null for the profile that only lives on this phone. */
internal class Desk(val book: TripBook, val who: Identity? = null, val cloud: Cloud? = null, val astra: Astra? = cloud?.let { Astra(it) }) {
    val sync = cloud?.let { TripSync(book, it) }
    private val progress = MutableStateFlow<Map<String, SyncState>>(emptyMap())
    val syncing: StateFlow<Map<String, SyncState>> = progress

    /** Never throws, except when its own coroutine is cancelled. */
    suspend fun refresh(tripId: String): SyncState {
        val sync = sync ?: return SyncState.Done
        progress.update { it + (tripId to SyncState.Working) }
        val result = attempt { if (sync.sync(tripId) == TripSync.Outcome.NEEDS_UPDATE) SyncState.NeedsUpdate else SyncState.Done }
        progress.update { it + (tripId to result) }
        return result
    }

    /** Brings every shared trip up to date and fetches those this phone doesn't have yet. */
    suspend fun refreshAll(): SyncState {
        val sync = sync ?: return SyncState.Done
        val found = attempt { sync.discover(); SyncState.Done }
        if (found == SyncState.Offline || found == SyncState.SignInAgain) return found
        book.state?.links.orEmpty().filterValues { it.ended.isEmpty() }.keys.forEach { refresh(it) }
        return found
    }

    private inline fun attempt(action: () -> SyncState): SyncState = try { action() }
        catch (e: CancellationException) { throw e }
        catch (_: SignedOut) { SyncState.SignInAgain }
        catch (e: ServiceError) { SyncState.Refused(e.code.ifEmpty { "HTTP ${e.status}" }) }
        catch (_: IOException) { SyncState.Offline }
        catch (_: Exception) { SyncState.Refused("unexpected") }
}

/** Everything that lives as long as the app does, whichever screen or background job asks for it. */
internal class Home(private val app: Application, val fetch: Fetch = ::fetchData) {
    val settings = Settings(app)
    val rates = RateTable(File(app.cacheDir, "rates.json"), fetch)
    val router = Router(File(app.cacheDir, "routes.json"), fetch = fetch)
    val weather = Weather(fetch)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** For work that goes on when the page it was started from closes. */
    fun carryOn(work: suspend () -> Unit) { scope.launch { work() } }

    // A photo of a paper can stay behind when the phone ends the app. Younger ones may still be on their way from the camera.
    init { scope.launch(Dispatchers.IO) { app.dropPapers(before = System.currentTimeMillis() - 3_600_000) } }

    private val contents = HashMap<Boolean, Deferred<Content>>()
    fun content(bengali: Boolean): Deferred<Content> = synchronized(contents) {
        contents.getOrPut(bengali) { scope.async(Dispatchers.IO) { app.assets.content(bengali) } }
    }

    // The server

    private val config = app.getSharedPreferences("project", Context.MODE_PRIVATE)
    private val bundled = Project(BuildConfig.PROJECT_URL, BuildConfig.PUBLIC_KEY)
    /** Only a build without a bundled project lets its owner enter one. */
    val canConfigure = !bundled.valid
    private val server = MutableStateFlow(open(if (bundled.valid) bundled else Project(config.getString("url", "").orEmpty(), config.getString("public", "").orEmpty())))
    val backend: StateFlow<Backend?> = server

    private fun open(project: Project): Backend? {
        if (!project.valid) return null
        val api = Supabase(project)
        return Backend(project, api, SessionKeeper(api, PhoneVault(app), project.url)).also { backend -> scope.launch { backend.keeper.open() } }
    }

    fun configure(url: String, key: String): Boolean {
        val next = Project(url.trim().trimEnd('/'), key.trim())
        if (!canConfigure || !next.valid) return false
        config.edit { putString("url", next.url).putString("public", next.key) }
        server.value = open(next)
        return true
    }

    fun forgetProject() {
        if (!canConfigure) return
        config.edit { clear() }
        server.value = null
    }

    // The trips

    /** The pictures of whoever uses [desk]. Every account has its own folder, so nobody else on this phone finds them. */
    fun photos(desk: Desk) = OwnPhotos(photoFolder(desk.who?.user))
    private fun photoFolder(user: String?) = File(app.noBackupFilesDir, "photos/" + (user ?: "device"))

    private var open: Pair<File, Desk>? = null

    private fun file(backend: Backend, user: String) = File(app.noBackupFilesDir, "trips-${backend.project.host}-$user.json")
    private val deviceFile = File(app.noBackupFilesDir, "device.json")

    private suspend fun upgrade(state: AppState): AppState {
        val ready = state.upgraded()
        // The guides know which country the ticks of an older file belong to. Without them everything else still opens.
        val atlas = runCatching { content(false).await().atlas }.getOrNull() ?: return ready
        return ready.copy(trips = ready.trips.map { it.namedTicks(atlas) }, deleted = ready.deleted.map { it.copy(trip = it.trip.namedTicks(atlas)) })
    }

    @Synchronized
    private fun desk(file: File, make: (TripBook) -> Desk): Desk {
        open?.let { (at, desk) -> if (at == file) return desk else scope.launch { desk.book.flush(); desk.book.close() } }
        return make(TripBook(TripStore(file), ::upgrade)).also { open = file to it }
    }

    fun desk(backend: Backend, who: Identity): Desk = desk(file(backend, who.user)) { Desk(it, who, backend.cloud) }
    fun deviceDesk(): Desk = desk(deviceFile) { Desk(it) }

    private var guide: Pair<Desk, AstraDesk>? = null

    /** What Astra is doing for the person at [desk]. It goes on while they look at other screens. */
    @Synchronized
    fun astra(desk: Desk): AstraDesk = guide?.takeIf { it.first === desk }?.second
        ?: AstraDesk(desk.astra, settings, File(app.noBackupFilesDir, "astra-${desk.who?.user ?: "device"}.json")).also { guide?.second?.close(); guide = desk to it }

    private suspend fun forgetAstra() {
        synchronized(this) { guide?.second.also { guide = null } }?.forget()
        settings.astraAgreed = ""
        app.dropPapers()
    }

    /** The trips of whoever uses this phone now, for work without a screen. Null while signed out. */
    suspend fun currentDesk(): Desk? {
        val backend = backend.value ?: return deviceDesk()
        return when (val status = backend.keeper.status.first { it != SignIn.Checking }) { is SignIn.In -> desk(backend, status.who); SignIn.Out -> if (settings.guest.value) deviceDesk() else null; else -> null }
    }

    /**
     * Saves and closes the open trips, which stay on the phone for the next sign-in. Returns false and changes nothing
     * when something could not be saved, unless [evenUnsaved]. Runs to the end even if the screen that asked goes away.
     */
    suspend fun signOut(backend: Backend, evenUnsaved: Boolean = false): Boolean = scope.async {
        val saved = synchronized(this@Home) { open?.second }?.book?.flush() ?: true
        if (!saved && !evenUnsaved) return@async false
        val left = backend.keeper.clear()
        closeDesk()
        forgetAstra()
        forgetPeople(app)
        settings.name = ""
        settings.wish = null
        // The server is told when it can be reached. The phone has already forgotten the session either way.
        scope.launch { runCatching { (left.access ?: left.refresh?.let { backend.api.renew(it).access })?.let { backend.api.logout(it) } } }
        true
    }.await()

    suspend fun closeDesk() {
        val desk = synchronized(this) { open?.second.also { open = null } } ?: return
        withContext(NonCancellable) { desk.book.flush(); desk.book.close() }
    }

    /** False when the account is gone but a file on this phone could not be removed. */
    suspend fun deleteAccount(backend: Backend, desk: Desk): Boolean = scope.async {
        // Photos go first, because only their owner may remove them and afterwards there is no owner.
        backend.community.removeMyFiles()
        backend.cloud.signed { deleteAccount(it) }
        scope.launch { backend.photos.tidy() }
        val clean = desk.book.erase()
        synchronized(this@Home) { open = null }
        desk.book.close()
        forgetAstra()
        forgetPeople(app)
        backend.keeper.clear()
        val photosGone = withContext(Dispatchers.IO) { desk.who?.let { photoFolder(it.user).deleteRecursively() } ?: true }
        settings.name = ""
        settings.wish = null
        settings.told = emptySet()
        router.forget()
        clean && photosGone && withContext(Dispatchers.IO) { File(app.cacheDir, "exports").deleteRecursively() }
    }.await()

    // Trips from before accounts existed

    private val firstVersionFile = File(app.filesDir, "chhuti-state.json")

    /** Files on this phone whose trips don't belong to any account yet. */
    fun looseTrips(): List<File> = listOf(firstVersionFile, deviceFile).filter { it.exists() && it.length() > 0 }

    val oldestTrips get() = firstVersionFile.exists() && firstVersionFile.length() > 0

    /** Whether trips from before guests existed lie on this phone. Whoever wants to go on without an account must unlock the phone first. */
    val guestMustUnlock get() = !settings.guestTrips && deviceFile.exists() && deviceFile.length() > 0

    fun startAsGuest(unlocked: Boolean = false) {
        if (!guestMustUnlock) settings.guestTrips = true else if (!unlocked) return
        settings.guest(true)
    }

    /** Moves those trips to the signed-in account. The old file is only removed once the trips are safely in the new one. */
    suspend fun adoptLooseTrips(desk: Desk): Int = withContext(Dispatchers.IO) {
        var moved = 0
        for (file in looseTrips()) {
            val old = upgrade(TripStore(file).open().state)
            desk.book.opened()
            desk.book.edit { state ->
                val taken = state.trips.map { it.id }.toSet()
                state.copy(trips = state.trips + old.trips.map { if (it.id in taken) it.copy(id = UUID.randomUUID().toString()) else it },
                    saved = state.saved + old.saved.filter { place -> state.saved.none { it.sameAs(place) } }, deleted = state.deleted + old.deleted)
            }
            if (!desk.book.flush()) throw IOException("The trips could not be saved")
            if (file == deviceFile) OwnPhotos(photoFolder(null)).moveTo(photoFolder(desk.who?.user))
            moved += old.trips.size
            TripStore(file).erase()
            if (file == deviceFile) settings.guestTrips = false
        }
        moved
    }
}

class ChhutiApp : Application() {
    internal lateinit var home: Home
        private set

    override fun onCreate() {
        super.onCreate()
        home = Home(this)
    }
}

internal val Context.home get() = (applicationContext as ChhutiApp).home
