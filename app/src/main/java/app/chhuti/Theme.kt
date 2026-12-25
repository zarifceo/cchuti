package app.chhuti

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val ChhutiFont = FontFamily(
    Font(R.font.noto_sans_bengali_regular, FontWeight.Normal),
    Font(R.font.noto_sans_bengali_medium, FontWeight.Medium),
    Font(R.font.noto_sans_bengali_semibold, FontWeight.SemiBold),
    Font(R.font.noto_sans_bengali_semibold, FontWeight.Bold),
)

val ChhutiRed = Color(0xFFD8422B)
val ChhutiRedDark = Color(0xFFA42A1D)
val ChhutiInk = Color(0xFF132F36)
val ChhutiMuted = Color(0xFF53686B)
val ChhutiLine = Color(0xFFE0E8E6)
val ChhutiWash = Color(0xFFF4F7F5)
val ChhutiSoftRed = Color(0xFFFFEDE7)

private val scheme = lightColorScheme(
    primary = ChhutiRed,
    onPrimary = Color.White,
    secondary = ChhutiInk,
    onSecondary = Color.White,
    background = Color.White,
    onBackground = ChhutiInk,
    surface = Color.White,
    onSurface = ChhutiInk,
    surfaceVariant = ChhutiWash,
    outline = ChhutiLine,
    error = ChhutiRedDark,
)

private val type = Typography(
    displaySmall = TextStyle(
        fontFamily = ChhutiFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        color = ChhutiInk,
    ),
    headlineMedium = TextStyle(
        fontFamily = ChhutiFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = ChhutiFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = ChhutiFont,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = ChhutiFont,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = ChhutiFont,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = ChhutiMuted,
    ),
    labelLarge = TextStyle(
        fontFamily = ChhutiFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
    ),
)

@Composable
fun ChhutiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = scheme,
        typography = type,
        content = content,
    )
}
