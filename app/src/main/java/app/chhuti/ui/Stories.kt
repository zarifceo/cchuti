package app.chhuti.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R

/** What Astra knows about a place. She is only asked after a tap, and what she said once stays on the phone. */
@Composable internal fun PlaceStory(place: Place) {
    val stage = stage()
    val desk = stage.astra
    val bengali = bengali()
    val gate = rememberGate()
    val about by remember(place, bengali) { desk.about(place, bengali) }.collectAsState(null)
    val work by remember(place) { desk.aboutTask(place) }.state.collectAsState()
    val told = about
    val problem = work.problem
    fun load() = gate.pass { desk.loadAbout(place, stage.atlas, bengali) }
    when {
        told != null -> Card(Modifier.auroraEdge().animateContentSize(), padding = 18.dp, gap = 12.dp) {
            Text(told.about, style = MaterialTheme.typography.bodyLarge)
            if (told.best.isNotBlank()) Told(Icons.Rounded.Schedule, t(R.string.astra_best), told.best)
            told.tips.forEachIndexed { i, tip -> Told(Icons.Rounded.Lightbulb, if (i == 0) t(R.string.astra_tips) else null, tip) }
            if (told.eat.isNotEmpty()) Told(Icons.Rounded.RamenDining, t(R.string.astra_try), told.eat.joinToString(", "))
            if (told.halal.isNotBlank()) Told(Icons.Rounded.Mosque, t(R.string.astra_food_halal), told.halal)
            if (told.avoid.isNotBlank()) Told(Icons.Rounded.ErrorOutline, t(R.string.astra_watch), told.avoid)
            told.phrase?.let { phrase ->
                val speaker = rememberSpeaker()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(phrase.text, style = MaterialTheme.typography.titleLarge); Hint(listOf(phrase.say, phrase.meaning).filter { it.isNotBlank() }.joinToString(" · ")) }
                    ListenButton(phrase.text, voiceFor(phrase.text, stage.atlas.countryOf(place)?.iso), speaker)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Orb(20.dp); Hint(t(R.string.astra_written), Modifier.weight(1f)) }
        }
        work == Work.Busy -> Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Orb(44.dp, thinking = true); Text(t(R.string.astra_story_place, place.label()), style = MaterialTheme.typography.titleSmall) }
        problem != null -> Trouble(problem, retry = ::load)
        else -> AstraBar(t(R.string.astra_tell_me, place.label()), onClick = ::load)
    }
}

@Composable private fun Told(icon: ImageVector, title: String?, text: String, shown: Boolean = title != null) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Icon(icon, null, Modifier.padding(top = 2.dp).size(20.dp), tint = if (!shown) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.secondary)
    Column(Modifier.weight(1f)) { if (title != null) Text(title, style = MaterialTheme.typography.labelLarge); Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** The trip as a short story from its places, stars and the person's own words. It says so before the words are sent. */
@Composable internal fun RecapStory(view: TripView) {
    val stage = stage()
    val desk = stage.astra
    val bengali = bengali()
    val gate = rememberGate()
    val story by remember(view.id) { desk.story(view.id) }.collectAsState(null)
    val work by remember(view.id) { desk.task("story ${view.id}") }.state.collectAsState()
    val told = story
    val problem = work.problem
    val chooser = t(R.string.astra_share_story)
    val context = androidx.compose.ui.platform.LocalContext.current
    val empty = remember(view.trip) { view.trip.recapRequest(stage.atlas, bengali).trip.stops.isEmpty() }
    // Without a single place there is nothing to tell.
    if (told == null && empty) return
    fun load() = gate.pass { desk.loadStory(view.trip, stage.atlas, bengali) }
    Box(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
        when {
            told != null -> Card(Modifier.auroraEdge(), padding = 20.dp, gap = 12.dp) {
                Text(told.title.ifBlank { view.trip.name }, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                Text(told.story, style = MaterialTheme.typography.bodyLarge)
                told.highlights.forEach { Told(Icons.Rounded.Star, null, it, true) }
                FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton(t(R.string.astra_share_story), icon = Icons.Rounded.Share) { context.shareText(listOf(told.title, told.story).filter { it.isNotBlank() }.joinToString("\n\n"), chooser) }
                    TextButton(::load, Modifier.heightIn(min = 48.dp)) { Text(t(R.string.astra_tell_again)) }
                }
            }
            work == Work.Busy -> Thinking(listOf(t(R.string.astra_story_1), t(R.string.astra_story_2)))
            problem != null -> Trouble(problem, retry = ::load)
            else -> Card(Modifier.auroraEdge(), padding = 20.dp, gap = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) { Orb(46.dp); Text(t(R.string.astra_story_offer), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge) }
                Text(t(R.string.astra_story_sent), color = MaterialTheme.colorScheme.onSurfaceVariant)
                SoftButton(t(R.string.astra_story_get), Modifier.fillMaxWidth(), icon = Icons.Rounded.AutoAwesome, onClick = ::load)
            }
        }
    }
}
