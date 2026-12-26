package app.chhuti.logic

import app.chhuti.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.UUID

/** What becomes public, what comes back, and how the clients behave when the connection doesn't. */
class CommunityTest {
    private val railay = Place("Railay West", "Krabi", 8.01, 98.83, "thailand", "krabi/railay-west")
    private val krabi = Place("Krabi", "Thailand", 8.06, 98.92, "thailand", "krabi")
    private val full = Trip("SECRET-id", "SECRET honeymoon", "2027-02-08", "2027-02-10", 987_654, listOf(Traveller("SECRET-p", "Zubaida Rahman", "Adult", "BD", "SECRET-member"), Traveller("2", "রহিমা", "Adult")),
        countryId = "thailand", destination = krabi, memo = "SECRET memo", ideas = listOf("SECRET idea"), checkedDocuments = listOf("SECRET-doc"), rates = mapOf("USD" to "987654"),
        days = listOf(DayPlan("2027-02-08", "Beach day", "SECRET note", krabi, "Flight"), DayPlan("2027-02-09", "Zubaida's birthday"), DayPlan("2027-02-10", "রহিমার সাথে নাস্তা")),
        costs = listOf(CostItem("SECRET-c", "SECRET bill", 987_654, "Stay", "SECRET-p", date = "2027-02-08")), payments = listOf(Payment("SECRET-pay", "2", "SECRET-p", 987_654)),
        bookings = listOf(Booking("Flight", "SECRET Air", "2027-02-08", "Code PNR7QX")), checklist = listOf(PackingItem("SECRET pill")),
        polls = listOf(Poll("SECRET-q", "SECRET?", listOf(PollOption("a", "SECRET")))), comments = listOf(Comment("SECRET-k", "SECRET-member", "Zubaida", "SECRET word", 1)), kept = mapOf("x" to KeptNote("SECRET", 3, "SECRET")),
        stops = listOf(Stop(railay, "2027-02-08", "09:30", 90, "SECRET stop note", "SECRET-s1", 5, "SECRET journal", "walk", mapOf("SECRET-member" to 1)),
            Stop(Place("Zubaida's flat", "Mirpur", 23.8, 90.36), "2027-02-08", "05:00", id = "home"), Stop(Place("Night market", "", 8.05, 98.91), id = "later")))

    @Test fun aPublishedTripCarriesNothingPrivate() {
        val text = tripJson.encodeToString(PublishedTrip.serializer(), full.published())
        for (word in listOf("SECRET", "Zubaida", "রহিমা", "987654", "PNR7QX", "2027", "Rahman", "Mirpur")) assertFalse("$word came out in $text", word in text)
        assertEquals(setOf("v", "days", "destination", "plan", "stops"), Json.parseToJsonElement(text).jsonObject.keys)
        assertEquals(PublishedTrip(1, 3, krabi, listOf(PublishedDay(1, "Beach day", krabi, "Flight")), listOf(PublishedStop(railay, 1, "09:30", 90, "walk"), PublishedStop(Place("Night market", "", 8.05, 98.91), 0, "", 60))), full.published())
        assertEquals(setOf("home"), full.personalStops())
        assertEquals(listOf("Railay West"), full.published(setOf("home", "later")).stops.map { it.place.name })
    }

    @Test fun dayTitlesLoseDatesCodesAndNumbersToCallButKeepOrdinaryOnes() {
        fun title(value: String) = full.copy(days = listOf(DayPlan("2027-02-08", value))).published().plan.firstOrNull()?.title.orEmpty()
        for (fine in listOf("Day 2 markets", "7 islands by boat", "৩টি দ্বীপ", "May we rest", "Old town and marina")) assertEquals(fine, title(fine))
        for (bad in listOf("8 Feb: arrive", "Arrive on March 12", "৮ ফেব্রুয়ারি", "2027-02-08", "8/2/27", "Call 01711-000000", "a@b.test", "see www.x.test", "Check in PNR7QX", "With zubaida")) assertEquals(bad, "", title(bad))
        val unnamed = full.copy(travellers = listOf(Traveller("1", "Traveller 1", "Adult")), days = listOf(DayPlan("2027-02-08", "Traveller market")))
        assertEquals("Traveller market", unnamed.published().plan.single().title)
    }

