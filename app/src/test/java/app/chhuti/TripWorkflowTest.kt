package app.chhuti

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TripWorkflowTest {
    @get:Rule val folder = TemporaryFolder()

    private val trip = Trip(
        "family", "Family trip", "2027-02-08", "2027-02-14", 250000,
        List(4) { Traveller("$it", "Person $it", if (it < 2) "Adult" else "Child") },
    )

    @Test fun fullOfflineTripSurvivesRestartAndExports() {
        val file = File(folder.root, "state.json")
        val country = Json.decodeFromString<CountryFile>(File("../countries/malaysia.json").readText())
        val selected = trip.chooseDestination(country.id)
        val planned = selected.copy(
            checkedDocuments = country.documents.take(2).map { it.id },
            days = selected.days.mapIndexed { i, day -> day.copy(title = "Visit $i", notes = "Train at 10:0$i") },
            costs = listOf(CostItem("1", "Flights", 120000, "Trip"), CostItem("2", "Hotel", 45000, "Trip")),
        )
        TripStore(file).save(AppState(listOf(selected)))
        TripStore(file).save(AppState(listOf(planned)))
        val restored = TripStore(file).load().trips.single()
        assertEquals(planned, restored)
        assertEquals(7, restored.days.size)
        val text = ExportTrip.render(restored, country)
        assertTrue(text.contains("Total entered: ৳1,77,400"))
        assertEquals(2, text.lines().count { it.startsWith("[x]") })
        restored.days.forEach { assertTrue(it.title in text && it.notes in text) }
        country.sources.forEach { assertTrue(it.url in text) }
        assertEquals(restored, restored.chooseDestination("malaysia"))
        assertTrue(restored.chooseDestination("thailand").checkedDocuments.isEmpty())
        TripStore(file).save(AppState())
        assertTrue(TripStore(file).load().trips.isEmpty())
    }

    @Test fun corruptFileIsNotTreatedAsEmpty() {
        val file = folder.newFile()
        file.writeText("{")
        assertThrows(IllegalArgumentException::class.java) { TripStore(file).load() }
        assertEquals("{", file.readText())
    }

    @Test fun missingRateIsExplicitInExport() {
        val country = Json.decodeFromString<CountryFile>(File("../countries/singapore.json").readText())
        assertTrue("Visa fees excluded" in ExportTrip.render(trip.chooseDestination(country.id), country))
    }
}
