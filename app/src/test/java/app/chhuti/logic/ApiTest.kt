package app.chhuti.logic

import app.chhuti.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

private const val ID = "5b0c3b0e-0d5e-4b0e-8f0e-0d5e4b0e8f0e"

/** What leaves the phone in requests to the server, and what never does. */
class ApiTest {
    private val trip = Trip("local", "Dhaka", "2027-02-01", "2027-02-01", 900, listOf(Traveller("a", "A", "Adult"))).repaired()

    @Test fun deletingAnAccountSendsOnlyTheSession() = runBlocking<Unit> {
        var asked = 0
        Supabase { path, method, token, body ->
            asked++
            assertEquals(listOf("/rest/v1/rpc/chhuti_delete_account", "POST", "session"), listOf(path, method, token))
            assertTrue(body!!.isEmpty())
            JsonPrimitive(true)
        }.deleteAccount("session")
        assertEquals(1, asked)
    }

    @Test fun backupsNameNoOwnerAndComeBackAsSeparateTrips() = runBlocking<Unit> {
        var saved: JsonElement? = null
        val api = Supabase { path, method, token, body ->
            assertEquals("session", token)
            assertTrue(path.startsWith("/rest/v1/chhuti_backups"))
            when (method) {
                "POST" -> { assertEquals(setOf("payload"), body!!.keys); saved = body["payload"]; JsonNull }
                "GET" -> { assertTrue(path.endsWith("id=eq.$ID")); buildJsonArray { addJsonObject { put("payload", saved!!) } } }
                else -> { assertEquals("DELETE", method); assertTrue(path.endsWith("id=eq.$ID")); saved = null; JsonNull }
            }
        }
        api.upload("session", trip)
        val copy = api.restore("session", ID)
        assertNotEquals(trip.id, copy.id)
        assertEquals(trip.days, copy.days)
        api.remove("session", ID)
        assertNull(saved)
    }

    @Test fun aPlaceListingCarriesNothingAboutTheTrip() = runBlocking<Unit> {
        val listing = Supabase { path, _, token, body ->
            assertEquals("/functions/v1/place-details", path)
            assertEquals("session", token)
            assertEquals(setOf("name", "lat", "lon"), body!!.keys)
            buildJsonObject { put("rating", 4.4) }
        }.listing("session", Place("Beach", "My secret area", 8.0, 98.9))
        assertEquals("4.4", listing.valueOfField("rating"))
    }

    @Test fun onlySafeProjectsAreAccepted() {
        assertFalse(Project("http://insecure.example", "sb_publishable_x").valid)
        assertFalse(Project("https://example.supabase.co", "not-a-public-key").valid)
        assertFalse(Project("https://example.supabase.co", "sb_secret_x").valid)
    }

    @Test fun hostileNestingIsRefusedBeforeItIsRead() {
        assertTrue("[".repeat(65).nestedDeeper(64))
        assertFalse(("[".repeat(60) + "]".repeat(60)).repeat(3).nestedDeeper(64))
        assertFalse("Brackets inside a text don't count", ("{\"note\":\"" + "[{\\\"".repeat(90) + "\"}").nestedDeeper(64))
    }
}
