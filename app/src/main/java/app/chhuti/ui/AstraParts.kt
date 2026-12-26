package app.chhuti.ui

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Base64
import java.util.Locale

// What every screen of Astra shares: the agreement before the first question, words for what can go wrong, typing or
// speaking to her, and reading aloud.

/** Asks once whether Astra may be told about the trip, then goes on with what was wanted. */
@Stable internal class Gate(private val desk: AstraDesk) {
    var waiting by mutableStateOf<(() -> Unit)?>(null)
    fun pass(action: () -> Unit) { if (desk.agreed.value || !desk.possible) action() else waiting = action }
}

@Composable internal fun rememberGate(refused: () -> Unit = {}): Gate {
    val desk = stage().astra
    val gate = remember(desk) { Gate(desk) }
    gate.waiting?.let { go ->
        Sheet(t(R.string.astra_ask_title), { gate.waiting = null; refused() }) {
            Agreement()
            BigButton(t(R.string.astra_ask_yes)) { gate.waiting = null; desk.agree(); go() }
            TextButton({ gate.waiting = null; refused() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(t(R.string.astra_ask_no)) }
        }
    }
    return gate
}

/** What leaves the phone for Astra, in plain words. */
@Composable internal fun Agreement() {
    for ((icon, title, text) in listOf(Triple(Icons.Rounded.CheckCircle, R.string.astra_sent, R.string.astra_sent_text), Triple(Icons.Rounded.Lock, R.string.astra_kept, R.string.astra_kept_text),
        Triple(Icons.Rounded.PhotoCamera, R.string.astra_photos, R.string.astra_photos_text), Triple(Icons.Rounded.AutoAwesome, R.string.astra_who, R.string.astra_who_text)))
        Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, null, Modifier.padding(top = 2.dp).size(22.dp), tint = MaterialTheme.colorScheme.secondary)
            Column(Modifier.weight(1f)) { Text(t(title), style = MaterialTheme.typography.titleSmall); Text(t(text), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
}

// When it doesn't work

/** When today's allowance starts again, on this phone's clock. */
@Composable internal fun resetClock(): String = clock(LocalDate.now(ZoneOffset.UTC).plusDays(1).atStartOfDay(ZoneOffset.UTC).withZoneSameInstant(ZoneId.systemDefault()).let { it.hour * 60 + it.minute })

@Composable private fun words(problem: AstraProblem): Pair<String, String> = when (problem.error) {
    AstraError.OFFLINE -> t(R.string.astra_off_title) to t(R.string.astra_off_text)
    AstraError.SIGNED_OUT -> t(R.string.astra_out_title) to t(R.string.astra_out_text)
    AstraError.DAILY_LIMIT -> t(when (problem.limit) { "plans" -> R.string.astra_limit_plans; "scans" -> R.string.astra_limit_scans; else -> R.string.astra_limit_all }) to t(R.string.astra_limit_text, resetClock())
    AstraError.SLOW_DOWN -> t(R.string.astra_slow_title) to t(R.string.astra_slow_text)
    AstraError.BUDGET_REACHED -> t(R.string.astra_budget_title) to t(R.string.astra_limit_text, resetClock())
    AstraError.REFUSED -> t(R.string.astra_refused_title) to t(R.string.astra_refused_text)
    AstraError.BAD_REQUEST -> t(R.string.astra_bad_title) to t(R.string.astra_bad_text)
    AstraError.TOO_LARGE -> t(R.string.astra_large_title) to t(R.string.astra_large_text)
    AstraError.UNAVAILABLE -> t(R.string.astra_down_title) to t(R.string.astra_down_text)
    AstraError.NOT_CONFIGURED, AstraError.SWITCHED_OFF -> t(R.string.astra_closed_title) to t(R.string.astra_closed_text)
}
/** Whether the same request can work a moment later. */
private val AstraProblem.passing get() = error in setOf(AstraError.OFFLINE, AstraError.SLOW_DOWN, AstraError.UNAVAILABLE)

/** What went wrong and what to do now. [other] is the way on without Astra, which exists on every screen that needs one. */
@Composable internal fun Trouble(found: AstraProblem, modifier: Modifier = Modifier, retry: (() -> Unit)? = null, other: String? = null, onOther: () -> Unit = {}) {
    val nav = stage().nav
    val door = LocalAccountDoor.current
    // Without an account the app has no server to ask. That isn't Astra's fault, and signing in ends it.
    val problem = if (door != null && found.error == AstraError.NOT_CONFIGURED) AstraProblem(AstraError.SIGNED_OUT) else found
    val (title, text) = words(problem)
    Card(modifier.semantics { liveRegion = LiveRegionMode.Polite }, padding = 20.dp, gap = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(if (problem.error == AstraError.OFFLINE) Icons.Rounded.CloudOff else if (problem.error in setOf(AstraError.DAILY_LIMIT, AstraError.BUDGET_REACHED)) Icons.Rounded.Bedtime else Icons.Rounded.ErrorOutline, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.tertiary)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        }
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (other != null) BigButton(other, onClick = onOther)
        if (problem.error == AstraError.SIGNED_OUT) SoftButton(t(if (door != null) R.string.guest_door else R.string.astra_to_profile), Modifier.fillMaxWidth()) { if (door != null) door(null) else nav.open(Page.Profile) }
        else if (retry != null && problem.passing) SoftButton(t(R.string.try_again), Modifier.fillMaxWidth(), icon = Icons.Rounded.Refresh, onClick = retry)
    }
}

// Typing and speaking

/** Opens the phone's own speech recognizer. [said] gets the words. */
@Composable internal fun rememberListener(said: (String) -> Unit): (bengali: Boolean) -> Unit {
    val stage = stage()
    val prompt = t(R.string.astra_speak_now)
    val none = t(R.string.astra_no_mic)
    val now by rememberUpdatedState(said)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { now(it) }
    }
    return { bengali ->
        try {
            launcher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (bengali) "bn-BD" else "en-US").putExtra(RecognizerIntent.EXTRA_PROMPT, prompt))
        } catch (_: ActivityNotFoundException) { stage.say(none) }
    }
}

