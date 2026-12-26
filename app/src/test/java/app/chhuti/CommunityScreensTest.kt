package app.chhuti

import android.graphics.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.chhuti.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** A community that only exists in the memory of a test. The people in it are made up and appear nowhere in the app. */
internal class SmallServer(val me: String) {
    @Volatile var offline = false
    /** The server does what it was asked, but its answer never arrives. */
    @Volatile var lost = false
    /** A project that hasn't got the community yet. */
    @Volatile var missing = false
    @Volatile var fails: String? = null
    val calls = mutableListOf<Pair<String, JsonObject>>()
    val people = linkedMapOf<String, Profile>()
    val posts = linkedMapOf<String, Post>()
    val comments = mutableListOf<PostComment>()
    val here = mutableMapOf<String, List<Person>>()
    val chat = mutableListOf<ChatMessage>()
    val album = mutableListOf<AlbumPhoto>()
    /** What the check of new posts says. Null is "not possible now". */
    var verdict: String? = "live"

    private inline fun <reified T> json(value: T) = tripJson.encodeToJsonElement(value)
    private fun JsonObject.word(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.yes(name: String) = this[name]!!.jsonPrimitive.boolean
    private fun gone(what: String): Nothing = throw ServiceError(404, what)
    fun person(id: String) = people.getValue(id).let { Person(it.id, it.handle, it.name, it.avatar, it.followed) }
    fun called(name: String) = calls.filter { it.first == name }.map { it.second }

    fun answer(path: String, body: JsonObject): JsonElement = reply(path, body).also { if (lost) throw IOException("answer lost") }
    private fun reply(path: String, body: JsonObject): JsonElement {
        if (offline || fails != null && path.endsWith("chhuti_$fails")) throw IOException("offline")
        if (missing) throw ServiceError(404, if ("/rpc/" in path) "PGRST202" else "")
        val name = path.substringAfterLast('/').removePrefix("chhuti_")
        calls += name to body
        val id = body.word("id")
        val now = Instant.now().toString()
        return when (name) {
            "profile" -> { val handle = body.word("handle"); val who = body.word("who"); when { handle != null -> json(people.values.find { it.handle == handle } ?: gone("profile_not_found")); who != null -> json(people[who] ?: gone("profile_not_found")); else -> people[me]?.let { json(it) } ?: JsonNull } }
            "save_profile" -> json(Profile(me, body.word("handle")!!, body.word("name")!!, body.word("avatar"), false, body.word("bio")!!, body.word("home")!!, body["countries"]!!.jsonArray.map { it.jsonPrimitive.content }, true).also { people[me] = it })
            "feed" -> {
                val tab = body.word("tab"); val author = body.word("author"); val land = body.word("country")
                json(PostPage(posts.values.filter { (it.status == "live" || it.mine) && (author == null || it.author.id == author) && (land == null || it.country == land) && (tab != "saved" || it.saved) && (tab != "following" || it.author.followed) }.map { it.copy(trip = null) }))
            }
            "post" -> json(posts[id] ?: gone("post_not_found"))
            "search" -> json(Found(people.values.filter { it.name.contains(body.word("words")!!, true) }.map { person(it.id) }, posts.values.filter { it.title.contains(body.word("words")!!, true) }))
            "publish" -> {
                val trip = body["doc"]?.takeIf { it is JsonObject }?.let { tripJson.decodeFromJsonElement(PublishedTrip.serializer(), it) }
                json(Post(id!!, body.word("kind")!!, person(me), body.word("title")!!, body.word("body")!!, body.word("country"), body.word("guide"), trip?.days, trip?.stops?.size ?: 0, body["photos"]!!.jsonArray.map { it.jsonPrimitive.content }, "review", mine = true, at = now, trip = trip).also { posts[id] = it })
            }
            "delete_post" -> { posts.remove(id) ?: gone("post_not_found"); JsonArray(emptyList()) }
            "like" -> { val on = body.yes("liked"); val post = posts.getValue(body.word("post")!!); posts[post.id] = post.copy(liked = on, likes = post.likes + if (on) 1 else -1); buildJsonObject { put("likes", posts[post.id]!!.likes) } }
            "save" -> { val on = body.yes("saved"); val post = posts.getValue(body.word("post")!!); posts[post.id] = post.copy(saved = on, saves = post.saves + if (on) 1 else -1); buildJsonObject { put("saves", posts[post.id]!!.saves) } }
            "comments" -> json(CommentPage(comments.filter { it.post == body.word("post") }.asReversed()))
            "comment" -> json(PostComment(id!!, body.word("post")!!, person(me), body.word("body")!!, "review", mine = true, at = now).also { comments += it })
            "delete_comment" -> { comments.removeAll { it.id == id }; JsonNull }
            "follow" -> { val who = body.word("who")!!; val on = body.yes("follow"); people[who] = people.getValue(who).copy(followed = on); posts.replaceAll { _, post -> if (post.author.id == who) post.copy(author = post.author.copy(followed = on)) else post }; JsonPrimitive(on) }
            "people" -> json(PeoplePage(people.keys.filter { it != body.word("who") }.map(::person)))
            "block" -> { val who = body.word("who")!!; if (body.yes("block")) { posts.values.removeAll { it.author.id == who }; comments.removeAll { it.author.id == who } }; body["block"]!! }
            "blocked" -> json(emptyList<Person>())
            "report" -> JsonNull
            "travellers" -> json(here[body.word("country")].orEmpty())
            "set_travelling" -> { val land = body.word("country"); val value = land?.let { Travelling(it, body.word("until")!!) }; people[me] = people.getValue(me).copy(travelling = value); if (value == null) JsonNull else json(value) }
            "astra" -> { val done = verdict ?: throw ServiceError(503, "busy"); if (body.word("kind") == "post") posts[id!!] = posts.getValue(id).copy(status = done, reason = if (done == "blocked") "It shows a phone number." else "") else comments.replaceAll { if (it.id == id) it.copy(status = done) else it }; buildJsonObject { putJsonObject("result") { put("status", done) } } }
            "messages_since" -> { val after = body.word("after")?.toLong() ?: 0; json(ChatPage(chat.filter { it.seq > after }, false, chat.maxOfOrNull { it.seq } ?: 0)) }
            "send" -> json(ChatMessage(id!!, (chat.maxOfOrNull { it.seq } ?: 0) + 1, me, "Nila", body.word("body")!!, body.word("reply_to"), true, at = now).also { chat += it })
            "unsend" -> { chat.replaceAll { if (it.id == id) it.copy(body = "", deleted = true) else it }; JsonNull }
            "album_list" -> json(album.asReversed().toList())
            "album_add" -> json(AlbumPhoto(id!!, "${body.word("trip")}/$id.jpg", me, "Nila", body.word("caption")!!, body.word("day"), mine = true, at = now).also { album += it })
            "album_remove" -> { album.removeAll { it.id == id }; JsonNull }
            else -> throw IOException("Not part of this test: $path")
        }
    }

    object Photos : PhotoStore {
        override suspend fun put(token: String, bucket: String, path: String, jpeg: ByteArray) {}
        override suspend fun remove(token: String, bucket: String, paths: List<String>) {}
        override suspend fun sign(token: String, bucket: String, paths: List<String>, seconds: Int) = paths.associateWith { "test:$it" }
        override fun url(path: String?) = path?.let { "test:$it" }
        override suspend fun tidy() {}
    }
}

/** Everything about other people: what the screens show, what they send, and what they say when something is missing. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
open class CommunityScreensTest : ScreenTest() {
    protected open val look = "light"
    protected open val large = 1f
    private val me = UUID(0, 1).toString()
    private val rafi = UUID(0, 2).toString()
    private val tuli = UUID(0, 3).toString()
    private val server = SmallServer(me)
    private val soon: LocalDate = LocalDate.now().plusDays(20)
    private val krabi get() = content.atlas.guide("krabi")!!

    private class Memory : Vault {
        private val values = mutableMapOf<String, String>()
        override fun read(key: String) = values[key]
        override fun write(values: Map<String, String?>) { for ((k, v) in values) if (v == null) this.values.remove(k) else this.values[k] = v }
    }

    private fun trip() = Trip("t1", "Anniversary with Zubaida", Dates.format(soon), Dates.format(soon.plusDays(2)), 150_000, listOf(Traveller("p0", "Nila", "Adult"), Traveller("p1", "Zubaida Rahman", "Adult")), countryId = "thailand", memo = "Secret memo",
        destination = krabi.place, bookings = listOf(Booking("Stay", "Hotel", Dates.format(soon), "PNR7QX")),
        days = listOf(DayPlan(Dates.format(soon), "Beaches by boat", city = krabi.place), DayPlan(Dates.format(soon.plusDays(1)), "Zubaida's birthday"), DayPlan(Dates.format(soon.plusDays(2)))),
        stops = krabi.places.take(5).mapIndexed { i, one -> Stop(krabi.stop(one), Dates.format(soon.plusDays(i / 2L)), "%02d:00".format(java.util.Locale.ROOT, 9 + i), 90, id = "s$i") } + Stop(Place("Zubaida's flat", "Mirpur", 23.8, 90.36), Dates.format(soon), "05:00", id = "home")).repaired()

    private fun desk(vararg trips: Trip, shared: Boolean = false): Desk {
        val links = if (shared) trips.associate { it.id to ShareLink(1, role = "owner", members = listOf(Member(me, "owner", "Nila"), Member(rafi, "editor", "Rafi"), Member(tuli, "viewer", "Tuli")), name = "Nila", syncedAt = Long.MAX_VALUE) } else emptyMap()
        TripStore(file).save(AppState(trips.toList(), links = links))
        val api = Supabase { path, _, _, body -> server.answer(path, body ?: JsonObject(emptyMap())) }
        val keeper = SessionKeeper(api, Memory(), "x").apply { runBlocking { accept(Session(me, "a@example.invalid", "token", "refresh", 360_000)) } }
        return Desk(TripBook(TripStore(file), { it.upgraded() }, Dispatchers.Unconfined), keeper.who, Cloud(api, keeper))
    }

    /** Shows a page of this area and follows where it leads, as the app does. */
    private fun visit(first: Page, desk: Desk = desk(trip()), more: (@Composable () -> Unit)? = null): () -> Page {
        val home = Home(app) { throw IOException("offline") }
        lateinit var stage: Stage
        show(desk = desk, home = home) { now ->
            stage = now
            LaunchedEffect(Unit) { if (first != Page.Tabs) now.nav.open(first) }
            val density = LocalDensity.current
            CompositionLocalProvider(LocalPhotoStore provides SmallServer.Photos, LocalDensity provides Density(density.density, density.fontScale * large), LocalRoom provides 100.dp,
                LocalMapCanvas provides { _, _, _, _, modifier -> Box(modifier.background(androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer)) }) {
                Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                    if (more != null) more() else key(now.nav.top.id) {
                        when (val page = now.nav.top.page) {
                            Page.Tabs -> CommunityTab()
                            is Page.OfPost -> PostPage(page.id)
                            is Page.OfPerson -> PersonPage(page.id)
                            is Page.Compose -> ComposePage(page)
                            Page.EditPerson -> EditPersonPage()
                            is Page.Chat -> tripView(page.trip)?.let { ChatPage(it) }
                            else -> androidx.compose.material3.Text(page.toString())
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
        return { stage.nav.top.page }
    }

    private fun alone(desk: Desk, body: @Composable () -> Unit) { visit(Page.Tabs, desk, body) }

    /** Puts a photo where a downloaded one would lie. CHHUTI_PHOTOS may name a folder with nicer ones for the pictures. */
    private fun photo(name: String, number: Int, folder: String = "pictures"): String {
        val real = System.getenv("CHHUTI_PHOTOS")?.let { File(it).listFiles { f -> f.name.endsWith(".jpg") } }?.sortedBy { it.name }.orEmpty()
        val bytes = if (real.isNotEmpty()) real[number % real.size].readBytes() else ByteArrayOutputStream().also { out ->
            Bitmap.createBitmap(600, 500, Bitmap.Config.ARGB_8888).apply { Canvas(this).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 600f, 500f, Color.HSVToColor(floatArrayOf(number * 47f % 360, 0.4f, 0.9f)), Color.HSVToColor(floatArrayOf((number * 47f + 60) % 360, 0.6f, 0.4f)), Shader.TileMode.CLAMP) }) }.compress(Bitmap.CompressFormat.JPEG, 80, out)
        }.toByteArray()
        val key = if (folder == "pictures") "test:$name" else name
        File(app.cacheDir, folder).apply { mkdirs() }.resolve(MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }).writeBytes(bytes)
        return name
    }
    private fun ago(minutes: Long) = Instant.now().minusSeconds(minutes * 60).toString()

