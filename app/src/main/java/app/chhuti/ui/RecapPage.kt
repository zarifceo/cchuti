package app.chhuti.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/** A finished trip as something to look back on and to show. Stars and words come from this phone's own journal. */
@Composable internal fun RecapPage(view: TripView) {
    val stage = stage()
    val trip = view.trip
    val now = Dates.format(view.today)
    val seen = remember(view) { trip.stops.filter { it.date.isNotEmpty() && it.date <= now } }
    val places = remember(seen) { seen.distinctBy { it.place.name }.size }
    val stats = remember(view) { tripStats(listOf(trip), stage.atlas, view.today) }
    val best = remember(seen) { seen.filter { it.stars >= 4 || it.stars > 0 && it.reflection.isNotBlank() }.sortedByDescending { it.stars * 10 + if (it.reflection.isNotBlank()) 1 else 0 }.take(8) }
    // The ones asked about stay put while somebody rates them.
    val asked = rememberSaveable { ArrayList(seen.filter { it.stars == 0 }.distinctBy { it.place.name }.take(4).map { it.id }) }
    val open = seen.filter { it.id in asked }
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentPadding = PaddingValues(bottom = 48.dp)) {
        item("cover") {
            Box(Modifier.fillMaxWidth().heightIn(min = 440.dp)) {
                Cover(trip, stage.atlas, Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(shade))
                RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), Modifier.statusBarsPadding().padding(16.dp)) { stage.nav.back() }
                Column(Modifier.align(Alignment.BottomStart).caption(120.dp).padding(start = 22.dp, end = 22.dp, bottom = 26.dp), Arrangement.spacedBy(6.dp)) {
                    Text(trip.name, Modifier.semantics { heading() }, color = Color.White, style = MaterialTheme.typography.displayMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Text(dates(trip.startDate, trip.endDate), color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text(trip.stays().mapNotNull { it.city }.distinctBy { it.name }.map { it.label() }.joinToString(" → "), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    if (trip.travellers.size > 1) Row(Modifier.padding(top = 8.dp)) { Faces(trip.travellers.map { it.name }, wide(36.dp)) }
                }
            }
        }
        item("numbers") {
            Card(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), padding = 18.dp) {
                Numbers(numbers = arrayOf(num(stats.days) to unit(R.plurals.home_n_days, stats.days), num(stats.cities.size) to unit(R.plurals.home_n_cities, stats.cities.size), num(places) to unit(R.plurals.home_n_places, places), grouped(stats.flownKm + stats.overlandKm + stats.otherKm) to t(R.string.home_km)))
            }
        }
        item("story") { RecapStory(view) }
        if (best.isNotEmpty()) {
            item("best") {
                Section(t(R.string.home_recap_best), Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 6.dp))
                BestPlace(best.first(), true, Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(wide(250.dp))) { stage.nav.open(Page.OfStop(trip.id, best.first().id)) }
            }
            if (best.size > 1) item("more") {
                androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(best.drop(1), key = { it.id }) { stop -> BestPlace(stop, false, Modifier.width(wide(172.dp)).height(wide(210.dp))) { stage.nav.open(Page.OfStop(trip.id, stop.id)) } }
                }
            }
        }
        if (open.isNotEmpty()) item("rate") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
                Section(t(R.string.home_recap_rate))
                Hint(t(R.string.home_recap_rate_text))
                Card(padding = 12.dp, gap = 14.dp) {
                    open.forEach { stop ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            PlacePhoto(stop.place, Modifier.size(76.dp).clip(MaterialTheme.shapes.small), 240)
                            Column(Modifier.weight(1f)) {
                                Text(stop.place.label(), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Stars(stop) { stars -> view.edit { it.copy(stops = it.stops.map { old -> if (old.id == stop.id) old.copy(stars = stars) else old }) } }
                            }
                        }
                    }
                }
            }
        }
        item("pictures") { Pictures(view) }
        item("next") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
                if (stage.desk.who != null) Card(onClick = { stage.nav.open(Page.Compose("trip", trip.id)) }, color = MaterialTheme.colorScheme.secondaryContainer, padding = 18.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Icon(Icons.Rounded.Groups, null, Modifier.size(34.dp))
                        Column(Modifier.weight(1f)) { Text(t(R.string.home_recap_publish), style = MaterialTheme.typography.titleMedium); Text(t(R.string.home_recap_publish_text), style = MaterialTheme.typography.bodySmall) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SoftButton(t(R.string.home_recap_memories), icon = Icons.Rounded.PhotoLibrary) { stage.nav.open(Page.OfTrip(trip.id, "memories")) }
                    if (trip.costs.isNotEmpty()) SoftButton(t(R.string.home_recap_money), icon = Icons.Rounded.Payments) { stage.nav.open(Page.OfTrip(trip.id, "money")) }
                }
            }
        }
    }
}