    @Test fun aRemixIsAnOrdinaryPrivateTripOnNewDates() {
        val me = listOf(Traveller("me", "Nila", "Adult"))
        val trip = full.published().toTrip(LocalDate.of(2028, 2, 28), "My Krabi", me)
        assertEquals(listOf("2028-02-28", "2028-02-29", "2028-03-01"), trip.days.map { it.date })
        assertEquals(listOf("2028-02-28" to "09:30", "" to ""), trip.stops.map { it.date to it.time })
        assertEquals(listOf("My Krabi", "thailand", me, 0L), listOf(trip.name, trip.countryId, trip.travellers, trip.budgetBdt))
        assertEquals("Beach day", trip.days[0].title)
        assertEquals(trip, trip.repaired())
        assertTrue(trip.stops.map { it.id }.none { "SECRET" in it })
        // Published once more, it is the same plan.
        assertEquals(full.published(), trip.published())
        val hostile = PublishedTrip(days = 1_000_000, stops = listOf(PublishedStop(Place("X", "", 900.0, 1.0), -5, "99:99", -1), PublishedStop(railay, Int.MAX_VALUE)))
        hostile.toTrip(LocalDate.of(2028, 1, 1), "x", me).let { assertEquals(366, it.days.size); assertEquals(listOf("", ""), it.stops.map { s -> s.date }) }
    }

    private class Photos : PhotoStore {
        val files = mutableMapOf<String, ByteArray>()
        var signs = 0
        override suspend fun put(token: String, bucket: String, path: String, jpeg: ByteArray) { files["$bucket/$path"] = jpeg }
        override suspend fun remove(token: String, bucket: String, paths: List<String>) { paths.forEach { files.remove("$bucket/$it") } }
        override suspend fun sign(token: String, bucket: String, paths: List<String>, seconds: Int): Map<String, String> { signs++; return paths.associateWith { "signed:$it" } }
        override fun url(path: String?) = path
        override suspend fun tidy() {}
    }
    private class Memory : Vault {
        val values = mutableMapOf<String, String>()
        override fun read(key: String) = values[key]
        override fun write(values: Map<String, String?>) { for ((k, v) in values) if (v == null) this.values.remove(k) else this.values[k] = v }
    }
    private suspend fun cloud(answer: (name: String, body: JsonObject) -> JsonElement): Cloud {
        val api = Supabase { path, _, _, body -> answer(path.substringAfterLast('/').removePrefix("chhuti_"), body ?: JsonObject(emptyMap())) }
        return Cloud(api, SessionKeeper(api, Memory(), "x").apply { accept(Session(UUID(1, 1).toString(), "a@b.test", "token", "refresh", 3600)) })
    }
    private val shot = Snap(byteArrayOf(1), 10, 10)

    @Test fun photosOfARefusedPostAreRemovedAndThoseOfABrokenConnectionStay() = runBlocking<Unit> {
        val photos = Photos()
        var error: Exception = ServiceError(429, "daily_limit")
        val community = Community(cloud { _, _ -> throw error }, photos)
        val draft = PostDraft("moment", shots = listOf(shot))
        assertEquals("daily_limit", runCatching { community.publish(draft) }.exceptionOrNull().let { (it as ServiceError).code })
        assertTrue(photos.files.isEmpty())
        error = IOException("offline")
        assertTrue(runCatching { community.publish(draft) }.exceptionOrNull() is IOException)
        assertEquals(1, photos.files.size)
    }

