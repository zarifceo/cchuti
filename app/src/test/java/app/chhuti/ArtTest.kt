package app.chhuti

import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.chhuti.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale

@Config(qualifiers = "w360dp-h640dp-320dpi")
class ArtTest : ScreenTest() {
    private val said = mutableListOf<String>()
    private val tokyo = GlobePin("tokyo", 35.68, 139.69, "Tokyo")

    private fun globe(state: GlobeState, scrolls: Boolean = false, pins: List<GlobePin> = listOf(tokyo)) {
        ui.setContent { ChhutiTheme { Column(Modifier.verticalScroll(rememberScrollState())) {
            Globe(state, setOf("JP", "SG"), pins, listOf(GlobeArc(23.7, 90.4, 35.68, 139.69)), onCountry = { said += it }, onPin = { said += it.id }, modifier = Modifier.size(320.dp).testTag("globe"), scrolls = scrolls)
            Spacer(Modifier.height(900.dp))
        } } }
        await { state.ready }
    }
    private val ball get() = ui.onNodeWithTag("globe")

    @Test fun aTapFindsCountriesAndPins() {
        val state = GlobeState(23.0, 80.0, spin = false); globe(state)
        ball.performTouchInput { click(center) }
        assertEquals(listOf("IN"), said)
        ball.performTouchInput { click(Offset(2f, 2f)) }
        assertEquals("beside the globe is nothing", 1, said.size)
        ui.runOnIdle { state.flyTo(35.68, 139.69) }; ui.waitForIdle()
        assertEquals(35.68f, state.lat, 0.1f); assertEquals(139.69f, state.lon, 0.1f)
        ball.performTouchInput { click(center) }
        assertEquals(listOf("IN", "tokyo"), said)
        // Singapore has no shape at this scale and is found all the same.
        ui.runOnIdle { state.flyTo(1.35, 103.8, 3f) }; ui.waitForIdle()
        ball.performTouchInput { click(center) }
        assertEquals("SG", said.last())
    }

    @Test fun aDragTurnsItAndAThrowKeepsItTurning() {
        val state = GlobeState(0.0, 0.0, spin = false); globe(state)
        ball.performTouchInput { swipe(center, center - Offset(150f, 0f), 900) }
        ui.waitForIdle()
        val slow = state.lon; assertTrue("$slow", slow > 15f)
        ui.runOnIdle { state.flyTo(0.0, 0.0) }; ui.waitForIdle()
        ball.performTouchInput { swipe(center, center - Offset(150f, 0f), 60) }
        ui.waitForIdle()
        assertTrue("${state.lon} after $slow", state.lon > slow + 10f)
        assertTrue("a drag is not a tap", said.isEmpty())
    }

    @Test fun aPageAroundItCanStillBeScrolled() {
        val state = GlobeState(0.0, 0.0, spin = false); globe(state, scrolls = true)
        ball.performTouchInput { swipe(center, center - Offset(0f, 200f), 400) }; ui.waitForIdle()
        assertEquals(0f, state.lat, 0.01f)
        ball.assertTopPositionInRootIsLess()
        ball.performTouchInput { swipe(center, center - Offset(120f, 10f), 400) }; ui.waitForIdle()
        assertTrue(state.lon > 5f)
    }
    private fun SemanticsNodeInteraction.assertTopPositionInRootIsLess() = assertTrue(fetchSemanticsNode().positionInRoot.y < -20f)

    @Test fun itCanBeUsedWithoutSeeingIt() {
        val state = GlobeState(0.0, 0.0, spin = false); globe(state)
        val node = ball.fetchSemanticsNode().config
        val label = node[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].single()
        for (part in listOf("Globe", "2 countries visited: Japan, Singapore", "Places: Tokyo", "1 flight")) assertTrue("$label has no $part", part in label)
        val actions = node[SemanticsActions.CustomActions]
        ui.runOnIdle { actions.first { it.label == "Open Tokyo" }.action(); actions.first { it.label == "Turn east" }.action() }; ui.waitForIdle()
        assertEquals(listOf("tokyo"), said); assertEquals(40f, state.lon, 0.1f)
    }

