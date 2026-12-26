package app.chhuti.logic

import app.chhuti.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.net.ServerSocket
import java.time.LocalDate
import kotlin.concurrent.thread

/** What Astra is told, what she may answer, and what her answers would change. */
class AstraTest {
    private val atlas = testAtlas
    private val tokyo = atlas.guide("tokyo")!!
    private val today = LocalDate.parse("2026-12-26")
    private fun point(guide: String, i: Int) = atlas.guide(guide)!!.stops[i]
    private fun at(place: Place, date: String, time: String, id: String, notes: String = "") = Stop(place, date, time, 60, notes, id)

    private val trip = Trip("trip", "Rahima's fiftieth", "2027-04-01", "2027-04-03", 250_000,
        listOf(Traveller("1", "Rahima", "Adult"), Traveller("2", "Karim Uddin", "Adult"), Traveller("3", "Mitu", "Child")), destination = tokyo.place, countryId = "japan",
        days = listOf(DayPlan("2027-04-01"), DayPlan("2027-04-02", title = "Mitu and Karim's day", notes = "Ask Karim Uddin for the keys"), DayPlan("2027-04-03", city = atlas.guide("kyoto")!!.place)),
        stops = listOf(at(point("tokyo", 0), "2027-04-01", "09:00", "a"), at(point("tokyo", 1), "2027-04-01", "11:00", "b", "Meet Karim at the gate").copy(stars = 4, reflection = "Ma cried here"), at(point("kyoto", 0), "2027-04-03", "10:00", "c")),
        bookings = listOf(Booking("Flight", "BG 388 Karim Uddin PNR X7K2PQ", "2027-04-01", "Seat 12A, passport EA0123456", time = "08:10", address = "Uttara, Dhaka")),
        costs = listOf(CostItem("1", "Tickets for Karim", 90_000, "Transport", payerId = "2"), CostItem("2", "Hotel", 40_000, "Stay")),
        memo = "Safe code 4471", ideas = listOf("Karaoke"), comments = listOf(Comment("1", "u", "Karim", "Too early", 0)), kept = mapOf("z" to KeptNote("Bar", reflection = "Secret"))).repaired()
    private val places = trip.candidates(atlas, false)

    private fun astra(answer: String, seen: (JsonObject) -> Unit = {}) = Astra({ today }) { seen(it); Json.parseToJsonElement(answer).jsonObject }
    private fun problem(e: Exception) = assertThrows(AstraProblem::class.java) { runBlocking { Astra({ today }) { throw e }.phrases(false, PhrasesRequest("Japan")) } }

    @Test fun nothingPrivateLeavesThePhone() = runBlocking<Unit> {
        val sent = mutableListOf<String>()
        val api = astra("""{"result":{"reply":"Hello","score":5,"title":"x"}}""") { sent += it.toString() }
        val facts = trip.astraFacts(atlas, emptyMap())
        api.plan(false, trip.planRequest(atlas, places, AstraBrief(), facts))
        api.guide(false, trip.guideRequest(atlas, places, "Make it lighter", facts = facts))
        api.check(true, trip.checkRequest(atlas, places, facts))
        assertEquals(3, sent.size)
        for (text in sent) for (secret in listOf("Rahima", "Karim", "Mitu", "fiftieth", "X7K2PQ", "EA0123456", "Uttara", "12A", "4471", "cried", "Secret", "Too early", "gate"))
            assertFalse("$secret in $text", secret in text)
        assertTrue("BG 388" in sent[1] && "\"paidBdt\":90000" in sent[1] && "\"plannedBdt\":130000" in sent[1])
        // The story is the one thing made from the journal, and only when somebody asks for it.
        val story = trip.recapRequest(atlas, false).trip
        assertEquals("Ma cried here", story.stops.first { it.stars == 4 }.words)
        assertFalse(story.toString().contains("gate"))
    }

