package app.chhuti.ui

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Android 13 and later keep an app's language themselves. Older phones get it from [Settings] when the activity starts. */
internal fun android.app.Activity.speak(home: Home, tag: String) {
    home.settings.language = tag
    if (Build.VERSION.SDK_INT >= 33) getSystemService(LocaleManager::class.java).applicationLocales = if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
    else recreate()
}

@Composable internal fun LanguageButton(home: Home, modifier: Modifier = Modifier) {
    val activity = LocalActivity.current
    val bengali = bengali()
    Surface({ activity?.speak(home, if (bengali) "en" else "bn") }, modifier.heightIn(min = 44.dp), shape = CircleShape, color = Color.White, contentColor = Color(0xFF152B2F)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { Text(if (bengali) "English" else "বাংলা", style = MaterialTheme.typography.labelLarge) }
    }
}

/** The person behind the trips: their world and stamps first, then everything they can set. */
@Composable internal fun ProfilePage(lock: (() -> Unit)?) {
    val stage = stage()
    val home = stage.home
    val who = stage.desk.who
    val backend = home.backend.collectAsState().value
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    val scheme = MaterialTheme.colorScheme
    val shelf by stage.book.view.collectAsState()
    val state = (shelf as? Shelf.Open)?.state ?: return
    var name by rememberSaveable { mutableStateOf(home.settings.name) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var going by remember { mutableStateOf(false) }
    var unsaved by remember { mutableStateOf(false) }
    val theme by home.settings.theme.collectAsState()
    val shownName = name.ifBlank { who?.email?.substringBefore('@') ?: t(R.string.traveller) }
    val been = rememberBeen(state.trips)
    val world = { stage.nav.open(Page.World) }

    Column(Modifier.fillMaxSize().background(scheme.background).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 28.dp)) {
        Box {
            Sky(Modifier.matchParentSize())
            Column(Modifier.fillMaxWidth().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth()) {
                    Globe(rememberGlobeState(14.0, 92.0), been?.countries.orEmpty(), been?.pins.orEmpty().map { it.copy(label = "") }, been?.arcs.orEmpty(), onCountry = { world() }, onPin = { world() }, modifier = Modifier.fillMaxWidth().height(268.dp).padding(top = 12.dp), scrolls = true)
                    RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), Modifier.padding(16.dp)) { stage.nav.back() }
                }
                Box(Modifier.offset(y = (-34).dp).size(92.dp).lift(CircleShape, 12.dp).background(scheme.surfaceContainerLowest, CircleShape).padding(5.dp).clip(CircleShape).background(scheme.primaryContainer), Alignment.Center) {
                    Text(initials(shownName), Modifier.clearAndSetSemantics { }, color = scheme.onPrimaryContainer, style = MaterialTheme.typography.headlineMedium)
                }
                Row(Modifier.offset(y = (-26).dp).padding(horizontal = 20.dp).clip(MaterialTheme.shapes.small).clickable(onClickLabel = t(R.string.edit_name), role = Role.Button) { naming = true }.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(shownName, Modifier.weight(1f, fill = false).semantics { heading() }, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
                            Icon(Icons.Rounded.Edit, t(R.string.edit_name), Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                        }
                        Hint(who?.email ?: t(R.string.only_this_phone), align = TextAlign.Center)
                    }
                }
            }
        }
        Column(Modifier.offset(y = (-14).dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (been != null && been.stats.trips > 0) {
                val places = remember(state) { state.trips.sumOf { trip -> trip.stops.count { it.date.isNotEmpty() && it.date <= Dates.format(LocalDate.now()) } } }
                Card(Modifier.padding(horizontal = 20.dp), world, padding = 18.dp) {
                    Numbers(numbers = arrayOf(num(been.stats.trips) to unit(R.plurals.home_n_trips, been.stats.trips), num(been.stats.countries.size) to unit(R.plurals.home_n_countries, been.stats.countries.size), num(been.stats.days) to unit(R.plurals.home_n_days, been.stats.days), num(places) to unit(R.plurals.home_n_places, places)))
                }
                if (been.stamps.isNotEmpty()) Column {
                    Section(t(R.string.home_stamps), Modifier.padding(start = 20.dp, end = 10.dp), t(R.string.show_all), world)
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) { items(been.stamps.asReversed().distinctBy { it.id }.take(12), key = { it.id }) { Stamp(it, size = 128.dp) } }
                }
            }
            Tiles(listOfNotNull(
                Tile(Icons.Rounded.Public, t(R.string.home_world), t(R.string.home_world_line), scheme.secondaryContainer, scheme.onSecondaryContainer, world),
                if (who != null) Tile(Icons.Rounded.Groups, t(R.string.home_community), t(R.string.home_community_line), scheme.primaryContainer, scheme.onPrimaryContainer) { stage.nav.open(Page.EditPerson) } else null))
            if (who != null) Box(Modifier.padding(horizontal = 20.dp)) { LooseTrips() }

            Section(t(R.string.home_your_way), Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
            Card(Modifier.padding(horizontal = 20.dp), padding = 18.dp) {
                Text(t(R.string.appearance), style = MaterialTheme.typography.titleSmall)
                Chips(listOf("", "light", "dark"), theme, icon = { when (it) { "light" -> Icons.Rounded.LightMode; "dark" -> Icons.Rounded.DarkMode; else -> Icons.Rounded.PhoneAndroid } },
                    label = { t(when (it) { "light" -> R.string.theme_light; "dark" -> R.string.theme_dark; else -> R.string.theme_phone }) }, onPick = home.settings::theme)
                Text(t(R.string.language), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall)
                Chips(listOf("en", "bn"), if (bengali()) "bn" else "en", label = { if (it == "bn") "বাংলা" else "English" }) { activity?.speak(home, it) }
                ReminderSwitch()
            }

            Section(t(R.string.home_your_data), Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
            Tiles(listOfNotNull(
                if (who != null) Tile(Icons.Rounded.CloudUpload, t(R.string.backups), t(R.string.backups_line)) { stage.nav.open(Page.Backups) } else null,
                Tile(Icons.Rounded.PrivacyTip, t(R.string.privacy), t(R.string.privacy_line)) { stage.nav.open(Page.Privacy) },
                Tile(Icons.AutoMirrored.Rounded.MenuBook, t(R.string.sources), t(R.string.sources_line)) { stage.nav.open(Page.Sources) }))

            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                if (lock != null) SoftButton(t(R.string.lock_planner), Modifier.fillMaxWidth(), icon = Icons.Rounded.Lock, onClick = lock)
                if (who != null) {
                    SoftButton(t(R.string.sign_out), Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.Logout) { leaving = true }
                    Hint(t(R.string.sign_out_line), align = TextAlign.Center)
                    TextButton({ deleting = true }, colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)) { Text(t(R.string.delete_account)) }
                }
                Hint("Chhuti ${BuildConfig.VERSION_NAME}", align = TextAlign.Center)
            }
        }
    }

    if (naming) Sheet(t(R.string.edit_name), { naming = false }) {
        Hint(t(R.string.name_text))
        Input(t(R.string.person_name), name, typing = Typing.NAME, limit = 60, done = { naming = false }) { name = it; home.settings.name = it.trim() }
        BigButton(t(R.string.done)) { naming = false }
    }
    // When it works this page is gone, so there is only something to show while it runs or when it can't.
    if (leaving && backend != null) Ask(t(R.string.sign_out), t(if (unsaved) R.string.sign_out_unsaved else R.string.sign_out_text), t(if (unsaved) R.string.sign_out_anyway else R.string.sign_out), danger = unsaved, enabled = !going,
        dismiss = { if (!going) { leaving = false; unsaved = false } }, extra = { if (going) { Hint(t(R.string.signing_out), live = true); LinearProgressIndicator(Modifier.fillMaxWidth()) } }) {
        going = true
        scope.launch { try { unsaved = !home.signOut(backend, unsaved) } finally { going = false } }
    }
    if (deleting && backend != null) DeleteAccount(backend) { deleting = false }
}

