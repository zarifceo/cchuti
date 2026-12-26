package app.chhuti.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.chhuti.R

// Red leads, river green supports, turmeric points out what still needs a decision.
private val light = lightColorScheme(
    primary = Color(0xFFB93320), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE4DC), onPrimaryContainer = Color(0xFF5C1609),
    secondary = Color(0xFF0A6259), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEFEA), onSecondaryContainer = Color(0xFF083E38),
    tertiary = Color(0xFF7F5300), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFEBC8), onTertiaryContainer = Color(0xFF442B00),
    background = Color(0xFFFAF8F4), onBackground = Color(0xFF152B2F),
    surface = Color(0xFFFAF8F4), onSurface = Color(0xFF152B2F),
    surfaceVariant = Color(0xFFEFEDE6), onSurfaceVariant = Color(0xFF526568),
    surfaceTint = Color(0xFF0A6259),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF6F3ED), surfaceContainer = Color(0xFFF2EFE8),
    surfaceContainerHigh = Color(0xFFEDEAE2), surfaceContainerHighest = Color(0xFFE7E4DB),
    outline = Color(0xFF7C8D8E), outlineVariant = Color(0xFFE1DED5),
    inverseSurface = Color(0xFF1E3337), inverseOnSurface = Color(0xFFF1F4F2), inversePrimary = Color(0xFFFFB4A3),
    error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFFFDDD8), onErrorContainer = Color(0xFF5F120C),
)

private val dark = darkColorScheme(
    primary = Color(0xFFFF9580), onPrimary = Color(0xFF4F1205),
    primaryContainer = Color(0xFF6F2213), onPrimaryContainer = Color(0xFFFFDBD2),
    secondary = Color(0xFF86D3C6), onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF16443D), onSecondaryContainer = Color(0xFFC4EDE4),
    tertiary = Color(0xFFF0C272), onTertiary = Color(0xFF412B00),
    tertiaryContainer = Color(0xFF50390F), onTertiaryContainer = Color(0xFFFFE3B1),
    background = Color(0xFF0F1819), onBackground = Color(0xFFE6ECEA),
    surface = Color(0xFF0F1819), onSurface = Color(0xFFE6ECEA),
    surfaceVariant = Color(0xFF223133), onSurfaceVariant = Color(0xFFAEBDBB),
    surfaceTint = Color(0xFF86D3C6),
    surfaceContainerLowest = Color(0xFF182425), surfaceContainerLow = Color(0xFF152021), surfaceContainer = Color(0xFF1B2829),
    surfaceContainerHigh = Color(0xFF223132), surfaceContainerHighest = Color(0xFF2A3A3B),
    outline = Color(0xFF859694), outlineVariant = Color(0xFF2C3C3D),
    inverseSurface = Color(0xFFE6ECEA), inverseOnSurface = Color(0xFF1B2829), inversePrimary = Color(0xFFB53320),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF73221B), onErrorContainer = Color(0xFFFFDAD5),
)

private val family = FontFamily(
    Font(R.font.anek_bangla_regular, FontWeight.Normal),
    Font(R.font.anek_bangla_medium, FontWeight.Medium),
    Font(R.font.anek_bangla_semibold, FontWeight.SemiBold),
    Font(R.font.anek_bangla_bold, FontWeight.Bold),
)

private fun style(size: TextUnit, line: TextUnit, weight: FontWeight) = TextStyle(fontFamily = family, fontSize = size, lineHeight = line, fontWeight = weight)

// Anek Bangla draws a little smaller than most fonts at the same size, so the scale sits one step higher.
private val type = Typography(
    displayLarge = style(46.sp, 52.sp, FontWeight.Bold), displayMedium = style(40.sp, 46.sp, FontWeight.Bold), displaySmall = style(35.sp, 41.sp, FontWeight.Bold),
    headlineLarge = style(31.sp, 37.sp, FontWeight.Bold), headlineMedium = style(27.sp, 33.sp, FontWeight.Bold), headlineSmall = style(23.sp, 29.sp, FontWeight.SemiBold),
    titleLarge = style(21.sp, 27.sp, FontWeight.SemiBold), titleMedium = style(18.sp, 24.sp, FontWeight.SemiBold), titleSmall = style(16.sp, 22.sp, FontWeight.SemiBold),
    bodyLarge = style(17.sp, 25.sp, FontWeight.Normal), bodyMedium = style(16.sp, 23.sp, FontWeight.Normal), bodySmall = style(14.sp, 20.sp, FontWeight.Normal),
    labelLarge = style(16.sp, 21.sp, FontWeight.SemiBold), labelMedium = style(14.sp, 18.sp, FontWeight.Medium), labelSmall = style(12.5.sp, 16.sp, FontWeight.Medium),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(30.dp),
)

internal val LocalDark = staticCompositionLocalOf { false }

/** [choice] is "light", "dark", or empty to follow the phone. */
@Composable
fun ChhutiTheme(choice: String = "", content: @Composable () -> Unit) {
    val night = when (choice) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalDark provides night) {
        MaterialTheme(if (night) dark else light, shapes, type) {
            // Text outside a Material container would otherwise be black, also at night.
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, LocalTextStyle provides type.bodyMedium, content = content)
        }
    }
}
