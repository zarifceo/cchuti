package app.chhuti

import app.chhuti.ui.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.robolectric.annotation.Config
import java.time.LocalDate

internal fun Content.trip(guide: String, inDays: Long, days: Long = 5, name: String? = null, people: Int = 4, plan: Boolean = true): Trip {
    val start = LocalDate.now().plusDays(inDays)
    val names = listOf("Rafi Ahmed", "Nila Rahman", "Tuli", "Abir", "Maya")
    val base = Trip(guide, name ?: atlas.guide(guide)!!.name, Dates.format(start), Dates.format(start.plusDays(days - 1)), 240_000, List(people) { Traveller("p$it", names[it], "Adult") }, destination = atlas.guide(guide)!!.place).repaired()
    return if (plan) base.withGuide(atlas.guide(guide)!!) else base
}

/** Pictures of this agent's screens in every look. Only with CHHUTI_SCREENS=1. */
@Config(qualifiers = "w411dp-h2300dp-420dpi")
open class HomeGalleryTest : ScreenTest() {
    protected open val look = "light"
    @org.junit.Before fun onlyWhenAsked() { assumeTrue(System.getenv("CHHUTI_SCREENS") == "1"); app.home.settings.name = "Nila Rahman" }

    private fun home(name: String, trips: List<Trip>) { show(trips) { HomeTab() }; ui.waitForIdle(); await { runCatching { ui.onAllNodes(androidx.compose.ui.test.hasText(word(R.string.home_free_title))).fetchSemanticsNodes() }.isSuccess }; Thread.sleep(1500); shot("$look-home-$name") }
    @Test fun first() = home("first", emptyList())
    @Test fun next() = home("next", listOf(content.trip("krabi", 46, name = "Krabi with the cousins"), content.trip("istanbul", 110, 7), content.trip("kathmandu", 80, plan = false), content.trip("tokyo", -12), content.trip("agra", -200)))
    @Test fun today() = home("today", listOf(content.trip("kuala-lumpur", -1, name = "KL long weekend"), content.trip("krabi", 60)))
}
@Config(qualifiers = "w411dp-h2300dp-night-420dpi") class DarkHomeGalleryTest : HomeGalleryTest() { override val look = "dark" }
@Config(qualifiers = "bn-w411dp-h2300dp-420dpi") class BengaliHomeGalleryTest : HomeGalleryTest() { override val look = "bn" }
@Config(qualifiers = "w360dp-h2300dp-320dpi", fontScale = 2f) class LargeHomeGalleryTest : HomeGalleryTest() { override val look = "large" }
