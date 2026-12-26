package app.chhuti

import android.graphics.drawable.ColorDrawable
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.chhuti.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/** Dark is grey or black and never blue-green, and nothing white shows before the first frame. */
class AppearanceTest : ScreenTest() {
    private fun Color.tint() = (maxOf(red, green, blue) - minOf(red, green, blue)) * 255
    private fun contrast(a: Color, b: Color) = (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)

    private fun dark(pure: Boolean): Triple<ColorScheme, GlobeColors, List<Color>> {
        lateinit var found: Triple<ColorScheme, GlobeColors, List<Color>>
        ui.setContent { ChhutiTheme("dark", pure) { found = Triple(MaterialTheme.colorScheme, globeColors(), (0..23).map { skyColors(it) }.flatten()) } }
        ui.waitForIdle()
        return found
    }
    private fun check(pure: Boolean) {
        val (c, globe, sky) = dark(pure)
        val grounds = listOf(c.background, c.surface, c.surfaceVariant, c.surfaceContainerLowest, c.surfaceContainerLow, c.surfaceContainer, c.surfaceContainerHigh, c.surfaceContainerHighest, c.outlineVariant)
        for (colour in grounds + sky + listOf(globe.sea, globe.deep, globe.land, globe.border, globe.glow, globe.rim)) assertTrue("$colour is tinted", colour.tint() <= 12)
        if (pure) assertEquals(Color.Black, c.background)
        for (ground in listOf(c.background, c.surfaceContainerLowest, c.surfaceContainerHigh)) for (words in listOf(c.onSurface, c.onSurfaceVariant, c.primary, c.secondary, c.tertiary, c.error)) assertTrue("$words on $ground", contrast(words, ground) >= 4.5f)
        for ((words, ground) in listOf(c.onPrimary to c.primary, c.onPrimaryContainer to c.primaryContainer, c.onSecondaryContainer to c.secondaryContainer, c.onTertiaryContainer to c.tertiaryContainer, c.onErrorContainer to c.errorContainer)) assertTrue("$words on $ground", contrast(words, ground) >= 4.5f)
    }
    @Test fun greyIsNeutral() = check(false)
    @Test fun blackIsBlack() = check(true)

    private fun window(theme: String, black: Boolean): Int {
        app.home.settings.theme(theme); app.home.settings.black(black)
        return try { (Robolectric.buildActivity(MainActivity::class.java).create().get().window.decorView.background as ColorDrawable).color } finally { app.home.settings.theme(""); app.home.settings.black(false) }
    }
    @Test fun aDarkAppOnALightPhoneOpensDark() {
        assertEquals(0xFF121314.toInt(), window("dark", false))
        assertEquals(0xFF000000.toInt(), window("dark", true))
        assertEquals(0xFFF4F7F8.toInt(), window("", true))
    }
    @Test @Config(qualifiers = "night") fun aLightAppOnADarkPhoneOpensLight() {
        assertEquals(0xFFF4F7F8.toInt(), window("light", true))
        assertEquals(0xFF000000.toInt(), window("", true))
    }
}
