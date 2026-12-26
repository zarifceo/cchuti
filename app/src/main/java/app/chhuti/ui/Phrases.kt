package app.chhuti.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.flow.first

/** Sentences to show or play in another country. Once loaded they work without a connection. */
@Composable internal fun PhrasesPage(country: String) {
    val stage = stage()
    var id by rememberSaveable { mutableStateOf(country) }
    val place = stage.atlas.country(id)
    if (place == null || place.id == HOME_COUNTRY) {
        PageFrame(t(R.string.astra_way_phrases_any), stage.nav::back) { inside ->
            LazyColumn(Modifier.fillMaxSize().padding(inside), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
                item { Text(t(R.string.astra_phrases_where), Modifier.padding(vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium) }
                items(stage.atlas.countries.filter { it.id != HOME_COUNTRY }, key = { it.id }) { Line(flag(it.iso) + "  " + it.label()) { id = it.id } }
            }
        }
        return
    }
    val desk = stage.astra
    val bengali = bengali()
    val gate = rememberGate()
    val speaker = rememberSpeaker()
    val kept by remember(id, bengali) { desk.phrases(id, bengali) }.collectAsState(null)
    val work by remember(id) { desk.task("phrases $id") }.state.collectAsState()
    var big by rememberSaveable { mutableStateOf<Int?>(null) }
    fun load() = gate.pass { desk.loadPhrases(place, bengali) }
    LaunchedEffect(id) { desk.opened(); if (desk.phrases(id, bengali).first() == null && work == Work.Idle && desk.agreed.value) load() }
    val phrases = kept
    PageFrame(t(R.string.astra_way_phrases, place.label()), stage.nav::back) { inside ->
        LazyColumn(Modifier.fillMaxSize().padding(inside), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (phrases == null) item(key = "none") {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val problem = work.problem
                    if (work == Work.Busy) Thinking(listOf(t(R.string.astra_phrases_loading, place.label())))
                    else if (problem != null) { Trouble(problem, retry = ::load); Emergency(place.facts) }
                    else { Empty(Icons.Rounded.RecordVoiceOver, t(R.string.astra_phrases_title), t(R.string.astra_phrases_text)); BigButton(t(R.string.astra_phrases_get), icon = Icons.Rounded.AutoAwesome, onClick = ::load) }
                }
            } else {
                item(key = "head") { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Tag(phrases.language.ifBlank { place.label() }, icon = Icons.Rounded.Translate); Tag(t(R.string.astra_offline_ready), icon = Icons.Rounded.DownloadDone) } }
                item(key = "how") { Hint(t(R.string.astra_tap_to_show)) }
                itemsIndexed(phrases.phrases, key = { i, _ -> i }) { i, phrase ->
                    Card(onClick = { big = i }, padding = 16.dp, gap = 2.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(phrase.use, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelLarge)
                                Text(phrase.text, style = MaterialTheme.typography.headlineSmall)
                                if (phrase.say.isNotBlank()) Text(phrase.say, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            ListenButton(phrase.text, voiceFor(phrase.text, place.iso), speaker)
                        }
                    }
                }
                item(key = "note") { Hint(t(R.string.astra_phrases_note)) }
            }
        }
    }
    big?.let { i -> phrases?.phrases?.getOrNull(i)?.let { ShowCard(it.text, it.use, it.say, voiceFor(it.text, place.iso), speaker) { big = null } } }
}
