package app.chhuti.logic

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.chhuti.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class AheadTest {
    private val content = ApplicationProvider.getApplicationContext<ChhutiApp>().assets.content(false)
    private val today = LocalDate.of(2026, 12, 26)
    private fun trip(guide: String, from: LocalDate, days: Long = 4, passport: String = "BD") = content.atlas.guide(guide)!!.let { Trip("t", "T", "$from", "${from.plusDays(days - 1)}", 0, listOf(Traveller("a", "A", "Adult", passport)), destination = it.place).repaired().withGuide(it) }
    private fun Trip.next(day: LocalDate = today) = next(content.atlas, content::country, day)

    @Test fun aHolidayBesideTheWeekendMakesABreak() {
        val breaks = breaksAhead(today)
        val february = breaks.first { it.occasion == Occasion.LANGUAGE_DAY }
        assertEquals(LocalDate.of(2027, 2, 19) to LocalDate.of(2027, 2, 21), february.from to february.to)
        assertEquals(0, february.leave)
        // Independence Day 2027 is a Friday, so nobody gets a day more.
        assertTrue(breaksAhead(today, count = 20).none { it.occasion == Occasion.INDEPENDENCE_DAY })
        val eid = breaks.first { it.occasion == Occasion.EID_FITR }
        assertTrue(eid.moon && eid.from.monthValue == 3)
        assertEquals(Occasion.SEASON, breaks.last().occasion)
        assertEquals(breaks.sortedBy { it.from }.filter { it.occasion != Occasion.SEASON }, breaks.dropLast(1))
    }

    @Test fun daysAlreadyPlannedAreNotOffered() = assertTrue(breaksAhead(today, listOf(trip("krabi", LocalDate.of(2027, 2, 18)))).none { it.occasion == Occasion.LANGUAGE_DAY })

    @Test fun ideasOnlyHoldCountriesThatCanStillBeEntered() {
        fun ideas(free: Break) = ideasFor(free, content.atlas, content::country, content.prices?.levels.orEmpty(), today)
        for (free in breaksAhead(today) + Break(Occasion.SEASON, today.plusDays(5), today.plusDays(8))) for (idea in ideas(free)) {
            val visa = idea.visa ?: run { assertEquals(HOME_COUNTRY, idea.country.id); null } ?: continue
            assertTrue(idea.country.id, visa.fit == Fit.CAN_GO || visa.fit == Fit.TIGHT || visa.fit == Fit.NEEDS_RATE)
            assertTrue(visa.applyBy == null || visa.applyBy!! >= today)
        }
        val soon = ideas(Break(Occasion.SEASON, today.plusDays(5), today.plusDays(8))).map { it.country.id }
        assertFalse("thailand" in soon)
        assertTrue("nepal" in soon)
    }

    @Test fun theNextStepFollowsTheOrderThatSavesMoney() {
        val start = LocalDate.of(2027, 2, 20)
        val planned = trip("krabi", start)
        val visa = planned.next() as Next.Entry
        assertEquals(StepKind.APPLY, visa.step.kind)
        val applied = planned.copy(checkedDocuments = listOf(visa.rules.tick(visa.step)))
        assertEquals(Next.Flight, applied.next())
        val flown = applied.copy(bookings = listOf(Booking("Flight", "DAC-KBV", "$start", "")))
        assertTrue(flown.next() is Next.Night)
        val housed = flown.copy(bookings = flown.bookings + Booking("Stay", "Hotel", "$start", ""))
        assertEquals(Next.Ready, housed.next())
        assertEquals(Next.Days, housed.copy(stops = emptyList()).next())
        assertTrue(housed.next(start.minusDays(3)).let { it is Next.Entry || it is Next.Reserved })
        // Too late to apply: said before anything is booked, unless the application was already made.
        assertEquals(Fit.TOO_LATE, (planned.next(start.minusDays(2)) as Next.Blocked).fit)
        assertFalse(applied.next(start.minusDays(2)) is Next.Blocked)
    }

    @Test fun nobodyNeedsAHotelAtHome() {
        val start = LocalDate.of(2027, 2, 20)
        val trip = trip("sylhet", start).let { it.copy(days = it.days.mapIndexed { i, day -> if (i == 0) day.copy(city = content.atlas.guide("dhaka")!!.place) else day }) }
        assertEquals("sylhet", (trip.next() as Next.Night).city.guide)
        assertEquals("dhaka", (trip.next(content.atlas, content::country, today, home = "ZYL") as Next.Night).city.guide)
    }

    @Test fun rulesForOtherPassportsStaySilent() {
        assertEquals(Next.Flight, trip("krabi", LocalDate.of(2027, 2, 20), passport = "GB").next())
        assertTrue(trip("sylhet", LocalDate.of(2027, 2, 20)).next() is Next.Night)
    }
}
