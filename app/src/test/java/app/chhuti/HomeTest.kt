package app.chhuti

import androidx.compose.foundation.background
import androidx.compose.ui.test.performTextReplacement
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

/** What Home, the form, the profile, the world, the recap and the first screens do. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
class HomeTest : ScreenTest() {
    private lateinit var stage: Stage
    private fun page(trips: List<Trip> = emptyList(), body: @androidx.compose.runtime.Composable () -> Unit) = show(trips) { stage = it; body() }
    private val top get() = ui.runOnIdle { stage.nav.top.page }
    private val saved get() = (stage.book.view.value as Shelf.Open).state

    @Test fun firstRunInvitesToPlan() {
        page { HomeTab() }
        press(R.string.home_first_go); assertTrue(top is Page.Dream)
        ui.runOnIdle { stage.nav.back() }
        press(R.string.home_first_self); assertTrue(top is Page.NewTrip)
    }

    @Test fun nextTripShowsItsVisaAndItsShortcuts() {
        page(listOf(content.trip("krabi", 46))) { HomeTab() }
        sees(word(R.string.home_next_visa, "Thailand"))
        press(R.string.home_book)
        assertEquals(Page.OfTrip("krabi", "book"), top)
        ui.runOnIdle { stage.nav.back() }
        press(R.string.home_your_profile); assertEquals(Page.Profile, top)
        ui.runOnIdle { stage.nav.back() }
        press(R.string.home_door_import); assertTrue(top is Page.Import)
    }

    @Test fun deletedTripsComeBack() {
        page(listOf(content.trip("krabi", 46))) { HomeTab() }
        kotlinx.coroutines.runBlocking { stage.book.opened() }
        ui.runOnIdle { stage.book.delete("krabi") }
        await { saved.trips.isEmpty() }
        press(word(R.string.recently_deleted) + " (1)"); press(R.string.bring_back)
        await { saved.trips.map { it.id } == listOf("krabi") }
    }

    @Test fun formMakesATripWithTheSuggestedPlan() {
        page { TripForm(null, Page.NewTrip(content.atlas.guide("kathmandu")!!.place, adults = 2)) }
        press(R.string.home_form_names)
        val fields = ui.onAllNodes(androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasText(word(R.string.person_name)))
        assertEquals(2, fields.fetchSemanticsNodes().size)
        listOf("Rafi", "Nila").forEachIndexed { i, name -> fields[i].performTextReplacement(name) }
        enter(R.string.budget_total, "৯০০০০")
        press(R.string.create_trip)
        await { saved.trips.size == 1 }
        saved.trips.single().let { assertEquals(listOf("Rafi", "Nila"), it.travellers.map { p -> p.name }); assertEquals(90_000L, it.budgetBdt.toLong()); assertTrue(it.stops.isNotEmpty()) }
    }

    @Test fun missingNamesOpenTheirFields() {
        page { TripForm(null, Page.NewTrip(adults = 2)) }
        press(R.string.home_form_names); enter(R.string.person_name, ""); press(R.string.home_form_names)
        assertFalse(shows(word(R.string.person_name)))
        press(R.string.create_trip)
        sees(word(R.string.need_people)); assertTrue(saved.trips.isEmpty())
        assertTrue(shows(word(R.string.person_name)))
    }

    @Test fun profileReachesEverything() {
        page(listOf(content.trip("krabi", -90))) { ProfilePage {} }
        for ((label, goal) in listOf(R.string.home_world to Page.World, R.string.privacy to Page.Privacy, R.string.sources to Page.Sources)) { press(label); assertEquals(goal, top); ui.runOnIdle { stage.nav.back() } }
        press(R.string.theme_dark); assertEquals("dark", stage.home.settings.theme.value); ui.runOnIdle { stage.home.settings.theme("") }
        assertTrue(shows(word(R.string.lock_planner)) && shows(word(R.string.reminders)))
        // Only people with an account can sign out of it.
        assertFalse(shows(word(R.string.sign_out)))
        press(R.string.edit_name); enter(R.string.person_name, "Tuli"); press(R.string.done)
        sees("Tuli")
    }

    @Test fun accountOffersBackupsCommunityAndLeaving() {
        val desk = Desk(TripBook(TripStore(file.also { TripStore(it).save(AppState()) }), { it.upgraded() }), Identity("00000000-0000-0000-0000-000000000000", "nila@example.invalid"))
        show(desk = desk) { stage = it; ProfilePage(null) }
        press(R.string.home_community); assertEquals(Page.EditPerson, top); ui.runOnIdle { stage.nav.back() }
        press(R.string.backups); assertEquals(Page.Backups, top)
        assertTrue(shows(word(R.string.sign_out)) && shows(word(R.string.delete_account)))
    }

    @Test fun worldCountsOnlyWhatHasHappened() {
        page(listOf(content.trip("krabi", -90), content.trip("istanbul", 60))) { WorldPage() }
        sees(word(R.string.home_stamps))
        assertTrue(shows("Krabi", part = true)); assertFalse(shows(", Türkiye", part = true))
        press(R.string.home_coming)
    }

    @Test fun recapAsksForStarsAndKeepsThem() {
        page(listOf(content.trip("krabi", -20))) { tripView("krabi")?.let { RecapPage(it) } }
        sees(word(R.string.home_recap_rate))
        press(app.resources.getQuantityString(R.plurals.stars, 5, 5))
        await { saved.trips.single().stops.count { it.stars == 5 } == 1 }
        // It stays in the list, so that a slip can be put right, and joins the best places.
        sees(word(R.string.home_recap_best)); sees(word(R.string.home_recap_rate))
        press(R.string.home_recap_memories); assertEquals(Page.OfTrip("krabi", "memories"), top)
    }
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
@Config(qualifiers = "w411dp-h2300dp-night-420dpi") class BlackHomeGalleryTest : HomeGalleryTest() { override val look = "black"; override val pure = true }
@Config(qualifiers = "bn-w411dp-h2300dp-420dpi") class BengaliHomeGalleryTest : HomeGalleryTest() { override val look = "bn" }
@Config(qualifiers = "w360dp-h2300dp-320dpi", fontScale = 2f) class LargeHomeGalleryTest : HomeGalleryTest() { override val look = "large" }

abstract class PagesGalleryTest : ScreenTest() {
    protected open val look = "light"
    @org.junit.Before fun onlyWhenAsked() { assumeTrue(System.getenv("CHHUTI_SCREENS") == "1"); app.home.settings.name = "Nila Rahman" }
    private val back = Backend(Project("http://127.0.0.1:1", "sb_publishable_x"), Supabase(object : Transport { override suspend fun request(path: String, method: String, token: String?, body: kotlinx.serialization.json.JsonObject?) = throw java.io.IOException("offline") }).let { it }, SessionKeeper(Supabase(object : Transport { override suspend fun request(path: String, method: String, token: String?, body: kotlinx.serialization.json.JsonObject?) = throw java.io.IOException("offline") }), object : Vault { override fun read(key: String): String? = null; override fun write(values: Map<String, String?>) {} }, "http://127.0.0.1:1"))

    private fun signIn(name: String, step: Int?) {
        val model = SignInModel(back)
        ui.setContent { ChhutiTheme(pure = pure) { SignInFlow(app.home, back, model) } }
        Thread.sleep(600)
        if (step != null) press(step)
        Thread.sleep(600); shot("$look-sign-$name")
    }
    @Test fun welcome() = signIn("welcome", null)
    @Test fun create() = signIn("create", R.string.create_account)
    @Test fun gate() { ui.setContent { ChhutiTheme(pure = pure) { DeviceGate(app.home) {} } }; Thread.sleep(600); shot("$look-sign-gate") }
    @Test fun form() { show { TripForm(null, Page.NewTrip(content.atlas.guide("kathmandu")!!.place, adults = 4)) }; Thread.sleep(600); shot("$look-form") }
    private val lived by lazy { listOf(content.trip("kyoto", -20, 6, "Kyoto in autumn").let { it.copy(stops = it.stops.mapIndexed { i, s -> s.copy(stars = if (i < 4) 5 - i / 2 else 0, reflection = if (i == 0) "Gold on still water. We stayed until closing." else "") }) }, content.trip("krabi", -300), content.trip("istanbul", -420, 7), content.trip("kathmandu", -500), content.trip("coxs-bazar", -90, 3), content.trip("kuala-lumpur", 60)) }
    private fun tall(name: String, trips: List<Trip>, body: @androidx.compose.runtime.Composable () -> Unit) { show(trips) { body() }; Thread.sleep(2500); ui.waitForIdle(); Thread.sleep(1500); shot("$look-$name") }
    @Test @Config(qualifiers = "+h2300dp") fun profile() = tall("profile", lived) { ProfilePage(null) }
    @Test @Config(qualifiers = "+h2300dp") fun profileNew() = tall("profile-new", emptyList()) { ProfilePage(null) }
    @Test @Config(qualifiers = "+h2300dp") fun world() = tall("world", lived) { WorldPage() }
    @Test fun worldNew() = tall("world-new", emptyList()) { WorldPage() }
    @Test @Config(qualifiers = "+h2600dp") fun recap() = tall("recap", lived) { tripView("kyoto")?.let { RecapPage(it) } }
    @Test fun poster() { show(lived) { WorldPage() }; Thread.sleep(2500); press(R.string.home_share_world); Thread.sleep(1500); shot("$look-poster") }
    @Test @Config(qualifiers = "+h2500dp") fun account() {
        TripStore(file).save(AppState(lived))
        show(desk = Desk(TripBook(TripStore(file), { it.upgraded() }), Identity("00000000-0000-0000-0000-000000000000", "nila@example.invalid"))) { ProfilePage(null) }
        Thread.sleep(3000); shot("$look-account")
    }
    @Test fun wholeApp() { open(listOf(content.trip("krabi", 46, name = "Krabi with the cousins"), content.trip("istanbul", 110, 7))); Thread.sleep(1500); shot("$look-app-home") }
    @Test fun emptyForm() { show { TripForm(null, Page.NewTrip()) }; shot("$look-form-empty") }
}
@Config(qualifiers = "w411dp-h891dp-420dpi") class LightPagesGalleryTest : PagesGalleryTest()
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class DarkPagesGalleryTest : PagesGalleryTest() { override val look = "dark" }
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class BlackPagesGalleryTest : PagesGalleryTest() { override val look = "black"; override val pure = true }
@Config(qualifiers = "bn-w411dp-h891dp-420dpi") class BengaliPagesGalleryTest : PagesGalleryTest() { override val look = "bn" }
@Config(qualifiers = "w360dp-h740dp-320dpi", fontScale = 2f) class LargePagesGalleryTest : PagesGalleryTest() { override val look = "large" }
