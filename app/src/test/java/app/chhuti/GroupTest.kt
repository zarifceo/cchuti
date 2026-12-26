package app.chhuti

import app.chhuti.TripSync.Outcome
import app.chhuti.ui.Words
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.UUID
import androidx.compose.ui.semantics.getOrNull

/** Two people plan one trip through a real Supabase stack on this machine: one on the app's screens, the other on a second phone. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
class GroupTest : ScreenTest() {
    private val url = System.getenv("LOCAL_SUPABASE_URL").orEmpty()
    private val key = System.getenv("LOCAL_SUPABASE_KEY").orEmpty()
    private val password = "a long test password"

    @Before fun onlyOnThisMachine() {
        assumeTrue(url.isNotEmpty())
        check(url.startsWith("http://127.0.0.1:")) { "This test creates accounts. It only runs against a local stack." }
    }

    private inner class Phone(name: String, file: File) {
        @Volatile var offline = false
        val email = "$name-${UUID.randomUUID()}@example.invalid"
        private val http = SupabaseHttp(url, key)
        val api = Supabase(object : Transport {
            override suspend fun request(path: String, method: String, token: String?, body: JsonObject?): JsonElement {
                if (offline) throw IOException("offline")
                return http.request(path, method, token, body)
            }
        })
        private val values = mutableMapOf<String, String>()
        val keeper = SessionKeeper(api, object : Vault {
            override fun read(key: String) = values[key]
            override fun write(values: Map<String, String?>) { for ((k, v) in values) if (v == null) this@Phone.values.remove(k) else this@Phone.values[k] = v }
        }, url)
        val cloud = Cloud(api, keeper)
        val book = TripBook(TripStore(file), { it.upgraded() }, Dispatchers.Unconfined)
        val sync = TripSync(book, cloud)
        suspend fun signUp() = apply {
            api.password(email, password, create = true)
            keeper.accept(api.verify("signup", email, mailCode()))
        }
        private suspend fun mailCode(): String {
            repeat(50) {
                val found = Json.parseToJsonElement(URL("http://127.0.0.1:54324/api/v1/search?query=" + "to:$email".urlEncoded()).readText()).jsonObject.getValue("messages").jsonArray
                if (found.isNotEmpty()) Regex("\\b\\d{6}\\b").find(Json.parseToJsonElement(URL("http://127.0.0.1:54324/api/v1/message/" + found.first().jsonObject.getValue("ID").jsonPrimitive.content).readText()).jsonObject.getValue("Text").jsonPrimitive.content)?.let { return it.value }
                delay(200)
            }
            error("No code arrived")
        }
    }

    @Test fun twoPeoplePlanDecideAndSettle() {
        val rafi = runBlocking { Phone("rafi", file).signUp() }
        val nila = runBlocking { Phone("nila", File(file.path + "-nila")).signUp() }
        val people = listOf("Rafi", "Nila", "Tuli").mapIndexed { i, name -> Traveller("p$i", name, "Adult") }
        val guide = content.atlas.guide("krabi")!!
        val id = UUID.randomUUID().toString()
        rafi.book.put(Trip(id, "Krabi together", "2027-02-09", "2027-02-12", 200_000, people, memo = "Bring sunscreen",
            stops = listOf(Stop(guide.stop(guide.places.first()), "2027-02-09", "10:00", id = "stop"))).repaired().withGuide(guide))
        runBlocking { rafi.book.opened(); rafi.book.flush() }
        open(Desk(rafi.book, rafi.keeper.who, rafi.cloud))
        val mine = { rafi.book.trip(id)!! }

        press(R.string.tab_trips)
        press("Krabi together")
        press(R.string.plan_together)
        enter(R.string.your_name_here, "Rafi")
        press(R.string.share_start)
        press(R.string.invite_make)
        await { ui.onAllNodes(androidx.compose.ui.test.hasText("-", substring = true)).fetchSemanticsNodes().any { code(it) != null } }
        val invitation = ui.onAllNodes(androidx.compose.ui.test.hasText("-", substring = true)).fetchSemanticsNodes().firstNotNullOf(::code)
        shot("group-1-invitation")
        runBlocking { assertEquals(id, nila.cloud.signed { join(it, invitation!!, "Nila") }.tripId); assertTrue(nila.sync.adopt(id)) }

        // Rafi loses the connection and changes the note. Nila changes it too, adds a bill that leaves Tuli out, and asks a question.
        rafi.offline = true
        press(R.string.back)
        press(R.string.change)
        enter(R.string.notes, "Meet at Gate 5")
        press(R.string.save_changes)
        await { mine().memo == "Meet at Gate 5" }
        runBlocking {
            nila.book.editTrip(id) { it.copy(memo = "Meet at the taxi stand",
                costs = it.costs + CostItem("van", "Airport van", 3510, "Transport", "p1", currency = "THB", original = "900", rate = "3.9", participants = listOf("p0", "p1")),
                polls = listOf(Poll("q", "First dinner?", listOf(PollOption("m", "Night market"), PollOption("b", "Beach grill"))))) }
            assertEquals(Outcome.DONE, nila.sync.sync(id))
        }
        press(R.string.plan_together)
        press(R.string.sync_now)
        sees(word(R.string.waiting_to_send))
        shot("group-2-offline")

        rafi.offline = false
        press(R.string.sync_now)
        sees(word(R.string.clash_use_mine))
        shot("group-3-clash")
        assertEquals("Meet at the taxi stand", mine().memo)
        assertEquals(listOf("van"), mine().costs.map { it.id })
        press(R.string.clash_use_mine)
        await { mine().memo == "Meet at Gate 5" && rafi.book.link(id)!!.clashes.isEmpty() }

        press(R.string.back)
        press("Night market")
        await { mine().polls.single().votes.values.toList() == listOf("m") }
        shot("group-4-vote")
        press(R.string.part_money)
        sees(word(R.string.owes, ui.runOnIdle { Words(app).taka(1755) }))
        shot("group-5-money")
        assertEquals(1755L, mine().settlements().single().amount)

        runBlocking {
            while (rafi.sync.sync(id) != Outcome.DONE || rafi.book.link(id)!!.sent != null) delay(50)
            assertEquals(Outcome.DONE, nila.sync.sync(id))
            val hers = nila.book.trip(id)!!
            assertEquals("Meet at Gate 5", hers.memo)
            assertEquals(mapOf(rafi.cloud.me to "m"), hers.polls.single().votes)
            // Removed people keep what they have, and nothing newer reaches them.
            rafi.cloud.signed { removeMember(it, id, nila.cloud.me) }
            assertEquals(Outcome.ENDED, nila.sync.sync(id))
            assertEquals("Krabi together", nila.book.trip(id)!!.name)
        }
    }

    private fun code(node: androidx.compose.ui.semantics.SemanticsNode) = node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.firstNotNullOfOrNull { Regex("[0-9A-Z]{5}-[0-9A-Z]{5}").find(it.text)?.value }
}