    @Test fun anAccountIsOnlyDeletedOnceItsFilesAreGone() = runBlocking<Unit> {
        val photos = Photos().apply { files["community/a"] = byteArrayOf(); files["album/b"] = byteArrayOf() }
        fun listed() = JsonArray(photos.files.keys.map { buildJsonObject { put("bucket", it.substringBefore('/')); put("path", it.substringAfter('/')) } })
        Community(cloud { _, _ -> listed() }, photos).removeMyFiles()
        assertTrue(photos.files.isEmpty())
        val stuck = buildJsonArray { addJsonObject { put("bucket", "album"); put("path", "z") } }
        assertEquals("files_left", (runCatching { Community(cloud { _, _ -> stuck }, photos).removeMyFiles() }.exceptionOrNull() as ServiceError).code)
        // A project without the community has nothing to remove.
        Community(cloud { _, _ -> throw ServiceError(404, "PGRST202") }, photos).removeMyFiles()
    }

    @Test fun chatKeepsUnsentMessagesAndHearsOfDeletions() = runBlocking<Unit> {
        val server = mutableListOf<ChatMessage>()
        var offline = false
        var head = 0L
        val chat = TripChat(cloud { name, body ->
            if (offline) throw IOException("offline")
            when (name) {
                "send" -> tripJson.encodeToJsonElement(ChatMessage.serializer(), ChatMessage(body.text("id")!!, ++head, "me", "Me", body.text("body")!!, mine = true).also { server += it })
                else -> buildJsonObject { put("last", head); put("more", false); put("messages", tripJson.encodeToJsonElement(server.toList())) }
            }
        }, "trip")
        server += ChatMessage("one", ++head, "x", "Nila", "Hello")
        chat.refresh()
        offline = true
        chat.send(" Gate 5? ")
        val waiting = chat.state.value.sending.single()
        assertTrue(waiting.failed && chat.state.value.offline)
        offline = false
        chat.retry(waiting.id)
        assertTrue(chat.state.value.sending.isEmpty())
        server[0] = server[0].copy(body = "", deleted = true)
        chat.refresh()
        assertEquals(listOf("one" to "", waiting.id to "Gate 5?"), chat.state.value.messages.map { it.id to it.body })
    }

    @Test fun aChangeToAnOldMessageLeavesNoGapWhenLoadingOlderOnes() = runBlocking<Unit> {
        val all = (1L..100L).map { ChatMessage("m$it", it, "x", "Nila", "text $it") }.toMutableList()
        var changed = emptyList<ChatMessage>()
        val chat = TripChat(cloud { _, body ->
            val before = body["before"]?.jsonPrimitive?.long
            val list = if ("after" in body) changed else all.filter { before == null || it.seq < before }.takeLast(60)
            buildJsonObject { put("last", 101); put("more", "after" !in body && list.first().seq > 1); put("messages", tripJson.encodeToJsonElement(list)) }
        }, "trip")
        chat.refresh()
        all[4] = all[4].copy(body = "", deleted = true)
        changed = listOf(all[4])
        chat.refresh()
        assertEquals((41L..100L).toList(), chat.state.value.messages.map { it.seq })
        chat.loadOlder()
        assertEquals((1L..100L).toList(), chat.state.value.messages.map { it.seq })
        assertTrue(chat.state.value.messages[4].deleted && !chat.state.value.older)
    }

    @Test fun aMessageThatGotThroughWithoutAnAnswerIsNotShownTwice() = runBlocking<Unit> {
        val server = mutableListOf<ChatMessage>()
        val chat = TripChat(cloud { name, body ->
            if (name == "send") { server += ChatMessage(body.text("id")!!, 1, "me", "Me", body.text("body")!!, mine = true); throw IOException("answer lost") }
            buildJsonObject { put("last", 1); put("messages", tripJson.encodeToJsonElement(server.toList())) }
        }, "trip")
        chat.send("Hi")
        assertEquals(1, chat.state.value.sending.size)
        chat.refresh()
        assertEquals(1 to 0, chat.state.value.messages.size to chat.state.value.sending.size)
    }

