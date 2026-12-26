package app.chhuti

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/** The server answered and said no. [code] is its stable name for the reason, such as "invalid_credentials". */
internal class ServiceError(val status: Int, val code: String = "", val detail: String = "") : Exception("HTTP $status $code")

internal class Project(val url: String, val key: String) {
    val valid get() = (url.matches(Regex("https://[a-z0-9-]+[.]supabase[.]co")) || BuildConfig.DEBUG && url.matches(LOCAL)) &&
        key.matches(Regex("sb_publishable_[A-Za-z0-9_-]+"))
    val host get() = url.substringAfter("://")

    private companion object {
        /** `supabase start` on the developer's own computer, which only a debug build may talk to. */
        val LOCAL = Regex("http://(127[.]0[.]0[.]1|10[.]0[.]2[.]2):[0-9]{2,5}")
    }
}

/** [seconds] is how long [access] is good for, counted from when it arrived. */
internal class Session(val user: String, val email: String, val access: String, val refresh: String, val seconds: Long)
internal data class Snapshot(val id: String, val date: String, val name: String)

internal fun sessionFrom(data: JsonElement): Session = understood {
    val session = data.jsonObject
    val user = session.getValue("user").jsonObject
    Session(
        UUID.fromString(user.getValue("id").jsonPrimitive.content).toString(),
        user.getValue("email").jsonPrimitive.content,
        session.getValue("access_token").jsonPrimitive.content.also { require(it.isNotBlank()) },
        session.getValue("refresh_token").jsonPrimitive.content.also { require(it.isNotBlank()) },
        session.getValue("expires_in").jsonPrimitive.long,
    )
}

/** An answer that isn't what the service promised, for example from a hotel's Wi-Fi login page, counts as no connection. */
private inline fun <T> understood(read: () -> T): T = try { read() }
    catch (e: IllegalArgumentException) { throw IOException("Unexpected answer", e) }
    catch (e: NoSuchElementException) { throw IOException("Unexpected answer", e) }

/** Auth answers with `error_code`, the database with `code` and `message`. Codes this app raises itself arrive as the message. */
internal fun serviceError(status: Int, body: String): ServiceError {
    val data = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return ServiceError(status)
    val code = data.text("error_code") ?: data.text("code")?.let { if (it.startsWith("PT")) data.text("message") else it } ?: data.text("error").orEmpty()
    return ServiceError(status, code, (data.text("details") ?: data.text("limit")).orEmpty())
}

internal fun interface Transport {
    suspend fun request(path: String, method: String, token: String?, body: JsonObject?): JsonElement
    /** The same for an answer that takes [wait] milliseconds to think about. */
    suspend fun patient(path: String, method: String, token: String?, body: JsonObject?, wait: Int): JsonElement = request(path, method, token, body)
}

internal class Supabase(private val transport: Transport) {
    constructor(project: Project) : this(SupabaseHttp(project.url.also { require(project.valid) }, project.key))
    private val table = "/rest/v1/chhuti_backups"

    private suspend fun call(path: String, method: String = "POST", token: String? = null,
                             body: JsonObject? = null) = transport.request(path,method,token,body)
    private suspend fun get(path: String, token: String) = call("/rest/v1/$path", "GET", token).jsonArray.map { it.jsonObject }
    private suspend fun rpc(name: String, token: String, body: JsonObjectBuilder.() -> Unit = {}) =
        call("/rest/v1/rpc/$name", token = token, body = buildJsonObject(body))

    suspend fun listing(access: String, place: Place): JsonObject = call("/functions/v1/place-details", token = access, body = buildJsonObject {
        put("name",place.name.take(200)); put("lat",place.lat); put("lon",place.lon)
    }).jsonObject

    /** Astra may think for up to 100 seconds before the first byte arrives. */
    suspend fun astra(access: String, body: JsonObject): JsonObject = transport.patient("/functions/v1/astra", "POST", access, body, 120_000).let {
        it as? JsonObject ?: throw IOException("Unexpected answer")
    }

    // Account

    /** Null means the account still has to be confirmed with the code sent by email. */
    suspend fun password(email: String, password: String, create: Boolean): Session? {
        val path = if (create) "signup" else "token?grant_type=password"
        val answer = call("/auth/v1/$path", body = buildJsonObject {
            put("email",email.trim()); put("password",password)
        })
        return if (create && answer is JsonObject && "access_token" !in answer) null else sessionFrom(answer)
    }

