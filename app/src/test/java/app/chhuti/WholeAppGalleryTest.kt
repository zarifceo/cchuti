package app.chhuti

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import app.chhuti.ui.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Every tab inside the real app with its floating bar, from top to end, and the pages no other gallery shows. Only with CHHUTI_SCREENS=1. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
open class WholeAppGalleryTest : ScreenTest() {
    protected open val look = "light"
    @Before fun onlyWhenAsked() {
        assumeTrue(System.getenv("CHHUTI_SCREENS") == "1")
        System.getenv("CHHUTI_PHOTOS")?.let { File(it).copyRecursively(File(app.cacheDir, "pictures"), overwrite = true) }
    }

    /** As far down as the page goes. */
    private fun end() {
        val tall = hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        repeat(12) { ui.onAllNodes(tall).fetchSemanticsNodes().indices.forEach { i -> runCatching { ui.onAllNodes(tall)[i].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 2500f) } } }; ui.waitForIdle() }
        Thread.sleep(300)
    }
    private fun tabs(name: String) {
        for ((i, tab) in listOf(R.string.base_home, R.string.base_discover, R.string.base_astra, R.string.base_book, R.string.base_community).withIndex()) {
            ui.onNode(hasText(word(tab)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performSemanticsAction(SemanticsActions.OnClick)
            Thread.sleep(700); shot("app-$look-$name-$i"); end(); shot("app-$look-$name-$i-end")
        }
    }
    @Test fun firstRun() { open(emptyList()); tabs("new") }
    @Test fun withTrips() { open(listOf(content.trip("krabi", 46), content.trip("istanbul", 110, 7), content.trip("agra", -200))); tabs("trips") }

    @Test fun otherPages() {
        val trip = content.trip("krabi", 46).let { it.copy(costs = listOf(CostItem("a", "Boat", 9_000, "Activities", "p0"))) }
        val stop = trip.stops.first().id
        val pages = listOf<Pair<String, @Composable (TripView) -> Unit>>(
            "stop" to { StopPage(it, stop) }, "bill" to { BillPage(it, null) }, "oldbill" to { BillPage(it, "a") }, "edit" to { TripForm(it.trip, Page.NewTrip()) },
            "together" to { TogetherPage(it) }, "history" to { HistoryPage(it) }, "compare" to { ComparePage(it) }, "backups" to { BackupsPage() }, "sources" to { SourcesPage() }, "privacy" to { PrivacyPage {} }, "join" to { JoinPage("") },
            "day" to { DayPicker(null, {}) {} }, "range" to { RangePicker(LocalDate.now(), LocalDate.now().plusDays(3), {}) { _, _ -> } }, "clock" to { ClockPicker("14:30", {}) {} },
            "ask" to { Ask(word(R.string.unreadable_fresh), word(R.string.unreadable_fresh_text), word(R.string.delete), danger = true, dismiss = {}) {} },
            "currency" to { CurrencySheet(listOf("THB"), {}) {} },
            "banners" to { Column(Modifier.statusBarsPadding().padding(20.dp), Arrangement.spacedBy(10.dp)) { Tone.entries.forEach { tone -> Banner(word(R.string.unsaved_text), tone = tone, title = word(R.string.unsaved_title), action = word(R.string.try_again)) } } },
        )
        val now = mutableIntStateOf(0)
        show(listOf(trip)) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { key(now.intValue) { tripView("krabi")?.let { pages[now.intValue].second(it) } } } }
        pages.forEachIndexed { i, (name, _) -> ui.runOnIdle { now.intValue = i }; Thread.sleep(500); shot("app-$look-page-$name") }
    }
}
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class DarkWholeAppGalleryTest : WholeAppGalleryTest() { override val look = "dark" }
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class BlackWholeAppGalleryTest : WholeAppGalleryTest() { override val look = "black"; override val pure = true }
@Config(qualifiers = "bn-w360dp-h780dp-420dpi", fontScale = 1.3f) class BengaliWholeAppGalleryTest : WholeAppGalleryTest() { override val look = "bn" }
@Config(qualifiers = "w360dp-h740dp-320dpi", fontScale = 2f) class LargeWholeAppGalleryTest : WholeAppGalleryTest() { override val look = "large" }