    @Test fun savingAProfilePictureAgainAfterALostAnswerWorks() = runBlocking<Unit> {
        var avatar: String? = null
        fun answer() = tripJson.encodeToJsonElement(Profile.serializer(), Profile("1", "nila", "Nila", avatar))
        val photos = object : PhotoStore by Photos() {
            override suspend fun put(token: String, bucket: String, path: String, jpeg: ByteArray) { if (path == avatar) throw ServiceError(403, "photo_refused") }
            override suspend fun remove(token: String, bucket: String, paths: List<String>) { assertFalse("the picture in use was removed", avatar in paths) }
        }
        var lost = true
        val community = Community(cloud { name, body ->
            if (name == "save_profile") { avatar = body.text("avatar"); if (lost) throw IOException("answer lost") }
            answer()
        }, photos)
        assertTrue(runCatching { community.saveProfile("nila", "Nila", avatar = shot) }.exceptionOrNull() is IOException)
        lost = false
        assertEquals(avatar, community.saveProfile("nila", "Nila", avatar = shot).avatar)
        // Another reason for refusing the photo is still an error.
        assertEquals("photo_refused", (runCatching { Community(cloud { _, _ -> answer() }, object : PhotoStore by Photos() {
            override suspend fun put(token: String, bucket: String, path: String, jpeg: ByteArray) = throw ServiceError(403, "photo_refused")
        }).saveProfile("nila", "Nila", avatar = Snap(byteArrayOf(1), 1, 1)) }.exceptionOrNull() as ServiceError).code)
    }

    @Test fun aPassingRefusalNeverRemovesAPhotoThatMayAlreadyBeListed() = runBlocking<Unit> {
        for (error in listOf(ServiceError(429), ServiceError(401), ServiceError(408), ServiceError(503))) {
            val photos = Photos()
            val broken = cloud { _, _ -> throw error }
            runCatching { TripAlbum(broken, photos, "trip").add(shot) }; runCatching { Community(broken, photos).publish(PostDraft("moment", shots = listOf(shot))) }
            assertEquals("${error.status}", 2, photos.files.size)
        }
        val photos = Photos()
        runCatching { TripAlbum(cloud { _, _ -> throw ServiceError(409, "album_full") }, photos, "trip").add(shot) }
        assertTrue(photos.files.isEmpty())
    }

    @Test fun bookingCodesMadeOfLettersStayPrivateToo() {
        val trip = full.copy(bookings = listOf(Booking("Flight", "Biman", "2027-02-08", "PNR QWERTY")), days = listOf(DayPlan("2027-02-08", "Fly QWERTY"), DayPlan("2027-02-09", "Beach day")))
        assertEquals(listOf("Beach day"), trip.published().plan.map { it.title })
    }

    @Test fun homesAddressesAndNumbersToCallAreLeftOutUnlessAsked() {
        fun personal(name: String, guide: String? = null) = Trip("t", "Trip", "2027-02-08", "2027-02-08", 0, listOf(Traveller("1", "Traveller 1", "Adult")),
            stops = listOf(Stop(Place(name, "Dhaka", 23.8, 90.36, guide = guide), id = "s"))).personalStops().isNotEmpty()
        for (own in listOf("Home", "home ", "My house", "our flat", "Mum's place", "Grandma’s house", "Karim's flat", "House 12, Road 5, Dhanmondi", "Flat 4B", "Nanu bari", "Amar basa",
            "বাসা", "আমার বাসা", "আমাদের বাড়ি", "নানুর বাড়ি", "ভাইয়ের বাসা", "বাসা ১২, রোড ৫", "Pick up Rafi 01711-000000", "Driver +880 1711 000000")) assertTrue(own, personal(own))
        for (open in listOf("Sydney Opera House", "Homestay by the lake", "Our homestay", "White House", "Rest House Cafe", "7 Eleven", "Platform 9", "ঠাকুরবাড়ি", "আহসান মঞ্জিল", "Night market", "Jorasanko Thakur Bari")) assertFalse(open, personal(open))
        assertFalse("Our own guide places are never somebody's", personal("House 12", "krabi/railay-west"))
    }

