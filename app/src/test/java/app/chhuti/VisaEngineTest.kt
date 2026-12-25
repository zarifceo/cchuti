package app.chhuti

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class VisaEngineTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun country(id: String): CountryFile {
        val file = File("../countries/$id.json")
        return json.decodeFromString(CountryFile.serializer(), file.readText())
    }

    @Test
    fun thailandFeeForFourTravellers() {
        val cost = VisaEngine.visaCostBdt(country("thailand"), 4, false, null)
        assertEquals(18000L, cost)
    }

    @Test
    fun malaysiaUsesMissionApproximation() {
        val cost = VisaEngine.visaCostBdt(country("malaysia"), 4, false, null)
        assertEquals(12400L, cost)
    }

    @Test
    fun maldivesVisaFeeIsZero() {
        assertEquals(0L, VisaEngine.visaCostBdt(country("maldives"), 4, false, null))
        assertNull(VisaEngine.latestApplyDate(country("maldives"), LocalDate.of(2027, 2, 10)))
    }

    @Test
    fun nepalFeeDependsOnFirstVisit() {
        val nepal = country("nepal")
        assertEquals(0L, VisaEngine.visaCostBdt(nepal, 4, true, null))
        assertEquals(24200L, VisaEngine.visaCostBdt(nepal, 4, false, null))
        assertNull(VisaEngine.latestApplyDate(nepal, LocalDate.of(2027, 2, 8)))
    }

    @Test
    fun takaUsesBangladeshiGrouping() {
        assertEquals("৳2,50,000", VisaEngine.money(250000))
        assertEquals("৳24,200", VisaEngine.money(24200))
        assertEquals("৳0", VisaEngine.money(0))
    }

    @Test
    fun singaporeWindowOpensThirtyDaysBeforeArrival() {
        val earliest = VisaEngine.earliestApplyDate(country("singapore"), LocalDate.of(2027, 2, 8))
        assertEquals(LocalDate.of(2027, 1, 9), earliest)
    }

    @Test
    fun singaporeNeedsRateBeforeTakaTotal() {
        val singapore = country("singapore")
        assertNull(VisaEngine.visaCostBdt(singapore, 4, false, null))
        assertEquals(12000L, VisaEngine.visaCostBdt(singapore, 4, false, 100.0))
    }

    @Test
    fun thailandLatestApplyUsesTwoWeekAdvice() {
        val latest = VisaEngine.latestApplyDate(country("thailand"), LocalDate.of(2027, 3, 20))
        assertEquals(LocalDate.of(2027, 3, 6), latest)
    }

    @Test
    fun malaysiaLatestApplyUsesThirtyDayAdvice() {
        val latest = VisaEngine.latestApplyDate(country("malaysia"), LocalDate.of(2027, 3, 31))
        assertEquals(LocalDate.of(2027, 3, 1), latest)
    }

    @Test
    fun longMaldivesTripIsFlagged() {
        val assessment = VisaEngine.assess(
            country("maldives"),
            "2027-01-01",
            "2027-02-10",
            4,
            400000,
            LocalDate.of(2026, 12, 25),
            false,
            null,
        )
        assertEquals(Fit.STAY_TOO_LONG, assessment.fit)
    }

    @Test
    fun everyCountryFileHasSourcesAndCheckDate() {
        val dir = File("../countries")
        val files = dir.listFiles { file -> file.extension == "json" }!!.toList()
        assertEquals(5, files.size)
        files.forEach { file ->
            val country = json.decodeFromString(CountryFile.serializer(), file.readText())
            assertTrue(country.sources.isNotEmpty())
            assertTrue(country.checkedOn.isNotBlank())
            assertTrue(country.documents.isNotEmpty())
            country.sources.forEach { source ->
                assertTrue(source.url.startsWith("https://"))
                assertTrue(source.checkedOn.isNotBlank())
            }
        }
    }
}
