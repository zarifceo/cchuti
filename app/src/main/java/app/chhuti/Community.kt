package app.chhuti

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.UUID

// What a published trip holds. There is no field for names, notes, money, bookings or dates, so none of them can slip in.
// The server builds the document again from the same list.

@Serializable
data class PublishedDay(val day: Int, val title: String = "", val city: Place? = null, val transport: String = "")

/** [day] counts from 1. 0 is a place without a day. */
@Serializable
data class PublishedStop(val place: Place, val day: Int = 0, val time: String = "", val minutes: Int = 60, val by: String = "")

@Serializable
data class PublishedTrip(
    val v: Int = 1,
    val days: Int,
    val destination: Place? = null,
    val plan: List<PublishedDay> = emptyList(),
    val stops: List<PublishedStop> = emptyList(),
)

private val months = "(\\b(jan(uary)?|feb(ruary)?|mar(ch)?|apr(il)?|may|june?|july?|aug(ust)?|sept?(ember)?|oct(ober)?|nov(ember)?|dec(ember)?)\\b|জানু|ফেব্রু|মার্চ|এপ্রিল|জুন|জুলাই|আগস্ট|সেপ্টে|অক্টো|নভে|ডিসে)"
private val telling = Regex("\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}|\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}|\\d[\\d -]{6,}\\d|@|://|www\\." +
    "|(^|\\D)\\d{1,2}(st|nd|rd|th)?[ ,-]*(of )?$months|$months[ ,.-]*\\d{1,2}(\\D|$)", RegexOption.IGNORE_CASE)
private val wordEdges = Regex("[^\\p{L}\\p{M}\\p{N}]+")

/** Words that point to the people on this trip or to their bookings. */
private fun Trip.privateWords(): Set<String> =
    (travellers.filterNot { it.name.matches(Regex("(Traveller|ভ্রমণকারী) *[0-9০-৯]*")) }.flatMap { it.name.split(wordEdges) }.filter { it.length >= 3 } +
        bookings.flatMap { "${it.name} ${it.details}".split(wordEdges) }.filter { it.length >= 5 && (it.any(Char::isDigit) || it.length <= 8 && it.all { c -> c in 'A'..'Z' }) }).map { it.lowercase() }.toSet()

private fun String.names(words: Set<String>) = split(wordEdges).any { part ->
    part.lowercase().let { it in words || words.any { word -> word.any { c -> c in '\u0980'..'\u09ff' } && it.startsWith(word) } } }

private val ownPlace = Regex(listOf(
    "^(the |my |our |amar |amader )?(home|house|flat|apartment|basa|bari)$", "\\b(my|our|his|her|their|amar|amader)\\b.*\\b(home|house|flat|apartment|place|room|basa|bari)$",
    "\\p{L}['’]s? (home|house|flat|apartment|place)$", "\\b(nan|dad)(a|i|u|ar|ir|ur) (basa|bari)$",
    // An address with a number, or a number to call.
    "\\b(house|flat|apt|apartment|road|block|sector|holding)[ .]*(no\\b)?[ .:#]*\\d", "\\d[\\d -]{6,}\\d|@|://|www\\.",
    "^((আমার|আমাদের) )?(বাসা|বাড়ি|বাড়ী|ফ্ল্যাট)$", "(আমার|আমাদের) .*(বাসা|বাড়ি|বাড়ী|ফ্ল্যাট)$", "র (বাসা|ফ্ল্যাট)$", "(নান|দাদ|মাম|চাচ|খাল|ফুপ|ভাই|আপ|বোন|বন্ধ|শ্বশুর)[^ ]* (বাড়ি|বাড়ী)$", "(বাসা|বাড়ি|বাড়ী|ফ্ল্যাট|রোড)[ .]*(নং|নম্বর)?[ .:#]*\\d",
).joinToString("|").nfc(), RegexOption.IGNORE_CASE)
/** Some Bengali letters can be written in two ways. */
private fun String.nfc() = java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFC)

/** Whether it sounds like somebody's own, such as "Zubaida's flat", "Home" or a house number. Bundled guide places never do. */
private fun Place.personal(words: Set<String>) = guide == null && ("$name $area".names(words) || ownPlace.containsMatchIn(name.trim().asciiDigits().nfc()))