/** The microphone. Many people here speak both languages, so it asks which one is coming. */
@Composable internal fun Microphone(said: (String) -> Unit) {
    val listen = rememberListener(said)
    var choosing by remember { mutableStateOf(false) }
    Box {
        IconButton({ choosing = true }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Mic, t(R.string.astra_speak), tint = MaterialTheme.colorScheme.secondary) }
        DropdownMenu(choosing, { choosing = false }) {
            DropdownMenuItem({ Text("বাংলা") }, { choosing = false; listen(true) })
            DropdownMenuItem({ Text("English") }, { choosing = false; listen(false) })
        }
    }
}

/** One line to ask for something in own words. */
@Composable internal fun AskField(hint: String, modifier: Modifier = Modifier, enabled: Boolean = true, send: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    fun go() { val words = text.trim(); if (words.isNotEmpty() && enabled) { text = ""; send(words) } }
    val none = androidx.compose.ui.graphics.Color.Transparent
    Surface(modifier.fillMaxWidth().lift(RoundedCornerShape(29.dp)).auroraEdge(RoundedCornerShape(29.dp)), RoundedCornerShape(29.dp), MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.padding(start = 6.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(text, { text = it.take(1000) }, Modifier.weight(1f).semantics { contentDescription = hint }, placeholder = { Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant) }, maxLines = 4,
                textStyle = MaterialTheme.typography.bodyLarge, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { go() }),
                colors = TextFieldDefaults.colors(focusedContainerColor = none, unfocusedContainerColor = none, disabledContainerColor = none, focusedIndicatorColor = none, unfocusedIndicatorColor = none, disabledIndicatorColor = none, cursorColor = MaterialTheme.colorScheme.secondary))
            if (text.isBlank()) Microphone { text = it } else FilledIconButton(::go, Modifier.size(48.dp), enabled, CircleShape) { Icon(Icons.Rounded.ArrowUpward, t(R.string.astra_send)) }
        }
    }
}

// Reading aloud