    @Test fun aHomeUsedAsACityStaysPrivateToo() {
        val home = Place("Zubaida's flat", "Mirpur", 23.8, 90.36)
        val shown = full.copy(destination = home, days = listOf(DayPlan("2027-02-08", "Start", city = home, transport = "Car"))).published()
        assertNull(shown.destination)
        assertEquals(listOf(PublishedDay(1, "Start", null, "Car")), shown.plan)
    }

    @Test fun joiningATripAgainOpensItsChatAgain() = runBlocking<Unit> {
        var member = true
        val server = mutableListOf(ChatMessage("one", 1, "x", "Nila", "Hello"))
        val chat = TripChat(cloud { _, body ->
            if (!member) throw ServiceError(404, "trip_not_found")
            val after = body["after"]?.jsonPrimitive?.long ?: 0
            buildJsonObject { put("last", server.last().seq); put("messages", tripJson.encodeToJsonElement(server.filter { it.seq > after })) }
        }, "trip")
        chat.refresh()
        member = false
        chat.watch(1)
        assertTrue(chat.state.value.ended)
        member = true
        server += ChatMessage("two", 2, "x", "Nila", "Welcome back")
        chat.refresh()
        assertFalse("the chat stayed closed", chat.state.value.ended)
        assertEquals(listOf("one", "two"), chat.state.value.messages.map { it.id })
    }

    @Test fun aTripSharedAnewStartsANewChat() = runBlocking<Unit> {
        var server = (1L..5L).map { ChatMessage("old$it", it, "x", "Nila", "Old $it") }
        val chat = TripChat(cloud { _, body ->
            val after = body["after"]?.jsonPrimitive?.long ?: 0
            buildJsonObject { put("last", server.last().seq); put("messages", tripJson.encodeToJsonElement(server.filter { it.seq > after })) }
        }, "trip")
        chat.refresh()
        server = listOf(ChatMessage("new1", 1, "x", "Nila", "New"), ChatMessage("new2", 2, "x", "Nila", "Newer"))
        chat.refresh()
        assertEquals(listOf("new1", "new2"), chat.state.value.messages.map { it.id })
    }

    @Test fun aQuietChatAsksLessOftenAndANewMessageWakesItUp() = kotlinx.coroutines.test.runTest {
        var asked = 0
        var last = 1L
        val chat = TripChat(cloud { _, _ -> asked++; buildJsonObject { put("last", last); putJsonArray("messages") {} } }, "trip")
        val watching = launch { chat.watch() }
        testScheduler.advanceTimeBy(60_000); val first = asked
        testScheduler.advanceTimeBy(29 * 60_000); val before = asked
        assertTrue("$first in a minute", first in 13..16)
        testScheduler.advanceTimeBy(600_000)
        assertTrue("${asked - before} in ten quiet minutes", asked - before in 28..32)
        last = 2
        testScheduler.advanceTimeBy(20_001); val woken = asked
        testScheduler.advanceTimeBy(40_000)
        assertTrue("${asked - woken} after a new message", asked - woken in 9..11)
        watching.cancel()
    }

    @Test fun oddAnswersCountAsNoConnection() = runBlocking<Unit> {
        for (odd in listOf(JsonNull, JsonPrimitive("<html>"), JsonArray(listOf(JsonNull)), buildJsonObject { put("posts", 3) }, buildJsonObject { putJsonArray("posts") { add(JsonNull) } })) {
            val community = Community(cloud { _, _ -> odd }, Photos())
            for (ask in listOf<suspend () -> Any?>({ community.feed() }, { community.post("x") }, { community.like("x", true) }, { community.removeMyFiles() }, { TripChat(community.cloudForTest(odd), "t").refresh() }))
                runCatching { ask() }.exceptionOrNull().let { assertTrue("$odd gave $it", it is IOException) }
        }
        assertTrue(runCatching { understood { storageAnswer("[".repeat(100_000)) } }.exceptionOrNull() is IOException)
    }
    private suspend fun Community.cloudForTest(answer: JsonElement) = cloud { _, _ -> answer }

