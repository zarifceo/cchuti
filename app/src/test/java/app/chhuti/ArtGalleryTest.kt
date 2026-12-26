package app.chhuti

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import app.chhuti.ui.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config
import java.time.Instant

/** Pictures of the globe, the stamps and the share cards in every look. Only with CHHUTI_SCREENS=1. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
open class ArtGalleryTest : ScreenTest() {
    protected open val look = "light"
    @Before fun onlyWhenAsked() = assumeTrue(System.getenv("CHHUTI_SCREENS") == "1")

    private fun page(body: @Composable ColumnScope.() -> Unit) = ui.setContent { ChhutiTheme { Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp), Arrangement.spacedBy(16.dp), content = body) } }
    protected fun photo(id: String) = app.assets.open("destinations/covers/$id.webp").use(BitmapFactory::decodeStream)!!
    private fun guide(id: String) = content.atlas.guide(id)!!
    private fun name(id: String) = guide(id).let { if (look == "bn") it.nameBn else it.name }
    private fun pin(id: String, face: Boolean = false) = guide(id).let { GlobePin(id, it.lat, it.lon, name(id), if (face) photo(id).asImageBitmap() else null) }
    private fun arc(from: String, to: String, flight: Boolean = true) = GlobeArc(guide(from).lat, guide(from).lon, guide(to).lat, guide(to).lon, flight)

    @Test fun globe() {
        val far = GlobeState(24.0, 78.0, spin = false); val close = GlobeState(16.0, 103.0, 2.6f, spin = false)
        val visited = setOf("BD", "IN", "NP", "TH", "SG", "MV", "TR", "JP")
        page {
            Globe(far, visited, listOf(pin("dhaka"), pin("istanbul", true), pin("tokyo", true), pin("male")), listOf(arc("dhaka", "istanbul"), arc("dhaka", "tokyo"), arc("dhaka", "male")), modifier = Modifier.fillMaxWidth().height(400.dp))
            Globe(close, visited, listOf(pin("dhaka"), pin("krabi", true), pin("singapore")), listOf(arc("dhaka", "krabi"), arc("krabi", "singapore", false)), modifier = Modifier.fillMaxWidth().height(400.dp))
        }
        await { far.ready && close.ready }
        shot("$look-art-1-globe")
    }

    @Test fun globeFromEverySide() {
        val states = listOf(80.0 to 20.0, -80.0 to 0.0, 0.0 to -160.0, -30.0 to -80.0, 45.0 to -100.0, 5.0 to 20.0, -25.0 to 135.0, 60.0 to 100.0).map { (lat, lon) -> GlobeState(lat, lon, spin = false) }
        page {
            states.chunked(2).forEach { row -> Row { row.forEach { Globe(it, setOf("RU", "US", "FR", "AQ", "FJ", "BR", "NZ"), emptyList(), emptyList(), modifier = Modifier.weight(1f).height(200.dp), sun = Instant.parse("2026-06-21T06:00:00Z"), chosen = "AU") } } }
        }
        await { states.all { it.ready } }
        shot("$look-art-2-sides")
    }
}

@Config(qualifiers = "w411dp-h891dp-night-420dpi") class DarkArtGalleryTest : ArtGalleryTest() { override val look = "dark" }
@Config(qualifiers = "bn-w411dp-h891dp-420dpi") class BengaliArtGalleryTest : ArtGalleryTest() { override val look = "bn" }
