package app.chhuti

import androidx.compose.foundation.background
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

    private fun home(name: String, trips: List<Trip>) { show(trips) { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(androidx.compose.material3.MaterialTheme.colorScheme.background)) { HomeTab() } }; ui.waitForIdle(); await { runCatching { ui.onAllNodes(androidx.compose.ui.test.hasText(word(R.string.home_free_title))).fetchSemanticsNodes() }.isSuccess }; Thread.sleep(1500); shot("$look-home-$name") }
    @Test fun first() = home("first", emptyList())
    @Test fun next() = home("next", listOf(content.trip("krabi", 46, name = "Krabi with the cousins"), content.trip("istanbul", 110, 7), content.trip("kathmandu", 80, plan = false), content.trip("tokyo", -12), content.trip("agra", -200)))
    @Test fun today() = home("today", listOf(content.trip("kuala-lumpur", -1, name = "KL long weekend"), content.trip("krabi", 60)))
}
@Config(qualifiers = "w411dp-h2300dp-night-420dpi") class DarkHomeGalleryTest : HomeGalleryTest() { override val look = "dark" }
@Config(qualifiers = "bn-w411dp-h2300dp-420dpi") class BengaliHomeGalleryTest : HomeGalleryTest() { override val look = "bn" }
@Config(qualifiers = "w360dp-h2300dp-320dpi", fontScale = 2f) class LargeHomeGalleryTest : HomeGalleryTest() { override val look = "large" }

abstract class PagesGalleryTest : ScreenTest() {
    protected open val look = "light"
    @org.junit.Before fun onlyWhenAsked() { assumeTrue(System.getenv("CHHUTI_SCREENS") == "1"); app.home.settings.name = "Nila Rahman" }
    private val back = Backend(Project("http://127.0.0.1:1", "sb_publishable_x"), Supabase(object : Transport { override suspend fun request(path: String, method: String, token: String?, body: kotlinx.serialization.json.JsonObject?) = throw java.io.IOException("offline") }).let { it }, SessionKeeper(Supabase(object : Transport { override suspend fun request(path: String, method: String, token: String?, body: kotlinx.serialization.json.JsonObject?) = throw java.io.IOException("offline") }), object : Vault { override fun read(key: String): String? = null; override fun write(values: Map<String, String?>) {} }, "http://127.0.0.1:1"))

    private fun signIn(name: String, step: Int?) {
        val model = SignInModel(back)
        ui.setContent { ChhutiTheme { SignInFlow(app.home, back, model) } }
        Thread.sleep(600)
        if (step != null) press(step)
        Thread.sleep(600); shot("$look-sign-$name")
    }
    @Test fun welcome() = signIn("welcome", null)
    @Test fun create() = signIn("create", R.string.create_account)
    @Test fun gate() { ui.setContent { ChhutiTheme { DeviceGate(app.home) {} } }; Thread.sleep(600); shot("$look-sign-gate") }
    @Test fun form() { show { TripForm(null, Page.NewTrip(content.atlas.guide("kathmandu")!!.place, adults = 4)) }; Thread.sleep(600); shot("$look-form") }
    @Test fun emptyForm() { show { TripForm(null, Page.NewTrip()) }; shot("$look-form-empty") }
}
@Config(qualifiers = "w411dp-h891dp-420dpi") class LightPagesGalleryTest : PagesGalleryTest()
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class DarkPagesGalleryTest : PagesGalleryTest() { override val look = "dark" }
@Config(qualifiers = "bn-w411dp-h891dp-420dpi") class BengaliPagesGalleryTest : PagesGalleryTest() { override val look = "bn" }
@Config(qualifiers = "w360dp-h740dp-320dpi", fontScale = 2f) class LargePagesGalleryTest : PagesGalleryTest() { override val look = "large" }