private val tongues = mapOf("BD" to "bn", "IN" to "hi", "NP" to "ne", "BT" to "dz", "LK" to "si", "MV" to "dv", "TH" to "th", "MY" to "ms", "SG" to "en", "ID" to "id", "VN" to "vi", "KH" to "km", "LA" to "lo", "PH" to "fil",
    "CN" to "zh", "TW" to "zh", "JP" to "ja", "KR" to "ko", "AE" to "ar", "SA" to "ar", "QA" to "ar", "OM" to "ar", "EG" to "ar", "MA" to "ar", "PK" to "ur", "TR" to "tr", "AZ" to "az", "GE" to "ka", "FR" to "fr", "DE" to "de",
    "IT" to "it", "ES" to "es", "NL" to "nl", "CH" to "de", "GR" to "el", "GB" to "en", "US" to "en", "CA" to "en", "AU" to "en")

/** The voice for some words: by their letters where those belong to one language, otherwise by the country. */
internal fun voiceFor(text: String, iso: String?): Locale {
    val place = iso?.uppercase().orEmpty()
    val home = tongues[place] ?: "en"
    val scripts = text.codePoints().toArray().map { Character.UnicodeScript.of(it) }.toSet()
    val language = when {
        Character.UnicodeScript.HIRAGANA in scripts || Character.UnicodeScript.KATAKANA in scripts -> "ja"
        Character.UnicodeScript.HANGUL in scripts -> "ko"
        Character.UnicodeScript.HAN in scripts -> if (home == "ja") "ja" else "zh"
        Character.UnicodeScript.THAI in scripts -> "th"; Character.UnicodeScript.BENGALI in scripts -> "bn"; Character.UnicodeScript.KHMER in scripts -> "km"; Character.UnicodeScript.LAO in scripts -> "lo"
        Character.UnicodeScript.SINHALA in scripts -> "si"; Character.UnicodeScript.TAMIL in scripts -> "ta"; Character.UnicodeScript.GREEK in scripts -> "el"; Character.UnicodeScript.GEORGIAN in scripts -> "ka"
        Character.UnicodeScript.CYRILLIC in scripts -> "ru"
        Character.UnicodeScript.DEVANAGARI in scripts -> if (home == "ne") "ne" else "hi"
        Character.UnicodeScript.ARABIC in scripts -> if (home == "ur") "ur" else "ar"
        Character.UnicodeScript.LATIN in scripts && home !in setOf("ms", "id", "vi", "fil", "tr", "az", "fr", "de", "it", "es", "nl") -> "en"
        else -> home
    }
    return if (tongues[place] == language) Locale.Builder().setLanguage(language).setRegion(place).build() else Locale.Builder().setLanguage(language).build()
}

/** Reads words aloud with the phone's own voices. The engine starts with the first tap. */
@Stable internal class Speaker(private val context: Context, private val missing: () -> Unit) {
    private var engine: TextToSpeech? = null
    private var ready = false
    private var next: Pair<String, Locale>? = null

    fun say(text: String, voice: Locale) {
        next = text to voice
        if (ready) talk()
        else if (engine == null) engine = TextToSpeech(context.applicationContext) { status -> if (status == TextToSpeech.SUCCESS) { ready = true; talk() } else { stop(); missing() } }
    }
    private fun talk() {
        val (text, voice) = next ?: return
        val engine = engine ?: return
        if (engine.setLanguage(voice) < TextToSpeech.LANG_AVAILABLE) { missing(); return }
        engine.setSpeechRate(0.86f)
        engine.speak(text.take(TextToSpeech.getMaxSpeechInputLength() - 1), TextToSpeech.QUEUE_FLUSH, null, "astra")
    }
    fun stop() { engine?.shutdown(); engine = null; ready = false }
}

@Composable internal fun rememberSpeaker(): Speaker {
    val context = LocalContext.current
    val stage = stage()
    val missing = t(R.string.astra_no_voice)
    val speaker = remember { Speaker(context) { stage.say(missing) } }
    DisposableEffect(speaker) { onDispose { speaker.stop() } }
    return speaker
}

@Composable internal fun ListenButton(text: String, voice: Locale, speaker: Speaker, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.secondary) =
    IconButton({ speaker.say(text, voice) }, Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Rounded.VolumeUp, t(R.string.astra_listen, text), tint = tint) }