/** The stops that are left out unless somebody asks for them. */
internal fun Trip.personalStops(): Set<String> { val words = privateWords(); return stops.filter { it.place.personal(words) }.map { it.id }.toSet() }

/**
 * The part of a trip that other people may see: places, day numbers and the hours of the day. Day titles that name a
 * traveller, a date, a booking or a number to call are left empty. [leaveOut] holds the ids of stops to keep private.
 */
internal fun Trip.published(leaveOut: Set<String> = personalStops()): PublishedTrip {
    val trip = repaired()
    val words = privateWords()
    val number = trip.days.withIndex().associate { (i, day) -> day.date to i + 1 }
    fun Place.shown() = Place(name.take(120), area.take(120), lat, lon, country, guide)
    fun Place.city() = takeUnless { it.personal(words) }?.shown()
    return PublishedTrip(
        days = trip.days.size,
        destination = trip.destination?.city(),
        plan = trip.days.mapIndexedNotNull { i, day ->
            val title = day.title.trim().take(80).takeUnless { telling.containsMatchIn(it.asciiDigits()) || it.names(words) }.orEmpty()
            val city = day.city?.city()
            if (title.isEmpty() && city == null && day.transport.isEmpty()) null else PublishedDay(i + 1, title, city, day.transport)
        },
        stops = trip.stops.filter { it.id !in leaveOut }.take(MOST_STOPS).map { PublishedStop(it.place.shown(), number[it.date] ?: 0, it.time, it.minutes, it.by) },
    )
}

/** Somebody's published plan as a new private trip of one's own, starting on [start]. */
internal fun PublishedTrip.toTrip(start: LocalDate, name: String, people: List<Traveller>, countryId: String? = null, id: String = UUID.randomUUID().toString()): Trip {
    val dates = (0L until days.coerceIn(1, 366)).map { Dates.format(start.plusDays(it)) }
    val byDay = plan.associateBy { it.day }
    return Trip(id, name, dates.first(), dates.last(), 0, people,
        countryId = countryId ?: destination?.country, destination = destination,
        days = dates.mapIndexed { i, date -> byDay[i + 1].let { DayPlan(date, it?.title.orEmpty(), city = it?.city, transport = it?.transport.orEmpty()) } },
        stops = stops.take(MOST_STOPS).map { Stop(it.place, dates.getOrNull(it.day - 1).orEmpty(), it.time, it.minutes, by = it.by) }).repaired()
}

private const val MOST_STOPS = 400

// What the server tells about people and posts

@Serializable
data class Person(val id: String, val handle: String, val name: String, val avatar: String? = null, val followed: Boolean = false, val until: String? = null)

@Serializable
data class Travelling(val country: String, val until: String)

@Serializable
data class Profile(
    val id: String, val handle: String, val name: String, val avatar: String? = null, val followed: Boolean = false,
    val bio: String = "", val home: String = "", val countries: List<String> = emptyList(), val mine: Boolean = false, val since: String = "",
    val followers: Int = 0, val following: Int = 0, val posts: Int = 0, val travelling: Travelling? = null,
)

/** [status] is "live", "review", "blocked" or "hidden". Only the author ever sees anything but "live". [trip] only comes with [Community.post]. */
@Serializable
data class Post(
    val id: String, val kind: String, val author: Person, val title: String = "", val body: String = "", val country: String? = null, val guide: String? = null,
    val days: Int? = null, val stops: Int = 0, val photos: List<String> = emptyList(), val status: String = "live", val reason: String = "",
    val likes: Int = 0, val saves: Int = 0, val comments: Int = 0, val liked: Boolean = false, val saved: Boolean = false, val mine: Boolean = false, val at: String = "",
    @kotlinx.serialization.SerialName("doc") val trip: PublishedTrip? = null,
)

@Serializable
data class PostComment(val id: String, val post: String, val author: Person, val body: String, val status: String = "live", val reason: String = "", val mine: Boolean = false, val at: String = "")

/** [next] fetches the following page. Null at the end. */
@Serializable data class PostPage(val posts: List<Post> = emptyList(), val next: String? = null)
@Serializable data class CommentPage(val comments: List<PostComment> = emptyList(), val next: String? = null)
@Serializable data class PeoplePage(val people: List<Person> = emptyList(), val next: String? = null)
@Serializable data class Found(val people: List<Person> = emptyList(), val posts: List<Post> = emptyList())