    @Test fun codesAndNumbersPeopleTypeStayOnThePhone() {
        fun sent(name: String) = trip.copy(bookings = listOf(Booking("Flight", name, "2027-04-01", ""))).forAstra(atlas, false).bookings.single().name
        for ((typed, secret) in mapOf("BG 388 PNR XKQPLM" to "XKQPLM", "Biman, booking ref: QWERTY" to "QWERTY", "Hotel Sakura +880 1712-345678" to "345678", "Hotel ০১৭১২৩৪৫৬৭৮" to "৩৪৫", "Guide mina@example.com" to "mina", "Pnr xkq7lm" to "xkq7lm"))
            assertFalse(sent(typed), secret in sent(typed))
        for (kept in listOf("BG 388", "Shinkansen Tokyo to Kyoto", "Booking a boat tour", "Hotel Code Shibuya", "Tour on 2027-04-02 09:30", "HAWAII cafe"))
            assertEquals(kept, sent(kept))
    }

    @Test fun namesStayOnThePhoneHoweverTheyAreWritten() {
        val group = trip.copy(name = "Mitu's birthday", travellers = trip.travellers + listOf(Traveller("4", "মিতু", "Child"), Traveller("5", "Me", "Adult"), Traveller("6", "Traveller 6", "Adult")),
            days = trip.days.mapIndexed { i, day -> day.copy(title = listOf("মিতুর জন্মদিন", "Karimer bari", "Traveller's rest for Me")[i]) },
            stops = trip.stops.map { it.copy(reflection = if (it.id == "b") "Karim Uddin and মিতুকে lost the key, PNR X7K2PQ" else it.reflection) })
        val titles = group.forAstra(atlas, true).days.map { it.title }
        assertEquals("জন্মদিন", titles[0]); assertEquals("bari", titles[1]); assertEquals("Traveller's rest for Me", titles[2])
        val asked = group.guideRequest(atlas, places, "Show me less for Karim, his booking X7K2PQ is on 2027-04-01. মিতুর জন্য পার্ক", listOf(AstraTurn("me", "Rahima is tired"), AstraTurn("astra", "Rest, then")))
        assertTrue(asked.instruction, asked.instruction.startsWith("Show me less for one of us"))
        assertTrue(asked.instruction, "2027-04-01" in asked.instruction && "পার্ক" in asked.instruction)
        val told = group.recapRequest(atlas, false).toString()
        assertTrue(told, "lost the key" in told)
        val planned = group.planRequest(atlas, places, AstraBrief(note = "Karim can't walk far, mail karim@example.com")).brief.note
        assertTrue(planned, "can't walk far" in planned)
        for (text in listOf(asked.toString(), told, planned)) for (secret in listOf("Karim", "karim", "Rahima", "Mitu", "মিতু", "X7K2PQ", "birthday")) assertFalse("$secret in $text", secret in text)
        // Numbers in ordinary wishes are no codes.
        for (wish in listOf("Add a booking for 2 rooms", "Move the booking 14:00 to later")) assertEquals(wish, trip.guideRequest(atlas, places, wish).instruction)
    }

    @Test fun oneOddChangeDoesNotCostTheWholeAnswer() = runBlocking<Unit> {
        val said = astra("""{"result":{"reply":"Yes","ops":[{"type":"add_stop","date":"2027-04-01"},{"type":"set_minutes","stop":"a","minutes":"long"},7,{"type":"pack","item":"Umbrella"}]},"left":{"actions":"many"}}""")
            .guide(false, trip.guideRequest(atlas, places, "Rain?"))
        assertEquals(listOf(AstraOp.Pack("Umbrella")), said.result.ops)
        assertNull(said.left)
        val plan = AstraPlan(days = listOf(PlannedDay("2027-04-01", stops = listOf(PlannedStop("tokyo/senso-ji", "09:00", -40)))))
        assertEquals(15, trip.apply(plan, places).after.stops.first { it.id == "a" }.minutes)
    }

