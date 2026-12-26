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

    private fun page(body: @Composable ColumnScope.() -> Unit) = ui.setContent { ChhutiTheme(pure = pure) { Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp), Arrangement.spacedBy(16.dp), content = body) } }
    protected fun photo(id: String) = app.assets.open("destinations/covers/$id.webp").use(BitmapFactory::decodeStream)!!
    private fun guide(id: String) = content.atlas.guide(id)!!
    private fun name(id: String) = guide(id).let { if (look == "bn") it.nameBn else it.name }
    private fun pin(id: String, face: Boolean = false) = guide(id).let { GlobePin(id, it.lat, it.lon, name(id), if (face) photo(id).asImageBitmap() else null) }
    private fun arc(from: String, to: String, flight: Boolean = true) = GlobeArc(guide(from).lat, guide(from).lon, guide(to).lat, guide(to).lon, flight)

    @Test fun globe() {
        val far = GlobeState(24.0, 78.0, spin = false); val close = GlobeState(16.0, 103.0, 2.6f, spin = false)
        val visited = setOf("BD", "IN", "NP", "TH", "SG", "MV", "TR", "JP")
        page {
            Globe(far, visited, listOf(pin("dhaka"), pin("istanbul", true), pin("tokyo", true), pin("male")), listOf(arc("dhaka", "istanbul"), arc("dhaka", "tokyo"), arc("dhaka", "male"), arc("dhaka", "cairo")), modifier = Modifier.fillMaxWidth().height(400.dp), still = true)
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

    private fun stamp(id: String, from: String, to: String) = guide(id).let { g -> StampArt(name(id), content.atlas.country(g.country)!!.let { if (look == "bn") it.nameBn else it.name }, content.atlas.country(g.country)!!.iso, from, to, g.themes, "$id/$from") }
    private val seen by lazy { listOf(stamp("tokyo", "2026-03-28", "2026-04-02"), stamp("krabi", "2025-12-12", "2025-12-16"), stamp("coxs-bazar", "2025-02-21", "2025-02-23"), stamp("istanbul", "2024-10-04", "2024-10-09"),
        stamp("kathmandu", "2024-03-03", "2024-03-06"), stamp("kuala-lumpur", "2023-11-10", "2023-11-14"), stamp("singapore", "2023-11-14", "2023-11-14"), stamp("pokhara", "2022-05-02", "2022-05-06")) }

    @Test fun stamps() {
        page { StampShape.entries.zip(seen).chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { row.forEach { (shape, art) -> Stamp(art, size = 178.dp, shape = shape, tilt = 0f) } } } }
        shot("$look-art-3-stamps")
    }

    @Test fun stampPage() { page { StampPage(seen) }; shot("$look-art-4-page") }

    @Test fun stickers() {
        val views = listOf("beach", "mountains", "city", "nature", "faith", "culture", "family", "")
        page { views.zip(seen).chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { row.forEach { (theme, art) -> Sticker(art.copy(themes = listOf(theme), id = art.id + theme), size = 178.dp) } } } }
        shot("$look-art-5-stickers")
    }

    @Test fun shareCards() {
        val words = Words(app)
        val people = List(4) { Traveller("$it", "Someone", "Adult") }
        fun trip(name: String, from: String, to: String, vararg cities: Pair<String, String>): Trip {
            var trip = Trip("t", name, from, to, 0, people).repaired()
            val each = trip.days.size / cities.size
            cities.forEachIndexed { i, (id, by) -> trip = trip.assignCity(i * each, if (i == cities.lastIndex) trip.days.lastIndex else (i + 1) * each - 1, guide(id).place, by) }
            return trip.copy(destination = guide(cities[0].first).place, countryId = guide(cities[0].first).country).withPlacesFrom(guide(cities[0].first), listOf(from))
        }
        val bn = look == "bn"
        val credit = content.credits.getValue("tokyo").let { words(R.string.photo_by, it.artist, it.license) }
        val japan = trip(if (bn) "বসন্তে জাপান, পরিবারের সবাই মিলে" else "Japan in spring, with the whole family", "2027-03-28", "2027-04-06", "tokyo" to "Flight", "kyoto" to "Train", "osaka" to "Train")
            .shareCard(content.atlas, words, photo("tokyo"), credit, if (bn) "চেরি ফুল আর গরম রামেন, আবার আসব!" else "Cherry blossom, hot ramen, and we are coming back.")
        val beach = trip(if (bn) "কক্সবাজারে তিন দিন" else "Three days by the sea", "2027-01-14", "2027-01-16", "coxs-bazar" to "Bus").shareCard(content.atlas, words)
        lateinit var scheme: androidx.compose.material3.ColorScheme
        page { scheme = MaterialTheme.colorScheme; ShareCardPicture(japan, ShareStyle.POSTCARD, Modifier.fillMaxWidth()) }
        shot("$look-art-6-preview")
        for ((name, card) in listOf("japan" to japan, "beach" to beach)) for (style in card.styles) kotlinx.coroutines.runBlocking {
            val file = ShareCards.save(app, ShareCards.render(app, card, style, scheme), card.title)
            file.copyTo(java.io.File("build/screens/$look-share-$name-${style.name.lowercase()}.png"), overwrite = true)
        }
    }
}

@Config(qualifiers = "w411dp-h891dp-night-420dpi") class DarkArtGalleryTest : ArtGalleryTest() { override val look = "dark" }
@Config(qualifiers = "w411dp-h891dp-night-420dpi") class BlackArtGalleryTest : ArtGalleryTest() { override val look = "black"; override val pure = true }
@Config(qualifiers = "bn-w411dp-h891dp-420dpi") class BengaliArtGalleryTest : ArtGalleryTest() { override val look = "bn" }
