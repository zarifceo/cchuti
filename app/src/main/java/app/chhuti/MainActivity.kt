package app.chhuti

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import app.chhuti.ui.App
import app.chhuti.ui.ChhutiTheme
import app.chhuti.ui.Opened
import app.chhuti.ui.Reminders
import java.util.Locale

class MainActivity : ComponentActivity() {
    /** What somebody tapped outside the app. It waits here while they still have to sign in. */
    private val opened = mutableStateOf<Opened?>(null)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val language = Settings(base).language
        // From Android 13 on the phone remembers each app's language itself.
        if (Build.VERSION.SDK_INT < 33 && language.isNotEmpty()) applyOverrideConfiguration(Configuration().apply { fontScale = 0f; setLocale(Locale.forLanguageTag(language)) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        opened.value = if (savedInstanceState == null) intent.opened() else savedInstanceState.getStringArray(OPENED)?.let { Opened(it[0], it[1]) }
        Reminders.schedule(this)
        setContent {
            val theme by home.settings.theme.collectAsState()
            val black by home.settings.black.collectAsState()
            val dark = when (theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
            LaunchedEffect(dark) { SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }.let { enableEdgeToEdge(it, it) } }
            ChhutiTheme(theme, black) { App(home, opened) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.opened()?.let { opened.value = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        opened.value?.let { outState.putStringArray(OPENED, arrayOf(it.invite, it.trip)) }
    }

    private fun Intent.opened(): Opened? {
        // Coming back through the list of recent apps repeats the intent the app was first opened with.
        if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        getStringExtra(TRIP)?.let { return Opened(trip = it) }
        return data?.takeIf { it.scheme == "chhuti" && it.host == "join" }?.let { Opened(invite = it.lastPathSegment.orEmpty().filter(Char::isLetterOrDigit).take(10)) }
    }

    internal companion object {
        const val TRIP = "trip"
        private const val OPENED = "opened"
    }
}
