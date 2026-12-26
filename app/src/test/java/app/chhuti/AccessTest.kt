package app.chhuti

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import app.chhuti.ui.*
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File

/** Every main page as TalkBack meets it: each thing to tap has a name and room for a finger, each page has a heading, and no label is cut off. */
@Config(qualifiers = "w360dp-h1600dp-320dpi")
open class AccessTest : ScreenTest() {
    protected open val name = "en"

    @Test fun everythingHasANameAndRoom() {
        val trip = content.trip("krabi", 46).let { it.copy(costs = listOf(CostItem("a", "Boat", 9_000, "Activities", "p0", original = "9000", rate = "1")), bookings = listOf(Booking("Stay", "Railay Village", it.startDate, "Code 4471", "stay", "14:00")), checklist = listOf(PackingItem("Passport", false, "c1"))) }
        val stop = trip.stops.first().id
        fun part(name: String): @Composable () -> Unit = { tripView("krabi")?.let { TripPage(it, name) } }
        fun trip(body: @Composable (TripView) -> Unit): @Composable () -> Unit = { tripView("krabi")?.let { body(it) } }
        val pages = listOf<Pair<String, @Composable () -> Unit>>(
            "home" to { HomeTab() }, "discover" to { DiscoverTab() }, "astra" to { AstraTab() }, "book" to { BookTab() }, "community" to { CommunityTab() },
            "overview" to part(""), "plan" to part("plan"), "map" to part("map"), "bookings" to part("book"), "money" to part("money"), "prepare" to part("prepare"), "memories" to part("memories"),
            "stop" to trip { StopPage(it, stop) }, "bill" to trip { BillPage(it, null) }, "form" to { TripForm(null, Page.NewTrip()) }, "guide" to { GuidePage("krabi") }, "country" to { CountryPage("thailand", null) }, "route" to { RoutePage("japan-by-rail") },
            "place" to { PlacePage(content.atlas.guide("tokyo")!!.stops.first(), null) }, "saved" to { SavedPage() }, "where" to { WherePage() }, "dream" to { DreamPage(Page.Dream()) }, "flight" to { BookingPage(Page.Booking("FLIGHT", "krabi")) }, "stay" to { BookingPage(Page.Booking("STAY", "krabi")) },
            "import" to { ImportPage(Page.Import(null)) }, "reader" to { ReaderPage(null) }, "phrases" to { PhrasesPage("thailand") }, "profile" to { ProfilePage(null) }, "world" to { WorldPage() }, "guideastra" to trip { AstraOnTrip(it, "") }, "compare" to trip { ComparePage(it) }, "sources" to { SourcesPage() }, "privacy" to { PrivacyPage {} },
        )
        val now = mutableIntStateOf(0)
        show(listOf(trip, content.trip("agra", -200))) { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { CompositionLocalProvider(LocalMapCanvas provides { _, _, _, _, m -> Box(m) }) { key(now.intValue) { pages[now.intValue].second() } } } }
        val found = mutableListOf<String>()
        pages.forEachIndexed { i, (page, _) ->
            ui.runOnIdle { now.intValue = i }; ui.waitForIdle(); Thread.sleep(250); ui.waitForIdle()
            val touch = with(ui.density) { 40.dp.toPx() }
            for (node in ui.onAllNodes(hasClickAction()).fetchSemanticsNodes()) {
                val said = node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text } + node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ") + (node.config.getOrNull(SemanticsProperties.EditableText)?.text ?: "")
                if (said.isBlank()) found += "$page: something to tap at ${node.boundsInRoot} has no name"
                val size = node.touchBoundsInRoot
                val whole = node.boundsInRoot.width >= node.size.width - 1 && node.boundsInRoot.height >= node.size.height - 1 // and not half scrolled away
                if (whole && size.height > 1 && (size.height < touch || size.width < touch)) found += "$page: '$said' is only ${(size.width / ui.density.density).toInt()} x ${(size.height / ui.density.density).toInt()} dp"
            }
            if (ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).fetchSemanticsNodes().isEmpty()) found += "$page: no heading"
            for (node in ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()) {
                val laid = mutableListOf<TextLayoutResult>(); ui.runOnIdle { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(laid) }
                laid.firstOrNull()?.let { r -> 
                    val text = r.layoutInput.text.text
                    if (r.lineCount > 0 && r.isLineEllipsized(r.lineCount - 1)) found += "$page: cut off: ${text.take(70)}"
                    for (line in 0 until r.lineCount - 1) { val end = r.getLineEnd(line); if (end in 1 until text.length && text[end - 1].isLetter() && text[end].isLetter()) found += "$page: broken word: ${text.take(70)}" }
                }
            }
        }
        File("build/access-$name.txt").writeText(found.distinct().joinToString("\n"))
        assertTrue(found.distinct().joinToString("\n"), found.none { "no name" in it || "no heading" in it || "is only" in it || "broken word" in it })
    }
}
@Config(qualifiers = "bn-w360dp-h1600dp-320dpi") class BengaliAccessTest : AccessTest() { override val name = "bn" }
@Config(qualifiers = "w360dp-h1600dp-320dpi", fontScale = 1.3f) class LargerAccessTest : AccessTest() { override val name = "en13" }
@Config(qualifiers = "w360dp-h1600dp-320dpi", fontScale = 2f) class LargestAccessTest : AccessTest() { override val name = "en20" }
@Config(qualifiers = "bn-w360dp-h1600dp-320dpi", fontScale = 2f) class BengaliLargestAccessTest : AccessTest() { override val name = "bn20" }
