package app.chhuti

import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

internal class ServiceError(val status: Int) : Exception()
internal class Project(val url: String, val key: String) {
    val valid get() = url.matches(Regex("https://[a-z0-9-]+[.]supabase[.]co")) &&
        key.matches(Regex("sb_publishable_[A-Za-z0-9_-]+"))
}

internal class Session(val user: String, val email: String, val access: String, val refresh: String, val expires: Long)
internal data class Snapshot(val id: String, val date: String, val name: String)

internal fun sessionFrom(data: JsonObject): Session {
    val user = data.getValue("user").jsonObject
    return Session(
        UUID.fromString(user.getValue("id").jsonPrimitive.content).toString(),
        user.getValue("email").jsonPrimitive.content,
        data.getValue("access_token").jsonPrimitive.content.also { require(it.isNotBlank()) },
        data.getValue("refresh_token").jsonPrimitive.content.also { require(it.isNotBlank()) },
        System.currentTimeMillis() + data.getValue("expires_in").jsonPrimitive.long * 1000L,
    )
}

internal fun Trip.restoredCopy(): Trip {
    require(travellers.isNotEmpty() && budgetBdt > 0 && Dates.tripDays(startDate,endDate) in 1..366)
    require(Dates.parse(endDate) >= Dates.parse(startDate))
    require(days.map { it.date } == Dates.eachDate(startDate,endDate))
    require(costs.all { it.amountBdt in 1..999_999_999_999L })
    stops.forEach {
        require(it.time.isBlank() || it.time.matches(Regex("([01][0-9]|2[0-3]):[0-5][0-9]")))
        require(it.place.lat in -90.0..90.0 && it.place.lon in -180.0..180.0)
    }
    return copy(id = UUID.randomUUID().toString(), name = "$name (restored)")
}

internal fun interface Transport {
    suspend fun request(path: String, method: String, token: String?, body: JsonObject?): JsonElement
}

internal class Supabase(private val transport: Transport) {
    constructor(project: Project) : this(SupabaseHttp(project))
    private val table = "/rest/v1/chhuti_backups"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private suspend fun call(path: String, method: String = "POST", token: String? = null,
                             body: JsonObject? = null) = transport.request(path,method,token,body)

    suspend fun listing(access: String, place: Place) = call("/functions/v1/place-details", token = access, body = buildJsonObject {
        put("name",place.name.take(200)); put("lat",place.lat); put("lon",place.lon)
    }).jsonObject

    suspend fun password(email: String, password: String, create: Boolean): Session? {
        val path = if (create) "signup" else "token?grant_type=password"
        val answer = call("/auth/v1/$path", body = buildJsonObject {
            put("email",email.trim()); put("password",password)
        }).jsonObject
        return if (create && "access_token" !in answer) null else sessionFrom(answer)
    }

    suspend fun renew(refresh: String) = sessionFrom(call("/auth/v1/token?grant_type=refresh_token",
        body = buildJsonObject { put("refresh_token",refresh) }).jsonObject)

    suspend fun deleteAccount(access: String) {
        check(call("/rest/v1/rpc/chhuti_delete_account", token = access, body = buildJsonObject {}).jsonPrimitive.boolean)
    }

    suspend fun logout(access: String) { call("/auth/v1/logout?scope=local", token = access) }

    suspend fun recover(email: String) {
        call("/auth/v1/recover", body = buildJsonObject { put("email",email.trim()) })
    }

    suspend fun reset(email: String, code: String, password: String): Session {
        val verified = sessionFrom(call("/auth/v1/verify", body = buildJsonObject {
            put("type","recovery"); put("email",email.trim()); put("token",code.trim())
        }).jsonObject)
        call("/auth/v1/user","PUT",verified.access,buildJsonObject { put("password",password) })
        return verified
    }

    suspend fun upload(token: String, trip: Trip) {
        call(table, token = token, body = buildJsonObject { put("payload", json.encodeToJsonElement(trip)) })
    }

    suspend fun list(token: String): List<Snapshot> =
        call("$table?select=id,created_at,name:payload-%3E%3Ename&order=created_at.desc&limit=100","GET",token)
            .jsonArray.map {
                val row = it.jsonObject
                Snapshot(row.getValue("id").jsonPrimitive.content,row.getValue("created_at").jsonPrimitive.content,
                    row.getValue("name").jsonPrimitive.content)
            }

    suspend fun restore(token: String, id: String): Trip {
        val result = call("$table?select=payload&id=eq.${UUID.fromString(id)}","GET",token)
        return json.decodeFromJsonElement<Trip>(result.jsonArray.single().jsonObject.getValue("payload")).restoredCopy()
    }

    suspend fun remove(token: String, id: String) {
        call("$table?id=eq.${UUID.fromString(id)}","DELETE",token)
    }
}

private class SupabaseHttp(private val project: Project) : Transport {
    override suspend fun request(path: String, method: String, token: String?,
                             body: JsonObject?): JsonElement = withContext(Dispatchers.IO) {
        require(project.valid)
        val conn = URL(project.url + path).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = method
            conn.connectTimeout = 8000
            conn.readTimeout = 12000
            conn.setRequestProperty("apikey", project.key)
            conn.setRequestProperty("Content-Type","application/json")
            if (token != null) conn.setRequestProperty("Authorization","Bearer $token")
            if (body != null) conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode !in 200..299) throw ServiceError(conn.responseCode)
            val value = conn.inputStream.bufferedReader().use { it.readText() }
            if (value.isBlank()) JsonNull else Json.parseToJsonElement(value)
        } finally { conn.disconnect() }
    }
}