    @Test fun requestsHaveTheAgreedShape() = runBlocking<Unit> {
        val said = astra("""{"result":{"title":"Quiet Tokyo","intro":"","days":[],"tips":[],"packing":[]},"left":{"actions":59,"plans":11,"scans":25}}""") { body ->
            assertEquals(setOf("action", "locale", "today", "trip", "brief", "places"), body.keys)
            assertEquals(listOf("plan", "bn", "2026-12-26"), listOf("action", "locale", "today").map(body::valueOfField))
            val first = body.getValue("places").jsonArray.first().jsonObject
            assertEquals("tokyo/senso-ji", first.valueOfField("id"))
            assertEquals("Sensō-ji (bn)", first.valueOfField("name"))
            assertEquals(body.getValue("trip").jsonObject.getValue("days").jsonArray.first().jsonObject.valueOfField("city"), first.valueOfField("city"))
            assertEquals("""{"adults":2,"children":1}""", body.getValue("trip").jsonObject["people"].toString())
        }.plan(true, trip.planRequest(atlas, trip.candidates(atlas, true), AstraBrief()))
        assertEquals(11, said.left?.plans)
        assertEquals("Quiet Tokyo", said.result.title)
    }

    @Test fun answersSurviveWhatThisVersionDoesNotKnow() = runBlocking<Unit> {
        val said = astra("""{"result":{"reply":"Yes","mood":1,"ops":[{"type":"teleport","to":"Mars"},{"type":"pack","item":"Umbrella","new":true},{"type":"todo_booking","kind":"Train","name":"Shinkansen","date":""}],"follow":[]},"left":null}""")
            .guide(false, trip.guideRequest(atlas, places, "Rain?"))
        assertEquals(listOf(AstraOp.Pack("Umbrella"), AstraOp.TodoBooking("Train", "Shinkansen")), said.result.ops)
        assertNull(said.left)
        val about = astra("""{"result":{"about":"A temple","phrase":null,"tips":["Go early"]}}""").place(false, PlaceRequest(PlaceQuestion("Kiyomizu")))
        assertNull(about.result.phrase)
        val bill = astra("""{"result":{"merchant":"","date":"","currency":"","total":null,"category":"Food","items":[],"unclear":"Blurred"}}""").receipt(false, ReceiptRequest(listOf(AstraFile("image/jpeg", "/9j/"))))
        assertNull(bill.result.total)
        val phrases = astra("""{"result":{"language":"Japanese","phrases":[{"for":"Thanks","text":"ありがとう","say":"arigatō"}]}}""").phrases(false, PhrasesRequest("Japan"))
        assertEquals("Thanks", phrases.result.phrases.single().use)
    }

