package app.chhuti.logic

import app.chhuti.*
import app.chhuti.TripSync.Outcome
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URL
import java.util.UUID

/**
 * The app's own client against a real Supabase stack on this machine. Skipped unless LOCAL_SUPABASE_URL and
 * LOCAL_SUPABASE_KEY are set. See docs/supabase.md.
 */
class LocalStackTest {
    @get:Rule val folder = TemporaryFolder()
    private val url = System.getenv("LOCAL_SUPABASE_URL").orEmpty()
    private val key = System.getenv("LOCAL_SUPABASE_KEY").orEmpty()
    private val password = "a long test password"

    @Before fun onlyOnThisMachine() {
        assumeTrue(url.isNotEmpty())
        check(url.startsWith("http://127.0.0.1:")) { "These tests create and delete accounts. They only run against a local stack." }
    }

    private class MemoryVault : Vault {
        val values = mutableMapOf<String, String>()
        override fun read(key: String) = values[key]
        override fun write(values: Map<String, String?>) { for ((k, v) in values) if (v == null) this.values.remove(k) else this.values[k] = v }
    }

    private inner class Phone(val email: String) {
        val vault = MemoryVault()
        val api = Supabase(SupabaseHttp(url, key))
        val keeper = SessionKeeper(api, vault, url)
        val cloud = Cloud(api, keeper)
        val book = TripBook(TripStore(File(folder.root, UUID.randomUUID().toString() + ".json")), { it.upgraded() }, Dispatchers.Unconfined)
        val sync = TripSync(book, cloud)
        suspend fun signIn() = apply { keeper.accept(api.password(email, password, create = false)!!) }
    }

    private suspend fun mailCode(email: String): String {
        val inbox = "http://127.0.0.1:54324/api/v1"
        repeat(50) {
            val found = Json.parseToJsonElement(URL("$inbox/search?query=" + "to:$email".urlEncoded()).readText()).jsonObject.getValue("messages").jsonArray
            if (found.isNotEmpty()) {
                val id = found.first().jsonObject.getValue("ID").jsonPrimitive.content
                val text = Json.parseToJsonElement(URL("$inbox/message/$id").readText()).jsonObject.getValue("Text").jsonPrimitive.content
                Regex("\\b\\d{6}\\b").find(text)?.let { return it.value }
            }
            delay(200)
        }
        error("No code arrived")
    }

    private suspend fun person(name: String): Phone {
        val phone = Phone("$name-${UUID.randomUUID()}@example.invalid")
        assertNull("the account has to be confirmed first", phone.api.password(phone.email, password, create = true))
        assertEquals("email_not_confirmed", failure { phone.api.password(phone.email, password, create = false) }.code)
        phone.keeper.accept(phone.api.verify("signup", phone.email, mailCode(phone.email)))
        assertEquals(phone.email, phone.keeper.who?.email)
        return phone
    }

    private suspend fun failure(action: suspend () -> Any?): ServiceError =
        try { action(); throw AssertionError("The server accepted it") } catch (e: ServiceError) { e }

    private fun newTrip(name: String) = Trip(UUID.randomUUID().toString(), name, "2027-04-01", "2027-04-03", 200_000,
        listOf(Traveller("p0", "রহিম", "Adult"), Traveller("p1", "Nila", "Adult")),
        stops = listOf(Stop(Place("Ao Nang", "Krabi", 8.0316, 98.8225), "2027-04-01", "09:00", id = "a"), Stop(Place("Tiny", "", 0.00001, 1.0E-7), id = "b")))

    private fun Trip.content() = copy(updatedAt = 0)