internal enum class FeedTab { LATEST, FOLLOWING, POPULAR, SAVED }
internal data class FeedQuery(val tab: FeedTab = FeedTab.LATEST, val country: String? = null, val guide: String? = null, val kind: String? = null, val author: String? = null)

/** Something about to be posted. Keep the same draft for another try, and it can't appear twice. */
internal class PostDraft(
    val kind: String, val title: String = "", val body: String = "", val country: String? = null, val guide: String? = null,
    val trip: PublishedTrip? = null, val shots: List<Snap> = emptyList(), val id: String = UUID.randomUUID().toString(),
)

// Photos

internal interface PhotoStore {
    /** A name is only ever used for one photo, so finding it already there means an earlier try got through. */
    suspend fun put(token: String, bucket: String, path: String, jpeg: ByteArray)
    suspend fun remove(token: String, bucket: String, paths: List<String>)
    /** Addresses that open for [seconds] without a session. Paths this person can't see are missing. */
    suspend fun sign(token: String, bucket: String, paths: List<String>, seconds: Int): Map<String, String>
    /** Where everybody finds a community photo. Null for anything that isn't the name of one. */
    fun url(path: String?): String?
    /** Asks the server to remove photos nothing points to any more. Never fails, because it will be asked again. */
    suspend fun tidy()
}

/** Supabase Storage over its REST API. */
internal class SupabasePhotos(private val url: String, private val key: String) : PhotoStore {
    override suspend fun put(token: String, bucket: String, path: String, jpeg: ByteArray) {
        try { send("/storage/v1/object/$bucket/$path", "POST", token, "image/jpeg", jpeg) }
        catch (e: ServiceError) { if (e.status != 409) throw e }
    }

    override suspend fun remove(token: String, bucket: String, paths: List<String>) {
        for (part in paths.chunked(200))
            send("/storage/v1/object/$bucket", "DELETE", token, body = buildJsonObject { putJsonArray("prefixes") { part.forEach { add(it) } } }.toString().toByteArray())
    }

    override suspend fun sign(token: String, bucket: String, paths: List<String>, seconds: Int): Map<String, String> {
        if (paths.isEmpty()) return emptyMap()
        val body = buildJsonObject { put("expiresIn", seconds); putJsonArray("paths") { paths.forEach { add(it) } } }
        val answer = send("/storage/v1/object/sign/$bucket", "POST", token, body = body.toString().toByteArray())
        return understood { answer.jsonArray.objects() }.mapNotNull { row ->
            val signed = row.text("signedURL")?.takeIf { it.startsWith("/object/sign/$bucket/") } ?: return@mapNotNull null
            (row.text("path") ?: return@mapNotNull null) to "$url/storage/v1$signed"
        }.toMap()
    }

    override fun url(path: String?) = path?.takeIf { it.matches(NAME) }?.let { "$url/storage/v1/object/public/community/$it" }

    override suspend fun tidy() {
        try { send("/functions/v1/tidy", "POST", null, body = "{}".toByteArray()) } catch (_: ServiceError) { } catch (_: IOException) { }
    }

    private suspend fun send(path: String, method: String, token: String?, type: String = "application/json", body: ByteArray): JsonElement = withContext(Dispatchers.IO) {
        val conn = URL(url + path).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = method
            conn.connectTimeout = 8000
            conn.readTimeout = 30_000
            conn.setRequestProperty("apikey", key)
            conn.setRequestProperty("Content-Type", type)
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            val status = conn.responseCode
            if (status !in 200..299) throw storageError(status, conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty())
            val value = conn.inputStream.bufferedReader().use { it.readText() }
            if (value.isBlank()) JsonNull else understood { storageAnswer(value) }
        } finally { conn.disconnect() }
    }

    private companion object { val NAME = Regex("[0-9a-f-]{36}/[0-9a-f-]{36}[.]jpg") }
}

internal fun storageAnswer(value: String): JsonElement { require(!value.nestedDeeper(DEEPEST)) { "Nested too deeply" }; return Json.parseToJsonElement(value) }

/**
 * The database itself said no, so nothing was stored and the files that were sent for it can go. Any other error may follow
 * an earlier try that did get through, and then the photo already belongs to something.
 */
internal val ServiceError.final get() = status in setOf(403, 404, 409, 422) || code == "daily_limit"