    /** Answers the hosted function gave in December 2026. See docs/astra.md. */
    @Test fun realAnswersAreRead() = runBlocking<Unit> {
        fun saved(name: String) = astra(File("src/test/resources/astra/$name.json").readText())
        val real = Atlas(File("../destinations").listFiles { f -> f.name.endsWith(".json") && f.name !in besideGuides }!!.map { it.readText() }.map(::parseDestination)).guides.flatMap { it.stops }.mapNotNull { it.guide }.toSet()
        for (name in listOf("plan-thai-en", "plan-thai-bn", "plan-nepal-bn")) {
            val plan = saved(name).plan(false, trip.planRequest(atlas, places, AstraBrief())).result
            assertTrue(name, plan.title.isNotEmpty() && plan.days.all { it.title.isNotEmpty() } && plan.days.flatMap { it.stops }.all { it.why.isNotEmpty() })
            assertEquals(name, emptyList<String>(), plan.days.flatMap { it.stops }.map { it.id } - real)
        }
        for (language in listOf("en", "bn")) assertTrue(saved("match-$language").match(false, MatchRequest(AstraBrief(), emptyList())).result.picks.isNotEmpty())
        for ((name, changes) in listOf("guide-lighter-en" to 2, "guide-history-bn" to 2, "guide-visa-en" to 1))
            assertEquals(name, changes, saved(name).guide(false, trip.guideRequest(atlas, places, "x")).result.ops.size)
        for (name in listOf("check-thai-en", "check-nepal-bn")) assertTrue(name, saved(name).check(false, trip.checkRequest(atlas, places)).result.cards.any { it.ops.isNotEmpty() })
        assertEquals("K7QZ4M", saved("import-flight-en").import(false, ImportRequest("x")).result.bookings.last().code)
        assertEquals(9240.0, saved("import-hotel-bn").import(true, ImportRequest("x")).result.costs.single().amount, 0.0)
        for (language in listOf("en", "bn")) {
            assertEquals(1533.0, saved("receipt-$language").receipt(false, ReceiptRequest(emptyList())).result.total!!, 0.0)
            assertEquals("avoid", saved("read-menu-$language").read(false, ReadRequest(to = language)).result.halal!!.level)
            assertEquals(16, saved("phrases-thai-$language").phrases(false, PhrasesRequest("Thailand")).result.phrases.size)
            assertTrue(saved("recap-$language").recap(false, trip.recapRequest(atlas, false)).result.story.isNotEmpty())
        }
        for (name in listOf("place-railay-en", "place-hagia-bn")) assertNotNull(name, saved(name).place(false, PlaceRequest(PlaceQuestion("x"))).result.phrase)
    }

    @Test fun everyFailureHasAName() {
        for (error in AstraError.entries) if (error.code.isNotEmpty()) assertEquals(error, problem(ServiceError(400, error.code)).error)
        assertEquals(AstraError.OFFLINE, problem(IOException()).error)
        assertEquals(AstraError.SIGNED_OUT, problem(SignedOut()).error)
        val limit = problem(serviceError(429, """{"error":"daily_limit","limit":"plans"}"""))
        assertEquals(AstraError.DAILY_LIMIT to "plans", limit.error to limit.limit)
        // The gateway's own answers: no session, no such function, gave up waiting.
        for ((status, error) in mapOf(401 to AstraError.SIGNED_OUT, 404 to AstraError.NOT_CONFIGURED, 504 to AstraError.UNAVAILABLE, 546 to AstraError.UNAVAILABLE))
            assertEquals(error, problem(serviceError(status, """{"code":"SOMETHING","message":"x"}""")).error)
        assertEquals(AstraError.OFFLINE, assertThrows(AstraProblem::class.java) { runBlocking { astra("""{"welcome":"Hotel Wi-Fi"}""").phrases(false, PhrasesRequest("Japan")) } }.error)
        assertEquals(AstraError.UNAVAILABLE, assertThrows(AstraProblem::class.java) { runBlocking { astra("""{"result":{"score":"high"}}""").check(false, trip.checkRequest(atlas, places)) } }.error)
    }

