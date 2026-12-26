package app.chhuti.logic

import app.chhuti.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate

/** The planner with the guides, rules, prices and warnings that ship with the app. */
class WhereToGoTest {
    private fun files(folder: String) = File("../$folder").listFiles { f -> f.name.endsWith(".json") && f.name != "credits.json" }!!.sorted().map { it.readText() }
    private val atlas = Atlas(files("destinations").map(::parseDestination))
    private val rules = CountryCatalog(files("countries").map(::parseCountry))
    private val prices = contentJson.decodeFromString(PricesFile.serializer(), File("../data/prices.json").readText())
    private val advice = contentJson.decodeFromString(AdviceFile.serializer(), File("../data/advice.json").readText())
    private val rates = listOf("USD", "THB", "SGD", "MYR", "JPY", "INR", "EUR").associateWith { BigDecimal(1) }
    private val today = LocalDate.parse("2026-12-26")
    private val friends = Wish("2027-02-09", "2027-02-14", adults = 4, budget = 250_000, themes = listOf("beach", "food"))

    private fun ask(wish: Wish, world: Atlas = atlas, warnings: Map<String, TravelAdvice> = emptyMap()) = suggest(wish, world, rules::get, prices.levels, today, rates, warnings)

    @Test fun everyCountryIsAnsweredOnceWithTheBestOnTop() {
        val found = ask(friends)
        assertEquals(atlas.countries.size, found.map { it.country.id }.distinct().size)
        assertEquals(found.map { it.answer.ordinal }.sorted(), found.map { it.answer.ordinal })
        assertEquals(Answer.YES, found.first().answer)
        assertTrue("beach" in found.first().themes && "food" in found.first().themes)
        // Countries without reviewed rules are never presented as possible.
        found.filter { it.visa == null && it.country.id != HOME_COUNTRY }.forEach { assertEquals(it.country.id, Answer.UNKNOWN, it.answer) }
    }

    @Test fun moneyIsWhatIsLeftForOnePersonAndDay() {
        val home = ask(friends).first { it.country.id == HOME_COUNTRY }
        assertEquals(250_000L / 4 / 6, home.daily)
        assertEquals(home.daily, home.worth)
        assertNull(home.visa)
        val thailand = ask(friends).first { it.country.id == "thailand" }
        assertEquals((250_000L - thailand.visa!!.cost.taka!!) / 4 / 6, thailand.daily)
        val withFare = ask(friends.copy(fares = mapOf("thailand" to 40_000))).first { it.country.id == "thailand" }
        assertEquals((250_000L - thailand.visa!!.cost.taka!! - 160_000) / 4 / 6, withFare.daily)
        // A fare that eats the whole budget turns the answer into a no.
        assertEquals(Answer.NO, ask(friends.copy(fares = mapOf("thailand" to 90_000))).first { it.country.id == "thailand" }.answer)
        assertTrue(ask(friends.copy(budget = 0)).all { it.daily == null })
    }

    @Test fun everyPriceLevelBelongsToACountryWithGuides() {
        assertTrue(prices.levels.isNotEmpty())
        val known = ask(friends).filter { it.country.id != HOME_COUNTRY }
        assertTrue("Most countries need a price level", known.count { it.prices != null } > known.size * 0.8)
        known.forEach { place -> place.prices?.let { assertTrue("${place.country.id} $it", it in 0.3..12.0) } }
    }

    @Test fun aDeadlineThatHasPassedIsNoForNow() {
        val soon = ask(friends.copy(from = "2026-12-29", to = "2027-01-02"))
        assertEquals(Answer.NO, soon.first { it.country.id == "thailand" }.answer)
        assertEquals(Answer.YES, soon.first { it.country.id == HOME_COUNTRY }.answer)
    }

    @Test fun closedAndWarnedPlacesAreNeverSuggested() {
        val shut = atlas.guides.filter { it.state != null }
        assertTrue(shut.isNotEmpty())
        for (themes in listOf(emptyList(), listOf("mountains"), listOf("nature", "adventure"))) for (month in 1..12) {
            val from = LocalDate.of(2027, month, 5)
            val named = ask(friends.copy(from = "$from", to = "${from.plusDays(5)}", themes = themes)).flatMap { listOf(it.guide) + it.also }
            assertTrue(named.none { it.state != null })
        }
        assertTrue(atlas.routes.all { route -> route.guides.all { atlas.guide(it)?.state == null } })
        // A country whose only guide is closed has nothing to offer.
        val only = Atlas(listOf(atlas.country("nepal")!!.let { it.copy(guides = listOf(it.guides.first().copy(state = "closed", note = "x")), routes = emptyList()) }))
        assertTrue(ask(friends, only).isEmpty())
    }