    suspend fun verify(type: String, email: String, code: String): Session = sessionFrom(call("/auth/v1/verify", body = buildJsonObject {
        put("type",type); put("email",email.trim()); put("token",code.asciiDigits().filter(Char::isLetterOrDigit))
    }))

    suspend fun resend(email: String) {
        call("/auth/v1/resend", body = buildJsonObject { put("type","signup"); put("email",email.trim()) })
    }

    suspend fun renew(refresh: String) = sessionFrom(call("/auth/v1/token?grant_type=refresh_token",
        body = buildJsonObject { put("refresh_token",refresh) }))

    suspend fun deleteAccount(access: String) {
        check(rpc("chhuti_delete_account", access).jsonPrimitive.boolean)
    }

    suspend fun logout(access: String) { call("/auth/v1/logout?scope=local", token = access) }

    suspend fun recover(email: String) {
        call("/auth/v1/recover", body = buildJsonObject { put("email",email.trim()) })
    }

    suspend fun setPassword(access: String, password: String) {
        call("/auth/v1/user","PUT",access,buildJsonObject { put("password",password) })
    }

    // Private backups

    suspend fun upload(token: String, trip: Trip) {
        call(table, token = token, body = buildJsonObject { put("payload", tripJson.encodeToJsonElement(Trip.serializer(), trip.copy(photos = emptyList()))) })
    }

    suspend fun list(token: String): List<Snapshot> =
        get("chhuti_backups?select=id,created_at,name:payload-%3E%3Ename&order=created_at.desc&limit=100",token).map { row ->
            Snapshot(row.getValue("id").jsonPrimitive.content,row.getValue("created_at").jsonPrimitive.content,
                row.getValue("name").jsonPrimitive.content)
        }

    suspend fun restore(token: String, id: String): Trip {
        val row = get("chhuti_backups?select=payload&id=eq.${UUID.fromString(id)}",token).single()
        return tripJson.decodeFromJsonElement(Trip.serializer(), row.getValue("payload")).restoredCopy()
    }

    suspend fun remove(token: String, id: String) {
        call("$table?id=eq.${UUID.fromString(id)}","DELETE",token)
    }

    // Shared trips

    suspend fun shareTrip(token: String, trip: String, doc: JsonObject, name: String) =
        rpc("chhuti_share_trip", token) { put("trip",trip); put("doc",doc); put("name",name) }.jsonPrimitive.int

    suspend fun remoteTrip(token: String, trip: String, withDoc: Boolean): Remote? =
        get("chhuti_trips?select=revision,updated_by${if (withDoc) ",doc" else ""},chhuti_members(user_id,role,name,joined_at)&id=eq.${UUID.fromString(trip)}", token)
            .singleOrNull()?.let { row ->
                Remote(row.getValue("revision").jsonPrimitive.int, row.text("updated_by"),
                    row.getValue("chhuti_members").jsonArray.objects().sortedBy { it.text("joined_at") }
                        .map { Member(it.text("user_id").orEmpty(), it.text("role").orEmpty(), it.text("name").orEmpty()) },
                    row["doc"] as? JsonObject)
            }

    suspend fun pushTrip(token: String, trip: String, expected: Int, doc: JsonObject, changes: JsonArray) =
        rpc("chhuti_push_trip", token) { put("trip",trip); put("expected",expected); put("doc",doc); put("changes",changes) }.jsonPrimitive.int

    suspend fun myTrips(token: String, me: String): Map<String, String> =
        get("chhuti_members?select=trip_id,role&user_id=eq.${UUID.fromString(me)}", token).associate { it.text("trip_id").orEmpty() to it.text("role").orEmpty() }

    suspend fun createInvite(token: String, trip: String, role: String, days: Int) =
        rpc("chhuti_create_invite", token) { put("trip",trip); put("role",role); put("days",days) }.jsonPrimitive.content

    suspend fun invites(token: String, trip: String): List<Invite> =
        get("chhuti_invites?select=id,role,uses_left,expires_at&trip_id=eq.${UUID.fromString(trip)}&uses_left=gt.0&order=expires_at", token)
            .map { Invite(it.text("id").orEmpty(), it.text("role").orEmpty(), it.getValue("uses_left").jsonPrimitive.int, it.text("expires_at").orEmpty()) }

    suspend fun revokeInvite(token: String, invite: String) { rpc("chhuti_revoke_invite", token) { put("invite",invite) } }

