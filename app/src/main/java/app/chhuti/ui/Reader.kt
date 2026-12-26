package app.chhuti.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.chhuti.*
import app.chhuti.R

/** Menus, signs and messages in the person's own language. */
@Composable internal fun ReaderPage(country: String?) {
    val stage = stage()
    val desk = stage.astra
    val bengali = bengali()
    val context = LocalContext.current
    val place = stage.atlas.country(country)
    val iso = place?.iso
    var files by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var text by rememberSaveable { mutableStateOf("") }
    var to by rememberSaveable { mutableStateOf(if (bengali) "bn" else "en") }
    var big by rememberSaveable { mutableStateOf<Int?>(null) }
    var begun by rememberSaveable { mutableStateOf(false) }
    val gate = rememberGate()
    val speaker = rememberSpeaker()
    val work by desk.reading.state.collectAsState()
    LaunchedEffect(Unit) { if (!begun) { if (work != Work.Busy) desk.reading.clear(); begun = true } }
    fun read() = gate.pass { val uris = files.map(Uri::parse); desk.read(bengali, to, text) { context.contentResolver.forAstra(uris) } }
    val result = work.value.takeIf { begun }
    PapersGo(Page.Reader(country), work == Work.Busy, result != null, files.map(Uri::parse)) { files = ArrayList(it.map(Uri::toString)) }

    Page(t(R.string.astra_way_read), stage.nav::back, gap = 16.dp, bottom = if (work == Work.Busy) null else if (result != null) ({ SoftButton(t(R.string.astra_read_other), Modifier.fillMaxWidth(), icon = Icons.Rounded.PhotoCamera) { desk.reading.clear(); files = arrayListOf(); text = "" } })
        else ({ BigButton(t(R.string.astra_translate), enabled = files.isNotEmpty() || text.isNotBlank(), icon = Icons.Rounded.Translate, onClick = ::read) })) {
        if (work == Work.Busy) { Thinking(listOf(t(R.string.astra_reading_photo), t(R.string.astra_translating))); return@Page }
        if (result != null) { Reading(result, iso, to, speaker) { big = it }; return@Page }
        Text(t(R.string.astra_reader_text), style = MaterialTheme.typography.bodyLarge)
        work.problem?.let { Trouble(it, retry = ::read, other = t(R.string.astra_use_phrases)) { stage.nav.open(Page.Phrases(country.orEmpty())) } }
        Sources(files.map(Uri::parse), { files = ArrayList(it.map(Uri::toString)) }, pdf = false)
        Input(t(R.string.astra_or_type), text, lines = 3, limit = 6000) { text = it }
        Text(t(R.string.astra_into), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("বাংলা", on = to == "bn") { to = "bn" }; Pill("English", on = to == "en") { to = "en" } }
    }
    big?.let { i -> result?.lines?.getOrNull(i)?.let { line -> ShowCard(line.text, line.translation, "", voiceFor(line.text, iso), speaker) { big = null } } }
}

@Composable private fun Reading(result: AstraReading, iso: String?, to: String, speaker: Speaker, show: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    if (result.language.isNotBlank()) Tag(result.language, icon = Icons.Rounded.Translate)
    if (result.summary.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(result.summary, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        ListenButton((listOf(result.summary) + result.lines.map { it.translation }).joinToString(". "), voiceFor(if (to == "bn") "বাংলা" else "English", if (to == "bn") "BD" else "GB"), speaker)
    }
    result.halal?.let { halal ->
        val (tone, title) = when (halal.level) { "likely_ok" -> Tone.GOOD to R.string.astra_halal_ok; "avoid" -> Tone.ERROR to R.string.astra_halal_avoid; "ask" -> Tone.WARN to R.string.astra_halal_ask; else -> Tone.WARN to R.string.astra_halal_unknown }
        Banner(listOf(halal.why, t(R.string.astra_halal_caution)).filter { it.isNotBlank() }.joinToString("\n"), tone = tone, title = t(title))
    }
    if (result.lines.isNotEmpty()) Hint(t(R.string.astra_tap_to_show))
    result.lines.forEachIndexed { i, line ->
        Card(onClick = { show(i) }, padding = 14.dp, gap = 2.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(line.translation, style = MaterialTheme.typography.titleMedium)
                    Text(line.text, color = scheme.onSurfaceVariant)
                    if (line.note.isNotBlank()) Hint(line.note, color = scheme.tertiary)
                }
                ListenButton(line.text, voiceFor(line.text, iso), speaker)
            }
        }
    }
    if (result.lines.isEmpty() && result.summary.isBlank()) Empty(Icons.Rounded.SearchOff, t(R.string.astra_found_none), t(R.string.astra_found_none_text))
}

/** Words so large that somebody across a counter can read them. The screen stays on while they do. */
@Composable internal fun ShowCard(text: String, meaning: String, say: String, voice: java.util.Locale, speaker: Speaker, close: () -> Unit) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
    val view = LocalView.current
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    val ink = Color(0xFF0E222C)
    Column(Modifier.fillMaxSize().background(Color.White).systemBarsPadding().padding(20.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Hint(t(R.string.astra_show_staff), Modifier.weight(1f).align(Alignment.CenterVertically), color = Color(0xFF4C616B))
            IconButton(close, Modifier.size(52.dp)) { Icon(Icons.Rounded.Close, t(R.string.close), tint = ink) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(22.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            // Large for people with small text too, and not absurd for those with large.
            val size = (if (text.length < 24) 52 else if (text.length < 70) 40 else 30) / androidx.compose.ui.platform.LocalConfiguration.current.fontScale.coerceIn(1f, 1.4f)
            Text(text, Modifier.semantics { heading() }, color = ink, fontSize = size.sp, lineHeight = (size * 1.3f).sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (say.isNotBlank()) Text(say, color = Color(0xFF07635D), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(meaning, color = Color(0xFF4C616B), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        }
        BigButton(t(R.string.astra_play), icon = Icons.AutoMirrored.Rounded.VolumeUp) { speaker.say(text, voice) }
    }
}