    @Test fun aGroupSharesPlansAndPartsWays() = runBlocking<Unit> {
        withTimeout(120_000) {
            val owner = person("owner")
            val friend = person("friend")
            val trip = newTrip("Krabi একসাথে")
            val id = trip.id
            owner.book.put(trip)
            assertEquals(Outcome.DONE, owner.sync.share(id, "Rahim"))

            // Joining needs the code. A wrong one is refused, a right one makes an editor.
            assertEquals("invite_not_found", failure { friend.cloud.signed { join(it, "AAAAAAAAAA", "Nila") } }.code)
            assertTrue(friend.sync.discover().isEmpty())
            val code = owner.cloud.signed { createInvite(it, id, "editor", 7) }
            assertEquals(1, owner.cloud.signed { invites(it, id) }.size)
            assertEquals("editor", friend.cloud.signed { join(it, code.lowercase(), "Nila") }.role)
            assertEquals(listOf(id), friend.sync.discover())
            assertEquals(owner.book.trip(id)!!.content(), friend.book.trip(id)!!.content())

            // Both edit at once, then sync. PostgreSQL's own number and key formatting must not look like edits.
            owner.book.editTrip(id) { it.copy(costs = listOf(CostItem("c1", "Hotel", 9000, "Stay", "p0"))) }
            friend.book.editTrip(id) { it.copy(memo = "Gate 4", costs = listOf(CostItem("c2", "Boat", 1200, "Tickets", "p1", split = "shares", shares = mapOf("p0" to "1", "p1" to "2")))) }
            listOf(async(Dispatchers.IO) { owner.sync.sync(id) }, async(Dispatchers.IO) { friend.sync.sync(id) }).awaitAll()
            repeat(2) { owner.sync.sync(id); friend.sync.sync(id) }
            assertEquals(owner.book.trip(id)!!.content(), friend.book.trip(id)!!.content())
            assertEquals(setOf("c1", "c2"), owner.book.trip(id)!!.costs.map { it.id }.toSet())
            val revision = owner.book.link(id)!!.revision
            repeat(3) { owner.sync.sync(id); friend.sync.sync(id) }
            assertEquals("quiet syncs upload nothing", revision, friend.book.link(id)!!.revision)

            // The history names both people and can bring an old version back.
            val history = friend.cloud.signed { history(it, id) }
            assertTrue(history.mapNotNull { it.author }.toSet().size == 2 && history.any { it.changes.isNotEmpty() })
            assertEquals("Krabi একসাথে", friend.cloud.signed { historyDoc(it, id, history.first().number) }.text("name"))

            // A viewer's upload is refused by the server itself, not just hidden by the app.
            val link = friend.book.link(id)!!
            owner.cloud.signed { setRole(it, id, friend.keeper.who!!.user, "viewer") }
            assertEquals("not_allowed", failure { friend.cloud.push(id, link.revision, link.base!!, JsonArray(emptyList())) }.code)
            friend.book.editTrip(id) { it.copy(memo = "too late") }
            assertEquals(Outcome.DONE, friend.sync.sync(id))
            assertEquals("Gate 4", friend.book.trip(id)!!.memo)
            assertEquals(1, friend.book.state!!.trips.count { it.memo == "too late" })

            // Removed people can't read it any more.
            owner.cloud.signed { removeMember(it, id, friend.keeper.who!!.user) }
            assertEquals(Outcome.ENDED, friend.sync.sync(id))
            assertNull(friend.cloud.remote(id, withDoc = true))

            // The owner stops sharing: the trip is gone from the server and stays on the phone.
            owner.cloud.signed { stopSharing(it, id) }
            assertEquals(Outcome.ENDED, owner.sync.sync(id))
            assertEquals(2, owner.book.trip(id)!!.costs.size)
            for (phone in listOf(owner, friend)) phone.api.deleteAccount(phone.keeper.token())
        }
    }

    @Test fun twoPhonesOfOnePersonShareTheirTrips() = runBlocking<Unit> {
        withTimeout(60_000) {
            val phone = person("solo")
            val trip = newTrip("Just me")
            phone.book.put(trip)
            phone.sync.share(trip.id, "Me")
            val tablet = Phone(phone.email).signIn()
            assertEquals(listOf(trip.id), tablet.sync.discover())
            tablet.book.editTrip(trip.id) { it.copy(name = "Renamed on the tablet") }
            tablet.sync.sync(trip.id)
            phone.sync.sync(trip.id)
            assertEquals("Renamed on the tablet", phone.book.trip(trip.id)!!.name)
            phone.api.deleteAccount(phone.keeper.token())
            // The tablet's session is gone with the account.
            assertThrows(SignedOut::class.java) { runBlocking { tablet.keeper.token(unlike = tablet.keeper.token()) } }
            assertEquals(SignIn.Out, tablet.keeper.status.value)
        }
    }

    @Test fun forgottenPasswordsBackupsAndRenewal() = runBlocking<Unit> {
        withTimeout(60_000) {
            val phone = person("backup")
            val trip = newTrip("Backed up")
            phone.api.upload(phone.keeper.token(), trip)
            val snapshot = phone.api.list(phone.keeper.token()).single()
            assertEquals("Backed up", snapshot.name)
            assertEquals(trip.repaired().stops, phone.api.restore(phone.keeper.token(), snapshot.id).stops)
            // A new token replaces the old one, and what's in the vault opens the next session.
            val first = phone.keeper.token()
            assertNotEquals(first, phone.keeper.token(unlike = first))
            val restarted = SessionKeeper(phone.api, phone.vault, url)
            restarted.open()
            assertEquals(phone.keeper.who, restarted.who)
            assertEquals(1, phone.api.list(restarted.token()).size)

            delay(1200) // The stack sends one email a second to the same address.
            URL("http://127.0.0.1:54324/api/v1/search?query=" + "to:${phone.email}".urlEncoded()).openConnection().let { it as java.net.HttpURLConnection }.run { requestMethod = "DELETE"; responseCode }
            phone.api.recover(phone.email)
            val session = phone.api.verify("recovery", phone.email, mailCode(phone.email))
            phone.api.setPassword(session.access, "a different password")
            assertEquals("invalid_credentials", failure { phone.api.password(phone.email, password, create = false) }.code)
            val again = phone.api.password(phone.email, "a different password", create = false)!!
            phone.api.remove(again.access, snapshot.id)
            assertTrue(phone.api.list(again.access).isEmpty())
            phone.api.deleteAccount(again.access)
            assertEquals("invalid_credentials", failure { phone.api.password(phone.email, "a different password", create = false) }.code)
        }
    }
}
