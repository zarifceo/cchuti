package app.chhuti

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.IOException

@Serializable
internal data class Identity(val user: String, val email: String)

/** There is no session to act with. The person has to sign in again. */
internal class SignedOut : IOException("Signed out")

/** Small secrets that survive restarts. A null value removes the entry. */
internal interface Vault {
    fun read(key: String): String?
    fun write(values: Map<String, String?>)
}

internal class Leftover(val access: String?, val refresh: String?)

internal sealed interface SignIn {
    data object Checking : SignIn
    data object Out : SignIn
    /** Version 3 saved a session without saying whose it is. One connection to the server answers that. */
    data object NeedsConnection : SignIn
    data class In(val who: Identity) : SignIn
}

/**
 * Remembers who is signed in and hands out valid access tokens. Being offline never signs anyone out: only a clear
 * answer from the server that the session is over does.
 */
internal class SessionKeeper(
    private val api: Supabase,
    private val vault: Vault,
    private val project: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val refreshKey = "refresh-$project"
    private val identityKey = "identity-$project"
    private val turn = Mutex()
    private var session: Session? = null
    private var expires = 0L
    private val state = MutableStateFlow<SignIn>(SignIn.Checking)
    val status: StateFlow<SignIn> = state
    val who: Identity? get() = (state.value as? SignIn.In)?.who

    suspend fun open() = turn.withLock {
        val (refresh, saved) = withContext(Dispatchers.IO) { vault.read(refreshKey) to vault.read(identityKey) }
        val identity = saved?.let { runCatching { tripJson.decodeFromString(Identity.serializer(), it) }.getOrNull() }
        when {
            refresh == null -> state.value = SignIn.Out
            identity != null -> state.value = SignIn.In(identity)
            else -> try { renew(refresh) } catch (_: SignedOut) { } catch (_: IOException) { state.value = SignIn.NeedsConnection }
                catch (_: ServiceError) { state.value = SignIn.NeedsConnection }
        }
    }

    suspend fun accept(next: Session) = turn.withLock { keep(next) }

    /**
     * An access token that is good for at least another minute. Requests that arrive together share one renewal.
     * Pass a token the server just refused as [unlike] to get a different one.
     */
    suspend fun token(unlike: String? = null): String = turn.withLock {
        val current = session
        if (current != null && current.access != unlike && expires > clock() + 60_000) return current.access
        val refresh = current?.refresh ?: withContext(Dispatchers.IO) { vault.read(refreshKey) } ?: throw SignedOut()
        renew(refresh).access
    }

    /** Forgets the session on this phone and returns what is needed to end it on the server too. Trips stay where they are. */
    suspend fun clear(): Leftover = turn.withLock {
        val left = Leftover(session?.access?.takeIf { expires > clock() }, session?.refresh ?: withContext(Dispatchers.IO) { vault.read(refreshKey) })
        forget()
        left
    }

    private suspend fun renew(refresh: String): Session = try {
        api.renew(refresh).also { keep(it) }
    } catch (e: ServiceError) {
        if (e.code in OVER) { forget(); throw SignedOut() }
        throw e
    }

    private suspend fun keep(next: Session) {
        val identity = Identity(next.user, next.email)
        // The old refresh token is already spent, so the new one has to reach the disk before anything uses it.
        withContext(Dispatchers.IO) {
            vault.write(mapOf(refreshKey to next.refresh, identityKey to tripJson.encodeToString(Identity.serializer(), identity)))
        }
        session = next
        expires = clock() + next.seconds * 1000
        state.value = SignIn.In(identity)
    }

    private suspend fun forget() {
        withContext(Dispatchers.IO) { vault.write(mapOf(refreshKey to null, identityKey to null)) }
        session = null
        state.value = SignIn.Out
    }

    private companion object {
        val OVER = setOf("refresh_token_not_found", "refresh_token_already_used", "session_not_found", "session_expired", "user_not_found", "user_banned")
    }
}
