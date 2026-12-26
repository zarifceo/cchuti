package app.chhuti.logic

import app.chhuti.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLDecoder

/** Links to sellers, what a trip still has to book, and hotels from the map. */
class BookingTest {
    private val atlas = Atlas(File("../destinations").listFiles()!!.filter { it.extension == "json" && it.name != "credits.json" }
        .map { Json { ignoreUnknownKeys = true }.decodeFromString(DestinationFile.serializer(), it.readText()) })
    private val rules = File("../countries").listFiles()!!.filter { it.extension == "json" }.map { parseCountry(it.readText()) }.associateBy { it.id }
    private val sell = Bookings()
    private fun spot(id: String) = atlas.spot(atlas.guide(id)!!.place)
    private fun params(url: String): List<Pair<String, String>> = URI(url).rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }
        .map { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
    private fun List<Offer>.of(id: String) = single { it.partner.id == id }
    private fun flight(to: String = "bangkok", back: String? = "2027-03-17", adults: Int = 2, children: Int = 0, ages: List<Int> = emptyList()) =
        BookingQuery(spot(to), atlas.homeSpot(), "2027-03-10", back, adults, children, ages)

    private fun trip(start: String, end: String, vararg cities: Pair<String, Int>, by: String = "", people: List<Traveller> = List(2) { Traveller("$it", "T$it", "Adult") }): Trip {
        var next = Trip("t", "Trip", start, end, 0, people).repaired()
        var from = 0
        cities.forEachIndexed { i, (id, length) ->
            next = next.assignCity(from, from + length - 1, atlas.guide(id)!!.place, if (i == 0) "" else by)
            from += length
        }
        return next.copy(destination = atlas.guide(cities.first().first)!!.place)
    }
    private fun Trip.all() = needs(atlas) { rules[it] }

    @Test fun flightLinksCarryRouteDatesAndPeople() {
        val offers = sell.offers(Need.FLIGHT, flight(children = 2, ages = listOf(8, 1)))
        assertEquals("https://www.kayak.com/flights/DAC-BKK/2027-03-10/2027-03-17/2adults/children-8-1L", offers.of("kayak").url)
        assertEquals("https://gozayaan.com/flight/list?adult=2&child=1&child_age=8&infant=1&cabin_class=Economy&trips=DAC,airport,BKK,airport,2027-03-10,BKK,airport,DAC,airport,2027-03-17", offers.of("gozayaan").url)
        val google = params(offers.of("google-flights").url).single()
        assertEquals("q" to "Flights from DAC to BKK on 2027-03-10 returning 2027-03-17 2 adults 2 children", google)
        assertEquals(Proof.REPORTED, offers.of("google-flights").proof)
        assertEquals("https://www.trip.com/flights/dhaka-to-bangkok/airfares-dac-bkk/", offers.of("trip").url)
        assertEquals(setOf(Carry.ROUTE), offers.of("trip").carries)
        val share = params(offers.of("sharetrip").url)
        assertEquals(listOf("2027-03-10", "2027-03-17"), share.filter { it.first == "depart" }.map { it.second })
        assertTrue(share.containsAll(listOf("tripType" to "Return", "child" to "1", "child2To5Count" to "0", "child6To12Count" to "1", "infant" to "1", "originCity" to "Dhaka", "destinationAirport" to "Bangkok (BKK)")))
        for (id in listOf("kayak", "gozayaan", "sharetrip")) assertEquals(Carry.entries.toSet() - Carry.PLACE - Carry.COUNTRY, offers.of(id).carries)
        // Filled-in links come first, and nobody claims anything for a plain page.
        assertEquals(offers.map { it.carries.size }.sortedDescending(), offers.map { it.carries.size })
        assertEquals(Proof.PAGE, offers.of("skyscanner").proof)
    }

    @Test fun oneWayAndTeenagers() {
        val offers = sell.offers(Need.FLIGHT, flight(back = null, adults = 1, children = 2, ages = listOf(13, 4)))
        assertEquals("https://www.kayak.com/flights/DAC-BKK/2027-03-10/1adults/children-13-4", offers.of("kayak").url)
        val zayaan = params(offers.of("gozayaan").url).toMap()
        assertEquals(listOf("2", "1", "4", "DAC,airport,BKK,airport,2027-03-10"), listOf("adult", "child", "child_age", "trips").map { zayaan[it] })
        assertTrue(params(offers.of("google-flights").url).single().second.contains("on 2027-03-10 one way"))
        assertEquals("OneWay", params(offers.of("sharetrip").url).toMap()["tripType"])
    }

    @Test fun missingAgesAreNeverInvented() {
        for (ages in listOf(emptyList(), listOf(8), listOf(8, 40))) {
            val offers = sell.offers(Need.FLIGHT, flight(children = 2, ages = ages))
            assertFalse(offers.of("kayak").url.contains("children"))
            assertEquals("0", params(offers.of("gozayaan").url).toMap()["child"])
            for (id in listOf("kayak", "gozayaan", "sharetrip")) assertFalse(id, Carry.CHILDREN in offers.of(id).carries)
        }
        val stay = sell.offers(Need.STAY, BookingQuery(spot("krabi"), start = "2027-03-10", end = "2027-03-13", adults = 3, children = 2, childAges = listOf(9, 3))).of("booking")
        assertEquals(listOf("9", "3"), params(stay.url).filter { it.first == "age" }.map { it.second })
        assertFalse(Carry.CHILDREN in stay.carries)
    }

    @Test fun groupsTooLargeForASiteAreNotCutShort() {
        val offers = sell.offers(Need.FLIGHT, flight(adults = 12))
        assertEquals("https://www.kayak.com/flights/DAC-BKK/2027-03-10/2027-03-17", offers.of("kayak").url)
        for (id in listOf("kayak", "google-flights", "gozayaan", "sharetrip")) assertEquals(id, setOf(Carry.ROUTE, Carry.DATES), offers.of(id).carries)
        assertEquals("1", params(offers.of("gozayaan").url).toMap()["adult"])
    }

    @Test fun missingOrWrongFactsOpenThePlainPage() {
        val nowhere = Spot("Nauru", null, "", null, null, -0.53, 166.93)
        for (query in listOf(BookingQuery(nowhere), BookingQuery(nowhere, atlas.homeSpot(), "soon", "later"), flight().copy(start = "2027-02-30"))) {
            for (need in Need.entries) for (offer in sell.offers(need, query)) {
                URI(offer.url)
                assertFalse(offer.url, Regex("null|soon|later|02-30").containsMatchIn(offer.url))
                assertFalse(offer.url, Carry.DATES in offer.carries)
            }
            assertEquals("https://www.kayak.com/flights", sell.offers(Need.FLIGHT, query).of("kayak").url)
        }
        assertEquals("https://www.kayak.com/flights", sell.offers(Need.FLIGHT, flight().copy(from = null)).of("kayak").url)
        // A way back before the way out is ignored.
        assertFalse(sell.offers(Need.FLIGHT, flight(back = "2027-03-01")).any { "2027-03-01" in it.url })
        val noNight = sell.offers(Need.STAY, BookingQuery(spot("krabi"), start = "2027-03-10", end = "2027-03-10")).of("booking")
        assertFalse("checkin" in noNight.url || Carry.DATES in noNight.carries)
    }

    @Test fun namesAreEncoded() {
        val odd = Spot("Old Town & Bay/№1 ?a=b#c", null, "Côte d'Ivoire", null, null, 5.3, -4.0)
        val query = BookingQuery(odd, spot("bangkok"), "2027-03-10", "2027-03-12", 2)
        assertEquals("Old Town & Bay/№1 ?a=b#c, Côte d'Ivoire", params(sell.offers(Need.STAY, query).of("booking").url).first().second)
        val air = URI(sell.offers(Need.STAY, query).of("airbnb").url)
        assertEquals("/s/Old Town & Bay/№1 ?a=b#c, Côte d'Ivoire/homes", air.path)
        assertFalse("+" in air.rawPath)
        assertEquals("https://www.rome2rio.com/s/Bangkok/Old-Town-Bay-1-a-b-c", sell.offers(Need.TRAIN_BUS, query).of("rome2rio").url)
        val bangla = BookingQuery(odd.copy(name = "নীলগিরি"), spot("dhaka"))
        assertEquals("https://www.rome2rio.com/", sell.offers(Need.TRAIN_BUS, bangla).of("rome2rio").url)
        val uber = params(sell.offers(Need.TRANSFER, BookingQuery(spot("coxs-bazar"))).of("uber").url).single()
        assertEquals("Cox's Bazar", Json.parseToJsonElement(uber.second).jsonObject.getValue("addressLine1").jsonPrimitive.content)
    }

    @Test fun staysFindTheCityPage() {
        val offers = sell.offers(Need.STAY, BookingQuery(spot("krabi"), start = "2027-03-10", end = "2027-03-13", adults = 3, children = 1))
        assertEquals("https://www.booking.com/searchresults.html?ss=Krabi%2C+Thailand&checkin=2027-03-10&checkout=2027-03-13&group_adults=3&no_rooms=2&group_children=1", offers.of("booking").url)
        assertEquals("https://www.airbnb.com/s/Krabi%2C%20Thailand/homes?checkin=2027-03-10&checkout=2027-03-13&adults=3&children=1", offers.of("airbnb").url)
        assertEquals("https://www.agoda.com/city/krabi-th.html", offers.of("agoda").url)
        assertEquals("https://www.hostelworld.com/hostels/asia/thailand/krabi/", offers.of("hostelworld").url)
        fun hostels(id: String) = sell.offers(Need.STAY, BookingQuery(spot(id))).find { it.partner.id == "hostelworld" }?.url
        assertEquals("https://www.hostelworld.com/hostels/africa/morocco/marrakech/", hostels("marrakesh"))
        // Their Bali address leads to Paris, and Makkah has no page.
        assertEquals("https://www.hostelworld.com/", hostels("bali"))
        assertEquals("https://www.hostelworld.com/", hostels("makkah"))
        assertNull(hostels("sajek"))
    }

    @Test fun localPartnersStayLocal() {
        val home = BookingQuery(spot("coxs-bazar"), atlas.homeSpot(), "2027-01-20", "2027-01-23", 2, 1, listOf(1))
        val bus = sell.offers(Need.TRAIN_BUS, home)
        assertEquals("https://www.shohoz.com/bus-tickets/booking/bus/search?fromcity=Dhaka&tocity=Cox%27s+Bazar&doj=20-Jan-2027&dor=", bus.of("shohoz").url)
        assertEquals(setOf("shohoz", "railway", "rome2rio"), bus.map { it.partner.id }.toSet())
        assertEquals("https://secure.flynovoair.com/bookings/flight_selection.aspx?DC=DAC&AC=CXB&TT=RT&PA=2&AM=2027-01&AD=20&RM=2027-01&RD=23&PC=&PI=1&CD=", sell.offers(Need.FLIGHT, home).of("novoair").url)
        assertFalse(sell.offers(Need.STAY, home).any { it.partner.id == "halalbooking" })
        assertTrue(sell.offers(Need.ESIM, home).isEmpty())

        val leg = BookingQuery(spot("krabi"), spot("bangkok"), "2027-03-10")
        assertEquals("https://12go.asia/en/travel/bangkok/krabi", sell.offers(Need.TRAIN_BUS, leg).of("12go").url)
        assertFalse(sell.offers(Need.TRAIN_BUS, leg).any { it.partner.id in setOf("shohoz", "railway") })
        // No Bangladeshi seller for a flight that never touches Bangladesh.
        assertFalse(sell.offers(Need.FLIGHT, leg).any { it.partner.id in setOf("gozayaan", "sharetrip", "biman", "us-bangla", "novoair") })
        val paris = BookingQuery(spot("paris"), spot("rome"), "2027-03-10")
        assertFalse(sell.offers(Need.TRAIN_BUS, paris).any { it.partner.id == "12go" })
        assertFalse(sell.offers(Need.ACTIVITY, paris).any { it.partner.id == "klook" })
        assertEquals("https://www.klook.com/japan-rail/", sell.offers(Need.TRAIN_BUS, BookingQuery(spot("kyoto"), spot("tokyo"))).of("klook").url)
    }

    @Test fun simCardsKnowTheCountry() {
        fun sim(id: String, partner: String) = sell.offers(Need.ESIM, BookingQuery(spot(id))).of(partner).url
        assertEquals("https://www.airalo.com/united-arab-emirates-esim", sim("dubai", "airalo"))
        assertEquals("https://www.airalo.com/turkey-esim", sim("istanbul", "airalo"))
        assertEquals("https://esim.holafly.com/esim-arab-emirates/", sim("dubai", "holafly"))
        assertEquals("https://esim.holafly.com/esim-usa/", sim("new-york", "holafly"))
        assertEquals("https://esim.holafly.com/", sim("paro", "holafly"))
    }

    @Test fun affiliateIdsAreOnlyAddedWhereDocumented() {
        val own = Bookings(mapOf("booking" to "123456", "getyourguide" to "ABC123", "viator" to "P00012345,42383", "agoda" to "x&y=1", "kayak" to "999", "12go" to "5"))
        val stay = BookingQuery(spot("krabi"), start = "2027-03-10", end = "2027-03-13")
        assertTrue(own.offers(Need.STAY, stay).of("booking").url.endsWith("&aid=123456"))
        assertFalse("cid" in own.offers(Need.STAY, stay).of("agoda").url)
        assertEquals("https://www.getyourguide.com/s?q=Krabi&partner_id=ABC123", own.offers(Need.ACTIVITY, stay).of("getyourguide").url)
        assertEquals("https://www.viator.com/?pid=P00012345&mcid=42383&medium=link", own.offers(Need.ACTIVITY, stay).of("viator").url)
        assertEquals(sell.offers(Need.FLIGHT, flight()).of("kayak"), own.offers(Need.FLIGHT, flight()).of("kayak"))
        assertFalse(Need.entries.any { need -> sell.offers(need, stay).any { Regex("aid=|cid=|partner_id=|pid=").containsMatchIn(it.url) } })
    }

    @Test fun everyGuideAndPartnerGivesGoodLinks() {
        assertEquals(sell.partners.size, sell.partners.map { it.id }.toSet().size)
        for (guide in atlas.guides) for (need in Need.entries) {
            val query = BookingQuery(atlas.spot(guide.place), atlas.homeSpot(), "2027-03-10", "2027-03-14", 2, 1, listOf(7))
            for (offer in sell.offers(need, query)) {
                val uri = URI(offer.url)
                assertEquals("https", uri.scheme)
                assertTrue(offer.url, offer.partner.prefills.containsAll(offer.carries))
                assertFalse(offer.url, "null" in offer.url || " " in offer.url)
            }
            if (guide.country != "bangladesh") assertTrue("${guide.id} $need", sell.offers(need, query).isNotEmpty())
        }
    }

    @Test fun citiesFindAnAirport() {
        assertEquals("KBV", spot("krabi").airport)
        assertEquals(listOf("DEL", "CMB", "ZYL", "CGP", "BZL"), listOf("agra", "ella", "sreemangal", "sajek", "kuakata").map { spot(it).airport })
        val vienna = atlas.spot(Place("Vienna", "Austria", 48.2082, 16.3738))
        assertEquals(listOf("VIE", "AT", "Austria"), listOf(vienna.airport, vienna.country, vienna.countryName))
        assertEquals("NRT", atlas.spot(Place("Yokohama", "Kanagawa, Japan", 35.4437, 139.6380, "japan")).airport)
        assertNull(atlas.spot(Place("Point Nemo", "", -48.9, -123.4)).airport)
        assertEquals("DAC", atlas.homeSpot("XXX").airport)
    }

    @Test fun aTripAbroadListsEverythingInOrder() {
        val trip = trip("2027-03-10", "2027-03-16", "bangkok" to 3, "krabi" to 4, by = "Train")
        val needs = trip.all()
        assertEquals(listOf("out", "transfer", "stay:bangkok:1", "leg:bangkok-krabi:1", "stay:krabi:1", "back", "esim:TH"), needs.map { it.id })
        assertEquals(listOf("2027-03-10", "2027-03-13"), needs[2].let { listOf(it.date, it.until) })
        assertEquals(listOf("2027-03-13", "2027-03-16"), needs[4].let { listOf(it.date, it.until) })
        assertEquals(Need.TRAIN_BUS to "Train", needs[3].let { it.need to it.mode })
        assertEquals("2027-03-13", needs[3].date)
        // Two airports: two single tickets, not a return to the wrong one.
        assertFalse(needs[0].roundTrip)
        assertNull(needs[0].query.end)
        assertEquals("KBV", needs[5].query.from?.airport)
        assertEquals("2027-01-27", needs[0].bookBy)
        assertTrue(needs.none { it.booked != null || it.required })
        // The same trip on other dates has the same ids.
        assertEquals(needs.map { it.id }, trip.movedTo("2027-05-10", "2027-05-16").all().map { it.id })
        val there = trip("2027-03-10", "2027-03-14", "bangkok" to 5).all().first()
        assertTrue(there.roundTrip)
        assertEquals("2027-03-14", there.query.end)
    }

    @Test fun tripsAtHomeGoByRoad() {
        val needs = trip("2027-01-20", "2027-01-23", "coxs-bazar" to 4).all()
        assertEquals(listOf("out", "stay:coxs-bazar:1", "back"), needs.map { it.id })
        assertEquals(Need.TRAIN_BUS to listOf(Need.FLIGHT), needs[0].let { it.need to it.also })
        // The first day in Dhaka is at home: no bed, and the journey starts when the group leaves.
        val later = trip("2027-01-20", "2027-01-23", "dhaka" to 1, "sylhet" to 3).all()
        assertEquals(listOf("leg:dhaka-sylhet:1", "stay:sylhet:1", "back"), later.map { it.id })
        assertEquals("2027-01-21", later[0].date)
        assertTrue(trip("2027-01-20", "2027-01-20", "coxs-bazar" to 1).all().none { it.need == Need.STAY })
        assertTrue(Trip("t", "", "2027-01-20", "2027-01-23", 0, emptyList()).repaired().all().isEmpty())
    }

    @Test fun insuranceFollowsTheRules() {
        val schengen = trip("2027-04-01", "2027-04-07", "paris" to 7).all().single { it.need == Need.INSURANCE }
        assertTrue(schengen.required)
        assertEquals(listOf("2027-04-01", "2027-04-07", "2027-02-15"), listOf(schengen.date, schengen.until, schengen.bookBy))
        val dubai = trip("2027-04-01", "2027-04-04", "dubai" to 4).all().single { it.need == Need.INSURANCE }
        assertTrue(dubai.required && dubai.rule!!.contains("insurance"))
        assertTrue(dubai.bookBy < "2027-04-01")
        // Indonesia's page doesn't confirm it.
        assertFalse(trip("2027-04-01", "2027-04-04", "bali" to 4).all().single { it.need == Need.INSURANCE }.required)
        assertTrue(trip("2027-04-01", "2027-04-04", "singapore" to 4).all().none { it.need == Need.INSURANCE })
        val others = listOf(Traveller("1", "A", "Adult", passport = ""))
        assertTrue(trip("2027-04-01", "2027-04-07", "paris" to 7, people = others).all().none { it.need == Need.INSURANCE })
    }

    @Test fun reservationsCoverWhatTheyAreFor() {
        val trip = trip("2027-03-10", "2027-03-16", "bangkok" to 3, "krabi" to 4)
        fun with(vararg bookings: Booking) = trip.copy(bookings = bookings.toList()).repaired()
        fun Trip.done() = all().filter { it.booked != null }.map { it.id }
        assertEquals(listOf("out"), with(Booking("Flight", "BG 388", "2027-03-09", "")).done())
        assertEquals(listOf("back"), with(Booking("Flight", "BG 389", "2027-03-17", "")).done())
        assertEquals(listOf("leg:bangkok-krabi:1"), with(Booking("Flight", "FD 3227", "2027-03-13", "")).done())
        assertEquals(emptyList<String>(), with(Booking("Flight", "Other", "2027-06-01", ""), Booking("Other", "Dinner", "2027-03-10", "")).done())
        assertEquals(listOf("transfer", "esim:TH"), with(Booking("Other", "Airalo eSIM", "2027-03-01", ""), Booking("Other", "Taxi from the airport", "2027-03-10", "")).done())
        // One hotel covers one stay, and a late check-in leaves the nights before open.
        assertEquals(listOf("stay:krabi:1"), with(Booking("Stay", "Hotel", "2027-03-13", "")).done())
        val gap = with(Booking("Stay", "Hotel", "2027-03-12", "")).all().single { it.id == "stay:bangkok:1" }
        assertNull(gap.booked)
        assertEquals(listOf("2027-03-10", "2027-03-12", "2027-03-12"), listOf(gap.date, gap.until, gap.query.end))
    }

    @Test fun bookingMarksItOnce() {
        val trip = trip("2027-03-10", "2027-03-14", "bangkok" to 5)
        val out = trip.all().first()
        val done = trip.book(out, BookingDetails(" BG 388 ", time = "10:30", details = "PNR in my mail", back = "2027-03-15")).repaired()
        assertEquals(listOf("BG 388", "BG 388"), done.bookings.map { it.name })
        assertEquals(listOf("2027-03-10", "2027-03-15"), done.bookings.map { it.date })
        assertEquals(setOf("out", "back"), done.all().filter { it.booked != null }.map { it.id }.toSet())
        assertEquals(done.all().size - 2, done.toBook(atlas) { rules[it] }.size)
        // Noting it again changes it, and an unusable date or time falls back.
        val again = done.book(out, BookingDetails("", date = "31.3.", time = "25:00"))
        assertEquals(2, again.bookings.size)
        assertEquals(Booking("Flight", "Bangkok", "2027-03-10", "", out.let { "need:out@2027-03-10" }), again.bookings.last())
        val sim = trip.all().last()
        assertEquals("esim:TH", sim.id)
        assertEquals(sim.id, trip.book(sim, BookingDetails("Plan")).all().single { it.booked != null }.id)
        // The reservation keeps its date when the trip moves, so the new date is open again.
        assertNull(done.movedTo("2027-05-10", "2027-05-14").all().first().booked)
    }

    @Test fun townsBetweenGuidesFlyFromTheNearestAirport() {
        fun near(name: String, lat: Double, lon: Double) = atlas.spot(Place(name, "$name, Bangladesh", lat, lon, "bangladesh")).airport
        assertEquals(listOf("DAC", "DAC", "BZL"), listOf(near("Cumilla", 23.4607, 91.1809), near("Mymensingh", 24.7471, 90.4203), near("Patuakhali", 22.3596, 90.3299)))
    }

    @Test fun everyHomeAirportHasTheSameSellers() {
        fun sellers(from: Place) = sell.offers(Need.FLIGHT, BookingQuery(spot("bangkok"), atlas.spot(from), "2027-03-10")).map { it.partner.id }.toSet()
        val dhaka = sellers(homeAirports.getValue("DAC"))
        assertTrue("gozayaan" in dhaka && "biman" in dhaka)
        for ((code, place) in homeAirports) { assertEquals(code, dhaka, sellers(place)); assertEquals(listOf(code, "BD"), atlas.spot(place).let { listOf(it.airport, it.country) }) }
    }

    @Test fun notingAgainAfterASmallMoveKeepsOneBooking() {
        val trip = trip("2027-03-10", "2027-03-14", "bangkok" to 5)
        val noted = trip.book(trip.all().first(), BookingDetails("BG 388", back = "2027-03-14"))
        // A day later the evening flight still fits, so this is the same flight noted again.
        val moved = noted.movedTo("2027-03-11", "2027-03-15")
        val out = moved.all().first()
        assertEquals("BG 388", out.booked?.name)
        val again = moved.book(out, BookingDetails("BG 390", back = "2027-03-15"))
        assertEquals(listOf("BG 390"), again.bookings.filter { it.id.startsWith("need:out@") }.map { it.name })
        assertEquals(noted.bookings.first().id, again.bookings.first { it.name == "BG 390" }.id)
    }

    @Test fun insuranceQuotesTheCountryThatAsks() {
        // Schengen asks for cover without words of ours, and Türkiye's words are about Türkiye.
        val route = trip("2027-04-01", "2027-04-08", "paris" to 4, "istanbul" to 4, by = "Flight").all().single { it.need == Need.INSURANCE }
        assertEquals("FR", route.query.to.country); assertNull(route.rule); assertTrue(route.required)
        // Indonesia's rule isn't confirmed, so the one that is comes first.
        val gulf = trip("2027-04-01", "2027-04-08", "bali" to 4, "dubai" to 4, by = "Flight").all().single { it.need == Need.INSURANCE }
        assertEquals("AE", gulf.query.to.country); assertEquals(rules.getValue("uae").documents.first { it.id == "insurance" }.text, gulf.rule)
    }

    @Test fun whatIsOverIsNotOpen() {
        val needs = trip("2027-03-10", "2027-03-14", "bangkok" to 5).all()
        fun open(day: String) = needs.filter { it.open(day) }.map { it.id }
        assertEquals(needs.map { it.id }, open("2027-03-10"))
        assertEquals(listOf("stay:bangkok:1", "back"), open("2027-03-12"))
        assertEquals(listOf("back"), open("2027-03-14"))
        assertEquals(emptyList<String>(), open("2027-03-15"))
    }

    @Test fun theMapCannotOpenAnythingButTheWeb() = runBlocking {
        val bad = listOf("javascript:alert(1)", "JavaScript://example.com/%0aalert(1)", "intent://example.com#Intent;scheme=https;end", "market://details?id=x", "file:///sdcard/a.html", "content://a.b/c", "tel:+123456", "data:text/html,x", "example.com javascript:x", "")
        for (site in bad) {
            val answer = buildJsonObject { putJsonArray("elements") { addJsonObject { put("type", "node"); put("id", 1); put("lat", 8.0631); put("lon", 98.9161); putJsonObject("tags") { put("name", "Trap"); put("tourism", "hotel"); put("website", site); put("phone", "*#06#;+66 75 000 000"); put("stars", "99999999999") } } } }
            val hotel = hotelsNear(HotelRequest(atlas.guide("krabi")!!.place)) { answer }.single()
            assertNull(site, hotel.website); assertNull(hotel.phone)
        }
        for (odd in listOf("{}", """{"elements":null}""", """{"elements":{}}""", """{"elements":[],"remark":"runtime error"}""")) assertThrows(IOException::class.java) { runBlocking { hotelsNear(HotelRequest(atlas.guide("krabi")!!.place)) { Json.parseToJsonElement(odd).jsonObject } } }
        assertTrue(hotelsNear(HotelRequest(atlas.guide("krabi")!!.place)) { Json.parseToJsonElement("""{"elements":[]}""").jsonObject }.isEmpty())
    }

    @Test fun hotelsComeFromTheMapAsRecorded() = runBlocking {
        val center = atlas.guide("krabi")!!.place
        val request = HotelRequest(center.copy(name = "PRIVATE"), 3000)
        assertTrue(request.query().contains("around:3000,8.0630,98.9160") && !request.query().contains("PRIVATE"))
        assertThrows(IllegalArgumentException::class.java) { HotelRequest(center, 99) }
        fun answer(text: String): Fetch = { Json.parseToJsonElement(text).jsonObject }
        val found = hotelsNear(HotelRequest(center), answer("""{"elements":[
            {"type":"node","id":1,"lat":8.0631,"lon":98.9161,"tags":{"name":"ใกล้","tourism":"guest_house","website":"javascript:alert(1)","phone":"call me"}},
            {"type":"way","id":2,"center":{"lat":8.07,"lon":98.92},"tags":{"name":"โรงแรม","name:en":"Bay & Palm","tourism":"hotel","stars":"4S","website":"www.example.com/rooms","contact:phone":"+66 75 000 000; +66 1","diet:halal":"yes","wheelchair":"yes"}},
            {"type":"node","id":3,"lat":8.0701,"lon":98.9201,"tags":{"name":"Bay & Palm","tourism":"hotel"}},
            {"type":"node","id":4,"lat":9.5,"lon":98.9,"tags":{"name":"Far","tourism":"hotel"}},
            {"type":"node","id":5,"lat":8.064,"lon":98.916,"tags":{"tourism":"hotel"}},
            {"type":"node","id":6,"lat":"x","lon":98.916,"tags":{"name":"Broken"}}, 7]}"""))
        assertEquals(listOf("Bay & Palm", "ใกล้"), found.map { it.place.name })
        val hotel = found.first()
        assertEquals(listOf(4, "https://www.example.com/rooms", "+66 75 000 000", true, true), listOf(hotel.stars, hotel.website, hotel.phone, hotel.halal, hotel.stepFree))
        assertEquals(listOf(null, null, null), found.last().let { listOf(it.stars, it.website, it.phone) })
        val link = sell.hotel(hotel, BookingQuery(spot("krabi"), start = "2027-03-10", end = "2027-03-13"))
        assertEquals("ss" to "Bay & Palm, Krabi", params(link.url).first())
        assertThrows(IOException::class.java) { runBlocking { hotelsNear(HotelRequest(center), answer("""{"remark":"timeout","elements":[]}""")) } }
        Unit
    }

    @Test fun wordsExistInBothLanguages() {
        fun strings(folder: String) = Regex("name=\"(\\w+)\"").findAll(File("src/main/res/$folder/book.xml").readText()).map { it.groupValues[1] }.toList()
        assertEquals(strings("values"), strings("values-bn"))
        assertEquals(strings("values").size, strings("values").toSet().size)
        for (need in Need.entries) assertTrue("book_need_${need.name.lowercase()}" in strings("values"))
        for (carry in Carry.entries) assertTrue("book_carry_${carry.name.lowercase()}" in strings("values"))
    }
}