    @Test fun onlyAWarningAboutTheWholeCountryCounts() {
        val plain = ask(friends).first { it.country.id == "thailand" }
        val parts = ask(friends, warnings = mapOf("thailand" to TravelAdvice(listOf("avoid_all_travel_to_parts"), "2026-12-01", "https://example.org"))).first { it.country.id == "thailand" }
        assertNull(parts.advice)
        assertEquals(plain.score, parts.score, 1e-9)
        val whole = ask(friends, warnings = mapOf("thailand" to TravelAdvice(listOf("avoid_all_but_essential_travel_to_whole_country"), "2026-12-01", "https://example.org"))).first { it.country.id == "thailand" }
        assertNotNull(whole.advice)
        assertEquals(plain.score - 4, whole.score, 1e-9)
        assertTrue(advice.countries.keys.all { atlas.country(it) != null })
    }

    @Test fun seasonsFollowTheDaysInEachMonth() {
        val guide = testGuide("x", "X", "", 0.0, 0.0).copy(bestMonths = listOf(1))
        fun at(a: String, b: String) = guide.season(LocalDate.parse(a), LocalDate.parse(b))
        assertEquals(Season.GOOD, at("2027-01-10", "2027-01-15"))
        assertEquals(Season.MIXED, at("2027-01-30", "2027-02-04"))
        assertEquals(Season.POOR, at("2027-06-01", "2027-06-05"))
    }

    @Test fun otherPassportsAreSentToCheck() {
        val mixed = ask(friends.copy(otherPassports = 1)).first { it.country.id == "thailand" }
        assertTrue(Issue.OTHER_PASSPORTS in mixed.visa!!.issues)
        assertEquals(Answer.UNKNOWN, ask(friends.copy(otherPassports = 4)).first { it.country.id == "thailand" }.answer)
    }

    @Test fun bengaliRulesOnlyChangeTheWords() {
        for (file in File("../countries").listFiles { f -> f.name.endsWith(".json") }!!) {
            val english = parseCountry(file.readText())
            val bengali = parseCountry(inBengali(file.readText(), File("../countries/bn/${file.name}").readText()))
            assertEquals(english.sources.map { it.url }, bengali.sources.map { it.url })
            assertEquals(english.documents.map { it.id }, bengali.documents.map { it.id })
            assertNotEquals(file.name, english.visa.headline, bengali.visa.headline)
            val from = LocalDate.parse(friends.from)
            val people = List(4) { Traveller("$it", "", "Adult") }
            fun facts(c: CountryFile) = VisaEngine.assess(c, from, from.plusDays(5), people, 250_000, today, rates = rates).let { listOf(it.fit, it.applyBy, it.cost.taka, it.issues) }
            assertEquals(facts(english), facts(bengali))
        }
        assertEquals("""{"a":"x"}""", inBengali("""{"a":"x"}""", null))
    }

    @Test fun makkahIsNotSuggestedAroundHajj() {
        fun cities(from: String, to: String) = ask(friends.copy(from = from, to = to, themes = listOf("faith"))).first { it.country.id == "saudi-arabia" }.let { listOf(it.guide) + it.also }.map { it.id }
        assertTrue("makkah" !in cities("2027-05-20", "2027-05-25"))
        assertTrue("makkah" !in cities("2027-04-01", "2027-04-08"))
        assertTrue("makkah" in cities("2027-03-01", "2027-03-06"))
        val guide = atlas.guide("makkah")!!
        assertNull(guide.shutDuring("2027-05-22", "2027-05-30"))
    }

    @Test fun theFilesSayWhatIsUnknownAndWhoPaysLess() {
        assertTrue(VisaEngine.cost(rules.get("philippines")!!, 4, 0, false, rates).unknown)
        assertEquals(40L, VisaEngine.cost(rules.get("sri-lanka")!!, 2, 2, false, rates).charges.sumOf { it.taka!! })
    }

    @Test fun theMonthWithMostDaysCounts() {
        assertEquals(2, mainMonth(LocalDate.parse("2027-01-30"), LocalDate.parse("2027-02-05")))
        assertEquals(1, mainMonth(LocalDate.parse("2027-01-30"), LocalDate.parse("2027-02-02")))
    }

    @Test fun theTownYouLeaveFromIsNotASuggestion() {
        fun home(airport: String) = ask(friends.copy(themes = emptyList(), airport = airport)).first { it.country.id == HOME_COUNTRY }.let { listOf(it.guide) + it.also }.map { it.id }
        assertFalse("dhaka" in home("DAC"))
        assertFalse("sylhet" in home("ZYL"))
    }
}