    /** A code that can't be used is an answer rather than a server error, because failed tries have to be counted. */
    suspend fun join(token: String, code: String, name: String): Joined {
        val row = rpc("chhuti_join_trip", token) { put("code",code); put("name",name) }.jsonArray.single().jsonObject
        return Joined(row.text("trip_id") ?: throw ServiceError(409, row.text("role").orEmpty()), row.text("role").orEmpty())
    }

    suspend fun setRole(token: String, trip: String, member: String, role: String) {
        rpc("chhuti_set_role", token) { put("trip",trip); put("member",member); put("role",role) }
    }

    suspend fun removeMember(token: String, trip: String, member: String) {
        rpc("chhuti_remove_member", token) { put("trip",trip); put("member",member) }
    }

    suspend fun rename(token: String, trip: String, name: String) { rpc("chhuti_rename_me", token) { put("trip",trip); put("name",name) } }

    suspend fun stopSharing(token: String, trip: String) { rpc("chhuti_stop_sharing", token) { put("trip",trip) } }

    suspend fun history(token: String, trip: String): List<Revision> =
        get("chhuti_history?select=revision,author_id,saved_at,changes&trip_id=eq.${UUID.fromString(trip)}&order=revision.desc", token)
            .map { Revision(it.getValue("revision").jsonPrimitive.int, it.text("author_id"), it.text("saved_at").orEmpty(), it.getValue("changes").jsonArray) }

    suspend fun historyDoc(token: String, trip: String, revision: Int): JsonObject =
        get("chhuti_history?select=doc&trip_id=eq.${UUID.fromString(trip)}&revision=eq.$revision", token).single().getValue("doc").jsonObject
}

/** [Supabase] calls with this account's current session, renewed when needed. */
internal class Cloud(private val api: Supabase, private val keeper: SessionKeeper) : SharedTrips {
    override val me get() = keeper.who?.user ?: throw SignedOut()

    suspend fun <T> signed(action: suspend Supabase.(token: String) -> T): T {
        val token = keeper.token()
        return try { api.action(token) } catch (e: ServiceError) {
            // The server may end a session early. One renewal settles whether it is really over.
            if (e.status != 401) throw e
            api.action(keeper.token(unlike = token))
        }
    }

    override suspend fun share(trip: String, doc: JsonObject, name: String) = signed { shareTrip(it, trip, doc, name) }
    override suspend fun remote(trip: String, withDoc: Boolean) = signed { remoteTrip(it, trip, withDoc) }
    override suspend fun push(trip: String, expected: Int, doc: JsonObject, changes: JsonArray) = signed { pushTrip(it, trip, expected, doc, changes) }
    override suspend fun mine() = signed { myTrips(it, me) }
}

internal class SupabaseHttp(private val url: String, private val key: String) : Transport {
    override suspend fun request(path: String, method: String, token: String?, body: JsonObject?) = patient(path, method, token, body, 15000)

    override suspend fun patient(path: String, method: String, token: String?, body: JsonObject?, wait: Int): JsonElement = withContext(Dispatchers.IO) {
        val conn = URL(url + path).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = method
            conn.connectTimeout = 8000
            conn.readTimeout = wait
            conn.setRequestProperty("apikey", key)
            conn.setRequestProperty("Content-Type","application/json")
            if (token != null) conn.setRequestProperty("Authorization","Bearer $token")
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = conn.responseCode
            if (status !in 200..299) throw serviceError(status, conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty())
            val value = conn.inputStream.bufferedReader().use { it.readText() }
            if (value.isBlank()) JsonNull else understood { require(!value.nestedDeeper(DEEPEST)) { "Nested too deeply" }; Json.parseToJsonElement(value) }
        } finally { conn.disconnect() }
    }
}

internal fun String.urlEncoded(): String = URLEncoder.encode(this, "UTF-8")

/** Far more than anything this app writes. Reading JSON calls itself for every level, so a hostile answer could end the app. */
private const val DEEPEST = 64

internal fun String.nestedDeeper(limit: Int): Boolean {
    var depth = 0
    var quoted = false
    var at = 0
    while (at < length) {
        when (this[at]) {
            '\\' -> if (quoted) at++
            '"' -> quoted = !quoted
            '{', '[' -> if (!quoted && ++depth > limit) return true
            '}', ']' -> if (!quoted) depth--
        }
        at++
    }
    return false
}
