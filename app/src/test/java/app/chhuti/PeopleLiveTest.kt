package app.chhuti

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import app.chhuti.ui.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File
import java.net.URL
import java.util.UUID

/**
 * Rafi uses the community's screens against a real stack on this machine, and Nila is a second phone. Skipped unless
 * LOCAL_SUPABASE_URL and LOCAL_SUPABASE_KEY are set. Both accounts are deleted at the end, and nothing is left behind.
 */
@Config(qualifiers = "w411dp-h891dp-420dpi")
class PeopleLiveTest : ScreenTest() {
    private val url = System.getenv("LOCAL_SUPABASE_URL").orEmpty()
    private val key = System.getenv("LOCAL_SUPABASE_KEY").orEmpty()

    private inner class Phone(name: String, file: File) {
        val email = "$name-${UUID.randomUUID()}@example.invalid"
        val api = Supabase(SupabaseHttp(url, key))
        private val values = mutableMapOf<String, String>()
        val keeper = SessionKeeper(api, object : Vault {
            override fun read(key: String) = values[key]
            override fun write(values: Map<String, String?>) { for ((k, v) in values) if (v == null) this@Phone.values.remove(k) else this@Phone.values[k] = v }
        }, url)
        val cloud = Cloud(api, keeper)
        val photos = SupabasePhotos(url, key)
        val community = Community(cloud, photos)
        val book = TripBook(TripStore(file), { it.upgraded() }, Dispatchers.Unconfined)
        suspend fun signUp() = apply {
            api.password(email, "a long test password", create = true)
            repeat(50) {
                val found = Json.parseToJsonElement(URL("http://127.0.0.1:54324/api/v1/search?query=" + "to:$email".urlEncoded()).readText()).jsonObject.getValue("messages").jsonArray
                val code = found.firstOrNull()?.let { mail -> Regex("\\b\\d{6}\\b").find(Json.parseToJsonElement(URL("http://127.0.0.1:54324/api/v1/message/" + mail.jsonObject.getValue("ID").jsonPrimitive.content).readText()).jsonObject.getValue("Text").jsonPrimitive.content)?.value }
                if (code != null) { keeper.accept(api.verify("signup", email, code)); return@apply }
                delay(200)
            }
            error("No code arrived")
        }
        suspend fun leave() { community.removeMyFiles(); api.deleteAccount(keeper.token()) }
    }

    @Test fun aProfileAPostAndAChatReachTheOtherPhone() {
        assumeTrue(url.isNotEmpty())
        check(url.startsWith("http://127.0.0.1:")) { "This test creates accounts. It only runs against a local stack." }
        val rafi = runBlocking { Phone("rafi", file).signUp() }
        val nila = runBlocking { Phone("nila", File(file.path + "-nila")).signUp() }
        try {
            val handle = "t" + UUID.randomUUID().toString().take(12).replace("-", "")
            val guide = content.atlas.guide("krabi")!!
            val trip = Trip(UUID.randomUUID().toString(), "Secret plan with Zubaida", "2027-02-09", "2027-02-11", 200_000, listOf(Traveller("p", "Zubaida", "Adult")), destination = guide.place, countryId = "thailand",
                stops = guide.places.take(3).mapIndexed { i, one -> Stop(guide.stop(one), "2027-02-%02d".format(java.util.Locale.ROOT, 9 + i), "10:00", id = "s$i") }).repaired()
            runBlocking { rafi.book.opened(); rafi.book.put(trip); nila.community.saveProfile(handle + "n", "Nila") }
            lateinit var stage: Stage
            show(desk = Desk(rafi.book, rafi.keeper.who, rafi.cloud)) { now ->
                stage = now
                LaunchedEffect(Unit) { now.nav.open(Page.EditPerson) }
                CompositionLocalProvider(LocalPhotoStore provides rafi.photos, LocalMapCanvas provides { _, _, _, _, m -> Box(m) }) { key(now.nav.top.id) {
                    when (val page = now.nav.top.page) {
                        Page.Tabs -> CommunityTab(); is Page.OfPost -> PostPage(page.id); is Page.OfPerson -> PersonPage(page.id); is Page.Compose -> ComposePage(page); Page.EditPerson -> EditPersonPage()
                        is Page.Chat -> tripView(page.trip)?.let { ChatPage(it) }
                        else -> Text(page.toString())
                    }
                } }
            }
            sees(word(R.string.people_profile_make))
            enter(R.string.people_name, "Rafi")
            sees("rafi")
            ui.onAllNodes(hasSetTextAction() and hasText("rafi")).onLast().performTextReplacement(handle)
            sees(word(R.string.people_handle_free))
            press(R.string.people_agree)
            press(R.string.people_profile_make)
            await { stage.nav.top.page == Page.Tabs }
            assertEquals("Rafi", runBlocking { nila.community.profileOf(handle).name })

            ui.runOnIdle { stage.nav.open(Page.Compose("trip", trip.id)) }
            sees(word(R.string.people_publish))
            press(R.string.people_publish)
            await { listOf(R.string.people_live, R.string.people_waiting, R.string.people_blocked).any { shows(word(it)) } }
            val live = shows(word(R.string.people_live))
            shot("live-1-published")
            val post = runBlocking { rafi.community.feed(FeedQuery(author = rafi.cloud.me)).posts.single() }
            val whole = runBlocking { rafi.community.post(post.id) }
            assertEquals(3 to 3, whole.days to whole.trip!!.stops.size)
            assertFalse("Zubaida" in whole.toString() || "Secret" in whole.toString() || "2027" in tripJson.encodeToString(PublishedTrip.serializer(), whole.trip!!))
            println("The check of new posts answered: ${if (live) "live" else post.status}")
            press(R.string.people_see_post)
            sees(word(R.string.people_use))
            if (live) {
                runBlocking { assertEquals(1, nila.community.like(post.id, true)); nila.community.comment(post.id, "Lovely") }
            } else assertEquals("post_not_found", runBlocking { (runCatching { nila.community.post(post.id) }.exceptionOrNull() as ServiceError).code })
            press(R.string.people_more)
            press(R.string.people_delete)
            press(R.string.delete)
            await { stage.nav.top.page !is Page.OfPost }
            assertTrue(runBlocking { rafi.community.feed(FeedQuery(author = rafi.cloud.me)).posts.isEmpty() })

            runBlocking {
                rafi.cloud.share(trip.id, trip.sharedDoc(), "Rafi")
                nila.cloud.signed { join(it, rafi.cloud.signed { t -> createInvite(t, trip.id, "editor", 7) }, "Nila") }
            }
            rafi.book.link(trip.id) { ShareLink(1, role = "owner", members = listOf(Member(rafi.cloud.me, "owner", "Rafi"), Member(nila.cloud.me, "editor", "Nila")), name = "Rafi") }
            val hers = TripChat(nila.cloud, trip.id)
            runBlocking { hers.send("Which pier?") }
            ui.runOnIdle { stage.nav.open(Page.Chat(trip.id)) }
            sees("Which pier?")
            ui.onNode(hasSetTextAction()).performTextInput("The small one")
            press(R.string.people_chat_send)
            await { runBlocking { hers.refresh() }; hers.state.value.messages.any { it.body == "The small one" } }
            shot("live-2-chat")
        } finally { runBlocking { runCatching { rafi.leave() }; runCatching { nila.leave() } } }
    }
}
