package app.chhuti

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import app.chhuti.ui.*
import kotlinx.coroutines.delay
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Pictures of Astra's screens. Only with CHHUTI_SCREENS=1. Photos come from the folder CHHUTI_PHOTOS, nothing is fetched. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
open class AstraGalleryTest : ScreenTest() {
    protected open val look = "light"
    @Before fun onlyWhenAsked() {
        assumeTrue(System.getenv("CHHUTI_SCREENS") == "1")
        System.getenv("CHHUTI_PHOTOS")?.let { File(it).copyRecursively(File(app.cacheDir, "pictures"), overwrite = true) }
    }

    @Test fun screens() {
        val astra = AstraStandIn()
        val today = LocalDate.now()
        val bangkok = content.atlas.guide("bangkok")!!
        val me = listOf(Traveller("1", "Nila", "Adult"), Traveller("2", "Ma", "Adult"))
        fun trip(id: String, name: String, start: LocalDate, days: Long, guide: Guide) = Trip(id, name, Dates.format(start), Dates.format(start.plusDays(days - 1)), 0, me, destination = guide.place, countryId = content.atlas.countryOf(guide.place)?.id,
            stops = guide.stops.filter { it.name != "Wat Arun" }.take(3).mapIndexed { i, place -> Stop(place, Dates.format(start), listOf("09:00", "11:00", "14:00")[i], 60, id = "$id$i") }).repaired()
        TripStore(file).save(AppState(listOf(trip("t", if (look == "bn") "মাকে নিয়ে ব্যাংকক" else "Bangkok with Ma", today.plusDays(24), 4, bangkok), trip("o", if (look == "bn") "পোখারা" else "Pokhara", today.minusDays(90), 3, content.atlas.guide("pokhara")!!))))
        val desk = Desk(TripBook(TripStore(file), { it.upgraded() }), astra = astra.api)
        var page by mutableStateOf<(@Composable () -> Unit)>({ AstraTab() })
        var turn by mutableIntStateOf(0)
        lateinit var stage: Stage
        show(desk = desk) { stage = it; Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { key(turn) { page() } } }
        fun view() = TripView(stage, stage.book.trip("t")!!, null, emptyMap())
        fun put(name: String, body: @Composable () -> Unit) { ui.runOnIdle { page = body; turn++ }; Thread.sleep(700); shot("ai-$look-$name") }
        fun still(name: String) { ui.waitForIdle(); Thread.sleep(700); shot("ai-$look-$name") }

        still("tab")
        put("dream") { DreamPage(Page.Dream()) }
        press(R.string.theme_beach); press(R.string.theme_food); still("feel")
        press(R.string.astra_next); still("who"); press(R.string.astra_next); still("when"); press(R.string.astra_next); still("from"); press(R.string.astra_next)
        ui.runOnIdle { stage.astra.draft { it.copy(budget = 100_000) } }; ui.runOnIdle { turn++ }; still("money"); press(R.string.astra_next); still("style"); press(R.string.astra_next); still("words")
        press(R.string.astra_find_places); still("consent"); press(R.string.astra_ask_yes)
        await { stage.astra.draftNow?.match != null }; still("where")
        ui.runOnIdle { stage.astra.draft { it.copy(place = content.atlas.guide("krabi")!!.place, step = "way") } }; still("way")
        astra.wait = { delay(6000) }
        ui.runOnIdle { stage.astra.draft { it.copy(step = "build") } }; ui.waitForIdle(); Thread.sleep(1500); shot("ai-$look-build0"); Thread.sleep(1500); shot("ai-$look-build")
        await { stage.astra.draftNow?.trip != null }; astra.wait = null
        still("review"); put("tabdraft") { AstraTab() }
        put("trip") { AstraOnTrip(view(), "") }
        val ask = if (look == "bn") "প্রথম দিন বৃষ্টি হলে কী করব?" else "What if it rains on the first day?"
        put("ask") { AstraOnTrip(view(), ask) }; await { stage.astra.talk("t").turns.value.isNotEmpty() }; still("proposal")
        ui.runOnIdle { stage.astra.talk("t").turns.value = emptyList() }
        put("check0") { AstraOnTrip(view(), CHECK_TRIP) }; await { stage.astra.talk("t").checked.value != null }; Thread.sleep(1200); still("check")
        put("import") { ImportPage(Page.Import(null, "")) }
        put("import1") { ImportPage(Page.Import(null, "BG 388")) }; press(R.string.astra_read_it); await { stage.astra.importing.state.value.value != null }; still("found")
        put("bill0") { ImportPage(Page.Import("t", receipt = true)) }; ui.runOnIdle { stage.astra.receipt(false) { emptyList() } }; still("bill")
        put("reader") { ReaderPage("thailand") }; ui.runOnIdle { stage.astra.read(look == "bn", "en", "x") }; still("read")
        press("ข้าวผัดกุ้ง"); still("show")
        put("phrases0") { PhrasesPage("thailand") }; await { stage.astra.task("phrases thailand").state.value.value != null }; still("phrases")
        astra.trouble = ServiceError(429, "daily_limit", "plans")
        ui.runOnIdle { stage.astra.startDraft(stage.astra.draftNow!!.copy(trip = null, step = "build")) }; put("limit") { DreamPage(Page.Dream()) }
        astra.trouble = null
        ui.runOnIdle { stage.astra.loadAbout(bangkok.stops[0], content.atlas, look == "bn"); stage.astra.loadStory(stage.book.trip("o")!!, content.atlas, look == "bn") }
        put("stories") { androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) { PlaceStory(bangkok.stops[0]); PlaceStory(bangkok.stops[1]); RecapStory(TripView(stage, stage.book.trip("o")!!, null, emptyMap())) } }
    }
}
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class DarkAstraGalleryTest : AstraGalleryTest() { override val look = "dark" }
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class BlackAstraGalleryTest : AstraGalleryTest() { override val look = "black"; override val pure = true }
@Config(qualifiers = "bn-w411dp-h891dp-420dpi") class BengaliAstraGalleryTest : AstraGalleryTest() { override val look = "bn" }
@Config(qualifiers = "w360dp-h740dp-320dpi", fontScale = 2f) class LargeTextAstraGalleryTest : AstraGalleryTest() { override val look = "large" }
/** The whole of each page at once. */
@Config(qualifiers = "w411dp-h2600dp-240dpi") class LongAstraGalleryTest : AstraGalleryTest() { override val look = "long" }
