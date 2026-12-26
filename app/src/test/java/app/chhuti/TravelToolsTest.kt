package app.chhuti

import android.provider.CalendarContract
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

class JourneyServicesTest {
    @Test fun journalIsExcludedFromSharedItinerary() {
        val trip = Trip("one","Test","2027-01-01","2027-01-01",1000,listOf(Traveller("id","One","Adult")),
            stops = listOf(Stop(guides[0].city,stars=4,reflection="Personal memory")))
        val text = ExportTrip.render(trip,null)
        assertTrue("Krabi" in text)
        assertFalse("Personal memory" in text)
    }

    @Test fun crossRatesUseCorrectDirectionAndDecimalRounding() {
        val rates = parseRates(Json.parseToJsonElement("""{"base_code":"BDT","result":"success","rates":{"USD":0.01,"BDT":1,"JPY":1.5}}""").jsonObject)
        assertEquals("100",rates.quote("USD","BDT"))
        assertEquals("150",rates.quote("USD","JPY"))
        assertNull(rates.quote("USD","EUR"))
        assertEquals("2.35",converted("2.345","1"))
        assertNull(converted("1","0"))
        assertNull(converted("1e6","100"))
    }

    @Test fun forecastKeepsDaysAlignedWhenFieldsAreMissing() {
        val report = parseForecast(Json.parseToJsonElement("""{"timezone":"Asia/Tokyo","daily":{"time":["2027-04-02","2027-04-03"],
            "temperature_2m_min":[null,6],"temperature_2m_max":[16,14],"precipitation_probability_max":[30,null]}}""").jsonObject)
        assertEquals(ForecastDay("2027-04-03",6,14,null),report.days.single())
    }

    @Test fun lookupSendsNoTripDetailsAndUsesSession() = runBlocking {
        val api = Supabase { path,method,token,body ->
            assertEquals("POST",method)
            assertEquals("/functions/v1/place-details",path)
            assertEquals("test",token)
            assertEquals(setOf("name","lat","lon"),body!!.keys)
            buildJsonObject { put("rating",4.4) }
        }
        assertEquals("4.4",api.listing("test",guides[1].city).valueOfField("rating"))
        assertTrue(Place("A & B","",0.0,0.0).toursUrl().endsWith("A+%26+B"))
    }
}

@RunWith(AndroidJUnit4::class)
class TravelToolsTest {
    @get:Rule val ui = createComposeRule()
    @Test fun toolsIncludeExternalOptionsForDeviceProfiles() {
        val trip = Trip("one","Test","2027-01-01","2027-01-02",1000,listOf(Traveller("id","One","Adult")),
            destination = guides[4].city).onDates("2027-01-01","2027-01-02")
        ui.setContent { ChhutiTheme { TravelTools(trip) {} } }
        ui.onNodeWithText("Photos, reviews & tickets").performScrollTo().performClick()
        ui.onNodeWithText("Tours & tickets on GetYourGuide").assertExists()
        ui.onNodeWithText("Load area photos").assertExists()
        ui.onNodeWithText("Load Google Maps listing").assertDoesNotExist()
    }
    @Test fun calendarDraftUsesExclusiveEnd() {
        val event = calendarDraft("2027-03-21","Meet")
        assertTrue(event.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY,false))
        assertEquals(86400000L,event.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME,0) -
            event.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,0))
    }
}
