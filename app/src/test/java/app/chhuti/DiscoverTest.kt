package app.chhuti

import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import app.chhuti.ui.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate

/** Finding somewhere to go: the Discover tab, guides, countries, places and "Where can we go?". */
@Config(qualifiers = "w411dp-h891dp-420dpi")
class DiscoverTest : ScreenTest() {
    private val quiet: MapCanvas = { _, _, _, _, modifier -> androidx.compose.foundation.layout.Box(modifier) }
    private lateinit var stage: Stage
    private fun page(trips: List<Trip> = emptyList(), body: @Composable () -> Unit) = show(trips) { stage = it; CompositionLocalProvider(LocalMapCanvas provides quiet) { body() } }
    private fun top() = ui.runOnIdle { stage.nav.top.page }
    /** Brings a line of the page into view. */
    private fun reach(text: String) { ui.waitForIdle(); if (!shows(text)) ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text) or hasAnyDescendant(hasText(text))); sees(text) }
    private fun reach(id: Int, vararg values: Any) = reach(word(id, *values))
    private fun saved() = (stage.book.view.value as Shelf.Open).state.saved
    private fun soon(days: Long = 40) = Dates.format(LocalDate.now().plusDays(days))
    private fun trip(vararg stops: Stop) = Trip("t", "Krabi together", soon(), soon(44), 0, listOf(Traveller("p", "Rafi", "Adult")), stops = stops.toList()).repaired().withGuide(content.atlas.guide("krabi")!!).copy(stops = stops.toList())

    @Test fun everyCountryIsInARegionAndCanBeReached() {
        assertEquals(emptyList<String>(), content.atlas.countries.filter { Region.known(it.iso) == null }.map { it.id })
        page { DiscoverTab() }
        val byRegion = content.atlas.countries.groupBy(Region::of)
        assertEquals(Region.entries.toSet(), byRegion.keys)
        reach(R.string.countries)
        val row = hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.HorizontalScrollAxisRange) and Region.entries.map { hasAnyDescendant(hasText(word(it.label))) }.reduce { a, b -> a or b }
        for (region in Region.entries) {
            reach(R.string.countries)
            ui.onAllNodes(row).onLast().performScrollToNode(hasText(word(region.label)))
            press(region.label)
            byRegion.getValue(region).forEach { country ->
                ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasAnyDescendant(hasText(country.name, substring = true)) or hasText(country.name, substring = true))
                assertTrue(country.name, shows(country.name, part = true))
            }
        }
    }

    @Test fun easyEntryOnlyComesFromOpenRecentReviewedRules() {
        val today = LocalDate.parse("2026-12-26")
        val easy = easyEntry(content, today)
        assertTrue(easy.isNotEmpty())
        easy.forEach { (country, rules) ->
            assertEquals(country.id, rules.id)
            assertTrue(rules.visa.kind == "visa_free" || rules.visa.kind == "on_arrival")
            assertEquals("open", rules.visa.status)
        }
        assertEquals("Old rules promise nothing", 0, easyEntry(content, today.plusYears(3)).size)
    }

    @Test fun waysOutOfDiscover() {
        page { DiscoverTab() }
        press(R.string.disc_where); assertEquals(Page.Where, top())
        press(R.string.tab_saved); assertEquals(Page.Saved, top())
        press(R.string.disc_world); assertEquals(Page.World, top())
        reach(R.string.disc_astra); press(R.string.disc_astra); assertEquals(Page.Dream(), top())
    }

    @Test fun aMoodShowsItsPlacesAndCloses() {
        page { DiscoverTab() }
        reach(R.string.disc_moods); press(R.string.theme_beach)
        val beach = content.atlas.guides.filter { "beach" in it.themes && it.state == null }
        sees(word(R.string.theme_beach))
        assertTrue(beach.any { shows(it.name) })
        press(R.string.back)
        sees(word(R.string.explore_title))
    }

    @Test fun aCountryIsFoundByItsName() {
        page { DiscoverTab() }
        press(R.string.search_hint)
        enter(R.string.search_label, "Japan")
        sees(word(R.string.disc_country))
        ui.onAllNodes(hasText("Japan") and hasText(word(R.string.disc_country)) and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(Page.OfCountry("japan"), top())
    }

    @Test fun aGuideLeadsToAstraByHandAndToItsPlaces() {
        page { GuidePage("krabi") }
        val krabi = content.atlas.guide("krabi")!!
        press(R.string.disc_with_astra); assertEquals(Page.Dream(krabi.place), top())
        press(R.string.disc_by_hand); assertEquals(Page.NewTrip(krabi.place), top())
        press(word(R.string.save_named, krabi.name)); assertEquals(listOf("krabi"), saved().map { it.guide })
        reach(R.string.disc_dont_miss); reach(R.string.disc_more_places)
        krabi.places.drop(4).forEach { reach(it.name) }
        reach(R.string.food); reach(R.string.when_to_go); reach(R.string.good_to_know); reach(R.string.disc_credits)
        press(krabi.places.last().name)
        assertEquals(krabi.stops.last(), (top() as Page.OfPlace).place)
    }

    @Test fun aCountryKeepsEveryRuleSourceAndDate() {
        page { CountryPage("thailand", null) }
        val rules = content.country("thailand")!!
        reach(rules.visa.headline); reach(rules.visa.summary)
        reach(app.resources.getQuantityString(R.plurals.disc_open_points, rules.unconfirmed.size, rules.unconfirmed.size))
        press(R.string.disc_rules_all)
        rules.unconfirmed.forEach { reach("• $it") }
        reach(rules.visa.stayNote); reach(rules.visa.fee.label)
        rules.documents.forEach { reach(it.text) }
        reach(rules.visa.applyHow)
        rules.arrival.forEach { reach(it.name) }
        rules.sources.forEach { source -> assertTrue(source.title, shows(source.title, part = true)) }
        reach(R.string.rules_disclaimer)
        reach(R.string.disc_phrases); press(R.string.disc_phrases); assertEquals(Page.Phrases("thailand"), top())
        reach(R.string.disc_reader); press(R.string.disc_reader); assertEquals(Page.Reader("thailand"), top())
    }

    @Test fun aPlaceGoesStraightIntoTheTripItWasOpenedFrom() {
        val stop = content.atlas.guide("krabi")!!.stops.first()
        page(listOf(trip())) { PlacePage(stop, "t") }
        sees(content.atlas.point(stop)!!.tip)
        press(R.string.add_to_trip)
        await { stage.book.trip("t")!!.stops.singleOrNull()?.place == stop }
        sees(word(R.string.disc_in_trip))
        reach(R.string.tours); press(R.string.tours); assertEquals(Page.Booking("ACTIVITY", "t"), top())
        reach(R.string.near_halal); press(R.string.near_halal); sees(word(R.string.look_around))
    }

    @Test fun ticketsAreLookedForWhereThePlaceIs() {
        val stop = content.atlas.guide("bangkok")!!.stops.first()
        page(listOf(trip())) { PlacePage(stop, "t") }
        reach(R.string.tours); press(R.string.tours)
        val opened = top() as Page.Booking
        assertEquals("t", opened.trip)
        Wanted.of(opened.item)!!.let { assertEquals(listOf("bangkok", soon(), soon(44)), listOf(it.to!!.guide, it.start, it.end)) }
    }

    @Test fun seasonIdeasLeaveOutCountriesThatGiveFewVisas() {
        val limited = content.atlas.countries.filter { (content.country(it.id)?.visa?.status ?: "open") != "open" }
        assertTrue(limited.isNotEmpty())
        for (month in listOf(20L, 80L, 200L)) {
            val from = LocalDate.now().plusDays(month)
            val shown = seasonIdeas(content, Dates.format(from), Dates.format(from.plusDays(9)))
            assertEquals(emptyList<String>(), shown.map { it.country }.filter { id -> limited.any { it.id == id } })
        }
    }

    @Test fun aLimitedVisaIsSaidOnTheGuide() {
        val india = content.atlas.country("india")!!.guides.first { it.state == null }
        page { GuidePage(india.id) }
        reach(R.string.food); ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(word(R.string.disc_visa_limited), substring = true))
        sees(word(R.string.disc_visa_limited), part = true)
    }

    @Test fun aCountryNobodyKnowsClosesItself() {
        page { if (stage.nav.top.page is Page.OfCountry) CountryPage("atlantis", null) }
        ui.runOnIdle { stage.nav.open(Page.OfCountry("atlantis")) }
        await { top() == Page.Tabs }
    }

    @Test fun aFareIsForgottenWithItsDays() {
        lateinit var home: Home
        var span = ""
        page { span = dates(soon(), soon(44)); home = stage.home; remember { home.settings.wish = Wish(soon(), soon(44), fares = mapOf("thailand" to 40_000)); 0 }; WherePage() }
        ui.waitForIdle(); press(span); press(many(7)); press(R.string.update_places)
        await { ui.runOnIdle { home.settings.wish!!.days == 7 } }
        assertTrue(home.settings.wish!!.fares.isEmpty())
    }

    @Test fun aPlaceFromTheWorldShowsCreditedPhotosFromClose() {
        answer = { url ->
            if ("commons.wikimedia.org" !in url) throw IOException("offline")
            Json.parseToJsonElement("""{"query":{"pages":[{"title":"File:Old pier.jpg","imageinfo":[{"mime":"image/jpeg","thumburl":"https://upload.wikimedia.org/a.jpg","descriptionurl":"https://commons.wikimedia.org/wiki/File:Old_pier.jpg","extmetadata":{"Artist":{"value":"<b>Someone Kind</b>"},"LicenseShortName":{"value":"CC BY 4.0"},"LicenseUrl":{"value":"https://creativecommons.org/licenses/by/4.0"}}}]}]}}""").jsonObject
        }
        page { PlacePage(Place("Old Pier", "Somewhere", 10.0, 10.0), null) }
        sees(word(R.string.photos_note))
        reach(R.string.disc_credits); press(R.string.disc_credits)
        sees("Someone Kind"); sees("CC BY 4.0")
    }

    @Test fun whereAsksOneThingAtATimeAndAnswers() {
        page { WherePage() }
        sees(word(R.string.disc_step_when)); press(many(5)); press(R.string.disc_next)
        sees(word(R.string.disc_step_who)); press(word(R.string.more_of, word(R.string.adults))); press(R.string.disc_next)
        sees(word(R.string.disc_step_money)); press(Words(app).taka(180_000)); press(R.string.disc_next)
        sees(word(R.string.disc_step_mood)); press(R.string.theme_beach); press(R.string.show_places)
        sees(word(R.string.disc_best_fit))
        val wish = ui.runOnIdle { stage.home.settings.wish!! }
        assertEquals(listOf(5L, 3L, 180_000L), listOf(wish.days.toLong(), wish.people.toLong(), wish.budget))
        assertEquals(listOf("beach"), wish.themes)
        press(Words(app).taka(180_000)); sees(word(R.string.disc_step_money)); press(R.string.update_places)
        sees(word(R.string.disc_best_fit))
    }
    private fun many(days: Int) = app.resources.getQuantityString(R.plurals.days, days, days)

    @Test fun savedPlacesCanBeTakenAwayAndComeBack() {
        page { SavedPage() }
        val krabi = content.atlas.guide("krabi")!!
        ui.runOnIdle { stage.book.toggleSaved(krabi.stops.first()) }
        reach(krabi.places.first().name)
        press(word(R.string.remove_saved, krabi.places.first().name))
        await { saved().isEmpty() }
        sees(word(R.string.saved_empty_title))
    }

    @Test fun monthsReadAsSpans() {
        assertEquals(listOf(11 to 3), monthRuns(listOf(11, 12, 1, 2, 3)))
        assertEquals(listOf(3 to 4, 10 to 11), monthRuns(listOf(10, 3, 11, 4)))
        assertEquals(listOf(1 to 12), monthRuns((1..12).toList()))
        assertEquals(listOf(7 to 7), monthRuns(listOf(7)))
        assertEquals(emptyList<Pair<Int, Int>>(), monthRuns(emptyList()))
    }

    @Test fun everyPictureNamesItsMakerAndLicence() {
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0/", licenceUrl("CC BY-SA 4.0"))
        assertEquals("https://creativecommons.org/licenses/by/2.5/in/", licenceUrl("CC BY 2.5 in"))
        assertEquals("https://creativecommons.org/publicdomain/zero/1.0/", licenceUrl("CC0"))
        assertEquals("", licenceUrl("Public domain"))
        val shot = Shot("A.jpg", "Ana", "CC BY 4.0")
        val bundled = Credit("Taj", "Yann", "CC BY-SA 4.0", "x", "page")
        // Our own drawing covers the photo, so its maker isn't named for something that isn't there.
        val credits = creditsOf(listOf(Shown("Agra", "agra", shot), Shown("Krabi", "krabi", shot), Shown("Hanoi", "hanoi", shot), Shown("None")), setOf("agra", "krabi"), mapOf("agra" to bundled))
        assertEquals(listOf("Agra" to "Yann", "Hanoi" to "Ana"), credits.map { it.first to it.second.artist })
    }

    @Test fun moodsNeverShareAPicture() {
        val moods = moodFaces(content, 1)
        assertEquals(moods.size, moods.map { it.second.id }.toSet().size)
        assertTrue(moods.all { (theme, guide) -> theme in guide.themes && guide.state == null })
    }
}
