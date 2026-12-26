package app.chhuti.logic

import app.chhuti.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.UUID

class SessionTest {
    private val user = UUID.randomUUID().toString()
    private var now = System.currentTimeMillis()

    private class MemoryVault(vararg entries: Pair<String, String>) : Vault {
        val values = mutableMapOf(*entries)
        override fun read(key: String) = values[key]
        override fun write(values: Map<String, String?>) { for ((k, v) in values) if (v == null) this.values.remove(k) else this.values[k] = v }
    }

    /** Hands out numbered tokens. [answer] can throw to stand in for a bad connection or a refusal. */
    private inner class Server(var answer: suspend (String) -> Unit = {}) : Transport {
        var renewals = 0
        val spent = mutableListOf<String>()
        override suspend fun request(path: String, method: String, token: String?, body: JsonObject?): JsonElement {
            answer(path)
            check(path.startsWith("/auth/v1/token?grant_type=refresh_token")) { path }
            spent += body!!.getValue("refresh_token").jsonPrimitive.content
            renewals++
            return buildJsonObject {
                put("access_token", "access-$renewals"); put("refresh_token", "refresh-$renewals"); put("expires_in", 3600)
                putJsonObject("user") { put("id", user); put("email", "rahim@example.invalid") }
            }
        }
    }

    private val project = "https://example.supabase.co"
    private val refreshKey = "refresh-$project"
    private fun keeper(server: Transport, vault: Vault) = SessionKeeper(Supabase(server), vault, project) { now }
    private val offline: suspend (String) -> Unit = { throw IOException("offline") }

    @Test fun aSignedInPersonStaysSignedInWithoutAConnection() = runBlocking<Unit> {
        val vault = MemoryVault(refreshKey to "saved")
        keeper(Server(), vault).open()
        val server = Server(offline)
        val restarted = keeper(server, vault)
        restarted.open()
        assertEquals(Identity(user, "rahim@example.invalid"), restarted.who)
        assertThrows(IOException::class.java) { runBlocking { restarted.token() } }
        assertTrue(restarted.status.value is SignIn.In)
        // Back online, the saved refresh token works at once.
        server.answer = {}
        assertEquals("access-1", restarted.token())
        assertEquals(listOf("refresh-1"), server.spent)
        assertEquals("refresh-1", vault.values[refreshKey])
    }

    @Test fun version3SessionsNeedOneConnectionAfterTheUpdate() = runBlocking<Unit> {
        val vault = MemoryVault(refreshKey to "from-3.2")
        val server = Server(offline)
        val keeper = keeper(server, vault)
        keeper.open()
        assertEquals(SignIn.NeedsConnection, keeper.status.value)
        assertEquals("from-3.2", vault.values[refreshKey])
        server.answer = {}
        keeper.open()
        assertEquals(user, keeper.who?.user)
    }

    @Test fun onlyADefiniteAnswerEndsTheSession() = runBlocking<Unit> {
        for (error in listOf(ServiceError(500), ServiceError(429, "over_request_rate_limit"), ServiceError(400, "validation_failed"), ServiceError(403), IOException("reset"))) {
            val vault = MemoryVault(refreshKey to "saved")
            keeper(Server(), vault).open()
            val keeper = keeper(Server { throw error }, vault)
            keeper.open()
            assertThrows(error.javaClass) { runBlocking { keeper.token() } }
            assertTrue("$error", keeper.status.value is SignIn.In)
            assertNotNull(vault.values[refreshKey])
        }
        for (code in listOf("refresh_token_not_found", "refresh_token_already_used", "session_expired", "user_banned")) {
            val vault = MemoryVault(refreshKey to "saved")
            keeper(Server(), vault).open()
            val keeper = keeper(Server { throw ServiceError(400, code) }, vault)
            keeper.open()
            assertThrows(SignedOut::class.java) { runBlocking { keeper.token() } }
            assertEquals(SignIn.Out, keeper.status.value)
            assertTrue(vault.values.isEmpty())
        }
    }

    @Test fun simultaneousRequestsShareOneRenewal() = runBlocking<Unit> {
        val server = Server { delay(20) }
        val keeper = keeper(server, MemoryVault(refreshKey to "saved"))
        keeper.open()
        assertEquals(1, server.renewals)
        now += 3_600_000
        val tokens = withContext(Dispatchers.Default) { List(12) { async { keeper.token() } }.awaitAll() }
        assertEquals(setOf("access-2"), tokens.toSet())
        assertEquals(2, server.renewals)
        now += 3_500_000
        assertEquals("access-2", keeper.token())
        now += 50_000
        assertEquals("access-3", keeper.token())
    }

    @Test fun aRefusedTokenIsRenewedOnceAndTheRequestRepeated() = runBlocking<Unit> {
        val server = Server()
        var refused = 0
        val api = Supabase { path, method, token, body ->
            if (path.startsWith("/auth")) server.request(path, method, token, body)
            else if (token == "access-1") { refused++; throw ServiceError(401, "PGRST301") }
            else JsonArray(emptyList())
        }
        val keeper = SessionKeeper(api, MemoryVault(refreshKey to "saved"), project) { now }
        keeper.open()
        assertTrue(Cloud(api, keeper).mine().isEmpty())
        assertEquals(1, refused)
        assertEquals(2, server.renewals)
    }

    @Test fun signingOutForgetsTheSessionOnly() = runBlocking<Unit> {
        val vault = MemoryVault(refreshKey to "saved", "other" to "stays")
        val keeper = keeper(Server(), vault)
        keeper.open()
        assertEquals("access-1", keeper.clear().access)
        assertEquals(SignIn.Out, keeper.status.value)
        assertEquals(mapOf("other" to "stays"), vault.values)
        assertThrows(SignedOut::class.java) { runBlocking { keeper.token() } }
    }

    @Test fun aLoginPageInsteadOfAnAnswerCountsAsNoConnection() = runBlocking<Unit> {
        val vault = MemoryVault(refreshKey to "saved")
        keeper(Server(), vault).open()
        val keeper = keeper({ _, _, _, _ -> buildJsonObject { put("welcome", "to the hotel") } }, vault)
        keeper.open()
        assertThrows(IOException::class.java) { runBlocking { keeper.token() } }
        assertTrue(keeper.status.value is SignIn.In)
    }

    @Test fun serverReasonsKeepTheirNames() {
        assertEquals("invalid_credentials", serviceError(400, """{"code":400,"error_code":"invalid_credentials","msg":"Invalid login credentials"}""").code)
        val stale = serviceError(409, """{"code":"PT409","message":"stale","details":"7","hint":null}""")
        assertEquals("stale" to "7", stale.code to stale.detail)
        assertEquals("42501", serviceError(403, """{"code":"42501","message":"permission denied"}""").code)
        assertEquals("", serviceError(502, "<html>Bad gateway</html>").code)
    }

    @Test fun emailCodesTypedOnABengaliKeyboardWork() = runBlocking<Unit> {
        var sent: JsonObject? = null
        val api = Supabase { path, _, _, body -> assertEquals("/auth/v1/verify", path); sent = body; throw IOException() }
        runCatching { api.verify("signup", " rahim@example.invalid ", "১২৩ ৪৫৬") }
        assertEquals("123456", sent!!.getValue("token").jsonPrimitive.content)
        assertEquals("rahim@example.invalid", sent!!.getValue("email").jsonPrimitive.content)
        assertEquals(1250L, convertTaka("১২৫", "10"))
    }
}
