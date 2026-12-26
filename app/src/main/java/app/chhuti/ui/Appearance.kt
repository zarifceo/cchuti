package app.chhuti.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import app.chhuti.R
import app.chhuti.Settings

/** Light, dark or like the phone, and how dark the dark one is. */
@Composable internal fun AppearanceChoice(settings: Settings) {
    val theme by settings.theme.collectAsState()
    val black by settings.black.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Chips(listOf("", "light", "dark"), theme, icon = { when (it) { "light" -> Icons.Rounded.LightMode; "dark" -> Icons.Rounded.DarkMode; else -> Icons.Rounded.PhoneAndroid } },
            label = { t(when (it) { "light" -> R.string.theme_light; "dark" -> R.string.theme_dark; else -> R.string.theme_phone }) }, onPick = settings::theme)
        if (theme != "light") Switched(t(R.string.base_black), black, t(R.string.base_black_text), onChange = settings::black)
    }
}
