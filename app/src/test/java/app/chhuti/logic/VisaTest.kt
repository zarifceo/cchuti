package app.chhuti.logic

import app.chhuti.*
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

/** Uses a frozen copy of five country files, so that a rule change in `countries/` never breaks a test of the arithmetic. */
class VisaTest {
    private val none = emptyMap<String, BigDecimal>()
    private fun country(id: String) = parseCountryFixture(id)
    private fun party(size: Int, foreign: Int = 0) = List(size) { Traveller("$it", "T$it", "Adult", if (it < foreign) "NP" else "BD") }
    private fun taka(id: String, people: Int = 4, first: Boolean = false, rates: Map<String, BigDecimal> = none) = VisaEngine.cost(country(id), people, 0, first, rates).taka
    private fun date(text: String) = LocalDate.parse(text)

    private fun assess(country: CountryFile, start: String = "2027-02-08", end: String = "2027-02-14", people: List<Traveller> = party(4),
                       budget: Long = 250_000, today: String = "2026-12-25", rates: Map<String, BigDecimal> = none) =
        VisaEngine.assess(country, date(start), date(end), people, budget, date(today), rates = rates)

    @Test fun feesForAFamilyOfFour() {
        assertEquals(18_000L, taka("thailand"))
        assertEquals(12_400L, taka("malaysia"))
        assertEquals(0L, taka("maldives"))
        assertEquals(0L, taka("nepal", first = true))
        assertEquals(24_200L, taka("nepal"))
        assertNull(taka("singapore"))
        assertEquals(12_000L, taka("singapore", rates = mapOf("SGD" to BigDecimal(100))))
        assertEquals(setOf("SGD"), VisaEngine.cost(country("singapore"), 4, 0, false, none).missingRates)
    }

    @Test fun serviceChargesAreAddedInTheirOwnCurrency() {
        val base = country("thailand")
        val fees = base.copy(visa = base.visa.copy(
            fee = FeeInfo("Visa", 25.0, "USD", perPerson = true, confirmed = true, note = ""),
            extraFees = listOf(ExtraFee("Centre", 1200.0, "BDT", true), ExtraFee("Bank", 1.5, "USD", false))))
        val cost = VisaEngine.cost(fees, 3, 0, false, mapOf("USD" to BigDecimal("122.35")))
        assertEquals(listOf(9176L, 3600L, 551L), cost.charges.map { it.taka })
        assertEquals(13_327L, cost.taka)
        assertFalse(cost.confirmed)
        assertNull(VisaEngine.cost(fees, 3, 0, false, none).taka)
        val group = fees.copy(visa = fees.visa.copy(fee = fees.visa.fee.copy(perPerson = false, currency = "BDT"), extraFees = emptyList()))
        assertEquals(25L, VisaEngine.cost(group, 3, 0, false, none).taka)
    }

    @Test fun applicationWindows() {
        assertEquals(date("2027-01-09"), VisaEngine.earliestApplyDate(country("singapore"), date("2027-02-08")))
        assertEquals(date("2027-03-06"), VisaEngine.latestApplyDate(country("thailand"), date("2027-03-20")))
        assertEquals(date("2027-03-01"), VisaEngine.latestApplyDate(country("malaysia"), date("2027-03-31")))
        for (id in listOf("maldives", "nepal")) assertNull(VisaEngine.latestApplyDate(country(id), date("2027-02-08")))
    }

    @Test fun workingDaysRespectTheMissionsWeekend() {
        // Thursday 11 February 2027.
        val day = date("2027-02-11")
        assertEquals(date("2027-02-11"), VisaEngine.subtractWorkingDays(day, 1, "fri_sat"))
        assertEquals(date("2027-02-07"), VisaEngine.subtractWorkingDays(day, 5, "fri_sat"))
        assertEquals(date("2027-02-05"), VisaEngine.subtractWorkingDays(day, 5, "sat_sun"))
        assertEquals(date("2027-02-07"), VisaEngine.subtractWorkingDays(day, 5, "none"))
        assertEquals(date("2027-02-04"), VisaEngine.subtractWorkingDays(day, 6, "fri_sat"))
        assertEquals(date("2027-02-05"), VisaEngine.subtractWorkingDays(day, 6, "sun"))
        // Version 3 files used the country's name for its weekend.
        assertEquals(VisaEngine.subtractWorkingDays(day, 6, "fri_sat"), VisaEngine.subtractWorkingDays(day, 6, "bangladesh"))
    }

    @Test fun theEarlierDeadlineWins() {
        val base = country("thailand")
        val slow = base.copy(visa = base.visa.copy(applyLeadCalendarDays = 5, processing = ProcessingInfo(10, 15, "fri_sat", true, "")))
        // Handed in on Thursday 25 February, the fifteenth working day after it is the day before the last one at home.
        assertEquals(date("2027-02-25"), VisaEngine.latestApplyDate(slow, date("2027-03-20")))
        val unconfirmed = slow.copy(visa = slow.visa.copy(processing = slow.visa.processing.copy(confirmed = false)))
        assertEquals(date("2027-03-15"), VisaEngine.latestApplyDate(unconfirmed, date("2027-03-20")))
    }

    @Test fun verdicts() {
        val thailand = country("thailand")
        fun with(status: String) = thailand.copy(visa = thailand.visa.copy(status = status))
        assertEquals(Fit.CAN_GO, assess(thailand).fit)
        assertEquals(Fit.STAY_TOO_LONG, assess(country("maldives"), "2027-01-01", "2027-02-10").fit)
        assertEquals(Fit.TOO_LATE, assess(thailand, today = "2027-02-01").fit)
        assertEquals(Fit.TIGHT, assess(thailand, today = "2027-01-20").fit)
        assertEquals(Fit.OVER_BUDGET, assess(thailand, budget = 17_999).fit)
        assertEquals(Fit.CAN_GO, assess(thailand, budget = 18_000).fit)
        assertEquals("no budget entered", Fit.CAN_GO, assess(thailand, budget = 0).fit)
        assertEquals(Fit.NEEDS_RATE, assess(country("singapore")).fit)
        assertEquals(Fit.LIMITED, assess(with("limited")).fit)
        // A suspended route is never recommended, however well the rest would fit.
        assertEquals(Fit.NOT_OPEN, assess(with("suspended")).fit)
    }

