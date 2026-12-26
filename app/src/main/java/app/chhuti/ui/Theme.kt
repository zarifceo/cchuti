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

// Coral leads, river green supports, marigold points out what still needs a decision. The ground is morning mist by day and neutral grey at night.
private val light = lightColorScheme(
    primary = Color(0xFFC93A20), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE3DA), onPrimaryContainer = Color(0xFF5E1607),
    secondary = Color(0xFF07635D), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5F0EA), onSecondaryContainer = Color(0xFF053E39),
    tertiary = Color(0xFF805200), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFEBC4), onTertiaryContainer = Color(0xFF452C00),
    background = Color(0xFFF4F7F8), onBackground = Color(0xFF0E222C),
    surface = Color(0xFFF4F7F8), onSurface = Color(0xFF0E222C),
    surfaceVariant = Color(0xFFE7EDEF), onSurfaceVariant = Color(0xFF4C616B),
    surfaceTint = Color(0xFF07635D),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF0F4F5), surfaceContainer = Color(0xFFEBF0F2),
    surfaceContainerHigh = Color(0xFFE5EBEE), surfaceContainerHighest = Color(0xFFDDE5E8),
    outline = Color(0xFF758993), outlineVariant = Color(0xFFDCE4E7),
    inverseSurface = Color(0xFF0E222C), inverseOnSurface = Color(0xFFF1F5F6), inversePrimary = Color(0xFFFFB4A1),
    error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFFFDDD8), onErrorContainer = Color(0xFF5F120C),
)

private val dark = darkColorScheme(
    primary = Color(0xFFFF9478), onPrimary = Color(0xFF4F1205),
    primaryContainer = Color(0xFF722412), onPrimaryContainer = Color(0xFFFFDBD2),
    secondary = Color(0xFF7DD6CA), onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF28413D), onSecondaryContainer = Color(0xFFC2F0E7),
    tertiary = Color(0xFFF4C56F), onTertiary = Color(0xFF412B00),
    tertiaryContainer = Color(0xFF503A0E), onTertiaryContainer = Color(0xFFFFE3B1),
    background = Color(0xFF121314), onBackground = Color(0xFFECEDEE),
    surface = Color(0xFF121314), onSurface = Color(0xFFECEDEE),
    surfaceVariant = Color(0xFF2A2C2E), onSurfaceVariant = Color(0xFFB4B8BB),
    surfaceTint = Color(0xFF7DD6CA),
    surfaceContainerLowest = Color(0xFF1C1D1F), surfaceContainerLow = Color(0xFF191A1C), surfaceContainer = Color(0xFF212325),
    surfaceContainerHigh = Color(0xFF2A2C2E), surfaceContainerHighest = Color(0xFF35383A),
    outline = Color(0xFF8B9093), outlineVariant = Color(0xFF323537),
    inverseSurface = Color(0xFFECEDEE), inverseOnSurface = Color(0xFF212325), inversePrimary = Color(0xFFC93A20),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF73221B), onErrorContainer = Color(0xFFFFDAD5),
)

/** For screens that switch black pixels off. Cards stay a step above the ground, so they can still be told apart. */
private val black = dark.copy(
    background = Color.Black, surface = Color.Black, surfaceVariant = Color(0xFF1F2022),
    surfaceContainerLowest = Color(0xFF0E0F10), surfaceContainerLow = Color(0xFF0A0A0B), surfaceContainer = Color(0xFF141516),
    surfaceContainerHigh = Color(0xFF1E1F21), surfaceContainerHighest = Color(0xFF2A2C2E), outlineVariant = Color(0xFF2A2C2E),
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
    extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(36.dp),
)

/** The ground of the look that [choice] and [pure] stand for, for the window behind the first frame. */
internal fun groundFor(night: Boolean, pure: Boolean): Color = (if (!night) light else if (pure) black else dark).background

internal val LocalDark = staticCompositionLocalOf { false }

/** [choice] is "light", "dark", or empty to follow the phone. [pure] makes the dark look truly black. */
@Composable
fun ChhutiTheme(choice: String = "", pure: Boolean = false, content: @Composable () -> Unit) {
    val night = when (choice) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalDark provides night) {
        MaterialTheme(if (!night) light else if (pure) black else dark, shapes, type) {
            // Text outside a Material container would otherwise be black, also at night.
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, LocalTextStyle provides type.bodyMedium, content = content)
        }
    }
}
