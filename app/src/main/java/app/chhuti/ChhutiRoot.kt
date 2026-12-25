package app.chhuti

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.IosShare
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.consumeWindowInsets
import android.content.Context
import android.widget.Toast
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

private sealed class Screen : java.io.Serializable {
    data object Home : Screen()
    data class EditTrip(val tripId: String?) : Screen()
    data class Destinations(val tripId: String) : Screen()
    data class Country(val tripId: String, val countryId: String) : Screen()
    data class TripHome(val tripId: String) : Screen()
    data class Day(val tripId: String, val date: String) : Screen()
    data class Costs(val tripId: String) : Screen()
    data object About : Screen()
}

@Composable
fun ChhutiRoot(store: TripStore, catalog: CountryCatalog) {
    val loaded = remember { runCatching { store.load() } }
    if (loaded.isFailure) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Couldn’t open saved trips") },
            text = { Text("Your original file is untouched. Restart the app to try again.") },
            confirmButton = {},
        )
        return
    }
    var state by remember { mutableStateOf(loaded.getOrThrow()) }
    var unsaved by remember { mutableStateOf(false) }
    var stack by rememberSaveable { mutableStateOf(listOf<Screen>(Screen.Home)) }
    val screen = stack.last()

    fun persist(next: AppState) {
        state = next
        unsaved = runCatching { store.save(next) }.isFailure
    }

    if (unsaved) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Changes haven’t been saved") },
            text = { Text("Free up space and retry before closing Chhuti.") },
            confirmButton = { TextButton(onClick = { persist(state) }) { Text("Retry") } },
        )
    }

    fun trip(id: String) = state.trips.find { it.id == id }

    fun upsert(trip: Trip) {
        val stamped = trip.copy(updatedAt = System.currentTimeMillis())
        val others = state.trips.filterNot { it.id == stamped.id }
        persist(AppState((others + stamped).sortedByDescending { it.updatedAt }))
    }

    fun go(next: Screen) {
        stack = stack + next
    }

    fun back() {
        stack = if (stack.size > 1) stack.dropLast(1) else listOf(Screen.Home)
    }

    fun resetTo(vararg screens: Screen) {
        stack = screens.toList()
    }

    BackHandler(enabled = stack.size > 1) { back() }

    when (val current = screen) {
        Screen.Home -> HomeScreen(
            trips = state.trips,
            catalog = catalog,
            onOpen = { go(Screen.TripHome(it)) },
            onNew = { go(Screen.EditTrip(null)) },
            onAbout = { go(Screen.About) },
            onDelete = { id -> persist(AppState(state.trips.filterNot { it.id == id })) },
        )
        is Screen.EditTrip -> TripFormScreen(
            existing = current.tripId?.let { trip(it) },
            onBack = { back() },
            onSave = { saved ->
                upsert(saved)
                if (saved.countryId == null) {
                    resetTo(Screen.Home, Screen.Destinations(saved.id))
                } else {
                    resetTo(Screen.Home, Screen.TripHome(saved.id))
                }
            },
        )
        is Screen.Destinations -> {
            val trip = trip(current.tripId)
            if (trip == null) {
                LaunchedEffect(current.tripId) { resetTo(Screen.Home) }
            } else {
                DestinationsScreen(
                    trip = trip,
                    catalog = catalog,
                    onBack = { back() },
                    onOpenCountry = { go(Screen.Country(trip.id, it)) },
                )
            }
        }
        is Screen.Country -> {
            val trip = trip(current.tripId)
            val country = catalog.get(current.countryId)
            if (trip == null || country == null) {
                LaunchedEffect(current.tripId, current.countryId) { resetTo(Screen.Home) }
            } else {
                CountryScreen(
                    trip = trip,
                    country = country,
                    onBack = { back() },
                    onChoose = {
                        upsert(trip.chooseDestination(country.id))
                        resetTo(Screen.Home, Screen.TripHome(trip.id))
                    },
                    onTripChange = { upsert(it) },
                )
            }
        }
        is Screen.TripHome -> {
            val trip = trip(current.tripId)
            if (trip == null) {
                LaunchedEffect(current.tripId) { resetTo(Screen.Home) }
            } else {
                TripHomeScreen(
                    trip = trip,
                    country = trip.countryId?.let { catalog.get(it) },
                    onBack = { back() },
                    onEdit = { go(Screen.EditTrip(trip.id)) },
                    onDestinations = { go(Screen.Destinations(trip.id)) },
                    onDay = { go(Screen.Day(trip.id, it)) },
                    onCosts = { go(Screen.Costs(trip.id)) },
                    onChange = { upsert(it) },
                )
            }
        }
        is Screen.Day -> {
            val trip = trip(current.tripId)
            if (trip == null) {
                LaunchedEffect(current.tripId) { resetTo(Screen.Home) }
            } else {
                DayScreen(
                    trip = trip,
                    date = current.date,
                    onBack = { back() },
                    onChange = { upsert(it) },
                )
            }
        }
        is Screen.Costs -> {
            val trip = trip(current.tripId)
            if (trip == null) {
                LaunchedEffect(current.tripId) { resetTo(Screen.Home) }
            } else {
                CostsScreen(
                    trip = trip,
                    country = trip.countryId?.let { catalog.get(it) },
                    onBack = { back() },
                    onChange = { upsert(it) },
                )
            }
        }
        Screen.About -> AboutScreen(catalog = catalog, onBack = { back() })
    }
}