    @Test fun onlyBangladeshiPassportsAreCovered() {
        val result = assess(country("thailand"), people = party(4, foreign = 1))
        assertEquals(listOf("0"), result.unreviewed.map { it.id })
        assertTrue(Issue.OTHER_PASSPORTS in result.issues)
        assertEquals(13_500L, result.cost.taka)
        assertEquals(0L, assess(country("thailand"), people = party(2, foreign = 2)).cost.taka)
    }

    @Test fun oldRulesAreFlagged() {
        assertFalse(Issue.RULES_OLD in assess(country("thailand"), today = "2026-12-26").issues)
        assertTrue(Issue.RULES_OLD in assess(country("thailand"), today = "2027-03-10", start = "2027-06-01", end = "2027-06-05").issues)
    }

    @Test fun preparationSteps() {
        val base = country("thailand")
        val file = base.copy(visa = base.visa.copy(passportMonths = 6, applyEarliestCalendarDays = 90, applyLeadCalendarDays = 14, processing = base.visa.processing.copy(confirmed = false)),
            arrival = listOf(ArrivalForm("Digital Arrival Card", "https://example.org", 3, true)))
        val steps = VisaEngine.steps(file, date("2027-04-20"), date("2027-04-26"))
        assertEquals(listOf(StepKind.PASSPORT to "2027-10-20", StepKind.WINDOW_OPENS to "2027-01-20", StepKind.APPLY to "2027-04-06", StepKind.ARRIVAL_FORM to "2027-04-17"),
            steps.map { it.kind to it.date.toString() })
        assertTrue(VisaEngine.steps(country("maldives"), date("2027-04-20"), date("2027-04-26")).none { it.kind == StepKind.APPLY })
    }

    @Test fun anUnpublishedFeeIsNeitherFreeNorAMissingRate() {
        val base = country("thailand")
        val file = base.copy(visa = base.visa.copy(fee = base.visa.fee.copy(amount = null, currency = "PHP", confirmed = false, approxBdtPerPerson = null), extraFees = listOf(ExtraFee("Centre", 1000.0, "BDT", true))))
        val cost = VisaEngine.cost(file, 2, 1, false, none)
        assertNull(cost.taka)
        assertTrue(cost.unknown && !cost.confirmed && cost.missingRates.isEmpty())
        assertEquals("What can be counted still is", 3000L, cost.known)
        val result = assess(file)
        assertTrue(Issue.FEE_UNKNOWN in result.issues && Issue.RATE_MISSING !in result.issues)
        assertEquals(Fit.CAN_GO, result.fit)
    }

    @Test fun childrenPayTheirOwnPrice() {
        val base = country("thailand")
        val file = base.copy(visa = base.visa.copy(fee = FeeInfo("ETA", 20.0, "USD", perPerson = true, confirmed = true, note = "", childAmount = 0.0), extraFees = emptyList(), entries = 2))
        val rate = mapOf("USD" to BigDecimal(120))
        fun taka(adults: Int, children: Int, visits: Int = 1) = VisaEngine.cost(file, adults, children, false, rate, visits = visits).taka
        assertEquals(4800L, taka(2, 2))
        assertEquals(0L, taka(0, 1))
        assertEquals("Two entries fit on one visa", 4800L, taka(2, 0, visits = 2))
        assertEquals("A third needs another", 9600L, taka(2, 0, visits = 3))
        assertEquals(0L, VisaEngine.cost(file, 0, 0, false, none).taka)
    }

    @Test fun onlyTheFirstVisitToNepalIsFree() {
        assertEquals(0L, VisaEngine.cost(country("nepal"), 4, 0, true, none, visits = 1).taka)
        assertEquals(24_200L, VisaEngine.cost(country("nepal"), 4, 0, true, none, visits = 2).taka)
        assertEquals(48_400L, VisaEngine.cost(country("nepal"), 4, 0, false, none, visits = 2).taka)
    }

    @Test fun passportValidityCountsFromTheDayTheRulesName() {
        val base = country("thailand")
        fun until(leaving: Boolean) = assess(base.copy(visa = base.visa.copy(passportMonths = 6, passportFromDeparture = leaving))).passportUntil
        assertEquals(date("2027-08-08"), until(false))
        assertEquals(date("2027-08-14"), until(true))
    }

    @Test fun aFormWithoutAnOpeningDayIsDueBeforeTheFlight() {
        val file = country("maldives").copy(arrival = listOf(ArrivalForm("Card", "https://example.org", null, true)))
        val step = VisaEngine.steps(file, date("2027-04-20"), date("2027-04-26")).single { it.kind == StepKind.ARRIVAL_FORM }
        assertFalse(step.opens)
        assertEquals(date("2027-04-17"), step.date)
    }

    @Test fun withoutABangladeshiPassportNothingIsClaimed() {
        val people = party(2, foreign = 2)
        assertEquals(Fit.NOT_CHECKED, assess(country("thailand"), people = people, today = "2027-02-07").fit)
        val trip = Trip("t", "T", "2027-02-08", "2027-02-14", 0, people, countryId = "thailand")
        assertFalse(trip.rulesApply)
        assertTrue(trip.copy(travellers = people + Traveller("b", "B", "Adult")).rulesApply)
    }
}