    @Test fun astraMayTakeLongerThanOtherAnswers() = runBlocking<Unit> {
        ServerSocket(0).use { server ->
            thread(isDaemon = true) { repeat(2) { server.accept().use { socket ->
                val reader = socket.getInputStream().bufferedReader()
                var length = 0
                while (true) { val line = reader.readLine(); if (line.isNullOrEmpty()) break; if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt() }
                repeat(length) { reader.read() }
                Thread.sleep(700)
                runCatching { socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".toByteArray()) }
            } } }
            val http = SupabaseHttp("http://127.0.0.1:${server.localPort}", "key")
            assertThrows(IOException::class.java) { runBlocking { http.patient("/x", "POST", null, buildJsonObject {}, 200) } }
            assertEquals(buildJsonObject {}, http.patient("/x", "POST", null, buildJsonObject {}, 5000))
        }
    }

    @Test fun candidatesAreTheCitiesOfTheTripAndWhatIsNear() {
        assertTrue(places.sent.any { it.id == "kyoto/kinkaku-ji" && it.city == "Kyoto" })
        // Nara and Osaka are day trips from Kyoto, and belong to its days.
        assertTrue(places.sent.any { it.id == "nara/nara-park" && it.city == "Kyoto" })
        assertFalse(places.sent.any { it.id.startsWith("coxs-bazar") })
        val cafe = Place("Halal Ramen", "Shinjuku", 35.69, 139.70)
        val more = trip.candidates(atlas, false, listOf(cafe, point("tokyo", 0)))
        assertEquals(places.sent.size + 1, more.sent.size)
        val new = more.sent.single { it.id.startsWith("map/") }
        assertEquals("Tokyo", new.city)
        assertSame(cafe, more[new.id])
        assertNull(more["atlantis"])
        assertEquals(150, trip.candidates(atlas, false, List(300) { Place("Place $it", "", 35.0 + it / 1000.0, 139.0) }).sent.size)
        assertTrue(trip.guideRequest(atlas, places, "x").places.none { it.id == "tokyo/senso-ji" })
    }

    private val plan = AstraPlan("Quiet Tokyo", days = listOf(
        PlannedDay("2027-04-01", "Old town", "Eat in Asakusa", listOf(PlannedStop("tokyo/ueno-park", "09:00", 90, "Blossoms"), PlannedStop("atlantis", "11:00", 60))),
        PlannedDay("2027-04-02", "City", "Wear good shoes", listOf(PlannedStop("tokyo/senso-ji", "10:00", 80, "Before the crowd"))),
        PlannedDay("2031-01-01", stops = listOf(PlannedStop("tokyo/meiji-jingu", "10:00", 60)))), packing = listOf("Umbrella", "umbrella"))

    @Test fun aPlanReplacesTheDaysItCoversAndKeepsWhatPeopleWrote() {
        val change = trip.apply(plan, places)
        val after = change.after
        assertEquals(listOf("tokyo/ueno-park", "tokyo/senso-ji", "kyoto/fushimi-inari", "tokyo/meiji-jingu"), after.stops.map { it.place.guide })
        // The same place is the same stop, on another day.
        assertEquals("a", after.stops[1].id)
        assertEquals("Before the crowd", after.stops[1].why)
        // Somebody wrote about this one, so it only loses its day.
        assertEquals(trip.stops.first { it.id == "b" }.copy(date = "", time = ""), after.stops.last())
        assertEquals(listOf("Old town", "Mitu and Karim's day", ""), after.days.map { it.title })
        assertEquals(listOf("Umbrella"), change.packing)
        assertEquals(listOf("2027-04-01", "2027-04-02", ""), change.days.map { it.date })
        assertEquals("Ueno Park", change.days[0].added.single().place.name)
        assertEquals("Eat in Asakusa", change.days[0].note)
        assertEquals("2027-04-01", change.days[1].moved.single().before.date)
        assertNull(change.days[1].title)
        assertEquals("City", trip.apply(plan, places, newWords = true).after.days[1].title)
        // Planning again doesn't pile up the stops of the first plan.
        assertEquals(1, change.after.apply(AstraPlan(days = plan.days.drop(1)), places).after.stops.count { it.date == "2027-04-02" })
        assertEquals(0, change.after.apply(AstraPlan(days = listOf(PlannedDay("2027-04-01"))), places).after.stops.count { it.place.guide == "tokyo/ueno-park" })
        assertTrue(trip.apply(AstraPlan(), places).isEmpty)
    }

    @Test fun operationsShowBeforeAndAfterAndCanBeTakenBack() {
        val change = trip.apply(listOf(
            AstraOp.MoveStop("a", "2027-04-01", "11:00"), AstraOp.MoveStop("b", "2027-04-01", "09:00"), AstraOp.SetMinutes("c", 9000), AstraOp.Day("2027-04-02", note = "Rest"),
            AstraOp.AddStop("tokyo/shibuya-crossing", "2027-04-02", "18:00", 60, "Lights"), AstraOp.AddStop("tokyo/senso-ji", "2027-04-02"), AstraOp.AddStop("tokyo/ueno-park", "2031-01-01"),
            AstraOp.RemoveStop("nobody"), AstraOp.Pack("Umbrella"), AstraOp.Idea("Karaoke"), AstraOp.Idea("Onsen"), AstraOp.TodoBooking("Train", "Tokyo to Kyoto", "2027-04-03")), places)
        assertEquals(listOf("b", "a"), change.after.stops.filter { it.date == "2027-04-01" }.map { it.id })
        assertEquals(setOf("a", "b"), change.days[0].moved.map { it.after.id }.toSet())
        assertEquals("Shibuya Crossing", change.days[1].added.single().place.name)
        assertEquals("Mitu and Karim's day" to "Rest", change.after.days[1].title to change.after.days[1].notes)
        assertEquals(600, change.days[2].changed.single().after.minutes)
        assertEquals(listOf("Onsen"), change.ideas)
        assertEquals("Train", change.toBook.single().kind)
        assertEquals(trip, change.before)

        // Somebody else edits before and after it is accepted. Both edits outlive taking Astra's change back.
        val meanwhile = trip.copy(budgetBdt = 300_000)
        val accepted = meanwhile.saving(change.before, change.after)
        assertEquals(300_000L, accepted.budgetBdt)
        assertEquals(4, accepted.stops.size)
        assertEquals("Ma cried here", accepted.stops.first { it.id == "b" }.reflection)
        val back = accepted.copy(memo = "New").undo(change.before, change.after)
        assertEquals(trip.stops, back.stops)
        assertEquals(listOf(300_000L, "New"), listOf(back.budgetBdt, back.memo))

        val gone = trip.apply(listOf(AstraOp.RemoveStop("a")), places)
        assertEquals("a", gone.days.single().removed.single().id)
        assertTrue(trip.apply(emptyList(), places).isEmpty)
    }

    @Test fun aMatchCarriesTheReviewedRuleAndTheResultsOnly() {
        fun files(folder: String) = File("../$folder").listFiles { f -> f.name.endsWith(".json") && f.name !in besideGuides }!!.map { it.readText() }
        val world = Atlas(File("../destinations").listFiles { f -> f.name.endsWith(".json") && f.name !in besideGuides }!!.map { it.readText() }.map(::parseDestination))
        val rules = CountryCatalog(files("countries").map(::parseCountry))
        val wish = Wish("2027-02-09", "2027-02-14", adults = 4, budget = 250_000, themes = listOf("beach"))
        val sent = wish.matchRequest(suggest(wish, world, rules::get, emptyMap(), today, mapOf("USD" to BigDecimal(120))), false)
        assertEquals(12, sent.options.size)
        val thailand = sent.options.find { it.id == "thailand" }
        if (thailand != null) assertTrue(thailand.visa.startsWith(rules.get("thailand")!!.visa.headline))
        assertTrue(sent.options.all { it.answer in setOf("yes", "check", "no", "unknown") })
        assertEquals(listOf("beach"), sent.brief.interests)
        assertTrue("250000 taka" in sent.brief.note)
    }

    @Test fun factsComeFromTheAppsOwnRecords() {
        val climate = mapOf("tokyo" to MonthlyWeather(listOf(35.0, 139.0), List(12) { 18 }, List(12) { 9 }, List(12) { 7 }))
        val facts = trip.astraFacts(atlas, climate, Forecast(java.time.ZoneId.of("Asia/Tokyo"), listOf(ForecastDay("2027-04-02", 8, 15, 80), ForecastDay("2027-04-09", 8, 15, 80))))
        assertTrue(facts.season, facts.season.startsWith("Tokyo in April: good season. Usually 9 to 18 °C with 7 days of rain in the month."))
        assertEquals("2027-04-02 8 to 15 °C, rain 80%", facts.weather)
    }
}