internal fun Trip.chooseDestination(id: String) = copy(
    countryId = id,
    days = syncDays(this),
    checkedDocuments = if (countryId == id) checkedDocuments else emptyList(),
)

private fun Context.openOfficialPage(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(this, "Install a browser to open this source.", Toast.LENGTH_LONG).show()
    }
}

private fun syncDays(trip: Trip): List<DayPlan> {
    val existing = trip.days.associateBy { it.date }
    return Dates.eachDate(trip.startDate, trip.endDate).map { date ->
        existing[date] ?: DayPlan(date = date)
    }
}

@Composable
private fun HomeScreen(
    trips: List<Trip>,
    catalog: CountryCatalog,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onAbout: () -> Unit,
    onDelete: (String) -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<Trip?>(null) }
    Scaffold(
        containerColor = Color.White,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(ChhutiRed),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("ছু", color = Color.White, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Chhuti", style = MaterialTheme.typography.titleLarge)
                    Text("Visa first. Then the trip.", color = ChhutiMuted, fontSize = 13.sp)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onAbout) { Text("Sources", color = ChhutiRed) }
            }
            Spacer(Modifier.height(28.dp))
            Text("Where can this passport actually go?", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Put in the dates, the people, and the budget. Chhuti checks five family destinations against published visa rules for an ordinary Bangladeshi passport.",
                style = MaterialTheme.typography.bodyLarge,
                color = ChhutiMuted,
            )
            Spacer(Modifier.height(24.dp))
            if (trips.isEmpty()) {
                EmptyCard(
                    title = "No trips yet",
                    body = "Start with a family trip. Nothing leaves this phone.",
                    action = "Plan a trip",
                    onAction = onNew,
                )
            } else {
                Text("Saved trips", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                trips.forEach { trip ->
                    val country = trip.countryId?.let { catalog.get(it) }
                    TripCard(trip, country?.name ?: "No destination yet", onOpen = { onOpen(trip.id) }, onDelete = { pendingDelete = trip })
                    Spacer(Modifier.height(10.dp))
                }
                Spacer(Modifier.height(8.dp))
                PrimaryButton("Plan another trip", onNew)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    val doomed = pendingDelete
    if (doomed != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete this trip?") },
            text = { Text("${doomed.name} will be removed from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(doomed.id)
                    pendingDelete = null
                }) { Text("Delete", color = ChhutiRed) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Keep") }
            },
        )
    }
}