/** Storage answers 400 and puts the real status into the body. An ended session looks like a refusal, except for its message. */
internal fun storageError(status: Int, body: String): ServiceError {
    val data = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return ServiceError(status)
    val real = data.text("statusCode")?.toIntOrNull()?.takeIf { it in 400..599 } ?: status
    val message = data.text("message").orEmpty()
    val ended = data.text("error") == "Unauthorized" && "row-level security" !in message
    return ServiceError(if (ended) 401 else real, when { ended -> ""; real == 413 -> "photo_too_big"; real == 403 -> "photo_refused"; else -> data.text("error").orEmpty() }, message)
}

/**
 * The public part of the app. Every call runs as the signed-in account and can throw [SignedOut], [IOException] when
 * offline, or [ServiceError] whose code says why the server refused. "profile_needed" means: make a profile first.
 */
internal class Community(private val cloud: Cloud, private val photos: PhotoStore) {
    val me get() = cloud.me
    fun photo(path: String?) = photos.url(path)

    private suspend fun ask(name: String, body: JsonObjectBuilder.() -> Unit = {}): JsonElement = cloud.signed { rpc("chhuti_$name", it, body) }
    private suspend inline fun <reified T> get(name: String, noinline body: JsonObjectBuilder.() -> Unit = {}): T = ask(name, body).let { understood { tripJson.decodeFromJsonElement<T>(it) } }

    // People

    /** Null until this person has made a profile. */
    suspend fun myProfile(): Profile? = get("profile")
    suspend fun profile(id: String): Profile = get("profile") { put("who", id) }
    suspend fun profileOf(handle: String): Profile = get("profile") { put("handle", handle.removePrefix("@")) }

    /** Makes or changes this person's profile. [avatar] replaces the picture, otherwise [keepAvatar] decides. */
    suspend fun saveProfile(handle: String, name: String, bio: String = "", home: String = "", countries: List<String> = emptyList(), avatar: Snap? = null, keepAvatar: String? = null): Profile {
        val before = if (avatar != null || keepAvatar == null) myProfile()?.avatar else null
        val path = avatar?.let {
            try { upload(it) } catch (e: ServiceError) {
                // The picture in use can't be sent again. Then the last try got through, and only its answer was lost.
                "$me/${it.id}.jpg".takeIf { path -> e.code == "photo_refused" && path == before } ?: throw e
            }
        } ?: keepAvatar
        val saved: Profile = get("save_profile") {
            put("handle", handle); put("name", name); put("bio", bio); put("home", home); putJsonArray("countries") { countries.forEach { add(it) } }; put("avatar", path)
        }
        if (before != null && before != path) forget(listOf(before))
        return saved
    }

    suspend fun follow(person: String, follow: Boolean): Boolean = get("follow") { put("who", person); put("follow", follow) }
    suspend fun followers(person: String, cursor: String? = null): PeoplePage = get("people") { put("who", person); put("side", "followers"); put("cursor", cursor) }
    suspend fun following(person: String, cursor: String? = null): PeoplePage = get("people") { put("who", person); put("side", "following"); put("cursor", cursor) }
    suspend fun block(person: String, block: Boolean): Boolean = get("block") { put("who", person); put("block", block) }
    suspend fun blocked(): List<Person> = get("blocked")

    /** Shows only the country, until the end of [until] and for 60 days at most. Without a country it is switched off. */
    suspend fun travelling(country: String?, until: LocalDate? = null): Travelling? = get("set_travelling") { put("country", country); put("until", until?.let(Dates::format)) }
    suspend fun travellersIn(country: String): List<Person> = get("travellers") { put("country", country) }

    // Posts

    suspend fun feed(query: FeedQuery = FeedQuery(), cursor: String? = null): PostPage = get("feed") {
        put("tab", query.tab.name.lowercase()); put("country", query.country); put("guide", query.guide); put("kind", query.kind); put("author", query.author); put("cursor", cursor)
    }
    suspend fun post(id: String): Post = get("post") { put("id", id) }
    suspend fun search(words: String): Found = get("search") { put("words", words) }

