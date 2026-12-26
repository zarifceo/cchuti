package app.chhuti

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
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
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toDrawable
import app.chhuti.ui.App
import app.chhuti.ui.ChhutiTheme
import app.chhuti.ui.Opened
import app.chhuti.ui.Reminders
import app.chhuti.ui.groundFor
import java.util.Locale

class MainActivity : ComponentActivity() {
    /** What somebody tapped outside the app. It waits here while they still have to sign in. */
    private val opened = mutableStateOf<Opened?>(null)

    private val installed by lazy { packageManager.getPackageInfo(packageName, 0).lastUpdateTime }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val language = Settings(base).language
        // From Android 13 on the phone remembers each app's language itself.
        if (Build.VERSION.SDK_INT < 33 && language.isNotEmpty()) applyOverrideConfiguration(Configuration().apply { fontScale = 0f; setLocale(Locale.forLanguageTag(language)) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // After an update the screens start afresh, because the old version may have remembered them in another shape.
        super.onCreate(savedInstanceState?.takeIf { it.getLong(INSTALLED) == installed })
        opened.value = if (savedInstanceState == null) intent.openedSafely() else savedInstanceState.getStringArray(OPENED)?.let { Opened(it.getOrNull(0), it.getOrNull(1), it.getOrNull(2), it.drop(3).filterNotNull()) }
        Reminders.schedule(this)
        paintWindow(home.settings.theme.value, home.settings.black.value, resources.configuration.isNight)
        setContent {
            val theme by home.settings.theme.collectAsState()
            val black by home.settings.black.collectAsState()
            val dark = when (theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
            LaunchedEffect(theme, black, dark) { paintWindow(theme, black, dark) }
            LaunchedEffect(dark) { SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }.let { enableEdgeToEdge(it, it) } }
            ChhutiTheme(theme, black) { App(home, opened) }
        }
    }

    /**
     * The window shows before the first frame and behind the keyboard. Its colour follows the look chosen in the app, not only
     * the phone's, so a dark app never flashes white. From Android 12 on the phone also remembers the choice for the start screen.
     */
    private fun paintWindow(theme: String, black: Boolean, phoneIsDark: Boolean) {
        val night = when (theme) { "light" -> false; "dark" -> true; else -> phoneIsDark }
        window.setBackgroundDrawable(groundFor(night, black).toArgb().toDrawable())
        if (Build.VERSION.SDK_INT >= 31) getSystemService(UiModeManager::class.java).setApplicationNightMode(when (theme) { "light" -> UiModeManager.MODE_NIGHT_NO; "dark" -> UiModeManager.MODE_NIGHT_YES; else -> UiModeManager.MODE_NIGHT_AUTO })
    }
    private val Configuration.isNight get() = uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.openedSafely()?.let { opened.value = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(INSTALLED, installed)
        opened.value?.let { outState.putStringArray(OPENED, arrayOf(it.invite, it.trip, it.text, *it.files.toTypedArray())) }
    }

    /** Reading extras of a kind this app doesn't know throws. */
    private fun Intent.openedSafely(): Opened? = try { opened() } catch (_: RuntimeException) { null }

    private fun Intent.opened(): Opened? {
        // Coming back through the list of recent apps repeats the intent the app was first opened with.
        if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        getStringExtra(TRIP)?.let { return Opened(trip = it) }
        if (action == Intent.ACTION_SEND || action == Intent.ACTION_SEND_MULTIPLE) return shared()
        return data?.takeIf { it.scheme == "chhuti" && it.host == "join" }?.let { Opened(invite = it.lastPathSegment.orEmpty().filter(Char::isLetterOrDigit).take(10)) }
    }

    /** A confirmation shared from mail, a gallery or a file manager. Addresses inside this app are refused: another app must not make it read its own files. */
    private fun Intent.shared(): Opened? {
        val files = (if (action == Intent.ACTION_SEND) listOfNotNull(IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java))
            else IntentCompat.getParcelableArrayListExtra(this, Intent.EXTRA_STREAM, Uri::class.java).orEmpty())
            // Nobody checks what another app puts into such a list.
            .let { list: List<*> -> list.filterIsInstance<Uri>() }.filter { it.scheme == "content" && it.authority?.substringAfterLast('@')?.startsWith(packageName) == false }.map { it.toString() }.take(3)
        val text = getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()?.take(30_000)?.ifEmpty { null }
        return if (files.isEmpty() && text == null) null else Opened(text = text, files = files)
    }

    internal companion object {
        const val TRIP = "trip"
        private const val OPENED = "opened"
        private const val INSTALLED = "installed"
    }
}