@Composable
private fun TripCard(trip: Trip, place: String, onOpen: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, ChhutiLine, RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(trip.name, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text("$place · ${Dates.pretty(trip.startDate)} – ${Dates.pretty(trip.endDate)}", color = ChhutiMuted, fontSize = 13.sp)
            Text("${trip.travellers.size} travellers · ${VisaEngine.money(trip.budgetBdt)}", color = ChhutiMuted, fontSize = 13.sp)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Outlined.Delete, contentDescription = "Delete trip", tint = ChhutiMuted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripFormScreen(existing: Trip?, onBack: () -> Unit, onSave: (Trip) -> Unit) {
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "Family trip") }
    var start by rememberSaveable { mutableStateOf(existing?.startDate ?: Dates.format(LocalDate.now().plusDays(45))) }
    var end by rememberSaveable { mutableStateOf(existing?.endDate ?: Dates.format(LocalDate.now().plusDays(51))) }
    var budget by rememberSaveable { mutableStateOf(existing?.budgetBdt?.toString() ?: "250000") }
    var travellers by rememberSaveable {
        mutableStateOf(
            existing?.travellers ?: listOf(
                Traveller(UUID.randomUUID().toString(), "Adult 1", "Adult"),
                Traveller(UUID.randomUUID().toString(), "Adult 2", "Adult"),
                Traveller(UUID.randomUUID().toString(), "Child 1", "Child"),
                Traveller(UUID.randomUUID().toString(), "Child 2", "Child"),
            ),
        )
    }
    var pending by remember { mutableStateOf<Trip?>(null) }
    pending?.let { next ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Remove plans outside these dates?") },
            text = { Text("Saving these dates will delete day plans outside the new trip. Your costs will stay.") },
            confirmButton = { TextButton(onClick = { onSave(next) }) { Text("Save dates") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current

    ScreenScaffold(
        title = if (existing == null) "New trip" else "Edit trip",
        onBack = onBack,
        footer = {
            if (error != null) {
                Text(error!!, color = ChhutiRed, modifier = Modifier.padding(bottom = 8.dp))
            }
            PrimaryButton(if (existing == null) "See where you can go" else "Save changes") {
                val startDate = runCatching { Dates.parse(start) }.getOrNull()
                val endDate = runCatching { Dates.parse(end) }.getOrNull()
                val money = budget.toLongOrNull()
                error = when {
                    name.isBlank() -> "Give the trip a name."
                    startDate == null || endDate == null -> "Choose both dates."
                    endDate.isBefore(startDate) -> "The return date is before the leaving date."
                    Dates.tripDays(start, end) > 366 -> "Choose a trip of up to one year."
                    travellers.any { it.name.isBlank() } -> "Every traveller needs a name."
                    money == null || money <= 0L -> "Enter a budget in taka."
                    else -> null
                }
                if (error == null) {
                    keyboard?.hide()
                    val base = existing ?: Trip(
                        id = UUID.randomUUID().toString(),
                        name = name.trim(),
                        startDate = start,
                        endDate = end,
                        budgetBdt = money!!,
                        travellers = travellers,
                    )
                    val next = base.copy(
                        name = name.trim(),
                        startDate = start,
                        endDate = end,
                        budgetBdt = money!!,
                        travellers = travellers,
                        days = syncDays(base.copy(startDate = start, endDate = end)),
                    )
                    val removesPlans = base.days.any { day ->
                        day.date !in start..end && (day.title.isNotBlank() || day.notes.isNotBlank())
                    }
                    if (removesPlans) pending = next else onSave(next)
                }
            }
        },
    ) {
        Text("Dates, people, and a taka budget. The next screen asks the visa question.", color = ChhutiMuted)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(name, { name = it }, label = { Text("Trip name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(10.dp))
        DateField("Leaving Dhaka", start) { picking = "start" }
        Spacer(Modifier.height(10.dp))
        DateField("Back in Dhaka", end) { picking = "end" }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            budget,
            { budget = it.filter { ch -> ch.isDigit() } },
            label = { Text("Budget for everyone, taka") },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
        )
        val budgetPreview = budget.toLongOrNull()
        if (budgetPreview != null && budgetPreview > 0L) {
            Spacer(Modifier.height(6.dp))
            Text(VisaEngine.money(budgetPreview), color = ChhutiMuted, fontSize = 13.sp)
        }
        Spacer(Modifier.height(18.dp))
        Text("Who is going", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        travellers.forEachIndexed { index, person ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    person.name,
                    { value -> travellers = travellers.toMutableList().also { it[index] = person.copy(name = value) } },
                    label = { Text("Name") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                Spacer(Modifier.width(8.dp))
                KindChip(person.kind, true) {
                    val nextKind = if (person.kind == "Adult") "Child" else "Adult"
                    travellers = travellers.toMutableList().also { it[index] = person.copy(kind = nextKind) }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row {
            OutlinedButton(onClick = {
                travellers = travellers + Traveller(UUID.randomUUID().toString(), "Adult ${travellers.count { it.kind == "Adult" } + 1}", "Adult")
            }) { Text("Add person") }
            Spacer(Modifier.width(8.dp))
            if (travellers.size > 1) {
                TextButton(onClick = { travellers = travellers.dropLast(1) }) { Text("Remove last", color = ChhutiMuted) }
            }
        }
    }

    if (picking != null) {
        val initial = Dates.parse(if (picking == "start") start else end)
        val picker = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { picking = null },
            confirmButton = {
                TextButton(onClick = {
                    val millis = picker.selectedDateMillis
                    if (millis != null) {
                        val date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        if (picking == "start") start = Dates.format(date) else end = Dates.format(date)
                    }
                    picking = null
                }) { Text("Set", color = ChhutiRed) }
            },
            dismissButton = { TextButton(onClick = { picking = null }) { Text("Cancel") } },
        ) { DatePicker(state = picker) }
    }
}

@Composable
private fun DestinationsScreen(
    trip: Trip,
    catalog: CountryCatalog,
    onBack: () -> Unit,
    onOpenCountry: (String) -> Unit,
) {
    val today = LocalDate.now()
    val assessments = catalog.countries.map { country ->
        VisaEngine.assess(
            country,
            trip.startDate,
            trip.endDate,
            trip.travellers.size,
            trip.budgetBdt,
            today,
            trip.nepalFirstVisitThisYear,
            trip.sgdToBdt,
        )
    }.sortedBy { rank(it.fit) }

    ScreenScaffold(title = "Where you can go", onBack = onBack) {
        Text(trip.name, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "${Dates.pretty(trip.startDate)} – ${Dates.pretty(trip.endDate)} · ${trip.travellers.size} people",
            color = ChhutiMuted,
        )
        Text("Budget ${VisaEngine.money(trip.budgetBdt)}", color = ChhutiMuted)
        Spacer(Modifier.height(8.dp))
        Text(
            "This list uses visa timing and published visa fees only. Hotel and flight prices are yours to enter later. Rules were checked on 25 December 2026.",
            color = ChhutiMuted,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(16.dp))
        assessments.forEach { assessment ->
            DestinationCard(assessment) { onOpenCountry(assessment.country.id) }
            Spacer(Modifier.height(10.dp))
        }
    }
}

private fun rank(fit: Fit): Int = when (fit) {
    Fit.CAN_GO -> 0
    Fit.TIGHT -> 1
    Fit.NEEDS_RATE -> 2
    Fit.OVER_BUDGET -> 3
    Fit.STAY_TOO_LONG -> 4
    Fit.TOO_LATE -> 5
}

@Composable
private fun DestinationCard(assessment: Assessment, onClick: () -> Unit) {
    val country = assessment.country
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, ChhutiLine, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(country.name, style = MaterialTheme.typography.titleLarge)
                Text(country.nameBn, color = ChhutiMuted, fontSize = 13.sp)
            }
            FitChip(assessment.fitLabel, assessment.fit)
        }
        Spacer(Modifier.height(10.dp))
        Text(country.visa.headline, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(assessment.visaCostLabel, color = ChhutiInk, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        Text(assessment.latestApplyShort, color = ChhutiMuted, fontSize = 13.sp)
        if (!country.visa.stayConfirmed) {
            Spacer(Modifier.height(4.dp))
            Text("Stay length is not confirmed.", color = ChhutiRed, fontSize = 13.sp)
        }
    }
}

@Composable
private fun CountryScreen(
    trip: Trip,
    country: CountryFile,
    onBack: () -> Unit,
    onChoose: () -> Unit,
    onTripChange: (Trip) -> Unit,
) {
    val context = LocalContext.current
    var rate by rememberSaveable { mutableStateOf(trip.sgdToBdt?.toString().orEmpty()) }
    val assessment = VisaEngine.assess(
        country,
        trip.startDate,
        trip.endDate,
        trip.travellers.size,
        trip.budgetBdt,
        LocalDate.now(),
        trip.nepalFirstVisitThisYear,
        trip.sgdToBdt,
    )
    ScreenScaffold(
        title = country.name,
        onBack = onBack,
        footer = {
            PrimaryButton("Plan this trip") { onChoose() }
            Spacer(Modifier.height(8.dp))
            Text(
                "A visa can still be refused, and entry is decided at the border. Recheck the official page before you pay.",
                color = ChhutiMuted,
                fontSize = 13.sp,
            )
        },
    ) {
        FitChip(assessment.fitLabel, assessment.fit)
        Spacer(Modifier.height(12.dp))
        Text(country.visa.headline, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(country.visa.summary, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(14.dp))
        InfoBlock("Stay", country.visa.stayNote)
        InfoBlock("Visa cost", assessment.visaCostLabel)
        Text(country.visa.fee.note, color = ChhutiMuted, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        InfoBlock("Latest day to apply", assessment.latestApplyNote)
        Text(country.visa.processing.note, color = ChhutiMuted, fontSize = 13.sp)
        if (assessment.reasons.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            assessment.reasons.forEach { reason ->
                Text(reason, color = ChhutiInk, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        InfoBlock("How to apply", country.visa.applyHow)
        TextButton(onClick = {
            context.openOfficialPage(country.visa.applyUrl)
        }) { Text("Open official application page", color = ChhutiRed) }

        if (country.id == "nepal") {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = trip.nepalFirstVisitThisYear,
                    onCheckedChange = { onTripChange(trip.copy(nepalFirstVisitThisYear = it)) },
                    colors = CheckboxDefaults.colors(checkedColor = ChhutiRed),
                )
                Text("This is everyone’s first Nepal tourist visa of this visa year", modifier = Modifier.weight(1f))
            }
        }
        if (country.id == "singapore") {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                rate,
                {
                    if (!it.matches(Regex("[0-9]{0,6}([.][0-9]{0,6})?"))) return@OutlinedTextField
                    rate = it
                    onTripChange(trip.copy(sgdToBdt = rate.toDoubleOrNull()))
                },
                label = { Text("Your SGD to taka rate") },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
            )
            Text("No live rate is fetched. Leave this blank if you only want the Singapore-dollar fee.", color = ChhutiMuted, fontSize = 13.sp)
        }

        Spacer(Modifier.height(16.dp))
        Text("Documents", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        country.documents.forEach { doc ->
            Text("• ${doc.text}", modifier = Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
            if (!doc.confirmed) {
                Text("Not fully confirmed.", color = ChhutiRed, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
            }
        }

        if (country.unconfirmed.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ChhutiSoftRed)
                    .padding(14.dp),
            ) {
                Text("Could not confirm", color = ChhutiRedDark, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                country.unconfirmed.forEach {
                    Text("• $it", color = ChhutiInk, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("Sources, checked ${country.checkedOn}", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        country.sources.forEach { source ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { context.openOfficialPage(source.url) }
                    .padding(vertical = 8.dp),
            ) {
                Text(source.title, color = ChhutiRed, fontWeight = FontWeight.Medium)
                Text("Checked ${source.checkedOn}", color = ChhutiMuted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun TripHomeScreen(
    trip: Trip,
    country: CountryFile?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDestinations: () -> Unit,
    onDay: (String) -> Unit,
    onCosts: () -> Unit,
    onChange: (Trip) -> Unit,
) {
    val context = LocalContext.current
    val synced = trip.copy(days = syncDays(trip))
    LaunchedEffect(trip.id, trip.startDate, trip.endDate, trip.days) {
        if (synced.days != trip.days) onChange(synced)
    }
    val assessment = country?.let {
        VisaEngine.assess(it, trip.startDate, trip.endDate, trip.travellers.size, trip.budgetBdt, LocalDate.now(), trip.nepalFirstVisitThisYear, trip.sgdToBdt)
    }
    val visa = country?.let { VisaEngine.visaCostBdt(it, trip.travellers.size, trip.nepalFirstVisitThisYear, trip.sgdToBdt) }
    val spent = trip.costs.sumOf { it.amountBdt } + (visa ?: 0L)

    ScreenScaffold(
        title = trip.name,
        onBack = onBack,
        action = {
            IconButton(onClick = { ExportTrip.share(context, synced, country) }) {
                Icon(Icons.Outlined.IosShare, contentDescription = "Export trip", tint = ChhutiRed)
            }
        },
    ) {
        Text("${Dates.pretty(trip.startDate)} – ${Dates.pretty(trip.endDate)} · ${trip.travellers.size} travellers", color = ChhutiMuted)
        Spacer(Modifier.height(12.dp))
        if (country == null || assessment == null) {
            EmptyCard("No destination yet", "Pick a place after the visa check.", "Choose a destination", onDestinations)
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ChhutiWash)
                    .padding(16.dp),
            ) {
                Text(country.name, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                FitChip(assessment.fitLabel, assessment.fit)
                Spacer(Modifier.height(8.dp))
                Text(assessment.latestApplyNote, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(4.dp))
                Text(assessment.visaCostLabel, color = ChhutiMuted)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onDestinations) { Text("Change destination", color = ChhutiRed) }
            }
            Spacer(Modifier.height(16.dp))
            Text("Documents", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            country.documents.forEach { doc ->
                Row(verticalAlignment = Alignment.Top) {
                    Checkbox(
                        checked = trip.checkedDocuments.contains(doc.id),
                        onCheckedChange = { checked ->
                            val next = if (checked) trip.checkedDocuments + doc.id else trip.checkedDocuments - doc.id
                            onChange(trip.copy(checkedDocuments = next))
                        },
                        colors = CheckboxDefaults.colors(checkedColor = ChhutiRed),
                    )
                    Column(Modifier.padding(top = 12.dp, bottom = 8.dp)) {
                        Text(doc.text, style = MaterialTheme.typography.bodyLarge)
                        if (!doc.confirmed) {
                            Text("Not fully confirmed.", color = ChhutiRed, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Days", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onEdit) { Text("Edit trip", color = ChhutiRed) }
        }
        synced.days.forEach { day ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, ChhutiLine, RoundedCornerShape(14.dp))
                    .clickable { onDay(day.date) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(Dates.pretty(day.date), color = ChhutiRed, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Spacer(Modifier.height(2.dp))
                    Text(day.title.ifBlank { "Add the day’s plan" }, style = MaterialTheme.typography.titleMedium)
                    if (day.notes.isNotBlank()) Text(day.notes, color = ChhutiMuted, fontSize = 13.sp, maxLines = 2)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onCosts, modifier = Modifier.fillMaxWidth()) {
            Text("Costs · ${VisaEngine.money(spent)} of ${VisaEngine.money(trip.budgetBdt)}")
        }
        Spacer(Modifier.height(8.dp))
        PrimaryButton("Export and share") { ExportTrip.share(context, synced, country) }
    }
}

@Composable
private fun DayScreen(trip: Trip, date: String, onBack: () -> Unit, onChange: (Trip) -> Unit) {
    val days = syncDays(trip)
    val current = days.find { it.date == date } ?: DayPlan(date)
    var title by rememberSaveable(date) { mutableStateOf(current.title) }
    var notes by rememberSaveable(date) { mutableStateOf(current.notes) }
    fun save() {
        val nextDays = days.map { if (it.date == date) it.copy(title = title.trim(), notes = notes.trim()) else it }
        onChange(trip.copy(days = nextDays))
    }
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler {
        save()
        onBack()
    }
    ScreenScaffold(
        title = Dates.pretty(date),
        onBack = {
            save()
            onBack()
        },
        footer = {
            PrimaryButton("Save day") {
                keyboard?.hide()
                save()
                onBack()
            }
        },
    ) {
        OutlinedTextField(title, { title = it }, label = { Text("What happens today") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            notes,
            { notes = it },
            label = { Text("Notes") },
            modifier = Modifier.fillMaxWidth().height(160.dp),
        )
    }
}

@Composable
private fun CostsScreen(trip: Trip, country: CountryFile?, onBack: () -> Unit, onChange: (Trip) -> Unit) {
    var label by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val visa = country?.let { VisaEngine.visaCostBdt(it, trip.travellers.size, trip.nepalFirstVisitThisYear, trip.sgdToBdt) }
    val entered = trip.costs.sumOf { it.amountBdt }
    val total = entered + (visa ?: 0L)
    ScreenScaffold(
        title = "Costs",
        onBack = onBack,
        footer = {
            if (error != null) {
                Text(error!!, color = ChhutiRed, modifier = Modifier.padding(bottom = 8.dp))
            }
            PrimaryButton("Add cost") {
                val value = amount.toLongOrNull()
                error = when {
                    label.isBlank() -> "Give this cost a name."
                    value == null || value <= 0L -> "Enter the amount in taka."
                    value > 999_999_999_999L - entered -> "Combined costs must be below one trillion taka."
                    else -> null
                }
                if (error == null && value != null) {
                    keyboard?.hide()
                    onChange(trip.copy(costs = trip.costs + CostItem(UUID.randomUUID().toString(), label.trim(), value, "Trip")))
                    label = ""
                    amount = ""
                }
            }
        },
    ) {
        Text("Every figure here is for the whole party, in taka.", color = ChhutiMuted)
        Spacer(Modifier.height(12.dp))
        TotalRow("Budget", trip.budgetBdt)
        if (country != null) {
            if (visa == null) {
                Text("Visa fees are not in the taka total yet. Enter a rate on the country page.", color = ChhutiMuted)
                Spacer(Modifier.height(6.dp))
            } else {
                TotalRow("Visa fees", visa)
            }
        }
        trip.costs.forEach { item ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.label, style = MaterialTheme.typography.titleMedium)
                    Text(item.category, color = ChhutiMuted, fontSize = 12.sp)
                }
                Text(VisaEngine.money(item.amountBdt), fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { onChange(trip.copy(costs = trip.costs.filterNot { it.id == item.id })) }) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Remove cost", tint = ChhutiMuted)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        TotalRow("Total", total, strong = true)
        val left = trip.budgetBdt - total
        Text(
            if (left >= 0) "${VisaEngine.money(left)} left in the budget" else "${VisaEngine.money(-left)} over the budget",
            color = if (left >= 0) ChhutiInk else ChhutiRed,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(label, { label = it }, label = { Text("Cost name, for example flights") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            amount,
            { amount = it.filter { ch -> ch.isDigit() } },
            label = { Text("Amount for everyone, taka") },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
        )
    }
}

@Composable
private fun AboutScreen(catalog: CountryCatalog, onBack: () -> Unit) {
    val context = LocalContext.current
    ScreenScaffold(title = "Sources", onBack = onBack) {
        Text(
            "Chhuti keeps visa notes in one file per country. Each file names the official pages and the date they were checked. If a rule could not be confirmed, the country page says so.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(12.dp))
        catalog.countries.forEach { country ->
            Text(country.name, style = MaterialTheme.typography.titleMedium)
            Text("Checked ${country.checkedOn} · ${country.sources.size} sources", color = ChhutiMuted, fontSize = 13.sp)
            country.sources.forEach { source ->
                Text(
                    source.title,
                    color = ChhutiRed,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { context.openOfficialPage(source.url) }
                        .padding(vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
        }
        Text(
            "No account, no server, no analytics. Trips stay in this app’s storage on the phone. Opening a source link uses the browser, and only if you tap it.",
            color = ChhutiMuted,
        )
    }
}

@Composable
private fun ScreenScaffold(
    title: String,
    onBack: () -> Unit,
    action: @Composable (() -> Unit)? = null,
    footer: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Scaffold(containerColor = Color.White) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                action?.invoke()
            }
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 8.dp),
            ) {
                content()
                Spacer(Modifier.height(28.dp))
            }
            if (footer != null) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 22.dp, vertical = 12.dp),
                ) {
                    footer()
                }
            }
        }
    }
}

@Composable
private fun PrimaryButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = ChhutiRed, contentColor = Color.White),
        shape = RoundedCornerShape(14.dp),
    ) { Text(label, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun DateField(label: String, value: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, ChhutiLine, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Text(label, color = ChhutiMuted, fontSize = 12.sp)
        Text(Dates.pretty(value), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun EmptyCard(title: String, body: String, action: String, onAction: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(ChhutiWash)
            .padding(18.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(body, color = ChhutiMuted)
        Spacer(Modifier.height(12.dp))
        PrimaryButton(action, onAction)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = ChhutiSoftRed,
            selectedLabelColor = ChhutiRed,
        ),
    )
}

@Composable
private fun FitChip(label: String, fit: Fit) {
    val bg = if (fit == Fit.CAN_GO) ChhutiSoftRed else Color(0xFFF4F1F1)
    val fg = if (fit == Fit.CAN_GO || fit == Fit.TIGHT) ChhutiRed else ChhutiInk
    Text(
        label,
        color = fg,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun InfoBlock(label: String, value: String) {
    Text(label, color = ChhutiRed, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    Spacer(Modifier.height(3.dp))
    Text(value, style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun TotalRow(label: String, amount: Long, strong: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, modifier = Modifier.weight(1f), fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal)
        Text(VisaEngine.money(amount), fontWeight = FontWeight.SemiBold)
    }
}
