package app.chhuti

import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import app.chhuti.ui.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate

/** The ways through Astra's screens, with a stand-in for her answers. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
class AstraScreensTest : ScreenTest() {
    private val astra = AstraStandIn()
    private val bangkok get() = content.atlas.guide("bangkok")!!
    private val sights get() = bangkok.stops.filter { it.name != "Wat Arun" }.take(3)
    private fun desk(trips: List<Trip> = emptyList(), api: Astra? = astra.api): Desk { TripStore(file).save(AppState(trips)); return Desk(TripBook(TripStore(file), { it.upgraded() }), astra = api) }
    private fun trip(start: String = "2027-02-08", days: Long = 4) = Trip("t", "Bangkok with Ma", start, Dates.format(Dates.parse(start).plusDays(days - 1)), 0, listOf(Traveller("1", "Rahima", "Adult")), destination = bangkok.place, countryId = "thailand",
        bookings = listOf(Booking("Other", "Boat PNR ZZ91KQ", start, "", "b1")), stops = sights.mapIndexed { i, place -> Stop(place, start, listOf("09:00", "11:00", "14:00")[i], 60, id = "s$i") }).repaired()
    /** Agrees to what Astra gets to know, as everybody does once. */
    private fun agree() = press(R.string.astra_ask_yes)
    private fun next() = press(R.string.astra_next)
    private fun say(id: Int, text: String) { enter(id, text) }

    /** From the feeling to the last question. */
    private fun answerAll() {
        sees(word(R.string.astra_q_feel)); press(R.string.theme_beach); next()
        sees(word(R.string.astra_q_who)); next(); sees(word(R.string.astra_q_when)); next(); sees(word(R.string.astra_q_from)); next()
        sees(word(R.string.astra_q_money)); next(); sees(word(R.string.astra_q_style)); press(R.string.astra_pace_easy); next()
        sees(word(R.string.astra_q_words)); say(R.string.astra_words_label, "Ma has a bad knee")
    }

    @Test fun aDreamBecomesATrip() {
        val desk = desk()
        open(desk)
        press("Astra"); press(R.string.astra_plan_title)
        answerAll()
        press(R.string.astra_find_places)
        assertTrue("nothing is sent before they agree", astra.seen.isEmpty())
        agree()
        sees("Three places where your days go further", part = true)
        val sent = astra.asked("match").single()
        assertTrue("Ma has a bad knee" in sent.toString() && "beach" in sent.toString())
        val first = sent.getValue("options").jsonArray.first().jsonObject.getValue("id").jsonPrimitive.content
        val guide = content.atlas.guides.first { app.getString(R.string.astra_choose, it.name).let { words -> shows(words) } }
        assertEquals(first, content.atlas.countryOf(guide.place)!!.id)
        press(R.string.astra_choose, guide.name)
        await { shows(word(R.string.astra_create)) || shows(word(R.string.astra_q_way, guide.name)) }
        if (!shows(word(R.string.astra_create))) { press(word(R.string.only_here, guide.name)) }
        sees("Two sights a day at most", part = true)
        assertTrue("a plan is no trip before they say so", desk.book.state!!.trips.isEmpty())
        press(R.string.astra_create)
        await { desk.book.state!!.trips.size == 1 }
        val made = desk.book.state!!.trips.single()
        assertEquals(guide.id, made.destination?.guide)
        assertTrue(made.stops.isNotEmpty() && made.stops.all { it.date in made.startDate..made.endDate })
        assertTrue("A light umbrella" in made.toString())
        sees(made.name)
        assertEquals(1, astra.asked("plan").size)
    }

    @Test fun withoutAConnectionThereIsStillAPlan() {
        astra.trouble = IOException("offline")
        val desk = desk()
        lateinit var stage: Stage
        show(desk = desk) { stage = it; it.home.settings.astraAgreed = true; it.astra.agree(); DreamPage(Page.Dream(place = bangkok.place)) }
        press(R.string.theme_food); next(); next(); next(); next(); next()
        press(R.string.astra_make_plan)
        await { shows(word(R.string.astra_off_title)) || shows(word(R.string.astra_q_way, "Bangkok")) }
        if (!shows(word(R.string.astra_off_title))) press(word(R.string.only_here, "Bangkok"))
        sees(word(R.string.astra_off_title))
        press(R.string.astra_use_ready)
        sees(word(R.string.astra_ready_intro))
        // The day can be changed before it is a trip, and every change can be taken back.
        val before = stage.astra.draftNow!!.trip!!.stops
        press(R.string.astra_lighter)
        await { stage.astra.draftNow!!.trip!!.stops.size == before.size - 1 }
        press(R.string.astra_create)
        await { desk.book.state!!.trips.size == 1 }
        assertEquals(before.size - 1, desk.book.state!!.trips.single().stops.size)
        assertNull(stage.astra.draftNow)
    }

    @Test fun theLimitIsSaidKindlyAndNobodyHitsAWall() {
        astra.trouble = ServiceError(429, "daily_limit", "plans")
        val desk = desk()
        lateinit var stage: Stage
        show(desk = desk) { stage = it; it.astra.agree(); DreamPage(Page.Dream(place = content.atlas.guide("sylhet")!!.place, from = "2027-03-05", to = "2027-03-07")) }
        press(R.string.theme_nature); next(); next(); next(); next(); press(R.string.astra_make_plan)
        await { shows(word(R.string.astra_limit_plans)) || shows(word(R.string.only_here, "Sylhet")) }
        if (!shows(word(R.string.astra_limit_plans))) press(word(R.string.only_here, "Sylhet"))
        sees(word(R.string.astra_limit_plans))
        assertFalse("trying again can't help today", shows(word(R.string.try_again)))
        press(R.string.astra_use_ready)
        sees(word(R.string.astra_create))
        assertEquals("2027-03-05", stage.astra.draftNow!!.trip!!.startDate)
    }

    @Test fun aProposalIsAcceptedPartByPartAndTakenBack() {
        val trip = trip()
        val desk = desk(listOf(trip))
        show(desk = desk) { stage -> stage.astra.agree(); stage.nav; stage.book.view.collectAsState().value; AstraOnTrip(TripView(stage, stage.book.trip("t")!!, null, emptyMap()), "What if it rains?") }
        sees("I moved the longest walk", part = true)
        assertEquals(trip.stops.map { it.id }, desk.book.trip("t")!!.stops.map { it.id })
        val body = astra.asked("guide").single().toString()
        for (secret in listOf("Rahima", "ZZ91KQ", "with Ma")) assertFalse(secret, secret in body)
        // They keep the place that would have come out.
        ui.onAllNodes(hasText(sights[1].name) and isToggleable()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        press(app.resources.getQuantityString(R.plurals.astra_accept_some, 3, 3))
        await { desk.book.trip("t")!!.stops.size == 4 }
        val now = desk.book.trip("t")!!
        assertEquals("2027-02-11", now.stops.first { it.id == "s0" }.date)
        assertTrue(now.stops.any { it.id == "s1" })
        press("Undo")
        await { desk.book.trip("t")!!.stops.size == 3 }
        assertEquals("2027-02-08", desk.book.trip("t")!!.stops.first { it.id == "s0" }.date)
        press(R.string.astra_refuse)
        sees(word(R.string.astra_was_refused))
    }

    @Test fun somebodyWhoMayOnlyLookCanAskButNotChange() {
        val desk = desk(listOf(trip()))
        show(desk = desk) { stage -> stage.astra.agree(); AstraOnTrip(TripView(stage, stage.book.trip("t")!!, ShareLink(role = "viewer"), emptyMap()), "What if it rains?") }
        sees(word(R.string.astra_viewer))
        assertFalse(shows(word(R.string.astra_accept)))
    }

    @Test fun theCheckRepairsWithOneTap() {
        val desk = desk(listOf(trip()))
        show(desk = desk) { stage -> stage.astra.agree(); stage.book.view.collectAsState().value; AstraOnTrip(TripView(stage, stage.book.trip("t")!!, null, emptyMap()), CHECK_TRIP) }
        sees("The first day is long")
        sees(word(R.string.astra_score, 72))
        press(R.string.astra_fix)
        await { desk.book.trip("t")!!.stops.first { it.id == "s0" }.minutes == 45 }
        assertFalse(shows(word(R.string.astra_check_old)))
        assertEquals(1, astra.seen.size)
    }

    @Test fun whatIsAlreadyThereIsNotImportedTwice() {
        val old = trip().let { it.copy(bookings = it.bookings + Booking("Flight", "Biman BG388", "2027-02-08", "Terminal 1", "b2", "10:45")) }
        val desk = desk(listOf(old))
        lateinit var stage: Stage
        show(desk = desk) { stage = it; it.astra.agree(); ImportPage(Page.Import(null, "Your booking BG 388 …")) }
        press(R.string.astra_read_it)
        sees("BG 388 Dhaka to Bangkok")
        assertTrue(shows(word(R.string.astra_double)))
        assertEquals("nothing is kept before they say so", 2, desk.book.trip("t")!!.bookings.size)
        // The hotel has no date, so it asks for one. Here it is left out instead.
        sees(word(R.string.astra_needs_date))
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Riverside Inn"))
        ui.onAllNodes(hasText(word(R.string.astra_keep_this)) and isToggleable()).onLast().performSemanticsAction(SemanticsActions.OnClick)
        press(app.resources.getQuantityString(R.plurals.astra_save, 3, 3))
        await { desk.book.trip("t")!!.costs.size == 1 }
        val now = desk.book.trip("t")!!
        assertEquals(2, now.bookings.size)
        assertEquals(41_250L, now.costs.single().amountBdt)
        assertTrue(now.stops.any { it.place.name == "Wat Arun" })
        assertTrue(now.ideas.any { "noodle stall" in it })
        assertEquals(Page.OfTrip("t"), stage.nav.top.page)
    }

    @Test fun aBookingThatCantBeReadIsWrittenWhereBookingsAre() {
        val desk = desk(listOf(trip()))
        lateinit var stage: Stage
        astra.trouble = java.io.IOException("offline")
        show(desk = desk) { stage = it; it.astra.agree(); ImportPage(Page.Import("t", "Your booking BG 388")) }
        press(R.string.astra_read_it); press(R.string.astra_by_hand)
        assertEquals(Page.OfTrip("t", "book"), stage.nav.top.page)
    }

    @Test fun aReceiptBecomesABillToCheck() {
        val desk = desk(listOf(trip()))
        lateinit var stage: Stage
        show(desk = desk) { stage = it; it.astra.agree(); it.astra.receipt(false) { emptyList() }; ImportPage(Page.Import("t", receipt = true)) }
        await { stage.astra.receipt.state.value !is Work.Busy }
        ui.runOnIdle { stage.astra.receipt(false) { emptyList() } }
        sees("Krua Halal")
        press(R.string.astra_make_bill)
        assertEquals(Page.OfBill("t"), stage.nav.top.page)
        val bill = stage.astra.takeBill("t")!!
        assertEquals(listOf("Krua Halal", "THB", "480", "Food"), listOf(bill.label, bill.currency, bill.original, bill.category))
        assertTrue(desk.book.trip("t")!!.costs.isEmpty())
    }

    @Test fun phrasesStayWithoutAConnection() {
        lateinit var stage: Stage
        val desk = desk()
        show(desk = desk) { stage = it; PhrasesPage("thailand") }
        press(R.string.astra_phrases_get); agree()
        sees("ขอบคุณ")
        press("ขอบคุณ"); sees(word(R.string.astra_show_staff))
        astra.trouble = IOException("offline")
        // What was asked today is known everywhere, and so is what was learned.
        Thread.sleep(600)
        val again = AstraDesk(astra.api, stage.home.settings, java.io.File(app.noBackupFilesDir, "astra-device.json"))
        kotlinx.coroutines.runBlocking { again.opened() }
        assertEquals(3, kotlinx.coroutines.runBlocking { again.phrases("thailand", false).first() }!!.phrases.size)
        again.close()
    }

    @Test fun aPageOfWordsIsReadAndShown() {
        show(desk = desk()) { it.astra.agree(); ReaderPage("thailand") }
        enter(R.string.astra_or_type, "ข้าวผัดกุ้ง"); press(R.string.astra_translate)
        sees("Fried rice with prawns"); sees(word(R.string.astra_halal_caution), part = true)
        press("Fried rice with prawns"); sees(word(R.string.astra_show_staff))
    }

    @Test fun whoSaysNoStillGetsEverythingFromTheGuides() {
        lateinit var stage: Stage
        show(desk = desk()) { stage = it; DreamPage(Page.Dream(place = content.atlas.guide("sylhet")!!.place, from = "2027-03-05", to = "2027-03-06")) }
        press(R.string.theme_nature); next(); next(); next(); next(); press(R.string.astra_make_plan)
        press(R.string.astra_ask_no)
        sees(word(R.string.astra_create))
        assertTrue(astra.seen.isEmpty() && !stage.astra.agreed.value)
    }

    @Test fun anotherAnswerMakesAnotherPlan() {
        lateinit var stage: Stage
        show(desk = desk()) { stage = it; it.astra.agree(); DreamPage(Page.Dream(place = content.atlas.guide("sylhet")!!.place, from = "2027-03-05", to = "2027-03-06")) }
        press(R.string.theme_nature); next(); next(); next(); next(); press(R.string.astra_make_plan)
        sees(word(R.string.astra_create))
        // Going back and on again without a change costs nothing.
        press(R.string.back); press(R.string.astra_make_plan); sees(word(R.string.astra_create))
        assertEquals(1, astra.asked("plan").size)
        press(R.string.back); enter(R.string.astra_words_label, "No boats"); press(R.string.astra_make_plan)
        sees(word(R.string.astra_create))
        assertEquals(2, astra.asked("plan").size)
        assertTrue("No boats" in astra.asked("plan").last().toString())
        // A stop that must stay isn't taken by making the day lighter.
        val first = stage.astra.draftNow!!.trip!!.stops
        ui.runOnIdle { stage.astra.draft { d -> d.copy(locked = first.drop(1).map { it.id }.toSet()) } }
        press(R.string.astra_lighter)
        await { stage.astra.draftNow!!.trip!!.stops.size == first.size - 1 }
        assertTrue(first.first().id !in stage.astra.draftNow!!.trip!!.stops.map { it.id })
    }

    @Test fun startsAreSensible() {
        val today = LocalDate.parse("2026-12-26")
        assertEquals(LocalDate.parse("2027-02-12"), startIn(java.time.YearMonth.of(2027, 2), today))
        assertNull(startIn(java.time.YearMonth.of(2026, 12), today))
        assertEquals("th-TH", voiceFor("ฮาลาลไหม", "TH").toLanguageTag())
        assertEquals("ja-JP", voiceFor("東京駅", "JP").toLanguageTag())
        assertEquals("en", voiceFor("Exit", "TH").toLanguageTag())
        val draft = newDraft(Page.Dream(words = "beach and food"), content.atlas, null, null, today, mapOf("beach" to listOf("Beach"), "food" to listOf("Food"), "city" to listOf("City")))
        assertEquals(listOf("beach", "food"), draft.themes); assertEquals("who", draft.step)
    }
}
