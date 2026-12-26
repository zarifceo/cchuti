package app.chhuti

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import app.chhuti.ui.*
import kotlinx.serialization.json.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File

/**
 * Pictures of the screens for finding somewhere to go. Only with CHHUTI_SCREENS=1. Nothing is fetched here: photos that lie
 * in the folder CHHUTI_PHOTOS, named like the app's own picture cache, are shown as if they had been seen before.
 */
@Config(qualifiers = "w411dp-h891dp-420dpi")
open class DiscoverGalleryTest : ScreenTest() {
    protected open val look = "light"
    protected open val long = false
    @Before fun onlyWhenAsked() {
        assumeTrue(System.getenv("CHHUTI_SCREENS") == "1")
        System.getenv("CHHUTI_PHOTOS")?.let { File(it).copyRecursively(File(app.cacheDir, "pictures"), overwrite = true) }
    }

    @Test fun screens() {
        val pages = buildList<Pair<String, @Composable () -> Unit>> {
            add("discover" to { DiscoverTab() })
            add("guide" to { GuidePage("krabi") })
            add("tokyo" to { GuidePage("tokyo") })
            add("country" to { CountryPage("nepal", null) })
            add("route" to { RoutePage("japan-by-rail") })
            add("place" to { PlacePage(content.atlas.guide("tokyo")!!.stops.first(), null) })
            add("saved" to { SavedPage() })
            add("where" to { WherePage() })
        }
        val now = mutableStateOf(0)
        lateinit var stage: Stage
        show { stage = it; Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { CompositionLocalProvider(LocalMapCanvas provides { _, _, _, _, m -> Box(m) }) { key(now.value) { pages[now.value].second() } } } }
        ui.runOnIdle { stage.book.edit { state -> state.copy(saved = listOf("tokyo", "krabi", "agra").flatMap { id -> content.atlas.guide(id)!!.let { listOf(it.place) + it.stops.take(3) } } + Place("Kawran Café", "Dhaka, Bangladesh", 23.75, 90.39, "bangladesh")) } }
        pages.forEachIndexed { i, (name, _) -> ui.runOnIdle { now.value = i }; Thread.sleep(600); shot("disc-$look-$name") }
        if (long) { press(R.string.show_places); Thread.sleep(400); shot("disc-$look-answers"); return }
        press(R.string.disc_next); shot("disc-$look-where2"); press(R.string.disc_next); shot("disc-$look-where3"); press(R.string.disc_next); Thread.sleep(300); shot("disc-$look-where4")
        press(R.string.show_places); Thread.sleep(400); shot("disc-$look-answers")
        ui.runOnIdle { now.value = 0 }
        press(R.string.search_hint); enter(R.string.search_label, if (look == "bn") "জাপান" else "ja"); Thread.sleep(400); shot("disc-$look-search")
    }
}
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class DarkDiscoverGalleryTest : DiscoverGalleryTest() { override val look = "dark" }
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class BlackDiscoverGalleryTest : DiscoverGalleryTest() { override val look = "black"; override val pure = true }
@Config(qualifiers = "bn-w411dp-h891dp-420dpi") class BengaliDiscoverGalleryTest : DiscoverGalleryTest() { override val look = "bn" }
@Config(qualifiers = "w360dp-h740dp-320dpi", fontScale = 2f) class LargeTextDiscoverGalleryTest : DiscoverGalleryTest() { override val look = "large" }
/** The whole of each page at once. */
@Config(qualifiers = "w411dp-h3200dp-240dpi") class LongDiscoverGalleryTest : DiscoverGalleryTest() { override val look = "long"; override val long = true }
@Config(qualifiers = "bn-w360dp-h4200dp-night-240dpi", fontScale = 1.3f) class LongDarkDiscoverGalleryTest : DiscoverGalleryTest() { override val look = "longdark"; override val long = true }
