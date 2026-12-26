package app.chhuti

import app.chhuti.ui.Page
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Pictures of the main screens in every look the app has. Only with CHHUTI_SCREENS=1. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
open class GalleryTest : ScreenTest() {
    protected open val look = "light"
    @Before fun onlyWhenAsked() = assumeTrue(System.getenv("CHHUTI_SCREENS") == "1")

    @Test fun mainScreens() {
        val guide = content.atlas.guide("tokyo")!!
        val start = LocalDate.now().plusDays(60)
        val people = listOf("Rafi", "Nila", "Tuli", "Abir").mapIndexed { i, name -> Traveller("p$i", name, if (i == 3) "Child" else "Adult") }
        val trip = Trip("t", "Tokyo in spring", Dates.format(start), Dates.format(start.plusDays(4)), 600_000, people, memo = "Buy Suica cards at the airport.",
            costs = listOf(CostItem("a", "Flights", 280_000, "Flights", "p0"), CostItem("b", "Ryokan dinner", 9_840, "Food", "p1", currency = "JPY", original = "12000", rate = "0.82", participants = listOf("p0", "p1", "p2"))),
            stops = guide.places.take(5).mapIndexed { i, tip -> Stop(guide.stop(tip), Dates.format(start), if (i == 0) "09:00" else "", id = "s$i") }).repaired().withGuide(guide)
        open(listOf(trip))
        shot("$look-0-home")
        press(R.string.base_discover); shot("$look-1-discover")
        press(R.string.disc_where); shot("$look-2-where")
        press(R.string.back)
        press(R.string.base_home)
        press("Tokyo in spring"); shot("$look-5-overview")
        press(R.string.part_plan); shot("$look-6-plan")
        press(R.string.part_money); shot("$look-7-money")
        press(R.string.part_prepare); shot("$look-8-prepare")
    }
}

@Config(qualifiers = "w411dp-h891dp-night-420dpi") class DarkGalleryTest : GalleryTest() { override val look = "dark" }
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class BlackGalleryTest : GalleryTest() { override val look = "black"; override val pure = true }
@Config(qualifiers = "bn-w411dp-h891dp-420dpi") class BengaliGalleryTest : GalleryTest() { override val look = "bn" }
@Config(qualifiers = "w320dp-h640dp-320dpi", fontScale = 1.6f) class LargeTextGalleryTest : GalleryTest() { override val look = "large" }
