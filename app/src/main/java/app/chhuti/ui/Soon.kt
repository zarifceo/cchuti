package app.chhuti.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

// Each of these moves to its own file as the screen is built. Nothing may be left here in a release.
@Composable internal fun HomeTab() = TripsTab()
@Composable internal fun DiscoverTab() = ExploreTab()
@Composable internal fun AstraTab() = Text("Astra")
@Composable internal fun BookTab() = Text("Book")
@Composable internal fun CommunityTab() = Text("Community")
@Composable internal fun WherePage() = WhereTab()
@Composable internal fun SavedPage() = SavedTab()
@Composable internal fun ProfilePage(lock: (() -> Unit)?) = ProfileTab(lock)
@Composable internal fun DreamPage(start: Page.Dream) = Text("Dream")
@Composable internal fun PlacePage(place: app.chhuti.Place, trip: String?) = Text(place.name)
@Composable internal fun BookingPage(page: Page.Booking) = Text(page.need)
@Composable internal fun ImportPage(page: Page.Import) = Text("Import")
@Composable internal fun ReaderPage(country: String?) = Text("Reader")
@Composable internal fun PhrasesPage(country: String) = Text(country)
@Composable internal fun PostPage(id: String) = Text(id)
@Composable internal fun PersonPage(id: String) = Text(id)
@Composable internal fun ComposePage(page: Page.Compose) = Text(page.kind)
@Composable internal fun EditPersonPage() = Text("Edit")
@Composable internal fun WorldPage() = Text("World")
@Composable internal fun AstraOnTrip(view: TripView, ask: String) = Text(ask)
@Composable internal fun ChatPage(view: TripView) = Text("Chat")
@Composable internal fun RecapPage(view: TripView) = Text("Recap")