    private fun profiles(mine: Boolean = true) {
        if (mine) server.people[me] = Profile(me, "nila", "Nila Rahman", mine = true, bio = "Slow mornings, long walks.", home = "Dhaka", countries = listOf("thailand", "nepal"), followers = 12, following = 4, posts = 1)
        server.people[rafi] = Profile(rafi, "rafi_goes", "Rafi Karim", photo("rafi", 5), bio = "Mountains first, food a close second. Usually on the slowest train.", home = "Sylhet", countries = listOf("nepal", "thailand", "japan", "turkiye", "malaysia"), followers = 128, following = 64, posts = 3, travelling = Travelling("thailand", Dates.format(LocalDate.now().plusDays(4))))
        server.people[tuli] = Profile(tuli, "tuli", "তুলি হক", bio = "", countries = listOf("japan"), followers = 9)
    }
    private fun posts() {
        val by = { id: String -> server.person(id) }
        server.posts["p1"] = Post("p1", "trip", by(rafi), "Four slow days on Krabi’s quiet side", "We skipped the island-hopping crowds and took a longtail at seven in the morning. Railay before breakfast is worth every yawn.", "thailand", "krabi", 3, 5, listOf(photo("a", 0), photo("b", 1), photo("c", 2), photo("d", 3)), likes = 41, saves = 17, comments = 2, at = ago(130), trip = trip().published())
        server.posts["p2"] = Post("p2", "tip", by(tuli), "Buy the metro card at the airport, not in town", "The queue there is short and the clerk speaks English. In town we waited 25 minutes.", "japan", "tokyo", likes = 8, at = ago(60 * 30))
        server.posts["p3"] = Post("p3", "moment", by(rafi), "", "The tea stall man refused our money because it was raining.", "nepal", null, photos = listOf(photo("e", 4), photo("f", 5), photo("g", 6)), likes = 3, liked = true, comments = 1, at = ago(60 * 24 * 3))
        server.posts["p4"] = Post("p4", "trip", by(tuli), "Two cities, one rail pass", "", "japan", "tokyo", 9, 22, emptyList(), likes = 1, at = ago(60 * 24 * 20))
        server.comments += PostComment("c1", "p1", by(tuli), "Which pier did the boat leave from?", at = ago(90))
        server.comments += PostComment("c2", "p1", by(rafi), "Ao Nang, the small one next to the market.", at = ago(80))
        server.here["thailand"] = listOf(by(rafi), by(tuli))
    }
    private fun to(text: String) = ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text, substring = true) or hasContentDescription(text, substring = true))

    // The feed

    @Test fun anEmptyCommunityInvitesAndShowsOnlyOurOwnJourneysUnderOurOwnName() {
        profiles(mine = false)
        visit(Page.Tabs)
        sees(word(R.string.people_first))
        shot("$look-c1-empty")
        to(word(R.string.people_from_us))
        to(word(R.string.people_by_us))
        assertTrue(shows(word(R.string.people_by_us)))
        shot("$look-c2-journeys")
        press(R.string.people_following)
        sees(word(R.string.people_none_following))
    }

    @Test fun aFeedOfEveryKindCanBeLikedSavedAndFiltered() {
        profiles(); posts()
        val at = visit(Page.Tabs)
        sees("Four slow days on Krabi’s quiet side")
        sees("Rafi")
        shot("$look-c3-feed")
        to("Buy the metro card")
        shot("$look-c4-feed")
        to("The tea stall man")
        shot("$look-c5-feed")
        to("Two cities, one rail pass")
        shot("$look-c6-feed")
        to("Four slow days")
        ui.onAllNodes(hasContentDescription(word(R.string.people_like)) and isToggleable()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        await { server.posts["p1"]!!.liked }
        sees(if (look == "bn") "৪২" else "42")
        ui.onAllNodes(hasContentDescription(word(R.string.people_save)) and isToggleable()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        await { server.posts["p1"]!!.saved }
        press(R.string.people_saved)
        await { server.called("feed").any { it["tab"]!!.jsonPrimitive.content == "saved" } }
        sees("Four slow days on Krabi’s quiet side")
        press(R.string.people_latest)
        press("Four slow days on Krabi’s quiet side")
        assertEquals(Page.OfPost("p1"), at())
    }

    @Test fun aLikeThatDidNotGetThroughIsTakenBack() {
        profiles(); posts()
        visit(Page.Tabs)
        sees("Four slow days on Krabi’s quiet side")
        server.offline = true
        val like = { ui.onAllNodes(hasContentDescription(word(R.string.people_like)) and isToggleable()).onFirst() }
        like().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
        await { runCatching { like().assertIsOff() }.isSuccess }
        assertFalse(server.posts["p1"]!!.liked)
    }

    @Test fun offlineTheTabSaysSoAndStillHasSomethingToRead() {
        server.offline = true
        visit(Page.Tabs)
        sees(word(R.string.error_offline))
        shot("$look-c7-offline")
        to(word(R.string.people_by_us))
    }

    @Test fun withoutAnAccountNothingPretendsToBeACommunity() {
        visit(Page.Tabs, Desk(TripBook(TripStore(file.also { TripStore(it).save(AppState()) }), { it.upgraded() })))
        sees(word(R.string.people_no_account))
        shot("$look-c8-no-account")
        assertFalse(shows(word(R.string.people_share_hint)))
    }

    @Test fun travellingNowSendsOnlyACountryAndALastDay() {
        profiles(); posts()
        visit(Page.Tabs)
        press(R.string.people_travel_me)
        sees(word(R.string.people_travel_show))
        shot("$look-c9-travelling")
        press(R.string.people_travel_show)
        await { server.called("set_travelling").size == 1 }
        assertEquals(setOf("country", "until"), server.called("set_travelling").single().keys)
        assertEquals("thailand", server.people[me]!!.travelling!!.country)
        sees(word(R.string.people_you))
    }

    // One post

    @Test fun aSharedTripBecomesAnOwnOneOnNewDates() {
        profiles(); posts()
        val desk = desk(trip())
        val at = visit(Page.OfPost("p1"), desk)
        sees(word(R.string.people_use))
        shot("$look-d1-post")
        to(word(R.string.people_plan))
        shot("$look-d2-plan")
        to("Which pier")
        shot("$look-d3-comments")
        press(R.string.people_use)
        sees(word(R.string.people_use_make))
        shot("$look-d4-use")
        press(R.string.people_use_make)
        await { desk.book.state!!.trips.size == 2 }
        val made = desk.book.state!!.trips.first { it.id != "t1" }
        assertEquals(Page.OfTrip(made.id), at())
        assertEquals(listOf(3, 5, 0), listOf(made.days.size, made.stops.size, made.budgetBdt.toInt()))
        assertEquals("Beaches by boat", made.days.first().title)
        assertTrue(made.stops.none { "Zubaida" in it.place.name })
    }

    @Test fun commentsAreCheckedAndPeopleCanBeReportedAndBlocked() {
        profiles(); posts()
        val at = visit(Page.OfPost("p1"))
        sees(word(R.string.people_use))
        to(word(R.string.write_comment))
        enter(R.string.write_comment, "Thank you, going in March")
        press(R.string.send_comment)
        await { server.comments.any { it.body.startsWith("Thank you") && it.status == "live" } }
        ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToIndex(0)
        press(R.string.people_more)
        press(R.string.people_report)
        press(R.string.people_r_spam)
        shot("$look-d5-report")
        press(R.string.people_report_send)
        sees(word(R.string.people_report_thanks))
        assertEquals("spam", server.called("report").single()["reason"]!!.jsonPrimitive.content)
        press(R.string.people_block, "Rafi Karim")
        press(R.string.people_block_yes)
        await { at() == Page.Tabs }
        await { !shows("Four slow days on Krabi’s quiet side") }
        assertEquals(1, server.called("block").size)
    }

    // People

    @Test fun aPersonShowsWhereTheyHaveBeenAndCanBeFollowed() {
        profiles(); posts()
        visit(Page.OfPerson(rafi))
        sees("@rafi_goes")
        shot("$look-e1-person")
        press(R.string.people_follow)
        await { server.people[rafi]!!.followed }
        sees(word(R.string.people_followed))
        to("Four slow days")
        shot("$look-e2-person")
    }

    @Test fun aProfileIsOnlyMadeAfterSomebodyAgreedThatItIsPublic() {
        profiles(mine = false)
        val at = visit(Page.EditPerson)
        sees(word(R.string.people_profile_make))
        shot("$look-e3-profile")
        enter(R.string.people_name, "Tuli")
        sees("tuli")
        sees(word(R.string.people_e_handle_taken))
        ui.onAllNodes(hasSetTextAction() and hasText("tuli")).onLast().performTextReplacement("tuli_two")
        sees(word(R.string.people_handle_free))
        ui.onNodeWithText(word(R.string.people_profile_make)).assertIsNotEnabled()
        press(R.string.people_agree)
        shot("$look-e4-profile")
        press(R.string.people_profile_make)
        await { server.people[me]?.handle == "tuli_two" }
        await { at() == Page.Tabs }
        assertEquals(emptyList<String>(), server.people[me]!!.countries)
    }

    // Writing

    @Test fun sharingATripShowsAndSendsOnlyWhatIsPublic() {
        profiles()
        val at = visit(Page.Compose("trip", "t1"))
        sees(word(R.string.people_publish))
        assertFalse(shows("Anniversary with Zubaida"))
        shot("$look-f1-compose")
        to2(word(R.string.people_shows))
        shot("$look-f2-compose")
        to2(word(R.string.people_private))
        shot("$look-f3-private")
        press(content.atlas.nameOf(krabi.stop(krabi.places[1]), look == "bn"))
        press(R.string.people_publish)
        sees(word(R.string.people_live))
        shot("$look-f4-live")
        val sent = server.called("publish").single()
        for (secret in listOf("Zubaida", "Mirpur", "PNR7QX", "Secret", "150000", soon.year.toString() + "-", "Nila")) assertFalse(secret, secret in sent.toString())
        assertEquals(4, sent["doc"]!!.jsonObject["stops"]!!.jsonArray.size)
        press(R.string.people_see_post)
        assertTrue(at() is Page.OfPost)
    }

    @Test fun aPostThatCouldNotBeCheckedOrIsRefusedSaysSo() {
        profiles()
        server.verdict = null
        visit(Page.Compose("tip"))
        enter(R.string.people_title, "Carry small notes")
        enter(R.string.people_tip_body, "Boatmen never have change.")
        shot("$look-f5-tip")
        press(R.string.people_publish)
        sees(word(R.string.people_waiting))
        shot("$look-f6-waiting")
        server.verdict = "blocked"
        press(R.string.people_look_again)
        sees("It shows a phone number.")
        shot("$look-f7-blocked")
    }

    @Test fun aBrokenTryKeepsTheTextAndDoesNotPostTwice() {
        profiles()
        visit(Page.Compose("moment"))
        shot("$look-f8-moment")
        enter(R.string.people_story, "Rain on a tin roof")
        server.offline = true
        press(R.string.people_publish)
        sees(word(R.string.error_offline))
        server.offline = false
        press(R.string.people_publish)
        sees(word(R.string.people_live))
        assertEquals(listOf("Rain on a tin roof"), server.posts.values.map { it.body })
    }

    // The trip's own chat and album

    private fun talk() {
        fun said(seq: Long, who: String, name: String, body: String, minutes: Long, reply: String? = null, deleted: Boolean = false) = server.chat.add(ChatMessage("m$seq", seq, who, name, if (deleted) "" else body, reply, who == me, deleted, ago(minutes)))
        said(1, rafi, "Rafi", "I found a boat that leaves at seven", 60 * 26)
        said(2, rafi, "Rafi", "Before the crowds", 60 * 26 - 1)
        said(3, me, "Nila", "Seven is early, but fine. Who wakes Tuli?", 60 * 25)
        said(4, tuli, "Tuli", "", 60 * 24, deleted = true)
        said(5, tuli, "Tuli", "I’ll be awake. Probably.", 50, "m3")
        said(6, rafi, "Rafi", "😂", 48)
        said(7, me, "Nila", "Here is the pier: https://www.openstreetmap.org/node/1", 40)
        said(8, rafi, "Rafi", "Perfect. I’ll bring the dry bag and the sunscreen, you bring snacks for all four of us.", 5)
    }

    @Test fun theChatGroupsLinesMarksNewOnesAndKeepsWhatDidNotGoOut() {
        profiles(); talk()
        app.chatRead(me, "t1", 6)
        val desk = desk(trip(), shared = true)
        visit(Page.Chat("t1"), desk)
        to("Perfect")
        to("I’ll be awake. Probably.")
        to(word(R.string.people_chat_new))
        shot("$look-g1-chat")
        await { app.chatRead(me, "t1") == 8L }
        assertEquals(0, ChatState(server.chat).unread(8))
        assertEquals(3, ChatState(server.chat).unread(3))
        server.offline = true
        ui.onNode(hasSetTextAction()).performTextInput("On my way")
        press(R.string.people_chat_send)
        sees(word(R.string.people_chat_retry))
        shot("$look-g2-chat-offline")
        server.offline = false
        press(R.string.people_chat_retry)
        await { server.chat.count { it.body == "On my way" } == 1 }
        ui.onAllNodes(hasText("On my way") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)).onFirst().performSemanticsAction(SemanticsActions.OnLongClick)
        shot("$look-g3-chat-menu")
        press(R.string.people_unsend)
        await { server.chat.last().deleted }
    }

    @Test fun aChatNeedsASharedTrip() {
        profiles()
        val at = visit(Page.Chat("t1"))
        sees(word(R.string.people_chat_none))
        shot("$look-g4-chat-none")
        press(R.string.plan_together)
        assertEquals(Page.Together("t1"), at())
    }

    @Test fun theAlbumShowsEveryonesPhotosByDay() {
        profiles()
        val days = trip().days.map { it.date }
        for (i in 0 until 8) server.album += AlbumPhoto("a$i", photo("t1/a$i.jpg", i, "album"), if (i % 3 == 0) me else rafi, if (i % 3 == 0) "Nila" else "Rafi", if (i == 0) "Our boat" else "", if (i < 5) days[0] else if (i < 7) days[1] else null, mine = i % 3 == 0, at = ago(100L - i))
        alone(desk(trip(), shared = true)) { tripView("t1")?.let { Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) { Album(it) } } }
        sees("Our boat")
        shot("$look-h1-album")
        press("Our boat")
        sees(word(R.string.people_album_delete))
        shot("$look-h2-photo")
        press(R.string.people_album_delete)
        press(R.string.delete)
        await { server.album.none { it.id == "a0" } }
        await { !shows("Our boat") }
    }

    @Test fun anAlbumWithoutPhotosOrWithoutSharingSaysWhatToDo() {
        profiles()
        alone(desk(trip(), shared = true)) { tripView("t1")?.let { Column(Modifier.padding(20.dp), Arrangement.spacedBy(30.dp)) { Album(it); Album(TripView(it.stage, it.trip, null, emptyMap())) } } }
        sees(word(R.string.people_album_empty))
        sees(word(R.string.people_album_together))
        shot("$look-h3-album-empty")
    }

    // When something else happens in between

    @Test fun aServerWithoutTheCommunitySaysSoOnEveryPage() {
        server.missing = true
        lateinit var go: (Page) -> Unit
        val desk = desk(trip(), shared = true)
        val at = visit(Page.Tabs, desk) { val nav = stage().nav; go = nav::open; key(nav.top.id) { when (val page = nav.top.page) {
            is Page.OfPost -> PostPage(page.id); is Page.OfPerson -> PersonPage(page.id); is Page.Compose -> ComposePage(page); Page.EditPerson -> EditPersonPage()
            is Page.Chat -> tripView(page.trip)?.let { ChatPage(it) }
            is Page.OfTrip -> tripView(page.trip)?.let { Column { androidx.compose.material3.Text("unread ${chatUnread(it)}"); Album(it) } }
            else -> CommunityTab() } } }
        sees(word(R.string.error_not_set_up))
        for (page in listOf(Page.OfPost("p1"), Page.OfPerson(rafi), Page.Compose("trip", "t1"), Page.EditPerson, Page.Chat("t1"), Page.OfTrip("t1"))) {
            ui.runOnIdle { go(page) }
            await { at() == page }
            sees(word(R.string.error_not_set_up))
        }
        sees("unread 0")
    }

    @Test fun givingUpAfterALostAnswerDoesNotLeaveThePostPublic() {
        profiles()
        val at = visit(Page.Compose("moment"))
        enter(R.string.people_story, "Rain on a tin roof")
        server.lost = true
        press(R.string.people_publish)
        sees(word(R.string.error_offline))
        assertEquals(1, server.posts.size)
        server.lost = false
        press(R.string.back)
        press(R.string.discard)
        await { at() == Page.Tabs }
        await { server.posts.isEmpty() }
    }

    @Test fun aPostThatStillWaitsIsNeverCalledReported() {
        profiles()
        server.verdict = null
        visit(Page.Compose("tip"))
        enter(R.string.people_title, "Carry small notes")
        enter(R.string.people_tip_body, "Boatmen never have change.")
        press(R.string.people_publish)
        sees(word(R.string.people_waiting))
        // The page of the post can't be refreshed now and shows what is known.
        server.offline = true
        press(R.string.people_see_post)
        sees(word(R.string.people_checking_text), part = true)
        assertFalse(shows(word(R.string.people_hidden_text), part = true))
    }

    @Test fun whatWasJustSavedStandsUnderSaved() {
        profiles(); posts()
        visit(Page.Tabs)
        press(R.string.people_saved)
        sees(word(R.string.people_none_saved))
        press(R.string.people_latest)
        to("Four slow days")
        press(R.string.people_save)
        await { server.posts.values.any { it.saved } }
        ui.waitForIdle()
        to(word(R.string.people_latest))
        press(R.string.people_saved)
        await { !shows(word(R.string.people_none_saved)) }
    }

    @Test fun aPersonWhoBlockedMeDisappearsAlsoWhenTheyWereLoadedBefore() {
        profiles(); posts()
        lateinit var go: (Page) -> Unit
        lateinit var back: () -> Unit
        visit(Page.OfPerson(rafi)) { val nav = stage().nav; go = nav::open; back = nav::back; key(nav.top.id) { (nav.top.page as? Page.OfPerson)?.let { PersonPage(it.id) } } }
        sees("@rafi_goes")
        ui.runOnIdle { back() }
        server.people.remove(rafi); server.posts.values.removeAll { it.author.id == rafi }
        ui.runOnIdle { go(Page.OfPerson(rafi)) }
        sees(word(R.string.people_person_gone))
        assertFalse(shows("@rafi_goes"))
    }

    @Test fun aProfileWhosePostsDidNotArriveSaysSo() {
        profiles(); posts()
        server.fails = "feed"
        visit(Page.OfPerson(rafi))
        sees("@rafi_goes")
        to(word(R.string.error_offline))
        server.fails = null
        press(R.string.try_again)
        to("Four slow days")
    }

    @Test fun messagesOutOfOrderAroundMidnightDoNotEndTheApp() {
        profiles()
        val midnight = LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()
        for ((i, second) in listOf(1L, -1L, 2L).withIndex()) server.chat += ChatMessage("m$i", i + 1L, rafi, "Rafi", "Line $i", at = midnight.plusSeconds(second).toString())
        visit(Page.Chat("t1"), desk(trip(), shared = true))
        for (i in 0..2) to("Line $i")
    }

    @Test fun aNewChatUnderAnOldTripIdCountsFromTheStart() {
        profiles()
        app.chatRead(me, "t1", 57)
        server.chat += ChatMessage("m1", 1, rafi, "Rafi", "Hello again", at = ago(5))
        alone(desk(trip(), shared = true)) { tripView("t1")?.let { androidx.compose.material3.Text("unread ${chatUnread(it)}") } }
        sees("unread 1")
    }

    @Test fun aPrivateStopSomebodyAddsMeanwhileIsNotPublished() {
        profiles()
        val desk = desk(trip())
        visit(Page.Compose("trip", "t1"), desk)
        sees(word(R.string.people_publish))
        ui.runOnIdle { desk.book.editTrip("t1") { it.copy(stops = it.stops + Stop(Place("My house", "Uttara", 23.87, 90.4), it.startDate, "06:00", id = "late")) } }
        ui.waitForIdle()
        press(R.string.people_publish)
        sees(word(R.string.people_live))
        assertFalse("My house" in server.called("publish").single().toString())
    }

    @Test fun signingOutStopsWhatWasStillOnItsWay() {
        lateinit var circle: Circle
        alone(desk(trip())) { circle = circle()!! }
        val work = circle.scope.launch { kotlinx.coroutines.awaitCancellation() }
        ui.runOnIdle { forgetPeople(app) }
        assertTrue(work.isCancelled)
    }

    /** A form scrolls as a whole, not as a list. */
    private fun to2(text: String) { ui.onAllNodes(hasText(text)).onFirst().performScrollTo(); ui.waitForIdle() }
}

@Config(qualifiers = "w411dp-h891dp-night-420dpi") class DarkCommunityScreensTest : CommunityScreensTest() { override val look = "dark" }
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class BlackCommunityScreensTest : CommunityScreensTest() { override val look = "black"; override val pure = true }
@Config(qualifiers = "bn-w360dp-h800dp-420dpi") class BengaliCommunityScreensTest : CommunityScreensTest() { override val look = "bn" }
@Config(qualifiers = "w360dp-h740dp-420dpi") class LargeCommunityScreensTest : CommunityScreensTest() { override val look = "large"; override val large = 1.6f }