    /** Sends the photos first, then the post. The answer's status is "review" until [review] or the server's own round has passed it. */
    suspend fun publish(draft: PostDraft): Post {
        val paths = try { draft.shots.map { upload(it) } } catch (e: ServiceError) {
            // A photo that is already part of a post can't be sent again. Then the post itself got through the last time.
            if (e.code != "photo_refused") throw e
            return try { post(draft.id) } catch (_: ServiceError) { throw e }
        }
        return try {
            get("publish") {
                put("id", draft.id); put("kind", draft.kind); put("title", draft.title); put("body", draft.body); put("country", draft.country); put("guide", draft.guide)
                put("doc", draft.trip?.let { tripJson.encodeToJsonElement(PublishedTrip.serializer(), it) } ?: JsonNull); putJsonArray("photos") { paths.forEach { add(it) } }
            }
        } catch (e: ServiceError) {
            // After a broken connection the photos stay for the next try instead.
            if (e.final) forget(paths)
            throw e
        }
    }

    suspend fun deletePost(id: String) { forget(get<List<String>>("delete_post") { put("id", id) }) }

    /** How many likes there are now. */
    suspend fun like(post: String, liked: Boolean): Int = ask("like") { put("post", post); put("liked", liked) }.let { understood { it.jsonObject.getValue("likes").jsonPrimitive.int } }
    suspend fun save(post: String, saved: Boolean): Int = ask("save") { put("post", post); put("saved", saved) }.let { understood { it.jsonObject.getValue("saves").jsonPrimitive.int } }

    /** Newest first. */
    suspend fun comments(post: String, cursor: String? = null): CommentPage = get("comments") { put("post", post); put("cursor", cursor) }
    suspend fun comment(post: String, body: String, id: String = UUID.randomUUID().toString()): PostComment = get("comment") { put("id", id); put("post", post); put("body", body) }
    suspend fun deleteComment(id: String) { ask("delete_comment") { put("id", id) } }

    /** [kind] is "post", "comment" or "person". [reason] is "spam", "rude", "unsafe", "private", "false" or "other". */
    suspend fun report(kind: String, id: String, reason: String, note: String = "") { ask("report") { put("kind", kind); put("id", id); put("reason", reason); put("note", note) } }

    /**
     * Has the server look at one's own new post or comment now. Answers "live" or "blocked", or null when that isn't
     * possible at the moment. It then stays in review, and asking again later is fine.
     */
    suspend fun review(kind: String, id: String, bengali: Boolean): String? = try {
        val answer = cloud.signed { token -> call("/functions/v1/astra", token = token, body = buildJsonObject {
            put("action", "review"); put("locale", if (bengali) "bn" else "en"); put("today", Dates.format(LocalDate.now(java.time.ZoneOffset.UTC))); put("kind", kind); put("id", id)
        }) }
        ((answer as? JsonObject)?.get("result") as? JsonObject)?.text("status")
    } catch (e: SignedOut) { throw e } catch (_: IOException) { null } catch (_: ServiceError) { null }

    // Files

    private suspend fun upload(shot: Snap): String = "$me/${shot.id}.jpg".also { path -> cloud.signed { photos.put(it, COMMUNITY, path, shot.jpeg) } }

    /** What can't be removed now is picked up by the server later, so this never spoils what was just done. */
    private suspend fun forget(paths: List<String>) {
        if (paths.isEmpty()) return
        try { cloud.signed { photos.remove(it, COMMUNITY, paths) } } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    /** Before the account goes: every photo this person added anywhere, and the albums of the shared trips they own. */
    suspend fun removeMyFiles() = removeFiles(null)

    /** Ends sharing for everyone and removes the trip's album with it. */
    suspend fun stopSharing(trip: String) {
        removeFiles(trip)
        cloud.signed { stopSharing(it, trip) }
        photos.tidy()
    }

    private suspend fun removeFiles(trip: String?) {
        var before = emptySet<Pair<String, String>>()
        while (true) {
            val left = try { ask("my_files") { put("trip", trip) } } catch (e: ServiceError) { if (e.code == "PGRST202") return else throw e }
            val files = understood { left.jsonArray.map { it.jsonObject.run { getValue("bucket").jsonPrimitive.content to getValue("path").jsonPrimitive.content } } }.toSet()
            if (files.isEmpty()) return
            if (files == before) throw ServiceError(500, "files_left")
            for ((bucket, list) in files.groupBy({ it.first }, { it.second })) cloud.signed { photos.remove(it, bucket, list) }
            before = files
        }
    }
}

internal const val COMMUNITY = "community"
