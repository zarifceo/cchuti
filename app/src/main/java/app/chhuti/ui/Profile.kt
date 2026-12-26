package app.chhuti.ui

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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

@Composable internal fun ProfileTab(lock: (() -> Unit)?) {
    val stage = stage()
    val home = stage.home
    val who = stage.desk.who
    val backend = home.backend.collectAsState().value
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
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

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(t(R.string.tab_profile), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        Card(onClick = { naming = true }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Avatar(shownName, 54.dp)
                Column(Modifier.weight(1f)) { Strong(shownName); Hint(who?.email ?: t(R.string.only_this_phone)) }
                Icon(Icons.Rounded.Edit, t(R.string.edit_name), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Travelled(state)
        if (who != null) LooseTrips()

        Section(t(R.string.settings))
        Card {
            Hint(t(R.string.language))
            Chips(listOf("en", "bn"), if (bengali()) "bn" else "en", label = { if (it == "bn") "বাংলা" else "English" }) { activity?.speak(home, it) }
            Hint(t(R.string.appearance))
            Chips(listOf("", "light", "dark"), theme, icon = { when (it) { "light" -> Icons.Rounded.LightMode; "dark" -> Icons.Rounded.DarkMode; else -> Icons.Rounded.PhoneAndroid } },
                label = { t(when (it) { "light" -> R.string.theme_light; "dark" -> R.string.theme_dark; else -> R.string.theme_phone }) }, onPick = home.settings::theme)
            ReminderSwitch()
        }
        Rows(Modifier,
            *listOfNotNull<@Composable () -> Unit>(
                if (who != null) ({ Line(t(R.string.backups), detail = t(R.string.backups_line), icon = Icons.Rounded.CloudUpload) { stage.nav.open(Page.Backups) } }) else null,
                { Line(t(R.string.sources), detail = t(R.string.sources_line), icon = Icons.AutoMirrored.Rounded.MenuBook) { stage.nav.open(Page.Sources) } },
                { Line(t(R.string.privacy), detail = t(R.string.privacy_line), icon = Icons.Rounded.PrivacyTip) { stage.nav.open(Page.Privacy) } },
            ).toTypedArray())
        Rows(Modifier,
            *listOfNotNull<@Composable () -> Unit>(
                if (lock != null) ({ Line(t(R.string.lock_planner), icon = Icons.Rounded.Lock) { lock() } }) else null,
                if (who != null) ({ Line(t(R.string.sign_out), detail = t(R.string.sign_out_line), icon = Icons.AutoMirrored.Rounded.Logout) { leaving = true } }) else null,
                if (who != null) ({ Line(t(R.string.delete_account), icon = Icons.Rounded.DeleteForever, tint = MaterialTheme.colorScheme.error) { deleting = true } }) else null,
            ).toTypedArray())
        Hint("Chhuti ${BuildConfig.VERSION_NAME}", Modifier.fillMaxWidth(), align = TextAlign.Center)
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

@Composable private fun Travelled(state: AppState) {
    val today = Dates.format(LocalDate.now())
    val atlas = stage().atlas
    val past = state.trips.filter { it.startDate <= today }
    if (past.isEmpty()) return
    val days = past.sumOf { trip -> trip.days.count { it.date <= today } }
    val countries = past.flatMap { trip -> trip.stays().filter { trip.days[it.first].date <= today }.mapNotNull { atlas.countryOf(it.city)?.id } }.distinct().size
    val places = past.sumOf { trip -> trip.stops.count { it.date.isNotEmpty() && it.date <= today } }
    Card(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row {
            for ((value, label) in listOf(past.size to R.string.stat_trips, countries to R.string.stat_countries, days to R.string.stat_days, places to R.string.stat_places))
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(num(value), style = MaterialTheme.typography.headlineMedium)
                    Text(t(label), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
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
