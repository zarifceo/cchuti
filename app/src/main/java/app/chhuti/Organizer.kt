package app.chhuti

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch


@Composable
fun Budget(trip: Trip, country: CountryFile?, costs: () -> Unit) {
    val fee = country?.let { VisaEngine.visaCostBdt(it,trip.travellers.size,trip.nepalFirstVisitThisYear,trip.sgdToBdt) }
    val total = trip.costs.sumOf { it.amountBdt } + (fee ?: 0)
    val left = trip.budgetBdt - total
    Column(Modifier.fillMaxWidth().background(ChhutiInk, rounded).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Caption("GROUP TOTAL   /   BDT", pale)
        Text(VisaEngine.money(total), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        LinearProgressIndicator(progress = { (total.toFloat()/trip.budgetBdt).coerceIn(0f,1f) },
            modifier = Modifier.fillMaxWidth(), color = if (left < 0) Color(0xFFFF8E72) else Color(0xFF6ED9BD),
            trackColor = Color.White.copy(alpha = 0.2f))
        Caption(if (left >= 0) "${VisaEngine.money(left)} left of ${VisaEngine.money(trip.budgetBdt)}"
            else "${VisaEngine.money(-left)} over budget", Color.White)
        Caption("About ${VisaEngine.money(total/trip.travellers.size)} per traveller · ${VisaEngine.money(total/trip.days.size.coerceAtLeast(1))} per day",pale)
    }
    PrimaryButton("Manage expenses") { costs() }
    Heading("Breakdown")
    if (fee == null) Caption("Visa fees aren’t included. Check visa information in Details.")
    val entries = trip.costs.groupBy { it.category }.mapValues { (_,list) -> list.sumOf { it.amountBdt } }.toMutableMap()
    if (fee != null) entries["Visa estimate"] = fee
    entries.entries.sortedByDescending { it.value }.forEach { (name,amount) ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(name)
            Text(VisaEngine.money(amount),fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(progress = { amount.toFloat()/total.coerceAtLeast(1) },
            modifier = Modifier.fillMaxWidth(), color = pine,trackColor = pale)
    }
    Heading("Settle up")
    Caption("Expenses with a payer are split equally among the people selected for each bill. Visa estimates and unassigned costs are excluded.")
    val transfers = trip.settlements()
    if (transfers.isEmpty()) Caption("No transfers due.",pine)
    transfers.forEach { transfer ->
        Panel {
            Text("${transfer.from.name} pays ${transfer.to.name}")
            Heading(VisaEngine.money(transfer.amount))
        }
    }
}

@Composable
fun Organizer(trip: Trip, country: CountryFile?, destinations: () -> Unit, change: (Trip) -> Unit) {
    val context = LocalContext.current
    var item by rememberSaveable { mutableStateOf("") }
    var booking by rememberSaveable { mutableStateOf(false) }
    var index by rememberSaveable { mutableIntStateOf(-1) }
    var showVisa by rememberSaveable { mutableStateOf(false) }
    Heading("Reservations")
    trip.bookings.sortedBy { it.date }.forEach { entry ->
        Panel {
            Caption("${entry.kind}   /   ${entry.date.shortDate()}", pine)
            Text(entry.name,fontWeight = FontWeight.Bold)
            if (entry.details.isNotBlank()) Text(entry.details)
            TextButton({ index = trip.bookings.indexOf(entry); booking = true }) { Text("Edit booking") }
            TextButton({ context.launchDraft(calendarDraft(entry.date,entry.name)) }) { Text("Add day to calendar") }
        }
    }
    PrimaryButton("Add reservation") { index = -1; booking = true }
    if (booking) {
        val existing = trip.bookings.getOrNull(index)
        val kinds = listOf("Flight","Stay","Train","Bus","Activity","Other")
        var kind by rememberSaveable { mutableStateOf(existing?.kind ?: kinds.first()) }
        var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
        var details by rememberSaveable { mutableStateOf(existing?.details.orEmpty()) }
        var date by rememberSaveable { mutableStateOf(existing?.date ?: trip.startDate) }
        Sheet("Reservation", { booking = false }) {
            ChoiceRow(kinds, kind) { kind = it }
            Field("Airline, hotel or activity", name) { name = it }
            ChoiceIndex(trip.days.map { it.date.shortDate() }, trip.days.indexOfFirst { it.date == date }) { date = trip.days[it].date }
            Field("Time, address and notes", details,3) { details = it }
            Caption("Included in exports. Leave out private codes and payment details.")
            Button(onClick = {
                val next = Booking(kind,name.trim(),date,details.trim())
                val entries = trip.bookings.toMutableList()
                if (existing != null) entries[index] = next else entries.add(next)
                change(trip.copy(bookings = entries))
                booking = false
            }, enabled = name.isNotBlank()) { Text("Save reservation") }
            if (existing != null) TextButton({
                change(trip.copy(bookings = trip.bookings.toMutableList().apply { removeAt(index) }))
                booking = false
            }) { Text("Remove reservation") }
        }
    }
    Heading("Packing & tasks")
    Caption("${trip.checklist.count { it.done }} of ${trip.checklist.size} complete")
    if (trip.checklist.isEmpty()) OutlinedButton({
        change(trip.copy(checklist = listOf("Passports","Travel insurance","Chargers & adapters","Medication","Offline tickets").map { PackingItem(it) }))
    }) { Text("Use essentials list") }
    trip.checklist.forEachIndexed { i, task ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(task.done,{ checked ->
                change(trip.copy(checklist = trip.checklist.toMutableList().apply { set(i,task.copy(done = checked)) }))
            })
            Text(task.name,Modifier.weight(1f))
            IconButton({ change(trip.copy(checklist = trip.checklist.toMutableList().apply { removeAt(i) })) }) {
                Icon(Icons.Outlined.Close,"Remove item")
            }
        }
    }
    Field("New task or packing item",item) { item = it }
    OutlinedButton(onClick = {
        change(trip.copy(checklist = trip.checklist + PackingItem(item.trim())))
        item = ""
    }, enabled = item.isNotBlank()) { Text("Add item") }
    Heading("Visa & documents")
    if (country != null) {
        Panel {
            Text(country.name,fontWeight = FontWeight.Bold)
            Text(country.visa.headline)
            Caption(VisaEngine.assess(country,trip.startDate,trip.endDate,trip.travellers.size,trip.budgetBdt,
                LocalDate.now(),trip.nepalFirstVisitThisYear,trip.sgdToBdt).latestApplyNote)
            Caption("Checked ${country.checkedOn}. Verify before you book.")
            OutlinedButton({ showVisa = !showVisa }) { Text("Documents · ${trip.checkedDocuments.size}/${country.documents.size}") }
            if (showVisa) country.documents.forEach { doc ->
                Row {
                    Checkbox(doc.id in trip.checkedDocuments, { checked ->
                        change(trip.copy(checkedDocuments = if (checked) trip.checkedDocuments + doc.id else trip.checkedDocuments - doc.id))
                    })
                    Text(doc.text,Modifier.padding(top = 12.dp))
                }
            }
        }
    } else Caption("No verified visa guide for this destination. Check official entry rules.")
    TextButton(destinations) { Text("Compare visa guides") }
}