    @Test fun albumAddressesAreRenewedBeforeTheyEnd() = runBlocking<Unit> {
        val photos = Photos()
        var now = 0L
        val album = TripAlbum(cloud { _, _ -> JsonNull }, photos, "trip") { now }
        val list = listOf(AlbumPhoto("a", "trip/a.jpg", "x", "Nila"))
        repeat(3) { assertEquals(mapOf("trip/a.jpg" to "signed:trip/a.jpg"), album.urls(list)) }
        now = 51 * 60_000
        album.urls(list)
        assertEquals(2, photos.signs)
    }

    @Test fun storageErrorsAreReadFromTheBody() {
        fun read(body: String) = storageError(400, body).let { it.status to it.code }
        assertEquals(401 to "", read("""{"statusCode":"403","error":"Unauthorized","message":"\"exp\" claim timestamp check failed"}"""))
        assertEquals(403 to "photo_refused", read("""{"statusCode":"403","error":"Unauthorized","message":"new row violates row-level security policy"}"""))
        assertEquals(413 to "photo_too_big", read("""{"statusCode":"413","error":"Payload too large","message":"The object exceeded the maximum allowed size"}"""))
        assertEquals(400 to "", read("<html>"))
        val photos = SupabasePhotos("https://x.supabase.co", "k")
        assertNull(photos.url("../../secret")); assertNull(photos.url("https://evil.test/a.jpg")); assertNull(photos.url(null))
        val name = "${UUID(1, 2)}/${UUID(3, 4)}.jpg"
        assertEquals("https://x.supabase.co/storage/v1/object/public/community/$name", photos.url(name))
    }

