package app.chhuti

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class SupabaseTest {
    @Test fun accountDeletionUsesOnlyTheAuthenticatedSession() = runBlocking {
        val api = Supabase { path,method,auth,body ->
            assertEquals("/rest/v1/rpc/chhuti_delete_account",path)
            assertEquals("POST",method)
            assertEquals("session",auth)
            assertTrue(body!!.isEmpty())
            JsonPrimitive(true)
        }
        api.deleteAccount("session")
    }
    @Test fun signupRequiresConfirmationAndSessionRefreshUsesTheRefreshGrant() = runBlocking {
        val id = UUID.randomUUID().toString()
        val access = UUID.randomUUID().toString()
        val refresh = UUID.randomUUID().toString()
        val api = Supabase { path, method, token, body ->
            assertEquals("POST", method)
            assertNull(token)
            when (path) {
                "/auth/v1/signup" -> buildJsonObject { put("id",id) }
                "/auth/v1/token?grant_type=refresh_token" -> {
                    assertEquals(refresh,body!!.getValue("refresh_token").jsonPrimitive.content)
                    buildJsonObject {
                        put("access_token",access)
                        put("refresh_token",refresh)
                        put("expires_in",3600)
                        putJsonObject("user") { put("id",id); put("email","qa@example.invalid") }
                    }
                }
                else -> error("Unexpected route")
            }
        }
        assertNull(api.password("qa@example.invalid",UUID.randomUUID().toString(),true))
        assertEquals(id,api.renew(refresh).user)
    }

    @Test fun backupsUseSignedInAccountWithNoOwnerFieldAndRestoreAsANewTrip() = runBlocking {
        val id = UUID.randomUUID().toString()
        val token = UUID.randomUUID().toString()
        val trip = Trip("local","Dhaka","2027-02-01","2027-02-01",900,listOf(Traveller("a","A","Adult")))
            .onDates("2027-02-01","2027-02-01")
        var saved: JsonElement? = null
        val api = Supabase { path,method,auth,body ->
            assertEquals(token,auth)
            assertTrue(path.startsWith("/rest/v1/chhuti_backups"))
            when (method) {
                "POST" -> {
                    assertEquals(setOf("payload"),body!!.keys)
                    saved = body.getValue("payload")
                    JsonNull
                }
                "GET" -> {
                    assertTrue(path.endsWith("id=eq.$id"))
                    buildJsonArray { addJsonObject { put("payload",saved!!) } }
                }
                "DELETE" -> {
                    assertTrue(path.endsWith("id=eq.$id"))
                    saved = null
                    JsonNull
                }
                else -> error("Unexpected method")
            }
        }
        api.upload(token,trip)
        val copy = api.restore(token,id)
        assertNotEquals(copy.id,trip.id)
        assertEquals(trip.days,copy.days)
        api.remove(token,id)
        assertNull(saved)
    }

    @Test fun serverRejectionDoesNotCreateASession() {
        val api = Supabase { _,_,_,_ -> throw ServiceError(401) }
        assertThrows(ServiceError::class.java) {
            runBlocking { api.password("qa@example.invalid",UUID.randomUUID().toString(),false) }
        }
    }
}