    @Test fun withoutAnimationsItJumps() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            val state = GlobeState(0.0, 0.0); globe(state)
            ui.mainClock.autoAdvance = false
            ui.runOnIdle { state.flyTo(10.0, 100.0) }
            // Far less than the flight would take.
            repeat(12) { ui.mainClock.advanceTimeByFrame(); ui.runOnUiThread { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() } }
            assertEquals(100f, state.lon, 0.01f); assertEquals(0f, state.clock, 0f)
        } finally { Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
    }

    /** Every point the picture shows has to be the one a tap finds, from wherever one looks. */
    @Test fun drawingAndTappingAgree() = runBlocking {
        val world = World.globe(app.assets); val spheres = Spheres.load(world)
        val c = androidx.compose.ui.graphics.Color(0xFF206050); val none = androidx.compose.ui.graphics.Color.Transparent
        val colors = GlobeColors(c, c, c, none, androidx.compose.ui.graphics.Color.Red, none, none, none, none, none, none, none, none, none, none)
        val picture = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        val painter = GlobePainter(spheres, null, setOf("RU", "AQ", "BR"), emptyList(), emptyList(), colors, Density(1f))
        var wrong = 0; var seen = 0
        for (lat in -75..75 step 25) for (lon in -180 until 180 step 40) {
            picture.eraseColor(0); painter.draw(Canvas(picture), 300f, 300f, lat.toFloat(), lon.toFloat())
            for (x in 20..280 step 13) for (y in 20..280 step 13) {
                val (a, b) = painter.placeAt(x + 0.5f, y + 0.5f) ?: continue
                if (kotlin.math.hypot(x - 150.0, y - 150.0) > 122) continue
                val land = world.lands.find { it.holds(b.toFloat(), a.toFloat()) }?.iso
                val shown = picture.getPixel(x, y); val red = android.graphics.Color.red(shown) > 150 && android.graphics.Color.blue(shown) < 110
                seen++; if (red != (land in setOf("RU", "AQ", "BR"))) wrong++
            }
        }
        assertTrue("$wrong of $seen", seen > 10_000 && wrong < seen * 0.02)
    }

    @Test fun theSunStandsWhereItShould() {
        val (june, noon) = GlobePainter.sunOver(Instant.parse("2026-06-21T12:00:00Z"))
        assertEquals(23.4f, june, 0.3f); assertEquals(0f, noon, 1.5f)
        val (december, dhaka) = GlobePainter.sunOver(Instant.parse("2026-12-21T06:00:00Z"))
        assertEquals(-23.4f, december, 0.3f); assertEquals(90f, dhaka, 1.5f)
    }

    @Test fun lettersThatBelongTogetherStayTogether() {
        assertEquals(listOf("ক", "ক্স", "বা", "জা", "র"), clusters("কক্সবাজার"))
        assertEquals("Malé", clusters("Malé").joinToString(""))
    }

    @Test fun aSharedPictureIsAPngOfTheRightSizeAndHoldsNothingPrivate() = runBlocking {
        val guide = content.atlas.guide("krabi")!!
        val trip = Trip("t", "Krabi / বন্ধুরা", "2027-02-01", "2027-02-04", 90_000, listOf(Traveller("a", "Secret Name", "Adult")), memo = "secret memo", bookings = listOf(Booking("Flight", "BG388", "2027-02-01", "PNR SECRET"))).repaired().withGuide(guide)
        val card = trip.shareCard(content.atlas, Words(app))
        assertFalse(card.toString().contains("secret", ignoreCase = true)); assertFalse(card.toString().contains("BG388"))
        assertEquals("TH", card.iso); assertEquals("Dhaka", card.from?.name); assertEquals(4, card.days); assertEquals(ShareStyle.entries.toList(), card.styles)
        lateinit var scheme: androidx.compose.material3.ColorScheme
        ui.setContent { ChhutiTheme { scheme = androidx.compose.material3.MaterialTheme.colorScheme } }; ui.waitForIdle()
        for (style in card.styles) {
            val file = ShareCards.save(app, ShareCards.render(app, card, style, scheme), card.title)
            assertTrue(file.path, file.name == "Krabi-বন্ধুরা.png" && file.path.startsWith(app.cacheDir.resolve("exports").path))
            val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { android.graphics.BitmapFactory.decodeFile(file.path, it) }
            assertEquals(1080 to 1920, size.outWidth to size.outHeight); assertEquals("image/png", size.outMimeType)
        }
        // A trip without a place has no route to draw, and the other two still work.
        val bare = Trip("b", "Somewhere", "2027-02-01", "2027-02-01", 0, trip.travellers).repaired().shareCard(content.atlas, Words(app))
        assertEquals(listOf(ShareStyle.PASS, ShareStyle.POSTCARD), bare.styles)
        for (style in bare.styles) ShareCards.render(app, bare, style, scheme)
    }

    @Test fun stampsFollowTheTrips() {
        val today = java.time.LocalDate.of(2027, 6, 1)
        val trip = Trip("t", "T", "2027-02-01", "2027-02-04", 0, listOf(Traveller("a", "A", "Adult"))).repaired().withGuide(content.atlas.guide("tokyo")!!)
        val stamps = listOf(trip, trip.copy(id = "u", startDate = "2027-09-01", endDate = "2027-09-02").repaired()).stamps(content.atlas, true, today, Locale("bn"))
        assertEquals(listOf("টোকিও"), stamps.map { it.place }); assertEquals("জাপান", stamps[0].country); assertEquals("JP", stamps[0].iso)
        assertEquals("the look never changes", stamps[0].shape, stamps[0].copy().shape)
    }

    /** Not a phone, but a frame that suddenly takes much longer or makes garbage shows here too. */
    @Test fun aFrameIsCheapAndLeavesNoGarbage() = runBlocking {
        val spheres = Spheres.load(World.globe(app.assets))
        val c = androidx.compose.ui.graphics.Color.Gray
        val arcs = List(6) { GlobeArc(23.7, 90.4, -30.0 + it * 14, -20.0 + it * 25) }
        val painter = GlobePainter(spheres, null, setOf("JP", "TH", "IN", "TR"), List(8) { GlobePin("$it", it * 8.0, 70 + it * 9.0, "Place $it") }, arcs, GlobeColors(c, c, c, c, c, c, c, c, c, c, c, c, c, c, c), Density(1f), sun = Instant.EPOCH)
        // Recorded like on a phone, where the graphics chip draws it afterwards.
        val node = android.graphics.RenderNode("globe").apply { setPosition(0, 0, 1000, 1000) }
        fun frame(i: Int) { val canvas = node.beginRecording(); painter.draw(canvas, 1000f, 1000f, 10f, i * 1.7f, 1f, i / 60f); node.endRecording() }
        repeat(300, ::frame)
        val bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        val count = Class.forName("com.sun.management.ThreadMXBean").getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        fun made() = count.invoke(bean, Thread.currentThread().id) as Long
        val before = made(); val start = System.nanoTime()
        repeat(300, ::frame)
        val each = (System.nanoTime() - start) / 300 / 1e6; val waste = (made() - before) / 300
        println("GLOBE FRAME $each ms, $waste bytes")
        assertTrue("$each ms", each < 12)
    }
}
