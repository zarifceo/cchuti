package app.chhuti

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chhuti.ui.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config

/** The shared pieces next to each other. Only with CHHUTI_SCREENS=1. */
@Config(qualifiers = "w411dp-h1500dp-420dpi")
open class LookTest : ScreenTest() {
    protected open val look = "light"
    @Before fun onlyWhenAsked() = assumeTrue(System.getenv("CHHUTI_SCREENS") == "1")

    protected open val black = false

    @Test fun pieces() {
        show(black = black) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Sky()
                Column(Modifier.padding(20.dp).padding(top = 40.dp), Arrangement.spacedBy(16.dp)) {
                    Title("Good morning, Nila", line = "Where shall we go next?") { Avatar("Nila R", 46.dp) }
                    AstraBar("Plan 4 days somewhere warm in January", prompts = listOf("A beach with halal food", "Under ৳50,000", "With my parents")) {}
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Door(Icons.Rounded.Flight, "Flights") {}; Door(Icons.Rounded.Hotel, "Stays", back = MaterialTheme.colorScheme.primaryContainer, front = MaterialTheme.colorScheme.onPrimaryContainer) {}
                        Door(Icons.Rounded.Train, "Trains", back = MaterialTheme.colorScheme.tertiaryContainer, front = MaterialTheme.colorScheme.onTertiaryContainer) {}; Door(Icons.Rounded.Attractions, "Things to do") {}
                    }
                    PhotoCard("Tokyo in spring", Modifier.fillMaxWidth().height(210.dp), "Tokyo → Kyoto · 5 days", MaterialTheme.shapes.large, true, { Cover("agra", "agra", listOf("city"), it) }, { Tag("In 12 days", Modifier.padding(14.dp)) }) {}
                    Ticket(foot = { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Stat("08:40", "Leaves"); Stat("৳48,200", "For four", color = MaterialTheme.colorScheme.primary) } }) { Hint("Flight · Thu 5 Mar"); Text("DAC  →  NRT", style = MaterialTheme.typography.headlineLarge) }
                    Progress(0.62f)
                    Row(verticalAlignment = Alignment.CenterVertically) { Prints(3, Modifier.size(150.dp)) { i, m -> KindTile(listOf("beach", "mosque", "market")[i], "$i", m) }; Thinking(listOf("Looking at 24 places in Krabi"), Modifier.weight(1f)) }
                }
                FloatingBar(listOf(BarItem(Icons.Outlined.Luggage, Icons.Rounded.Luggage, "Home"), BarItem(Icons.Outlined.Explore, Icons.Rounded.Explore, "Discover"), BarItem(Icons.Rounded.AutoAwesome, Icons.Rounded.AutoAwesome, "Astra"),
                    BarItem(Icons.Outlined.ConfirmationNumber, Icons.Rounded.ConfirmationNumber, "Book"), BarItem(Icons.Outlined.Groups, Icons.Rounded.Groups, "Community")), 0, Modifier.align(Alignment.BottomCenter)) {}
            }
        }
        shot("$look-0-look")
    }
}
@Config(qualifiers = "w411dp-h1500dp-night-420dpi") class DarkLookTest : LookTest() { override val look = "dark" }
@Config(qualifiers = "w411dp-h1500dp-night-420dpi") class BlackLookTest : LookTest() { override val look = "black"; override val black = true }
