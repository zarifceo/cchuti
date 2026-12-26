package app.chhuti.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

// Each of these moves to its own file as the screen is built. Nothing may be left here in a release.
@Composable internal fun AstraTab() = Text("Astra")
@Composable internal fun BookTab() = Text("Book")
@Composable internal fun DreamPage(start: Page.Dream) = Text("Dream")
@Composable internal fun BookingPage(page: Page.Booking) = Text(page.need)
@Composable internal fun ImportPage(page: Page.Import) = Text("Import")
@Composable internal fun ReaderPage(country: String?) = Text("Reader")
@Composable internal fun PhrasesPage(country: String) = Text(country)
@Composable internal fun AstraOnTrip(view: TripView, ask: String) = Text(ask)
/** Astra's written story of a finished trip. It stands in the recap, between the numbers and the best places. */