private class Tile(val icon: ImageVector, val title: String, val line: String, val back: Color? = null, val front: Color? = null, val open: () -> Unit)

/** Ways to other pages, two side by side while the text allows it. */
@Composable private fun Tiles(tiles: List<Tile>) {
    val each = if (LocalConfiguration.current.fontScale > 1.3f) 1 else 2
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.chunked(each).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { tile ->
                    Card(Modifier.weight(1f).fillMaxHeight(), tile.open, tile.back ?: MaterialTheme.colorScheme.surfaceContainerLowest, gap = 4.dp) {
                        Icon(tile.icon, null, Modifier.padding(bottom = 6.dp).size(28.dp), tint = tile.front ?: MaterialTheme.colorScheme.secondary)
                        Text(tile.title, style = MaterialTheme.typography.titleMedium)
                        Hint(tile.line, color = tile.front ?: MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable private fun DeleteAccount(backend: Backend, close: () -> Unit) {
    val stage = stage()
    val scope = rememberCoroutineScope()
    var typed by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    val word = t(R.string.delete_word)
    val context = LocalContext.current
    Sheet(t(R.string.delete_account), { if (!busy) close() }, locked = { busy }) {
        Text(t(R.string.delete_account_text))
        Input(t(R.string.type_word, word), typed, limit = 20) { typed = it }
        problem?.let { Banner(t(it), tone = Tone.ERROR) }
        Button({
            busy = true
            problem = null
            scope.launch {
                // Leaving this screen is part of succeeding, so there is nothing to show afterwards.
                try { if (!stage.home.deleteAccount(backend, stage.desk)) android.widget.Toast.makeText(context.applicationContext, R.string.files_left, android.widget.Toast.LENGTH_LONG).show() } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = problem(e) } finally { busy = false }
            }
        }, Modifier.fillMaxWidth().heightIn(min = 54.dp), enabled = !busy && typed.trim().equals(word, true), shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), LocalContentColor.current, 2.dp) else Text(t(R.string.delete_account))
        }
    }
}

// Backups

@Composable internal fun BackupsPage() {
    val stage = stage()
    val cloud = stage.desk.cloud
    val scope = rememberCoroutineScope()
    val shelf by stage.book.view.collectAsState()
    val trips = (shelf as? Shelf.Open)?.state?.trips.orEmpty()
    var copies by remember { mutableStateOf<List<Snapshot>?>(null) }
    var problem by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Snapshot?>(null) }
    val saved = t(R.string.backup_saved)
    val restored = t(R.string.backup_restored)
    val deleted = t(R.string.backup_deleted)
    if (cloud == null) { LaunchedEffect(Unit) { stage.nav.back() }; return }
    fun run(said: String? = null, action: suspend Supabase.(String) -> Unit) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try { cloud.signed { token -> action(token); copies = list(token) }; if (said != null) stage.say(said) }
            catch (e: CancellationException) { throw e } catch (e: Exception) { problem = problem(e) } finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { run { } }
    Page(t(R.string.backups), stage.nav::back) {
        Hint(t(R.string.backups_text))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        problem?.let { Banner(t(it), tone = Tone.ERROR, action = t(R.string.try_again)) { run { } } }
        if (trips.isNotEmpty()) {
            Section(t(R.string.on_this_phone))
            Rows(Modifier, *trips.sortedByDescending { it.startDate }.map<Trip, @Composable () -> Unit> { trip ->
                { Line(trip.name, detail = dates(trip.startDate, trip.endDate), end = { TextButton({ run(saved) { upload(it, trip) } }, enabled = !busy) { Text(t(R.string.back_up)) } }) }
            }.toTypedArray())
            SoftButton(t(R.string.back_up_all), Modifier.fillMaxWidth(), enabled = !busy, icon = Icons.Rounded.CloudUpload) { run(saved) { token -> trips.forEach { upload(token, it) } } }
        }
        Section(t(R.string.in_your_account))
        val list = copies
        if (list != null && list.isEmpty()) Hint(t(R.string.no_backups))
        list?.forEach { copy ->
            Card(gap = 2.dp) {
                Strong(copy.name)
                Hint(moment(copy.date))
                Row {
                    TextButton({ run(restored) { stage.book.put(restore(it, copy.id).namedTicks(stage.atlas)) } }, enabled = !busy) { Text(t(R.string.restore)) }
                    TextButton({ removing = copy }, enabled = !busy) { Text(t(R.string.delete), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    removing?.let { copy -> Ask(t(R.string.delete_backup), t(R.string.delete_backup_text, copy.name), t(R.string.delete), danger = true, dismiss = { removing = null }) { removing = null; run(deleted) { remove(it, copy.id) } } }
}

/** "26 Dec 2026, 14:30" on this phone's clock, from what the server wrote. */
@Composable internal fun moment(iso: String): String {
    val time = remember(iso) { runCatching { java.time.OffsetDateTime.parse(iso).toInstant() }.getOrNull() } ?: return iso
    return moment(time)
}
@Composable internal fun moment(time: Instant): String {
    val here = time.atZone(ZoneId.systemDefault())
    return longDate(Dates.format(here.toLocalDate())) + ", " + clock(here.hour * 60 + here.minute)
}

// About

@Composable internal fun SourcesPage() {
    val stage = stage()
    Page(t(R.string.sources), stage.nav::back) {
        Hint(t(R.string.sources_intro))
        @Composable fun source(title: Int, text: Int, vararg links: Pair<String, String>) = Card(gap = 2.dp) {
            Strong(t(title))
            Text(t(text), style = MaterialTheme.typography.bodySmall)
            links.forEach { (name, url) -> WebLink(name, url) }
        }
        source(R.string.source_rules, R.string.source_rules_text)
        source(R.string.source_map, R.string.source_map_text, "OpenStreetMap" to "https://www.openstreetmap.org/copyright", "OpenFreeMap" to "https://openfreemap.org", "OpenMapTiles" to "https://www.openmaptiles.org")
        source(R.string.source_search, R.string.source_search_text, "Photon" to "https://photon.komoot.io", "Overpass API" to "https://overpass-api.de")
        source(R.string.source_routes, R.string.source_routes_text, "OSRM" to "https://project-osrm.org", "FOSSGIS" to "https://www.fossgis.de")
        source(R.string.source_weather, R.string.source_weather_text, "Open-Meteo" to "https://open-meteo.com", "Copernicus ERA5" to "https://cds.climate.copernicus.eu/datasets/reanalysis-era5-land",
            "Climatic Research Unit" to "https://crudata.uea.ac.uk/cru/data/hrg/", "NOAA" to "https://www.ncei.noaa.gov/access/search/data-search/global-summary-of-the-day", "Open Database License" to "https://opendatacommons.org/licenses/odbl/1-0/")
        source(R.string.source_advice, R.string.source_advice_text, "GOV.UK" to "https://www.gov.uk/foreign-travel-advice", "Open Government Licence" to "https://www.nationalarchives.gov.uk/doc/open-government-licence/version/3/")
        source(R.string.source_money, R.string.source_money_text, "ExchangeRate-API" to "https://www.exchangerate-api.com", "World Bank" to "https://data.worldbank.org/indicator/PA.NUS.PRVT.PP")
        source(R.string.source_photos, R.string.source_photos_text, "Wikimedia Commons" to "https://commons.wikimedia.org")
        val covers = stage.content.credits.entries.sortedBy { stage.atlas.guide(it.key)?.name ?: it.key }
        if (covers.isNotEmpty()) {
            Section(t(R.string.cover_photos))
            Hint(t(R.string.cover_photos_text))
            covers.forEach { (id, credit) -> Column { Text(stage.atlas.guide(id)?.label() ?: credit.title, style = MaterialTheme.typography.titleSmall); PhotoCredit(credit) } }
        }
        Hint(t(R.string.source_font))
    }
}

@Composable internal fun PrivacyPage(back: () -> Unit) {
    Page(t(R.string.privacy), back) {
        for ((title, text) in listOf(R.string.privacy_short to R.string.privacy_short_text, R.string.privacy_account to R.string.privacy_account_text, R.string.privacy_phone to R.string.privacy_phone_text,
            R.string.privacy_shared to R.string.privacy_shared_text, R.string.privacy_backups to R.string.privacy_backups_text, R.string.privacy_services to R.string.privacy_services_text,
            R.string.privacy_links to R.string.privacy_links_text, R.string.privacy_reminders to R.string.privacy_reminders_text, R.string.privacy_delete to R.string.privacy_delete_text)) {
            Section(t(title))
            Text(t(text))
        }
        if (BuildConfig.LISTINGS) { Section(t(R.string.privacy_listings)); Text(t(R.string.privacy_listings_text)) }
    }
}