    /** The same clients against a real stack on this machine. Skipped unless LOCAL_SUPABASE_URL and LOCAL_SUPABASE_KEY are set. */
    @Test fun theRealServerAgrees() = runBlocking<Unit> {
        val url = System.getenv("LOCAL_SUPABASE_URL").orEmpty()
        val key = System.getenv("LOCAL_SUPABASE_KEY").orEmpty()
        assumeTrue(url.isNotEmpty())
        check(url.startsWith("http://127.0.0.1:"))
        class Phone(name: String) {
            val email = "$name-${UUID.randomUUID()}@example.invalid"
            val api = Supabase(SupabaseHttp(url, key))
            val keeper = SessionKeeper(api, Memory(), url)
            val cloud = Cloud(api, keeper)
            val photos = SupabasePhotos(url, key)
            val community = Community(cloud, photos)
        }
        suspend fun person(name: String) = Phone(name).also { phone ->
            phone.api.password(phone.email, "a long test password", create = true)
            var code: String? = null
            repeat(50) {
                if (code != null) return@repeat
                val found = Json.parseToJsonElement(URL("http://127.0.0.1:54324/api/v1/search?query=" + "to:${phone.email}".urlEncoded()).readText()).jsonObject.getValue("messages").jsonArray
                if (found.isEmpty()) delay(200)
                else code = Regex("\\b\\d{6}\\b").find(Json.parseToJsonElement(URL("http://127.0.0.1:54324/api/v1/message/" + found.first().jsonObject.getValue("ID").jsonPrimitive.content).readText()).jsonObject.getValue("Text").jsonPrimitive.content)?.value
            }
            phone.keeper.accept(phone.api.verify("signup", phone.email, code!!))
        }
        fun status(address: String) = (URL(address).openConnection() as HttpURLConnection).run { try { responseCode } finally { disconnect() } }
        fun picture() = Snap(byteArrayOf(-1, -40, -1, -32) + ByteArray(900) + byteArrayOf(-1, -39), 1600, 1200)
        val handle = "t" + UUID.randomUUID().toString().take(12).replace("-", "")

        withTimeout(120_000) {
            val rafi = person("rafi"); val nila = person("nila")
            assertNull(rafi.community.myProfile())
            assertEquals("profile_needed", (runCatching { rafi.community.publish(PostDraft("tip", "A tip", "Text")) }.exceptionOrNull() as ServiceError).code)
            val profile = rafi.community.saveProfile(handle, "Rafi", "Slow trains", "Dhaka", listOf("nepal"), avatar = picture())
            assertEquals(200, status(rafi.community.photo(profile.avatar)!!))
            assertEquals(profile.avatar, rafi.community.saveProfile(handle, "Rafi R", keepAvatar = profile.avatar).avatar)
            nila.community.saveProfile(handle + "n", "Nila")
            assertEquals("Rafi R", nila.community.profileOf("@$handle").name)
            assertTrue(nila.community.follow(rafi.cloud.me, true))
            assertEquals(listOf(handle + "n"), rafi.community.followers(rafi.cloud.me).people.map { it.handle })

            val draft = PostDraft("trip", "Three days in Krabi", country = "thailand", guide = "krabi", trip = full.published(), shots = listOf(picture(), picture()))
            val sent = rafi.community.publish(draft)
            assertEquals(sent.id, rafi.community.publish(draft).id)
            assertEquals(3 to 2, sent.days to sent.stops)
            assertEquals("the server changes nothing in what the phone cleaned", full.published(), rafi.community.post(sent.id).trip)
            if (sent.status == "review") {
                assertEquals("post_not_found", (runCatching { nila.community.post(sent.id) }.exceptionOrNull() as ServiceError).code)
                assertFalse(nila.community.feed().posts.any { it.id == sent.id })
            }
            assertTrue(rafi.community.feed(FeedQuery(author = rafi.cloud.me)).posts.single().mine)
            assertEquals(LocalDate.now().plusDays(3).toString(), rafi.community.travelling("nepal", LocalDate.now().plusDays(3))!!.until)
            assertTrue(nila.community.travellersIn("nepal").any { it.id == rafi.cloud.me })
            assertNull(rafi.community.travelling(null))
            assertEquals(1, nila.community.search(handle).people.count { it.id == rafi.cloud.me })
            nila.community.report("person", rafi.cloud.me, "other")
            nila.community.block(rafi.cloud.me, true)
            assertEquals(listOf(rafi.cloud.me), nila.community.blocked().map { it.id })
            nila.community.block(rafi.cloud.me, false)

            val trip = full.copy(id = UUID.randomUUID().toString())
            rafi.cloud.share(trip.id, trip.sharedDoc(), "Rafi")
            nila.cloud.signed { join(it, rafi.cloud.signed { t -> createInvite(t, trip.id, "viewer", 7) }, "Nila") }
            val his = TripChat(rafi.cloud, trip.id); val hers = TripChat(nila.cloud, trip.id)
            hers.refresh()
            his.send("Gate 5?"); his.send("Or 6?")
            hers.refresh()
            assertEquals(listOf("Gate 5?", "Or 6?"), hers.state.value.messages.map { it.body })
            hers.send("Five", hers.state.value.messages[0].id)
            his.unsend(his.state.value.messages[0].id)
            hers.refresh(); his.refresh()
            for (chat in listOf(his, hers)) assertEquals(listOf("", "Or 6?", "Five"), chat.state.value.messages.map { it.body })
            val album = TripAlbum(nila.cloud, nila.photos, trip.id)
            val shown = picture()
            val photo = album.add(shown, "Sunset", "2027-02-08")
            assertEquals(photo, album.add(shown, "Sunset", "2027-02-08"))
            val address = TripAlbum(rafi.cloud, rafi.photos, trip.id).run { urls(list()).getValue(photo.path) }
            assertEquals(200, status(address))
            album.remove(photo)
            assertNotEquals(200, status(address))
            album.add(picture())

            // Everything goes, hers in his album included.
            val avatar = rafi.community.photo(profile.avatar)!!
            rafi.community.removeMyFiles()
            rafi.api.deleteAccount(rafi.keeper.token())
            assertNotEquals(200, status(avatar))
            assertEquals("trip_not_found", (runCatching { hers.refresh() }.exceptionOrNull() as ServiceError).code)
            hers.watch(1)
            assertTrue(hers.state.value.ended)
            assertTrue(nila.cloud.signed { rpc("chhuti_my_files", it) }.jsonArray.isEmpty())
            nila.api.deleteAccount(nila.keeper.token())
        }
    }
}