@Composable private fun BestPlace(stop: Stop, big: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val said = many(R.plurals.stars, stop.stars)
    PhotoCard(stop.place.label(), modifier, stop.reflection.ifBlank { null }?.let { "“$it”" }, big = big, picture = { PlacePhoto(stop.place, it, if (big) 960 else 500) }, top = {
        Tag("★ " + num(stop.stars), Modifier.padding(12.dp).clearAndSetSemantics { contentDescription = said }, back = MaterialTheme.colorScheme.tertiaryContainer, front = MaterialTheme.colorScheme.onTertiaryContainer)
    }, onClick = onClick)
}

@Composable private fun Stars(stop: Stop, pick: (Int) -> Unit) {
    Row(Modifier.selectableGroup()) {
        for (i in 1..5) {
            val said = many(R.plurals.stars, i)
            Box(Modifier.weight(1f, fill = false).widthIn(max = 46.dp).fillMaxWidth().height(46.dp).clip(MaterialTheme.shapes.small).clickable(role = Role.RadioButton) { pick(if (stop.stars == i) 0 else i) }.semantics { contentDescription = said; selected = stop.stars == i }, Alignment.CenterStart) {
                Icon(if (i <= stop.stars) Icons.Rounded.Star else Icons.Rounded.StarBorder, null, Modifier.size(30.dp), tint = if (i <= stop.stars) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/** The trip as pictures to send. A photo is only used when we can name who took it. */
@Composable private fun Pictures(view: TripView) {
    val context = LocalContext.current
    val content = view.content
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val id = content.atlas.guideFor(view.trip.basePlace())?.id
    val credit = content.credits[id]
    val line = credit?.let { t(R.string.photo_by, it.artist, it.license) }.orEmpty()
    val locale = locale()
    val photo by produceState<android.graphics.Bitmap?>(null, id, credit) {
        if (credit != null) value = withContext(Dispatchers.IO) { try { context.assets.open("destinations/covers/$id.webp").use(BitmapFactory::decodeStream) } catch (_: FileNotFoundException) { null } }
    }
    val card = remember(view.trip, photo, line, locale) { view.trip.shareCard(content.atlas, Words(context), photo, if (photo == null) "" else line) }
    var busy by remember { mutableStateOf<ShareStyle?>(null) }
    Rail(t(R.string.home_recap_pictures), Modifier.padding(top = 14.dp)) {
        items(card.styles, key = { it.name }) { style ->
            Column(Modifier.width(216.dp), Arrangement.spacedBy(10.dp)) {
                ShareCardPicture(card, style, Modifier.fillMaxWidth().lift(MaterialTheme.shapes.medium).clip(MaterialTheme.shapes.medium))
                SoftButton(t(R.string.home_recap_send), Modifier.fillMaxWidth(), busy = busy == style, enabled = busy == null, icon = Icons.Rounded.Share) {
                    busy = style
                    scope.launch { try { ShareCards.share(context, card, style, scheme) } finally { busy = null } }
                }
            }
        }
    }
    Hint(t(R.string.home_recap_pictures_text), Modifier.padding(horizontal = 20.dp))
}
