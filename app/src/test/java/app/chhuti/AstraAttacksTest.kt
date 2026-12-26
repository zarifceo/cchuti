package app.chhuti

import android.content.Intent
import android.net.Uri
import android.os.Parcelable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import app.chhuti.ui.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDate

/** What goes wrong when people are quick, change their minds, share odd files or lend somebody their phone. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
@android.annotation.SuppressLint("StateFlowValueCalledInComposition")
class AstraAttacksTest : ScreenTest() {
    private val astra = AstraStandIn()
    private val bangkok get() = content.atlas.guide("bangkok")!!
    private lateinit var stage: Stage
    private fun desk(trips: List<Trip>, links: Map<String, ShareLink> = emptyMap()): Desk { TripStore(file).save(AppState(trips, links = links)); return Desk(TripBook(TripStore(file), { it.upgraded() }), astra = astra.api) }
    private fun trip(id: String = "t", start: String = "2027-02-08") = Trip(id, "Bangkok $id", start, Dates.format(Dates.parse(start).plusDays(3)), 0, listOf(Traveller("1", "Rahima", "Adult")), destination = bangkok.place, countryId = "thailand",
        stops = bangkok.stops.filter { it.name != "Wat Arun" }.take(3).mapIndexed { i, place -> Stop(place, start, listOf("09:00", "11:00", "14:00")[i], 60, id = "s$i") }).repaired()
    private fun guide(desk: Desk, ask: String) = show(desk = desk) { stage = it; it.astra.agree(); it.book.view.collectAsState().value; AstraOnTrip(TripView(it, it.book.trip("t")!!, null, emptyMap()), ask) }
    /** Two taps that arrive before the screen was drawn again. */
    private fun pressTwice(text: String) {
        sees(text)
        val tap = ui.onAllNodes(hasText(text) and hasClickAction()).onLast().fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)!!.action!!
        ui.runOnIdle { tap(); tap() }
        ui.waitForIdle()
    }
    private fun import(page: Page.Import, desk: Desk) = show(desk = desk) { stage = it; it.astra.agree(); ImportPage(page) }

    @Test fun acceptingTwiceChangesThePlanOnce() {
        val desk = desk(listOf(trip()))
        guide(desk, "What if it rains?")
        pressTwice(word(R.string.astra_accept))
        val now = desk.book.trip("t")!!
        assertEquals(now.stops.map { it.place.name }.distinct(), now.stops.map { it.place.name })
        assertEquals(3, now.stops.size)
        assertEquals(1, now.checklist.size)
    }

    @Test fun acceptAndUndoKeepWhatSomebodyElseDidMeanwhile() {
        val desk = desk(listOf(trip()))
        guide(desk, "What if it rains?")
        sees(word(R.string.astra_accept))
        ui.runOnIdle { desk.book.editTrip("t") { it.copy(memo = "Keys at reception", stops = it.stops.filterNot { s -> s.id == "s1" }) } }
        press(R.string.astra_accept)
        await { desk.book.trip("t")!!.checklist.size == 1 }
        ui.runOnIdle { desk.book.editTrip("t") { it.copy(budgetBdt = 5000) } }
        press("Undo")
        await { desk.book.trip("t")!!.checklist.isEmpty() }
        val back = desk.book.trip("t")!!
        assertEquals(listOf("s0", "s2"), back.stops.map { it.id })
        assertEquals("Keys at reception" to 5000L, back.memo to back.budgetBdt)
    }

    @Test fun aSecondQuestionWaitsForTheFirst() {
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        astra.wait = { hold.await() }
        val desk = desk(listOf(trip()))
        show(desk = desk) { stage = it; it.astra.agree(); val trip = it.book.trip("t")!!; if (it.astra.talk("t").asking.state.value == Work.Idle) it.astra.ask(trip, "First?", it.content, false, "trip") { null }; AstraOnTrip(TripView(it, trip, null, emptyMap()), "Second?") }
        await { astra.seen.size == 1 }
        hold.complete(Unit)
        await { stage.astra.talk("t").turns.value.map { it.asked } == listOf("First?", "Second?") }
    }

    @Test fun anOldLookStaysOldAfterOneRepair() {
        val desk = desk(listOf(trip()))
        guide(desk, CHECK_TRIP)
        sees("The first day is long")
        ui.runOnIdle { desk.book.editTrip("t") { it.copy(stops = it.stops.filterNot { s -> s.id == "s2" }) } }
        ui.waitForIdle()
        press(R.string.astra_fix)
        await { desk.book.trip("t")!!.stops.first { it.id == "s0" }.minutes == 45 }
        assertNotEquals(desk.book.trip("t")!!.planStamp(), stage.astra.talk("t").checked.value!!.stamp)
    }

    @Test fun savingAnImportTwiceSavesItOnce() {
        val desk = desk(listOf(trip()))
        astra.own["import"] = """{"bookings":[{"kind":"Flight","name":"BG 388 Dhaka to Bangkok","date":"2027-02-08","time":"10:45","code":"X7K2PQ"}],"places":[],"costs":[],"unclear":[]}"""
        import(Page.Import("t", "Your booking"), desk)
        press(R.string.astra_read_it)
        pressTwice(app.resources.getQuantityString(R.plurals.astra_save, 1, 1))
        assertEquals(1, desk.book.trip("t")!!.bookings.size)
    }

    @Test fun theSameThingOnTwoPapersIsTickedOnce() {
        val desk = desk(listOf(trip()))
        astra.own["import"] = """{"bookings":[{"kind":"Flight","name":"BG 388 Dhaka to Bangkok","date":"2027-02-08","time":"10:45","code":"X7K2PQ"},{"kind":"Flight","name":"Biman BG388","date":"2027-02-08","time":"10:45","code":""},{"kind":"Flight","name":"BG 389 Bangkok to Dhaka","date":"2027-02-11","time":"14:00","code":"X7K2PQ"}],
            "places":[{"name":"Wat Arun","city":"Bangkok"},{"name":"Wat Arun","city":"Bangkok","note":"At sunset"}],"costs":[],"unclear":[]}"""
        import(Page.Import("t", "Two papers"), desk)
        press(R.string.astra_read_it)
        press(app.resources.getQuantityString(R.plurals.astra_save, 3, 3))
        await { desk.book.trip("t")!!.bookings.size == 2 }
        assertEquals(1, desk.book.trip("t")!!.stops.count { it.place.name == "Wat Arun" })
    }

    @Test fun aTripSomebodyMayOnlySeeIsNotFilledByAnImport() {
        val desk = desk(listOf(trip("t"), trip("mine", "2027-05-01")), mapOf("t" to ShareLink(role = "viewer")))
        astra.own["import"] = """{"bookings":[{"kind":"Flight","name":"BG 388","date":"2027-02-08","time":"10:45"}]}"""
        import(Page.Import("t", "Your booking"), desk)
        press(R.string.astra_read_it)
        press(app.resources.getQuantityString(R.plurals.astra_save, 1, 1))
        assertTrue(desk.book.trip("t")!!.bookings.isEmpty())
    }

    @Test fun aNewPaperIsNotAnsweredWithTheOneBefore() {
        val desk = desk(listOf(trip()))
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        astra.wait = { hold.await() }
        show(desk = desk) { stage = it; it.astra.agree(); if (it.astra.importing.state.value == Work.Idle) it.astra.import("First paper", { emptyList() }, null, it.atlas, false, it.home.fetch); ImportPage(Page.Import(null, "Second paper")) }
        ui.waitForIdle()
        hold.complete(Unit)
        sees(word(R.string.astra_read_it))
        assertFalse(shows("BG 388 Dhaka to Bangkok"))
    }

    @Test fun oddDatesInAnAnswerDoNotEndTheApp() {
        val desk = desk(listOf(trip()))
        astra.own["import"] = """{"bookings":[{"kind":"Stay","name":"Riverside Inn","date":"2027-02-31"}],"costs":[{"label":"Deposit","amount":20,"currency":"BDT","date":"soon"}]}"""
        import(Page.Import("t", "Your booking"), desk)
        press(R.string.astra_read_it)
        sees("Riverside Inn"); sees(word(R.string.astra_needs_date))
    }

    @Test fun byHandLeadsToWhereBookingsAre() {
        astra.trouble = java.io.IOException("offline")
        import(Page.Import("t", "Your booking"), desk(listOf(trip())))
        press(R.string.astra_read_it); press(R.string.astra_by_hand)
        assertEquals(Page.OfTrip("t", "book"), stage.nav.top.page)
    }

    @Test fun thePhotoOfAPaperGoesOnceItIsRead() {
        val paper = File(app.cacheDir, "exports/paper-1.jpg").apply { parentFile!!.mkdirs(); writeBytes("%PDF-1.4 paper".toByteArray()) }
        val uri = Uri.parse("content://${app.packageName}.files/exports/paper-1.jpg")
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { paper.inputStream() }
        import(Page.Import("t", files = listOf(uri.toString()), receipt = true), desk(listOf(trip())))
        ui.waitForIdle()
        assertTrue(paper.exists())
        press(R.string.astra_read_it)
        sees("Krua Halal")
        await { !paper.exists() }
    }

    @Test fun aFileIsWhatItHoldsNotWhatItSaysItIs() = runBlocking<Unit> {
        val pdf = Uri.parse("content://other.app/1")
        shadowOf(app.contentResolver).registerInputStreamSupplier(pdf) { ByteArrayInputStream("%PDF-1.7 ticket".toByteArray()) }
        assertEquals("application/pdf", app.contentResolver.forAstra(listOf(pdf)).single().type)
        val broken = Uri.parse("content://other.app/2")
        shadowOf(app.contentResolver).registerInputStreamSupplier(broken) { throw IllegalStateException("closed") }
        try { app.contentResolver.forAstra(listOf(broken)); fail() } catch (e: AstraProblem) { assertEquals(AstraError.BAD_REQUEST, e.error) }
        val endless = Uri.parse("content://other.app/3")
        shadowOf(app.contentResolver).registerInputStreamSupplier(endless) { object : java.io.InputStream() { var n = 0; override fun read() = "%PDF-".getOrElse(n++) { ' ' }.code } }
        try { app.contentResolver.forAstra(listOf(endless)); fail() } catch (e: AstraProblem) { assertEquals(AstraError.TOO_LARGE, e.error) }
    }

    @Test fun oddThingsSharedByAnotherAppAreLeftOut() {
        val list = arrayListOf<Parcelable?>(null, Intent("x"), Uri.parse("file:///data/data/app.chhuti/files/x"), Uri.parse("content://0@${app.packageName}.files/exports/x"), Uri.parse("content://mail/1"))
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).setClass(app, MainActivity::class.java).setType("image/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, list)
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).create()
        val saved = android.os.Bundle().also { activity.saveInstanceState(it) }
        assertEquals(listOf(null, null, null, "content://mail/1"), saved.getStringArray("opened")!!.toList())
    }

    @Test fun theNextPersonOnThisPhoneIsAskedThemselves() {
        val home = Home(app)
        val first = AstraDesk(astra.api, home.settings, File(app.noBackupFilesDir, "astra-first.json"))
        first.agree()
        assertTrue(AstraDesk(astra.api, home.settings, File(app.noBackupFilesDir, "astra-first.json")).agreed.value)
        // The first session ran out, nobody signed out, and somebody else signs in.
        assertFalse(AstraDesk(astra.api, home.settings, File(app.noBackupFilesDir, "astra-second.json")).agreed.value)
    }

    @Test fun whatWasStartedWhileTheFileOpensIsKept() = runBlocking {
        val home = Home(app)
        val at = File(app.noBackupFilesDir, "astra-quick.json").apply { delete() }
        val desk = AstraDesk(astra.api, home.settings, at)
        desk.startDraft(Draft(words = "Sea"))
        Thread.sleep(1500)
        desk.close()
        val again = AstraDesk(astra.api, home.settings, at)
        again.opened()
        assertEquals("Sea", again.draftNow?.words)
        again.close()
    }

    @Test fun aDraftFromLongAgoDoesNotPlanThePast() {
        val sylhet = content.atlas.guide("sylhet")!!.place
        show(desk = desk(emptyList())) { stage = it; it.astra.agree(); if (it.astra.draftNow == null) it.astra.startDraft(Draft(listOf("feel", "who", "when", "words"), "words", from = "2026-01-02", to = "2026-01-04", length = 3, themes = listOf("nature"), place = sylhet)); DreamPage(Page.Dream()) }
        sees(word(R.string.astra_q_when))
        val now = stage.astra.draftNow!!
        assertTrue(Dates.parse(now.from) >= LocalDate.now())
        assertEquals(listOf(3, listOf("nature"), sylhet), listOf(now.days, now.themes, now.place))
    }

    @Test fun aStoryNeedsSomethingToTell() {
        show(desk = desk(listOf(trip().copy(stops = emptyList())))) { stage = it; RecapStory(TripView(it, it.book.trip("t")!!, null, emptyMap())) }
        assertFalse(shows(word(R.string.astra_story_get)))
    }
}
