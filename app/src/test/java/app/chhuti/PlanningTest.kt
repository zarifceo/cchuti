package app.chhuti

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PlanningTest {
    private val party = List(3) { Traveller("$it","Traveller $it","Adult") }
    private val base = Trip("a","Our holiday","2027-04-01","2027-04-03",250000,party)
        .onDates("2027-04-01","2027-04-03")

    @Test fun routeImprovesWithoutMovingFirstStopOrChangingTimeSlots() {
        val stops = listOf(0.0,3.0,1.0,2.0).mapIndexed { i, x ->
            Stop(Place("Stop $i","",0.0,x),base.startDate,"${10+i}:00")
        }
        val next = stops.shorterRoute()
        assertEquals(stops.first(),next.first())
        assertEquals(stops.map { it.time },next.map { it.time })
        assertEquals(listOf(0.0,1.0,2.0,3.0), next.map { it.place.lon })
        assertTrue(next.km() < stops.km())
        assertEquals(111.2,stops[0].place.distance(stops[2].place),0.2)
    }

    @Test fun allGuidesFitOneDayAndCanBeRescheduled() {
        for (guide in guides) {
            val trip = base.onDates(base.startDate,base.startDate).withGuide(guide)
            assertEquals(guide.highlights,trip.stops.map { it.place })
            val moved = trip.onDates("2027-05-01","2027-05-02")
            assertTrue(moved.stops.all { it.date.isEmpty() && it.time.isEmpty() })
            val scheduled = moved.putStop(moved.stops.last().copy(date = moved.endDate,time = "11:30"))
            assertEquals(1,scheduled.stops.count { it.date == moved.endDate })
            assertEquals(guide.highlights.size,scheduled.stops.size)
        }
    }

    @Test fun exactTakaSettlementDoesNotSplitUnassignedMoney() {
        val trip = base.copy(costs = listOf(CostItem("1","Hotel",101,"Stay","2"),CostItem("2","Taxi",42,"Transport")))
        assertEquals(listOf(Transfer(party[0],party[2],34),Transfer(party[1],party[2],34)),trip.settlements())
        assertTrue("Traveller 0 pays Traveller 2 ৳34" in ExportTrip.render(trip,null))
    }

    @Test fun parsesPhotonLongitudeFirstAndSkipsInvalidFeatures() {
        val response = """{"features":[{"properties":{"name":"KLCC","city":"Kuala Lumpur","countrycode":"MY"},"geometry":{"coordinates":[101.71,3.15]}},{"properties":{"name":"bad"},"geometry":{"coordinates":[0,210]}}]}"""
        assertEquals(Place("KLCC","Kuala Lumpur",3.15,101.71,"malaysia"),photonResults(response).single())
    }

    @Test fun restoreIsSeparateAndIncludesAllPlannerData() {
        val trip = base.withGuide(guides.first()).copy(checklist=listOf(PackingItem("Adaptor",true)),
            bookings=listOf(Booking("Flight","DAC",base.startDate,"Terminal 1")))
        val copy = Json.decodeFromString<Trip>(Json.encodeToString(Trip.serializer(),trip)).restoredCopy()
        assertNotEquals(trip.id,copy.id)
        assertEquals(trip,copy.copy(id=trip.id,name=trip.name))
        val export = ExportTrip.render(copy,null)
        assertTrue("Ao Nang Beach" in export && "Terminal 1" in export && "[x] Adaptor" in export)
    }

    @Test fun rejectUnsafeProjectSettingsAndInvalidRestores() {
        assertFalse(Project("http://insecure.example","").valid)
        assertFalse(Project("https://example.supabase.co","not-a-public-key").valid)
        assertThrows(IllegalArgumentException::class.java) { base.copy(travellers=emptyList()).restoredCopy() }
        assertThrows(IllegalArgumentException::class.java) { base.copy(days=emptyList()).restoredCopy() }
    }

    @Test fun routeLinkUsesOnlyCoordinatesInItineraryOrder() {
        val route = base.withGuide(guides.first()).stops
        val link = route.directions()
        assertTrue("origin=8.0316%2C98.8225" in link)
        assertTrue("destination=8.1266%2C98.9245" in link)
        assertTrue("waypoints=8.0119%2C98.837%7C8.0045%2C98.8386" in link)
        assertFalse(link.contains("Beach"))
    }

    @Test fun oldTripWithoutNewFieldsUsesAnEmptyItinerary() {
        val json = """{"id":"abc","name":"Family","startDate":"2027-02-01","endDate":"2027-02-01","budgetBdt":20000,"travellers":[{"id":"1","name":"A","kind":"Adult"}],"countryId":"malaysia","days":[{"date":"2027-02-01","title":"KL"}]}"""
        val trip = Json.decodeFromString<Trip>(json)
        assertEquals("Kuala Lumpur",trip.basePlace()?.name)
        assertEquals("KL",trip.days.single().title)
        assertTrue(trip.stops.isEmpty() && trip.checklist.isEmpty() && trip.bookings.isEmpty())
    }

    @Test fun regionChangesPreserveStopsAndExportTheNewRoute() {
        val trip = base.onDates(base.startDate,"2027-04-06").japanRoute()
        assertEquals(listOf("Tokyo","Tokyo","Kyoto","Kyoto","Osaka","Osaka"),trip.days.map { it.city?.name })
        assertTrue(trip.days.all { day -> trip.stops.count { it.date == day.date } == 2 })
        val moved = trip.assignCity(1,2,guides[9].city,"Flight").copy(memo="Meet here",ideas=listOf("Museum"))
        assertEquals(trip.stops,moved.stops)
        val text = ExportTrip.render(moved,null)
        assertTrue("Flight · Osaka" in text && "Meet here" in text && "Museum" in text)
        assertEquals(moved,Json.decodeFromString(Trip.serializer(),Json.encodeToString(Trip.serializer(),moved)))
        assertEquals(-1,base.copy(destination=Place("Home","",0.0,0.0)).coverIndex())
    }

    @Test fun decimalRatesRoundPerBillAndOnlySelectedPeopleOwe() {
        assertEquals(101L,convertTaka("125","0.804"))
        listOf("0","-2","0.00001","2e9","","NaN","999999999999").forEach { assertNull(convertTaka(it,"2")) }
        val item = CostItem("x","Lunch",101,"Food","2","JPY","125","0.804",listOf("0","1"))
        val trip = base.copy(costs = listOf(item))
        assertEquals(listOf(Transfer(party[0],party[2],51),Transfer(party[1],party[2],50)),trip.settlements())
        assertTrue("125 JPY" in ExportTrip.render(trip,null))
    }
}