// Files

private const val MOST_BYTES = 4 * 1024 * 1024

/** Looks into the file, because other apps often name the wrong type or none, and can fail in any way. */
internal fun ContentResolver.isPdf(uri: Uri): Boolean = try { openInputStream(uri)?.use { input ->
    val head = ByteArray(1024)
    var size = 0
    while (size < head.size) { val n = input.read(head, size, head.size - size); if (n < 0) break; size += n }
    "%PDF-" in String(head, 0, size, Charsets.ISO_8859_1)
} == true } catch (_: IOException) { false } catch (_: RuntimeException) { false }

/** Photos are made small and lose what the camera wrote about time and place. A PDF goes as it is. */
internal suspend fun ContentResolver.forAstra(files: List<Uri>): List<AstraFile> = withContext(Dispatchers.IO) {
    var room = MOST_BYTES
    files.take(3).map { uri ->
        val pdf = isPdf(uri)
        val bytes = if (!pdf) try { shot(this@forAstra, uri).jpeg } catch (_: UnreadablePhoto) { throw AstraProblem(AstraError.BAD_REQUEST) } catch (e: CancellationException) { throw e } catch (_: RuntimeException) { throw AstraProblem(AstraError.BAD_REQUEST) }
            else try { (openInputStream(uri) ?: throw IOException()).use { input ->
                val out = ByteArrayOutputStream(); val part = ByteArray(16_384)
                while (true) { val n = input.read(part); if (n < 0) break; out.write(part, 0, n); if (out.size() > room) throw AstraProblem(AstraError.TOO_LARGE) }
                out.toByteArray()
            } } catch (_: IOException) { throw AstraProblem(AstraError.BAD_REQUEST) } catch (_: RuntimeException) { throw AstraProblem(AstraError.BAD_REQUEST) }
        room -= bytes.size
        if (room < 0) throw AstraProblem(AstraError.TOO_LARGE)
        AstraFile(if (pdf) "application/pdf" else "image/jpeg", Base64.getEncoder().encodeToString(bytes))
    }
}

/** A forecast when one reaches the trip, without making anybody wait for it. */
internal suspend fun Home.forecastFor(place: Place, from: String): Forecast? =
    if (from.isEmpty() || Dates.parse(from) > LocalDate.now().plusDays(15)) null else kotlinx.coroutines.withTimeoutOrNull(4000) { try { weather.forecast(place) } catch (_: IOException) { null } }

/** Sights near a city our guides don't cover. */
internal suspend fun Home.sightsNear(place: Place): List<Place> = try {
    nearbyPlaces(NearbyRequest(place, Category.Sights, 3000), fetch).map { it.place } + nearbyPlaces(NearbyRequest(place, Category.Outdoors, 3000), fetch).map { it.place }.take(10)
} catch (_: IOException) { emptyList() }

/** A round number with an arc around it. Null shows a question mark. */
@Composable internal fun ScoreRing(score: Int?, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val color = when { score == null -> scheme.outline; score >= 80 -> scheme.secondary; score >= 60 -> scheme.tertiary; else -> scheme.primary }
    val shown by androidx.compose.animation.core.animateFloatAsState((score ?: 0) / 100f, androidx.compose.animation.core.tween(900), label = "score")
    val said = if (score == null) t(R.string.astra_no_score) else t(R.string.astra_score, score)
    Box(modifier.size(size * androidx.compose.ui.platform.LocalConfiguration.current.fontScale.coerceIn(1f, 1.5f)).semantics(mergeDescendants = true) { contentDescription = said }, Alignment.Center) {
        val back = scheme.surfaceContainerHigh
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize().padding(size * 0.06f)) {
            val line = androidx.compose.ui.graphics.drawscope.Stroke(this.size.minDimension * 0.1f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawArc(back, 0f, 360f, false, style = line)
            if (shown > 0f) drawArc(color, -90f, 360 * shown, false, style = line)
        }
        if (score == null) Icon(Icons.Rounded.QuestionMark, null, Modifier.size(size * 0.34f), tint = scheme.onSurfaceVariant)
        else Text(num(score), style = if (size > 80.dp) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleMedium)
    }
}
